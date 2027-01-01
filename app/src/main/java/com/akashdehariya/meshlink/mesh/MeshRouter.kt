package com.akashdehariya.meshlink.mesh

import com.akashdehariya.meshlink.model.MeshPacket
import com.akashdehariya.meshlink.model.PacketKind
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure Kotlin Multi-Hop Mesh Packet Router:
 *  - Duplicate suppression (bounded LRU seen-ID cache)
 *  - TTL decrement & hop counter + route path recording
 *  - Store-and-forward queue (DTN) for temporarily unreachable recipients
 */
class MeshRouter(
    private val selfNodeId: String,
    private val maxSeen: Int = 4000,
    private val maxQueuePerPeer: Int = 40
) {
    private val seen = object : LinkedHashMap<String, Long>(256, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > maxSeen
        }
    }

    private val offlineQueue = ConcurrentHashMap<String, MutableList<MeshPacket>>()

    @Volatile var packetsSent = 0
        private set
    @Volatile var packetsReceived = 0
        private set
    @Volatile var packetsRelayed = 0
        private set
    @Volatile var packetsDroppedDup = 0
        private set

    data class RouteDecision(
        val deliverLocally: Boolean,
        val relayPacket: MeshPacket?
    )

    @Synchronized
    fun markSent(packetId: String) {
        seen[packetId] = System.currentTimeMillis()
        packetsSent++
    }

    @Synchronized
    fun processIncoming(packet: MeshPacket, relayEnabled: Boolean): RouteDecision {
        if (packet.from == selfNodeId) {
            return RouteDecision(deliverLocally = false, relayPacket = null)
        }
        if (seen.containsKey(packet.id)) {
            packetsDroppedDup++
            return RouteDecision(deliverLocally = false, relayPacket = null)
        }

        seen[packet.id] = System.currentTimeMillis()
        packetsReceived++

        val isForMe = packet.to == "*" || packet.to == selfNodeId
        val shouldRelay = relayEnabled &&
            packet.ttl > 0 &&
            (packet.to == "*" || packet.to != selfNodeId) &&
            packet.kind != PacketKind.CALL_AUDIO &&
            packet.kind != PacketKind.CALL_VIDEO &&
            packet.kind != PacketKind.TYPING

        val relayed = if (shouldRelay) {
            val newRoute = if (packet.route.lastOrNull() == selfNodeId) {
                packet.route
            } else {
                (packet.route + selfNodeId).takeLast(20)
            }
            packetsRelayed++
            packet.copy(
                ttl = (packet.ttl - 1).coerceAtLeast(0),
                hops = packet.hops + 1,
                route = newRoute
            )
        } else {
            null
        }

        return RouteDecision(deliverLocally = isForMe, relayPacket = relayed)
    }

    fun enqueueOffline(targetNodeId: String, packet: MeshPacket): Boolean {
        if (targetNodeId.isBlank() || targetNodeId == "*") return false
        if (packet.kind !in listOf(PacketKind.CHAT, PacketKind.MEDIA, PacketKind.VOICE, PacketKind.FILE, PacketKind.SOS, PacketKind.ACK)) {
            return false
        }
        val list = offlineQueue.getOrPut(targetNodeId) { mutableListOf() }
        synchronized(list) {
            if (list.any { it.id == packet.id }) return false
            if (list.size >= maxQueuePerPeer) list.removeAt(0)
            list.add(packet)
            return true
        }
    }

    fun flushOfflineFor(targetNodeId: String): List<MeshPacket> {
        val list = offlineQueue.remove(targetNodeId) ?: return emptyList()
        synchronized(list) { return list.toList() }
    }

    fun offlineCount(): Int = offlineQueue.values.sumOf { synchronized(it) { it.size } }
}
