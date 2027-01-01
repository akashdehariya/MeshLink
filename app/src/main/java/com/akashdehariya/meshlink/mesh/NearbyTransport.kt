package com.akashdehariya.meshlink.mesh

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Fast, glare-free Bluetooth Classic + BLE + WiFi Direct multi-peer cluster transport
 * powered by Google Nearby Connections (Strategy.P2P_CLUSTER).
 * Uses deterministic tie-breaking so two phones discovering each other simultaneously
 * connect immediately instead of colliding!
 */
class NearbyTransport(
    private val context: Context,
    private val onEndpointConnected: (endpointId: String, name: String) -> Unit,
    private val onEndpointDisconnected: (endpointId: String) -> Unit,
    private val onBytesReceived: (endpointId: String, bytes: ByteArray) -> Unit,
    private val onStatusChange: (String) -> Unit
) {
    private val client: ConnectionsClient by lazy { Nearby.getConnectionsClient(context) }
    private val handler = Handler(Looper.getMainLooper())
    private val connectedEndpoints = ConcurrentHashMap<String, String>()
    private val pendingEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val pendingFilePayloads = ConcurrentHashMap<Long, Payload>()
    private var localTag: String = "MeshLink"

    @Volatile var isRunning = false
        private set

    fun start(localEndpointName: String, localNodeId: String = localEndpointName) {
        localTag = "ML|${localEndpointName.take(14)}|${localNodeId.takeLast(6)}"
        if (isRunning) {
            forceRescan()
            return
        }
        isRunning = true
        onStatusChange("Scanning BT + WiFi Direct…")
        startAdvertising()
        startDiscovery()
    }

    fun forceRescan() {
        if (!isRunning) return
        try {
            client.stopDiscovery()
            client.stopAdvertising()
        } catch (_: Exception) {
        }
        onStatusChange("Fast Rescanning…")
        handler.postDelayed({
            if (isRunning) {
                startAdvertising()
                startDiscovery()
            }
        }, 250)
    }

    fun stop() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        try {
            client.stopAdvertising()
            client.stopDiscovery()
            client.stopAllEndpoints()
        } catch (_: Exception) {
        }
        connectedEndpoints.clear()
        pendingEndpoints.clear()
        onStatusChange("Stopped")
    }

    fun getConnectedEndpoints(): Set<String> = connectedEndpoints.keys.toSet()

    fun sendBytes(endpointId: String, bytes: ByteArray): Boolean {
        if (!connectedEndpoints.containsKey(endpointId)) return false
        return try {
            client.sendPayload(endpointId, Payload.fromBytes(bytes))
            true
        } catch (e: Exception) {
            Log.w(TAG, "sendBytes failed: ${e.message}")
            false
        }
    }

    fun broadcastBytes(bytes: ByteArray, excludeEndpointId: String? = null): Boolean {
        val targets = connectedEndpoints.keys.filter { it != excludeEndpointId }
        if (targets.isEmpty()) return false
        return try {
            client.sendPayload(targets, Payload.fromBytes(bytes))
            true
        } catch (e: Exception) {
            Log.w(TAG, "broadcastBytes failed: ${e.message}")
            false
        }
    }

    private fun startAdvertising() {
        val opts = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()
        client.startAdvertising(localTag, SERVICE_ID, lifecycleCallback, opts)
            .addOnSuccessListener {
                onStatusChange("Active (BT + BLE + WiFi Direct)")
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Advertising failed: ${e.message}")
                onStatusChange("Check BT/Location (${e.localizedMessage ?: "retry"})")
                handler.postDelayed({
                    if (isRunning) startAdvertising()
                }, 4000)
            }
    }

    private fun startDiscovery() {
        val opts = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()
        client.startDiscovery(SERVICE_ID, discoveryCallback, opts)
            .addOnFailureListener { e ->
                Log.w(TAG, "Discovery failed: ${e.message}")
                handler.postDelayed({
                    if (isRunning) startDiscovery()
                }, 4000)
            }
    }

    private fun dialEndpoint(endpointId: String) {
        if (!isRunning || connectedEndpoints.containsKey(endpointId) || !pendingEndpoints.add(endpointId)) {
            return
        }
        client.requestConnection(localTag, endpointId, lifecycleCallback)
            .addOnFailureListener { e ->
                pendingEndpoints.remove(endpointId)
                Log.d(TAG, "requestConnection skipped for $endpointId: ${e.message}")
            }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (connectedEndpoints.containsKey(endpointId) || pendingEndpoints.contains(endpointId)) return

            // Glare-free deterministic tie-breaking: higher tag connects immediately;
            // lower tag waits 900ms as fallback if the other side hasn't initiated yet.
            if (localTag >= info.endpointName) {
                dialEndpoint(endpointId)
            } else {
                handler.postDelayed({
                    if (!connectedEndpoints.containsKey(endpointId) && !pendingEndpoints.contains(endpointId)) {
                        dialEndpoint(endpointId)
                    }
                }, 900)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            pendingEndpoints.remove(endpointId)
        }
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            pendingEndpoints.add(endpointId)
            // Auto-accept immediately for zero-friction mesh formation
            client.acceptConnection(endpointId, payloadCallback)
            connectedEndpoints[endpointId] = info.endpointName
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingEndpoints.remove(endpointId)
            if (result.status.isSuccess) {
                val epName = connectedEndpoints[endpointId] ?: endpointId
                onEndpointConnected(endpointId, epName)
            } else {
                connectedEndpoints.remove(endpointId)
            }
        }

        override fun onDisconnected(endpointId: String) {
            pendingEndpoints.remove(endpointId)
            connectedEndpoints.remove(endpointId)
            onEndpointDisconnected(endpointId)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            when (payload.type) {
                Payload.Type.BYTES -> {
                    payload.asBytes()?.let { onBytesReceived(endpointId, it) }
                }
                Payload.Type.FILE -> {
                    pendingFilePayloads[payload.id] = payload
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            if (update.status == PayloadTransferUpdate.Status.SUCCESS) {
                pendingFilePayloads.remove(update.payloadId)?.let { filePayload ->
                    try {
                        val file: File? = filePayload.asFile()?.asJavaFile()
                        file?.delete()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "NearbyTransport"
        const val SERVICE_ID = "com.akashdehariya.meshlink.cluster.v1"
    }
}
