package com.akashdehariya.meshlink.mesh

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Direct WiFi LAN / Mobile Hotspot Mesh Transport using NsdManager (mDNS) + length-prefixed TCP sockets.
 * Works completely offline without internet and even without Google Play Services!
 */
class LanTransport(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPeerConnected: (addressKey: String) -> Unit,
    private val onPeerDisconnected: (addressKey: String) -> Unit,
    private val onBytesReceived: (addressKey: String, bytes: ByteArray) -> Unit,
    private val onStatusChange: (String) -> Unit
) {
    private val nsdManager: NsdManager? by lazy { context.getSystemService(NsdManager::class.java) }
    private val sockets = ConcurrentHashMap<String, PeerSocket>()
    private var serverSocket: ServerSocket? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    @Volatile var isRunning = false
        private set
    @Volatile var localPort = PORT
        private set

    private class PeerSocket(val socket: Socket, val out: DataOutputStream) {
        @Synchronized
        fun writeFrame(data: ByteArray): Boolean = try {
            out.writeInt(data.size)
            out.write(data)
            out.flush()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun start(serviceName: String) {
        if (isRunning) return
        isRunning = true
        scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket(0)
                serverSocket = ss
                localPort = ss.localPort
                onStatusChange("LAN Live :$localPort (${getLocalIpAddress() ?: "WiFi"})")
                registerNsd(serviceName, localPort)
                startDiscovery()

                while (isRunning && !ss.isClosed) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    handleSocket(client)
                }
            } catch (e: Exception) {
                Log.w(TAG, "LAN server error: ${e.message}")
                onStatusChange("LAN error: ${e.message}")
            }
        }
    }

    fun stop() {
        isRunning = false
        try {
            registrationListener?.let { nsdManager?.unregisterService(it) }
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        registrationListener = null
        discoveryListener = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        sockets.values.forEach {
            try { it.socket.close() } catch (_: Exception) {}
        }
        sockets.clear()
        onStatusChange("Stopped")
    }

    fun connectManual(host: String, port: Int = PORT) {
        scope.launch(Dispatchers.IO) {
            val key = "$host:$port"
            if (sockets.containsKey(key)) return@launch
            try {
                val sock = Socket(host, port).apply { tcpNoDelay = true }
                handleSocket(sock, forcedKey = key)
            } catch (e: Exception) {
                Log.d(TAG, "Manual connect failed ($key): ${e.message}")
            }
        }
    }

    fun sendBytes(addressKey: String, bytes: ByteArray): Boolean {
        val ps = sockets[addressKey] ?: return false
        return ps.writeFrame(bytes)
    }

    fun broadcastBytes(bytes: ByteArray, excludeKey: String? = null): Boolean {
        var sent = false
        for ((k, ps) in sockets) {
            if (k == excludeKey) continue
            if (ps.writeFrame(bytes)) sent = true
        }
        return sent
    }

    fun getConnectedKeys(): Set<String> = sockets.keys.toSet()

    private fun handleSocket(socket: Socket, forcedKey: String? = null) {
        val key = forcedKey ?: "${socket.inetAddress.hostAddress}:${socket.port}"
        if (sockets.containsKey(key)) {
            try { socket.close() } catch (_: Exception) {}
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                socket.tcpNoDelay = true
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                sockets[key] = PeerSocket(socket, output)
                onPeerConnected(key)

                while (isRunning && !socket.isClosed) {
                    val len = input.readInt()
                    if (len <= 0 || len > MAX_FRAME_BYTES) break
                    val buf = ByteArray(len)
                    input.readFully(buf)
                    onBytesReceived(key, buf)
                }
            } catch (_: Exception) {
                // Disconnected cleanly
            } finally {
                sockets.remove(key)
                try { socket.close() } catch (_: Exception) {}
                onPeerDisconnected(key)
            }
        }
    }

    private fun registerNsd(name: String, port: Int) {
        val manager = nsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "ML-${name.take(12)}-${port}"
            serviceType = SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
        }
        registrationListener = listener
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    private fun startDiscovery() {
        val manager = nsdManager ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.contains("meshlink")) return
                try {
                    manager.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo, code: Int) = Unit
                        override fun onServiceResolved(si: NsdServiceInfo) {
                            val host = si.host?.hostAddress ?: return
                            val myIp = getLocalIpAddress()
                            if (host == myIp && si.port == localPort) return
                            connectManual(host, si.port)
                        }
                    })
                } catch (_: Exception) {
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        discoveryListener = listener
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "LanTransport"
        const val SERVICE_TYPE = "_meshlink._tcp."
        const val PORT = 45455
        const val MAX_FRAME_BYTES = 16 * 1024 * 1024

        fun getLocalIpAddress(): String? {
            return try {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                var fallback: String? = null
                while (ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (iface.name.contains("wlan", true) || iface.name.contains("ap", true)) {
                                return ip
                            }
                            if (fallback == null) fallback = ip
                        }
                    }
                }
                fallback
            } catch (_: Exception) {
                null
            }
        }
    }
}
