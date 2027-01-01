package com.akashdehariya.meshlink

import com.akashdehariya.meshlink.mesh.MeshRouter
import com.akashdehariya.meshlink.model.MeshPacket
import com.akashdehariya.meshlink.model.PacketKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshRouterTest {

    @Test
    fun relaysMultiHopAndSuppressesDuplicates() {
        val router = MeshRouter("node-b")
        val pkt = MeshPacket(
            id = "pkt-1",
            from = "node-a",
            fromName = "Alice",
            fromColor = "#00E5A0",
            to = "node-c",
            kind = PacketKind.CHAT,
            ttl = 4,
            hops = 0,
            route = listOf("node-a"),
            payload = JSONObject().put("text", "hi")
        )

        val d1 = router.processIncoming(pkt, relayEnabled = true)
        assertFalse(d1.deliverLocally)
        assertNotNull(d1.relayPacket)
        assertEquals(3, d1.relayPacket!!.ttl)
        assertEquals(1, d1.relayPacket!!.hops)
        assertEquals(listOf("node-a", "node-b"), d1.relayPacket!!.route)

        // Duplicate dropped
        val d2 = router.processIncoming(pkt, relayEnabled = true)
        assertFalse(d2.deliverLocally)
        assertNull(d2.relayPacket)
        assertEquals(1, router.packetsDroppedDup)
    }

    @Test
    fun deliversBroadcastLocallyAndStopsAtZeroTtl() {
        val router = MeshRouter("node-b")
        val pkt = MeshPacket(
            id = "pkt-ttl0",
            from = "node-a",
            fromName = "Alice",
            fromColor = "#00E5A0",
            to = "*",
            kind = PacketKind.SOS,
            ttl = 0,
            hops = 5,
            route = listOf("node-a")
        )

        val decision = router.processIncoming(pkt, relayEnabled = true)
        assertTrue(decision.deliverLocally)
        assertNull(decision.relayPacket)
    }

    @Test
    fun queuesAndFlushesOfflineMessages() {
        val router = MeshRouter("node-a")
        val pkt = MeshPacket(
            id = "off-1",
            from = "node-a",
            fromName = "Alice",
            fromColor = "#00E5A0",
            to = "node-c",
            kind = PacketKind.CHAT,
            payload = JSONObject().put("text", "offline hi")
        )
        assertTrue(router.enqueueOffline("node-c", pkt))
        assertFalse(router.enqueueOffline("node-c", pkt))
        assertEquals(1, router.offlineCount())

        val flushed = router.flushOfflineFor("node-c")
        assertEquals(1, flushed.size)
        assertEquals("off-1", flushed[0].id)
        assertEquals(0, router.offlineCount())
    }
}
