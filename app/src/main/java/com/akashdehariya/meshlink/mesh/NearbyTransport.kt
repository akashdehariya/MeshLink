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
 * Stable Bluetooth Classic + BLE + WiFi Direct multi-peer cluster transport
 * powered by Google Nearby Connections (Strategy.P2P_CLUSTER).
 *
 * v1.2.0 fixes:
 *  - Separates initiatingNames from connectedEndpoints (registers peer ONLY on success!)
 *  - 700ms restart gap in forceRescan() to eliminate STATUS_ALREADY_ADVERTISING errors
 *  - Exponential backoff retries (2s -> 4s -> 8s) on advertising/discovery failures
 *  - Cleans up pendingEndpoints & initiatingNames in onEndpointLost()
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
    private val initiatingNames = ConcurrentHashMap<String, String>()
    private val pendingEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val pendingFilePayloads = ConcurrentHashMap<Long, Payload>()
    private var localTag: String = "MeshLink"
    private var advRetryMs = 2000L
    private var discRetryMs = 2000L

    @Volatile var isRunning = false
        private set

    fun start(localEndpointName: String, localNodeId: String = localEndpointName) {
        localTag = "ML|${localEndpointName.take(14)}|${localNodeId.takeLast(6)}"
        if (isRunning) {
            forceRescan()
            return
        }
        isRunning = true
        advRetryMs = 2000L
        discRetryMs = 2000L
        onStatusChange("Scanning BT + WiFi Direct…")
        startAdvertising()
        startDiscovery()
    }

    fun forceRescan() {
        if (!isRunning) return
        handler.removeCallbacksAndMessages(null)
        try {
            client.stopDiscovery()
            client.stopAdvertising()
        } catch (_: Exception) {
        }
        onStatusChange("Restarting radio scan…")
        // 700ms cooldown prevents ALREADY_ADVERTISING / silent failures on Vivo, Xiaomi, Realme, Samsung
        handler.postDelayed({
            if (isRunning) {
                advRetryMs = 2000L
                discRetryMs = 2000L
                startAdvertising()
                startDiscovery()
            }
        }, 700L)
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
        initiatingNames.clear()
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
                advRetryMs = 2000L
                onStatusChange("Active (BT + BLE + WiFi Direct)")
            }
            .addOnFailureListener { e ->
                val msg = e.localizedMessage ?: "retry"
                if (msg.contains("ALREADY_ADVERTISING", ignoreCase = true) || msg.contains("8001")) {
                    // Already advertising cleanly — update status instead of flashing error
                    onStatusChange("Active (BT + BLE + WiFi Direct)")
                    return@addOnFailureListener
                }
                Log.w(TAG, "Advertising failed: $msg")
                onStatusChange("Retrying BT/WiFi Direct…")
                val delay = advRetryMs
                advRetryMs = (advRetryMs * 2L).coerceAtMost(8000L)
                handler.postDelayed({
                    if (isRunning) startAdvertising()
                }, delay)
            }
    }

    private fun startDiscovery() {
        val opts = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()
        client.startDiscovery(SERVICE_ID, discoveryCallback, opts)
            .addOnSuccessListener {
                discRetryMs = 2000L
            }
            .addOnFailureListener { e ->
                val msg = e.localizedMessage ?: "retry"
                if (msg.contains("ALREADY_DISCOVERING", ignoreCase = true) || msg.contains("8002")) {
                    return@addOnFailureListener
                }
                Log.w(TAG, "Discovery failed: $msg")
                val delay = discRetryMs
                discRetryMs = (discRetryMs * 2L).coerceAtMost(8000L)
                handler.postDelayed({
                    if (isRunning) startDiscovery()
                }, delay)
            }
    }

    private fun dialEndpoint(endpointId: String, remoteName: String) {
        if (!isRunning || connectedEndpoints.containsKey(endpointId) || !pendingEndpoints.add(endpointId)) {
            return
        }
        initiatingNames[endpointId] = remoteName
        client.requestConnection(localTag, endpointId, lifecycleCallback)
            .addOnFailureListener { e ->
                pendingEndpoints.remove(endpointId)
                initiatingNames.remove(endpointId)
                Log.d(TAG, "requestConnection skipped for $endpointId: ${e.message}")
            }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (connectedEndpoints.containsKey(endpointId) || pendingEndpoints.contains(endpointId)) return

            if (localTag >= info.endpointName) {
                dialEndpoint(endpointId, info.endpointName)
            } else {
                handler.postDelayed({
                    if (!connectedEndpoints.containsKey(endpointId) && !pendingEndpoints.contains(endpointId)) {
                        dialEndpoint(endpointId, info.endpointName)
                    }
                }, 900L)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            pendingEndpoints.remove(endpointId)
            initiatingNames.remove(endpointId)
        }
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Do NOT add to connectedEndpoints before handshake succeeds!
            pendingEndpoints.add(endpointId)
            initiatingNames[endpointId] = info.endpointName
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingEndpoints.remove(endpointId)
            val resolvedName = initiatingNames.remove(endpointId) ?: endpointId
            if (result.status.isSuccess) {
                connectedEndpoints[endpointId] = resolvedName
                onEndpointConnected(endpointId, resolvedName)
            } else {
                connectedEndpoints.remove(endpointId)
            }
        }

        override fun onDisconnected(endpointId: String) {
            pendingEndpoints.remove(endpointId)
            initiatingNames.remove(endpointId)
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
