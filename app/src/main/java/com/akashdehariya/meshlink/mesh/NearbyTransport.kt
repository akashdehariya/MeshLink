package com.akashdehariya.meshlink.mesh

import android.content.Context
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
 * Real Bluetooth Classic + BLE + WiFi Direct multi-peer cluster transport
 * powered by Google Nearby Connections (Strategy.P2P_CLUSTER).
 */
class NearbyTransport(
    private val context: Context,
    private val onEndpointConnected: (endpointId: String, name: String) -> Unit,
    private val onEndpointDisconnected: (endpointId: String) -> Unit,
    private val onBytesReceived: (endpointId: String, bytes: ByteArray) -> Unit,
    private val onStatusChange: (String) -> Unit
) {
    private val client: ConnectionsClient by lazy { Nearby.getConnectionsClient(context) }
    private val connectedEndpoints = ConcurrentHashMap<String, String>()
    private val pendingFilePayloads = ConcurrentHashMap<Long, Payload>()

    @Volatile var isRunning = false
        private set

    fun start(localEndpointName: String) {
        if (isRunning) return
        isRunning = true
        onStatusChange("Starting BT/WiFi Direct…")
        startAdvertising(localEndpointName)
        startDiscovery()
    }

    fun stop() {
        isRunning = false
        try {
            client.stopAdvertising()
            client.stopDiscovery()
            client.stopAllEndpoints()
        } catch (_: Exception) {
        }
        connectedEndpoints.clear()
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

    private fun startAdvertising(name: String) {
        val opts = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startAdvertising(name, SERVICE_ID, lifecycleCallback, opts)
            .addOnSuccessListener {
                onStatusChange("Active (BT + BLE + WiFi Direct)")
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Advertising failed: ${e.message}")
                onStatusChange("Adv error: ${e.localizedMessage ?: "check BT/Location"}")
            }
    }

    private fun startDiscovery() {
        val opts = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startDiscovery(SERVICE_ID, discoveryCallback, opts)
            .addOnFailureListener { e ->
                Log.w(TAG, "Discovery failed: ${e.message}")
            }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (connectedEndpoints.containsKey(endpointId)) return
            client.requestConnection("MeshLink", endpointId, lifecycleCallback)
                .addOnFailureListener { e ->
                    Log.d(TAG, "requestConnection skipped for $endpointId: ${e.message}")
                }
        }

        override fun onEndpointLost(endpointId: String) = Unit
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Auto-accept nearby mesh cluster peers
            client.acceptConnection(endpointId, payloadCallback)
            connectedEndpoints[endpointId] = info.endpointName
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                val epName = connectedEndpoints[endpointId] ?: endpointId
                onEndpointConnected(endpointId, epName)
            } else {
                connectedEndpoints.remove(endpointId)
            }
        }

        override fun onDisconnected(endpointId: String) {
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
