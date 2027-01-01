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
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Ultra-fast WiFi LAN / Mobile Hotspot Mesh Transport (v1.2.0):
 *  - Fixed TCP port 45455 + WiFi MulticastLock + UDP broadcast beacon (45456)
 *  - Live socket liveness check before rejecting duplicate remoteIp
 *  - Offloaded UDP beacon reply & connectManual onto Dispatchers.IO
 *  - 1.5s per-IP beacon cooldown to prevent connection storms
 *  - 400ms NSD discovery restart delay in forceRescan()
 *  - keepAlive = true & tcpNoDelay = true
 *  - Prioritized write lane: 20ms audio frames jump ahead of conflated video frames!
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
    private val lastBeaconByIp = ConcurrentHashMap<String, Long>()
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var localNodeId: String = "node"

    @Volatile var isRunning = false
        private set
    @Volatile var localPort = PORT
        private set

    /**
     * Prioritized socket writer:
     *  - High-priority queue for control/chat/20ms audio frames
     *  - Conflated single-slot for video frames (drops stale video instead of stalling audio!)
     */
    private class PeerSocket(val socket: Socket, val out: DataOutputStream) {
        val alive = AtomicBoolean(true)
        private val highQueue = ArrayBlockingQueue<ByteArray>(64)
        private val pendingVideo = AtomicReference<ByteArray?>(null)
        private val wakeLock = Object()

        private val writerThread = Thread({
            while (alive.get() && !socket.isClosed) {
                var frame = highQueue.poll()
                if (frame == null) {
                    frame = pendingVideo.getAndSet(null)
                }
                if (frame == null) {
                    var interrupted = false
                    synchronized(wakeLock) {
                        if (highQueue.isEmpty() && pendingVideo.get() == null && alive.get()) {
                            try { wakeLock.wait(250) } catch (_: InterruptedException) { interrupted = true }
                        }
                    }
                    if (interrupted) break
                    continue
                }
                try {
                    out.writeInt(frame.size)
                    out.write(frame)
                    out.flush()
                } catch (_: Exception) {
                    alive.set(false)
                    break
                }
            }
        }, "MeshLanWriter").apply {
            isDaemon = true
            start()
        }

        fun isHealthy(): Boolean =
            alive.get() && !socket.isClosed && socket.isConnected && !socket.isInputShutdown

        fun enqueueHighPriority(data: ByteArray): Boolean {
            if (!isHealthy()) return false
            if (!highQueue.offer(data)) {
                highQueue.poll()
                highQueue.offer(data)
            }
            synchronized(wakeLock) { wakeLock.notify() }
            return true
        }

        fun enqueueVideoFrame(data: ByteArray): Boolean {
            if (!isHealthy()) return false
            // Overwrite older unsent video frame — never blocks audio!
            pendingVideo.set(data)
            synchronized(wakeLock) { wakeLock.notify() }
            return true
        }

        fun close() {
            alive.set(false)
            synchronized(wakeLock) { wakeLock.notifyAll() }
            try { writerThread.interrupt() } catch (_: Exception) {}
            try { socket.close() } catch (_: Exception) {}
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
        scope.launch(Dispatchers.IO) {
            delay(400L)
            if (isRunning) startDiscovery()
        }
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
        sockets.values.forEach { it.close() }
        sockets.clear()
        connectingKeys.clear()
        lastBeaconByIp.clear()
        onStatusChange("Stopped")
    }

    fun connectManual(host: String, port: Int = PORT) {
        if (host.isBlank()) return
        val myIp = getLocalIpAddress()
        if (host == myIp && port == localPort) return
        if (host == "127.0.0.1" || host == "localhost") return

        // Check whether existing socket to same IP is truly alive
        val existingEntry = sockets.entries.firstOrNull { it.key.startsWith("$host:") }
        if (existingEntry != null) {
            if (existingEntry.value.isHealthy()) return
            sockets.remove(existingEntry.key)
            existingEntry.value.close()
        }

        val key = "$host:$port"
        if (!connectingKeys.add(key)) return

        scope.launch(Dispatchers.IO) {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(host, port), 1400)
                sock.tcpNoDelay = true
                sock.keepAlive = true
                handleSocket(sock, forcedKey = key)
            } catch (_: Exception) {
            } finally {
                connectingKeys.remove(key)
            }
        }
    }

    fun sendBytes(addressKey: String, bytes: ByteArray, isVideoFrame: Boolean = false): Boolean {
        val ps = sockets[addressKey] ?: return false
        return if (isVideoFrame) ps.enqueueVideoFrame(bytes) else ps.enqueueHighPriority(bytes)
    }

    fun broadcastBytes(bytes: ByteArray, excludeKey: String? = null, isVideoFrame: Boolean = false): Boolean {
        var sent = false
        for ((k, ps) in sockets) {
            if (k == excludeKey) continue
            val ok = if (isVideoFrame) ps.enqueueVideoFrame(bytes) else ps.enqueueHighPriority(bytes)
            if (ok) sent = true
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
                    if (senderIp == getLocalIpAddress()) continue

                    // 1.5s per-IP cooldown to prevent connection storms
                    val now = System.currentTimeMillis()
                    val last = lastBeaconByIp[senderIp] ?: 0L
                    if (now - last < BEACON_COOLDOWN_MS) continue
                    lastBeaconByIp[senderIp] = now

                    // Dispatch reply & dial asynchronously so UDP receive loop never stalls
                    scope.launch(Dispatchers.IO) {
                        sendUdpDirect(senderIp)
                        connectManual(senderIp, peerPort)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startUdpBeaconSender() {
        scope.launch(Dispatchers.IO) {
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
        try {
            @Suppress("DEPRECATION")
            val dhcp = wifiManager?.dhcpInfo
            if (dhcp != null && dhcp.gateway != 0) {
                val g = dhcp.gateway
                candidates.add("${g and 0xFF}.${g shr 8 and 0xFF}.${g shr 16 and 0xFF}.${g shr 24 and 0xFF}")
            }
        } catch (_: Exception) {
        }
        getLocalIpAddress()?.let { myIp ->
            val parts = myIp.split(".")
            if (parts.size == 4) {
                candidates.add("${parts[0]}.${parts[1]}.${parts[2]}.1")
            }
        }
        for (ip in candidates) connectManual(ip, PORT)
    }

    private fun handleSocket(socket: Socket, forcedKey: String? = null) {
        val remoteIp = socket.inetAddress?.hostAddress ?: return

        // Verify liveness before rejecting duplicate remoteIp!
        val existing = sockets.entries.firstOrNull { it.key.startsWith("$remoteIp:") }
        if (existing != null) {
            if (existing.value.isHealthy()) {
                try { socket.close() } catch (_: Exception) {}
                return
            } else {
                sockets.remove(existing.key)
                existing.value.close()
            }
        }

        val key = forcedKey ?: "$remoteIp:${socket.port}"
        scope.launch(Dispatchers.IO) {
            val peerSock: PeerSocket
            try {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                peerSock = PeerSocket(socket, output)
                sockets[key] = peerSock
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
                sockets.remove(key)?.close()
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
        const val BEACON_COOLDOWN_MS = 1500L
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
