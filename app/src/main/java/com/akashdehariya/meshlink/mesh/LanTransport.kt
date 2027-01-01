package com.akashdehariya.meshlink.mesh

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Ultra-fast WiFi LAN / Mobile Hotspot Mesh Transport:
 *  - Fixed TCP port 45455 (fallback ephemeral only if occupied)
 *  - WiFi MulticastLock (prevents Vivo/Xiaomi/Samsung dropping broadcast packets)
 *  - UDP Broadcast Auto-Beacon every 2s (port 45456) -> discovers peers in <1s even when mDNS fails!
 *  - Hotspot DHCP Gateway Auto-Probe (192.168.43.1, 192.168.137.1, 192.168.225.1, etc.)
 *  - NsdManager mDNS as secondary discovery layer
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
    private val wifiManager: WifiManager? by lazy {
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    }
    private var multicastLock: WifiManager.MulticastLock? = null
    private val sockets = ConcurrentHashMap<String, PeerSocket>()
    private val connectingKeys = ConcurrentHashMap.newKeySet<String>()
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var localNodeId: String = "node"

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

    fun start(serviceName: String, nodeId: String = serviceName) {
        localNodeId = nodeId
        if (isRunning) {
            forceRescan()
            return
        }
        isRunning = true
        acquireMulticastLock()

        scope.launch(Dispatchers.IO) {
            try {
                // Prefer fixed port 45455 so hotspot/WiFi peers can dial instantly!
                val ss = try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(PORT))
                    }
                } catch (_: Exception) {
                    ServerSocket(0)
                }
                serverSocket = ss
                localPort = ss.localPort
                onStatusChange("LAN Live :$localPort (${getLocalIpAddress() ?: "Hotspot/WiFi"})")

                startUdpBeaconListener()
                startUdpBeaconSender()
                probeCommonGateways()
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

    fun forceRescan() {
        if (!isRunning) return
        scope.launch(Dispatchers.IO) {
            sendUdpBeaconBurst()
            probeCommonGateways()
        }
        try {
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        startDiscovery()
    }

    fun stop() {
        isRunning = false
        releaseMulticastLock()
        try {
            registrationListener?.let { nsdManager?.unregisterService(it) }
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        registrationListener = null
        discoveryListener = null
        try { udpSocket?.close() } catch (_: Exception) {}
        udpSocket = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        sockets.values.forEach {
            try { it.socket.close() } catch (_: Exception) {}
        }
        sockets.clear()
        connectingKeys.clear()
        onStatusChange("Stopped")
    }

    fun connectManual(host: String, port: Int = PORT) {
        if (host.isBlank()) return
        val myIp = getLocalIpAddress()
        if (host == myIp && port == localPort) return
        if (host == "127.0.0.1" || host == "localhost") return

        val key = "$host:$port"
        // Avoid duplicate connections to same remote IP regardless of ephemeral port
        if (sockets.keys.any { it.startsWith("$host:") } || !connectingKeys.add(key)) return

        scope.launch(Dispatchers.IO) {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(host, port), 1400)
                sock.tcpNoDelay = true
                handleSocket(sock, forcedKey = key)
            } catch (_: Exception) {
                // Silent probe miss
            } finally {
                connectingKeys.remove(key)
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

    private fun startUdpBeaconListener() {
        scope.launch(Dispatchers.IO) {
            try {
                val ds = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_PORT))
                }
                udpSocket = ds
                val buf = ByteArray(1024)
                while (isRunning && !ds.isClosed) {
                    val pkt = DatagramPacket(buf, buf.size)
                    ds.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    val json = try { JSONObject(msg) } catch (_: Exception) { continue }
                    if (json.optString("app") != "meshlink") continue
                    val peerId = json.optString("id")
                    if (peerId.isEmpty() || peerId == localNodeId) continue
                    val peerPort = json.optInt("port", PORT)
                    val senderIp = pkt.address?.hostAddress ?: continue
                    if (senderIp != getLocalIpAddress()) {
                        // Reply back directly with our beacon for instant 2-way discovery!
                        sendUdpDirect(senderIp)
                        connectManual(senderIp, peerPort)
                    }
                }
            } catch (_: Exception) {
                // UDP port closed on stop
            }
        }
    }

    private fun startUdpBeaconSender() {
        scope.launch(Dispatchers.IO) {
            // Immediate fast burst on startup, then steady 2s beacon
            sendUdpBeaconBurst()
            var tick = 0
            while (isRunning) {
                delay(if (sockets.isEmpty()) 2000L else 5000L)
                if (!isRunning) break
                sendUdpBeaconBurst()
                tick++
                if (sockets.isEmpty() && tick % 2 == 0) {
                    probeCommonGateways()
                }
            }
        }
    }

    private fun buildBeaconBytes(): ByteArray = JSONObject()
        .put("app", "meshlink")
        .put("id", localNodeId)
        .put("port", localPort)
        .toString()
        .toByteArray(Charsets.UTF_8)

    private fun sendUdpDirect(targetIp: String) {
        try {
            val data = buildBeaconBytes()
            val addr = InetAddress.getByName(targetIp)
            val pkt = DatagramPacket(data, data.size, addr, UDP_PORT)
            udpSocket?.send(pkt)
        } catch (_: Exception) {
        }
    }

    private fun sendUdpBeaconBurst() {
        val data = buildBeaconBytes()
        val targets = linkedSetOf("255.255.255.255")

        // Add every interface's broadcast address (works reliably on Android Hotspot!)
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    ia.broadcast?.hostAddress?.let { targets.add(it) }
                }
            }
        } catch (_: Exception) {
        }

        // Common Android hotspot & router subnet broadcasts
        targets.addAll(
            listOf(
                "192.168.43.255", "192.168.43.1",
                "192.168.137.255", "192.168.137.1",
                "192.168.225.255", "192.168.225.1",
                "192.168.49.255", "192.168.49.1",
                "192.168.1.255", "192.168.0.255"
            )
        )

        val sock = udpSocket ?: return
        for (ip in targets) {
            try {
                val pkt = DatagramPacket(data, data.size, InetAddress.getByName(ip), UDP_PORT)
                sock.send(pkt)
            } catch (_: Exception) {
            }
        }
    }

    private fun probeCommonGateways() {
        val candidates = linkedSetOf(
            "192.168.43.1", "192.168.137.1", "192.168.225.1", "192.168.49.1"
        )
        // Also extract current DHCP gateway IP from WifiManager!
        try {
            @Suppress("DEPRECATION")
            val dhcp = wifiManager?.dhcpInfo
            if (dhcp != null && dhcp.gateway != 0) {
                val g = dhcp.gateway
                val gwIp = "${g and 0xFF}.${g shr 8 and 0xFF}.${g shr 16 and 0xFF}.${g shr 24 and 0xFF}"
                candidates.add(gwIp)
            }
        } catch (_: Exception) {
        }

        // Derive own /24 subnet gateway (.1)
        getLocalIpAddress()?.let { myIp ->
            val parts = myIp.split(".")
            if (parts.size == 4) {
                candidates.add("${parts[0]}.${parts[1]}.${parts[2]}.1")
            }
        }

        for (ip in candidates) {
            connectManual(ip, PORT)
        }
    }

    private fun handleSocket(socket: Socket, forcedKey: String? = null) {
        val remoteIp = socket.inetAddress?.hostAddress ?: return
        // Prevent duplicate bidirectional sockets to same IP
        if (sockets.keys.any { it.startsWith("$remoteIp:") }) {
            try { socket.close() } catch (_: Exception) {}
            return
        }
        val key = forcedKey ?: "$remoteIp:${socket.port}"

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
            } finally {
                sockets.remove(key)
                try { socket.close() } catch (_: Exception) {}
                onPeerDisconnected(key)
            }
        }
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("MeshLinkMulticast")?.apply {
                    setReferenceCounted(false)
                }
            }
            multicastLock?.acquire()
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun registerNsd(name: String, port: Int) {
        val manager = nsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "ML-${name.take(12)}-$port"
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
                    @Suppress("DEPRECATION")
                    manager.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo, code: Int) = Unit
                        override fun onServiceResolved(si: NsdServiceInfo) {
                            val host = si.host?.hostAddress ?: return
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
        const val UDP_PORT = 45456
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
