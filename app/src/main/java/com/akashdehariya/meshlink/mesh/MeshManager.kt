package com.akashdehariya.meshlink.mesh

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.akashdehariya.meshlink.MainActivity
import com.akashdehariya.meshlink.MeshLinkApp
import com.akashdehariya.meshlink.R
import com.akashdehariya.meshlink.crypto.E2ECrypto
import com.akashdehariya.meshlink.data.MeshDatabase
import com.akashdehariya.meshlink.data.PrefsStore
import com.akashdehariya.meshlink.media.AudioCallEngine
import com.akashdehariya.meshlink.media.FileUtils
import com.akashdehariya.meshlink.media.VideoCallEngine
import com.akashdehariya.meshlink.model.AppSettings
import com.akashdehariya.meshlink.model.CallPhase
import com.akashdehariya.meshlink.model.CallRecord
import com.akashdehariya.meshlink.model.CallTelemetry
import com.akashdehariya.meshlink.model.CallUiState
import com.akashdehariya.meshlink.model.ChatMessage
import com.akashdehariya.meshlink.model.MeshPacket
import com.akashdehariya.meshlink.model.MeshPeer
import com.akashdehariya.meshlink.model.MeshStats
import com.akashdehariya.meshlink.model.PacketKind
import com.akashdehariya.meshlink.model.PulseEvent
import com.akashdehariya.meshlink.model.ScanMetrics
import com.akashdehariya.meshlink.model.TransportType
import com.akashdehariya.meshlink.model.VideoQualityPreset
import com.akashdehariya.meshlink.update.AppUpdater
import com.akashdehariya.meshlink.update.UpdateInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Central MeshLink orchestrator (v1.2.0):
 *  - Multi-hop MeshRouter (TTL, dedupe, DTN store-and-forward)
 *  - NearbyTransport (Bluetooth Classic + BLE + WiFi Direct) + LanTransport (UDP/mDNS/TCP)
 *  - Binary call-frame fast path + conflated video decode/send lanes (zero audio stalling!)
 *  - Real-time 1 Hz CallTelemetry + AUTO quality recovery
 *  - Audio/Video Loopback Test lab
 *  - Smooth EMA RSSI + Burst Scan metrics + QR Pairing
 *  - Built-in GitHub Releases AppUpdater
 */
class MeshManager private constructor(private val appContext: Context) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val prefsStore = PrefsStore(appContext)
    val db = MeshDatabase(appContext)
    val crypto = E2ECrypto()

    private val _settings = MutableStateFlow(prefsStore.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val router = MeshRouter(_settings.value.nodeId)
    private val rssiSmoother = RssiSmoother()

    private val peersMap = ConcurrentHashMap<String, MeshPeer>()
    private val endpointToNode = ConcurrentHashMap<String, String>()
    private val lanKeyToNode = ConcurrentHashMap<String, String>()
    private val lastPingSentByPeer = ConcurrentHashMap<String, Long>()

    private val _peers = MutableStateFlow<List<MeshPeer>>(emptyList())
    val peers: StateFlow<List<MeshPeer>> = _peers.asStateFlow()

    private val _messages = MutableStateFlow(db.loadMessages())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _calls = MutableStateFlow(db.loadCalls())
    val calls: StateFlow<List<CallRecord>> = _calls.asStateFlow()

    private val _stats = MutableStateFlow(MeshStats())
    val stats: StateFlow<MeshStats> = _stats.asStateFlow()

    private val _scanMetrics = MutableStateFlow(ScanMetrics())
    val scanMetrics: StateFlow<ScanMetrics> = _scanMetrics.asStateFlow()

    private val _nearbyStatus = MutableStateFlow("Stopped")
    val nearbyStatus: StateFlow<String> = _nearbyStatus.asStateFlow()

    private val _lanStatus = MutableStateFlow("Stopped")
    val lanStatus: StateFlow<String> = _lanStatus.asStateFlow()

    private val _routeLogs = MutableStateFlow<List<String>>(emptyList())
    val routeLogs: StateFlow<List<String>> = _routeLogs.asStateFlow()

    private val _pulses = MutableStateFlow<List<PulseEvent>>(emptyList())
    val pulses: StateFlow<List<PulseEvent>> = _pulses.asStateFlow()

    private val _typingPeers = MutableStateFlow<Map<String, Long>>(emptyMap())
    val typingPeers: StateFlow<Map<String, Long>> = _typingPeers.asStateFlow()

    private val _callState = MutableStateFlow(CallUiState())
    val callState: StateFlow<CallUiState> = _callState.asStateFlow()

    private val _callTelemetry = MutableStateFlow(CallTelemetry())
    val callTelemetry: StateFlow<CallTelemetry> = _callTelemetry.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _localVideoFrame = MutableStateFlow<Bitmap?>(null)
    val localVideoFrame: StateFlow<Bitmap?> = _localVideoFrame.asStateFlow()

    private val _remoteVideoFrame = MutableStateFlow<Bitmap?>(null)
    val remoteVideoFrame: StateFlow<Bitmap?> = _remoteVideoFrame.asStateFlow()

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    private val _isRadioRunning = MutableStateFlow(false)
    val isRadioRunning: StateFlow<Boolean> = _isRadioRunning.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _updateChecking = MutableStateFlow(false)
    val updateChecking: StateFlow<Boolean> = _updateChecking.asStateFlow()

    private val _updateProgress = MutableStateFlow<Int?>(null)
    val updateProgress: StateFlow<Int?> = _updateProgress.asStateFlow()

    private val _updateDismissed = MutableStateFlow(false)
    val updateDismissed: StateFlow<Boolean> = _updateDismissed.asStateFlow()

    // Conflated video decode & send lanes so video NEVER blocks 20ms audio!
    private val pendingVideoDecode = AtomicReference<ByteArray?>(null)
    private val videoDecodeLock = Object()
    private val pendingVideoSend = AtomicReference<Pair<String, ByteArray>?>(null)
    private val videoSendLock = Object()

    // Real-time call telemetry counters
    private val audioSeq = AtomicInteger(0)
    private val videoSeq = AtomicInteger(0)
    private val lastRxAudioSeq = AtomicInteger(-1)
    private val rxAudioExpected = AtomicInteger(0)
    private val rxAudioLost = AtomicInteger(0)
    private val videoFramesWindow = AtomicInteger(0)
    private val bytesWindow = AtomicLong(0L)
    private val framesDroppedTotal = AtomicInteger(0)
    private var lastRescanMs = 0L
    private var lastAudioRxMs = 0L
    private var smoothedJitterMs = 0.0
    private var callRttSum = 0L
    private var callRttCount = 0
    private var callFpsSum = 0
    private var callFpsCount = 0

    @Volatile private var effectiveQuality: VideoQualityPreset = VideoQualityPreset.BALANCED
    @Volatile private var heartbeatStarted = false
    @Volatile private var telemetryRunning = false

    private val audioEngine: AudioCallEngine = AudioCallEngine(
        context = appContext,
        onAudioChunk = { pcm ->
            val cs = _callState.value
            if (cs.phase != CallPhase.CONNECTED) return@AudioCallEngine
            if (cs.isLoopback) {
                // Loopback directly back into jitter buffer to test mic/echo/latency offline!
                audioEngine.feedRemoteAudio(pcm)
                bytesWindow.addAndGet(pcm.size.toLong())
            } else if (cs.peerId.isNotBlank()) {
                sendCallAudioBinary(cs.peerId, pcm)
            }
        },
        onAudioLevel = { level -> _audioLevel.value = level }
    )

    private val videoEngine = VideoCallEngine(
        context = appContext,
        onLocalFrame = { bmp -> _localVideoFrame.value = bmp },
        onEncodedFrame = { jpeg ->
            val cs = _callState.value
            if (cs.phase != CallPhase.CONNECTED || !cs.isVideo || cs.cameraOff) return@VideoCallEngine
            videoFramesWindow.incrementAndGet()
            bytesWindow.addAndGet(jpeg.size.toLong())
            if (cs.isLoopback) {
                submitVideoDecode(jpeg)
            } else if (cs.peerId.isNotBlank()) {
                submitVideoSend(cs.peerId, jpeg)
            }
        },
        onFrameDropped = { framesDroppedTotal.incrementAndGet() }
    )

    val nearbyTransport = NearbyTransport(
        context = appContext,
        onEndpointConnected = { epId, _ ->
            addLog("BT/WiFi Direct connected: $epId")
            sendHelloToEndpoint(epId)
        },
        onEndpointDisconnected = { epId ->
            endpointToNode.remove(epId)?.let { nid ->
                val prev = peersMap[nid]
                if (prev?.lanAddress == null) {
                    peersMap.remove(nid)
                    rssiSmoother.clear(nid)
                } else {
                    peersMap[nid] = prev.copy(endpointId = null, transport = TransportType.LAN)
                }
                publishPeers()
                addLog("BT/WiFi Direct lost: $nid")
            }
        },
        onBytesReceived = { epId, bytes ->
            handleRawBytes(bytes, TransportType.NEARBY, endpointId = epId)
        },
        onStatusChange = { _nearbyStatus.value = it }
    )

    val lanTransport = LanTransport(
        context = appContext,
        scope = scope,
        onPeerConnected = { key ->
            addLog("LAN peer connected: $key")
            sendHelloToLan(key)
        },
        onPeerDisconnected = { key ->
            lanKeyToNode.remove(key)?.let { nid ->
                val current = peersMap[nid]
                if (current?.lanAddress == key && current.endpointId == null) {
                    peersMap.remove(nid)
                    rssiSmoother.clear(nid)
                    publishPeers()
                } else if (current?.lanAddress == key) {
                    peersMap[nid] = current.copy(lanAddress = null, transport = TransportType.NEARBY)
                    publishPeers()
                }
            }
        },
        onBytesReceived = { key, bytes ->
            handleRawBytes(bytes, TransportType.LAN, lanKey = key)
        },
        onStatusChange = { _lanStatus.value = it }
    )

    init {
        startVideoWorkers()
    }

    private fun startVideoWorkers() {
        // Dedicated conflated decode thread: always decodes ONLY the freshest JPEG frame
        Thread({
            while (true) {
                var jpeg = pendingVideoDecode.getAndSet(null)
                if (jpeg == null) {
                    var interrupted = false
                    synchronized(videoDecodeLock) {
                        if (pendingVideoDecode.get() == null) {
                            try { videoDecodeLock.wait(500) } catch (_: InterruptedException) { interrupted = true }
                        }
                    }
                    if (interrupted) break
                    continue
                }
                try {
                    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let {
                        _remoteVideoFrame.value = it
                        videoFramesWindow.incrementAndGet()
                    }
                } catch (_: Exception) {
                }
            }
        }, "MeshVideoDecode").apply {
            isDaemon = true
            start()
        }

        // Dedicated conflated send thread: never delays 20ms audio chunks!
        Thread({
            while (true) {
                val item = pendingVideoSend.getAndSet(null)
                if (item == null) {
                    var interrupted = false
                    synchronized(videoSendLock) {
                        if (pendingVideoSend.get() == null) {
                            try { videoSendLock.wait(500) } catch (_: InterruptedException) { interrupted = true }
                        }
                    }
                    if (interrupted) break
                    continue
                }
                try {
                    sendCallVideoBinary(item.first, item.second)
                } catch (_: Exception) {
                }
            }
        }, "MeshVideoSend").apply {
            isDaemon = true
            start()
        }
    }

    private fun submitVideoDecode(jpeg: ByteArray) {
        if (pendingVideoDecode.getAndSet(jpeg) != null) {
            framesDroppedTotal.incrementAndGet()
        }
        synchronized(videoDecodeLock) { videoDecodeLock.notify() }
    }

    private fun submitVideoSend(peerId: String, jpeg: ByteArray) {
        if (pendingVideoSend.getAndSet(peerId to jpeg) != null) {
            framesDroppedTotal.incrementAndGet()
        }
        synchronized(videoSendLock) { videoSendLock.notify() }
    }

    fun startRadios() {
        val s = _settings.value
        _isRadioRunning.value = true
        if (s.nearbyEnabled) nearbyTransport.start(s.name, s.nodeId)
        if (s.lanEnabled) lanTransport.start(s.name, s.nodeId)
        startMeshService()

        if (!heartbeatStarted) {
            heartbeatStarted = true
            scope.launch {
                while (true) {
                    val interval = if (peersMap.isEmpty() && _settings.value.fastBurstScan) 6000L else 12000L
                    delay(interval)
                    if (_isRadioRunning.value) {
                        broadcastHello()
                    }
                    val now = System.currentTimeMillis()
                    val staleMs = _settings.value.staleTimeoutSec * 1000L
                    var changed = false
                    peersMap.entries.removeAll { (id, p) ->
                        val expired = p.transport == TransportType.RELAY && now - p.lastSeenMs > staleMs
                        if (expired) {
                            rssiSmoother.clear(id)
                            changed = true
                        }
                        expired
                    }
                    if (changed) publishPeers()
                    _scanMetrics.value = _scanMetrics.value.copy(
                        nodesFound = peersMap.size,
                        duplicatesBlocked = router.packetsDroppedDup,
                        adaptiveIntervalMs = interval
                    )
                }
            }
        }
    }

    /**
     * 1.2s debounced fast burst rescan (prevents socket thrashing on rapid taps).
     */
    fun forceRescan() {
        val now = System.currentTimeMillis()
        if (now - lastRescanMs < 1200L) return
        lastRescanMs = now

        val s = _settings.value
        if (!_isRadioRunning.value) {
            startRadios()
            return
        }
        if (s.nearbyEnabled) nearbyTransport.forceRescan()
        if (s.lanEnabled) lanTransport.forceRescan()
        broadcastHello()
        emitToast(if (s.lang == "hi") "फ़ास्ट स्कैन चालू…" else "Fast burst scan running…")

        scope.launch {
            _scanMetrics.value = _scanMetrics.value.copy(isBurstScanning = true, burstProgress = 0.05f, lastScanMs = now)
            for (step in 1..10) {
                delay(240L)
                _scanMetrics.value = _scanMetrics.value.copy(
                    burstProgress = step / 10f,
                    nodesFound = peersMap.size,
                    duplicatesBlocked = router.packetsDroppedDup
                )
            }
            _scanMetrics.value = _scanMetrics.value.copy(
                isBurstScanning = false,
                burstProgress = 1f,
                nodesFound = peersMap.size,
                duplicatesBlocked = router.packetsDroppedDup,
                lastScanMs = System.currentTimeMillis()
            )
        }
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (_updateChecking.value) return
        _updateChecking.value = true
        scope.launch {
            val found = AppUpdater.checkForUpdate()
            _updateChecking.value = false
            if (found != null) {
                _updateDismissed.value = false
                _updateInfo.value = found
                if (manual) emitToast("New update ${found.tagName} available!")
            } else if (manual) {
                val hi = _settings.value.lang == "hi"
                emitToast(if (hi) "आप लेटेस्ट वर्ज़न पर हैं! ✓" else "You're on the latest version! ✓")
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateDismissed.value = true
    }

    fun downloadAndInstallUpdate() {
        val info = _updateInfo.value ?: return
        if (_updateProgress.value != null) return
        _updateProgress.value = 0
        scope.launch {
            val file = AppUpdater.downloadApk(appContext, info) { pct ->
                _updateProgress.value = pct
            }
            _updateProgress.value = null
            if (file != null) {
                emitToast("Opening installer…")
                AppUpdater.installApk(appContext, file)
            } else {
                emitToast("Download failed — check internet connection")
            }
        }
    }

    fun stopRadios() {
        _isRadioRunning.value = false
        nearbyTransport.stop()
        lanTransport.stop()
        peersMap.clear()
        endpointToNode.clear()
        lanKeyToNode.clear()
        publishPeers()
        try {
            appContext.stopService(Intent(appContext, MeshService::class.java))
        } catch (_: Exception) {
        }
    }

    fun startMeshService() {
        try {
            val intent = Intent(appContext, MeshService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        } catch (_: Exception) {
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        val prev = _settings.value
        _settings.value = newSettings
        prefsStore.save(newSettings)
        effectiveQuality = if (newSettings.defaultQuality == VideoQualityPreset.AUTO) VideoQualityPreset.BALANCED else newSettings.defaultQuality
        videoEngine.setQualityPreset(effectiveQuality)
        if (prev.nearbyEnabled != newSettings.nearbyEnabled && _isRadioRunning.value) {
            if (newSettings.nearbyEnabled) nearbyTransport.start(newSettings.name, newSettings.nodeId)
            else nearbyTransport.stop()
        }
        if (prev.lanEnabled != newSettings.lanEnabled && _isRadioRunning.value) {
            if (newSettings.lanEnabled) lanTransport.start(newSettings.name, newSettings.nodeId)
            else lanTransport.stop()
        }
        broadcastHello()
    }

    fun connectLanIp(host: String, port: Int = LanTransport.PORT) {
        lanTransport.connectManual(host.trim(), port)
        emitToast("Connecting to $host:$port…")
    }

    fun pairWithInput(raw: String): Boolean {
        val parsed = PairingUri.parse(raw) ?: return false
        if (!parsed.ip.isNullOrBlank()) {
            connectLanIp(parsed.ip, parsed.port ?: LanTransport.PORT)
            return true
        }
        if (!parsed.nodeId.isNullOrBlank()) {
            forceRescan()
            emitToast("Scanning for ${parsed.name ?: parsed.nodeId}…")
            return true
        }
        return false
    }

    fun getPairingUri(): String {
        val s = _settings.value
        return PairingUri.build(
            nodeId = s.nodeId,
            name = s.name,
            ip = LanTransport.getLocalIpAddress(),
            port = lanTransport.localPort
        )
    }

    private fun readBatteryPct(): Int? {
        return try {
            val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildHelloPacket(): MeshPacket {
        val s = _settings.value
        return MeshPacket(
            id = newId("h"),
            from = s.nodeId,
            fromName = s.name,
            fromColor = s.colorHex,
            to = "*",
            kind = PacketKind.HELLO,
            ttl = 3,
            hops = 0,
            route = listOf(s.nodeId),
            payload = JSONObject().apply {
                put("device", Build.MODEL ?: "Android")
                put("pubKey", crypto.publicKeyBase64)
                put("relayEnabled", s.relayEnabled)
                readBatteryPct()?.let { put("battery", it) }
            }
        )
    }

    private fun sendHelloToEndpoint(epId: String) {
        nearbyTransport.sendBytes(epId, buildHelloPacket().toJsonString().toByteArray(Charsets.UTF_8))
    }

    private fun sendHelloToLan(key: String) {
        lanTransport.sendBytes(key, buildHelloPacket().toJsonString().toByteArray(Charsets.UTF_8))
    }

    private fun broadcastHello() {
        val pkt = buildHelloPacket()
        router.markSent(pkt.id)
        val bytes = pkt.toJsonString().toByteArray(Charsets.UTF_8)
        nearbyTransport.broadcastBytes(bytes)
        lanTransport.broadcastBytes(bytes)
    }

    private fun handleRawBytes(
        bytes: ByteArray,
        transport: TransportType,
        endpointId: String? = null,
        lanKey: String? = null
    ) {
        val s = _settings.value

        // Fast-path compact binary call frames (zero JSON / Base64 overhead!)
        if (BinaryCallFrame.isBinaryFrame(bytes)) {
            val frame = BinaryCallFrame.decode(bytes) ?: return
            if (frame.to != s.nodeId) return
            bytesWindow.addAndGet(bytes.size.toLong())
            if (frame.type == BinaryCallFrame.TYPE_AUDIO) {
                trackIncomingAudioSeq(frame.seq)
                audioEngine.feedRemoteAudio(frame.payload)
            } else {
                // Conflated video decode lane — NEVER stalls audio!
                submitVideoDecode(frame.payload)
            }
            return
        }

        val text = try {
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            return
        }
        val pkt = MeshPacket.fromJsonString(text) ?: return

        // Backwards-compatible JSON call media fallback
        if (pkt.kind == PacketKind.CALL_AUDIO && pkt.to == s.nodeId) {
            val b64 = pkt.payload.optString("pcm")
            if (b64.isNotEmpty()) {
                audioEngine.feedRemoteAudio(E2ECrypto.decodeB64(b64))
            }
            return
        }
        if (pkt.kind == PacketKind.CALL_VIDEO && pkt.to == s.nodeId) {
            val b64 = pkt.payload.optString("jpeg")
            if (b64.isNotEmpty()) {
                submitVideoDecode(E2ECrypto.decodeB64(b64))
            }
            return
        }

        val decision = router.processIncoming(pkt, s.relayEnabled)

        decision.relayPacket?.let { relayed ->
            val outBytes = relayed.toJsonString().toByteArray(Charsets.UTF_8)
            nearbyTransport.broadcastBytes(outBytes, excludeEndpointId = endpointId)
            lanTransport.broadcastBytes(outBytes, excludeKey = lanKey)
            addLog("RELAY ${relayed.kind} ${relayed.id.takeLast(5)} ttl=${relayed.ttl} h=${relayed.hops}")
            pushPulse(pkt.from, s.nodeId, "#F59E0B")
        }

        if (decision.deliverLocally) {
            processLocalPacket(pkt, transport, endpointId, lanKey)
        }
        refreshStats()
    }

    private fun trackIncomingAudioSeq(seq: Int) {
        val now = System.currentTimeMillis()
        if (lastAudioRxMs > 0L) {
            val delta = now - lastAudioRxMs
            val diff = abs(delta - 20L).toDouble()
            smoothedJitterMs = 0.8 * smoothedJitterMs + 0.2 * diff
        }
        lastAudioRxMs = now

        val prev = lastRxAudioSeq.getAndSet(seq)
        if (prev >= 0) {
            val expectedDelta = (seq - prev) and 0xFFFF
            if (expectedDelta in 1..25) {
                rxAudioExpected.addAndGet(expectedDelta)
                if (expectedDelta > 1) rxAudioLost.addAndGet(expectedDelta - 1)
            }
        } else {
            rxAudioExpected.incrementAndGet()
        }
    }

    private fun processLocalPacket(
        pkt: MeshPacket,
        transport: TransportType,
        endpointId: String?,
        lanKey: String?
    ) {
        val s = _settings.value
        when (pkt.kind) {
            PacketKind.HELLO -> {
                val effectiveTransport = if (pkt.hops == 0) transport else TransportType.RELAY
                val prev = peersMap[pkt.from]
                val finalTransport = if (prev != null && prev.transport != TransportType.RELAY && effectiveTransport == TransportType.RELAY) prev.transport else effectiveTransport
                val estRssi = RssiSmoother.estimateRssi(finalTransport.label, (pkt.hops + 1).coerceAtLeast(1), prev?.latencyMs)
                val smoothRssi = rssiSmoother.update(pkt.from, estRssi)
                val battery = pkt.payload.optInt("battery", -1).takeIf { it in 0..100 } ?: prev?.batteryPct

                val peer = MeshPeer(
                    nodeId = pkt.from,
                    name = pkt.fromName,
                    colorHex = pkt.fromColor,
                    device = pkt.payload.optString("device", "Android"),
                    pubKeyBase64 = pkt.payload.optString("pubKey").ifBlank { prev?.pubKeyBase64 },
                    transport = finalTransport,
                    endpointId = endpointId ?: prev?.endpointId,
                    lanAddress = lanKey ?: prev?.lanAddress,
                    hops = (pkt.hops + 1).coerceAtLeast(1),
                    lastSeenMs = System.currentTimeMillis(),
                    relayEnabled = pkt.payload.optBoolean("relayEnabled", true),
                    rssiDbm = smoothRssi,
                    signalBars = RssiSmoother.barsForRssi(smoothRssi),
                    latencyMs = prev?.latencyMs,
                    batteryPct = battery,
                    route = pkt.route
                )
                peersMap[pkt.from] = peer
                if (endpointId != null) endpointToNode[endpointId] = pkt.from
                if (lanKey != null) lanKeyToNode[lanKey] = pkt.from
                publishPeers()

                val queued = router.flushOfflineFor(pkt.from)
                queued.forEach { qPkt -> dispatchPacketBytes(qPkt) }
            }

            PacketKind.ACK -> {
                val ackFor = pkt.payload.optString("ackFor")
                if (ackFor.isNotBlank()) {
                    db.markAcked(ackFor, pkt.payload.optInt("hops", pkt.hops + 1))
                    _messages.value = _messages.value.map { m ->
                        if (m.id == ackFor) m.copy(acked = true, queued = false, hops = pkt.payload.optInt("hops", m.hops)) else m
                    }
                    addLog("ACK ${ackFor.takeLast(5)} (${pkt.hops + 1}h)")
                }
            }

            PacketKind.TYPING -> {
                _typingPeers.value = _typingPeers.value + (pkt.from to System.currentTimeMillis())
            }

            PacketKind.PING -> {
                pushPulse(pkt.from, s.nodeId, "#2DD4BF")
                addLog("PING from ${pkt.fromName} (${pkt.hops + 1}h)")
                sendPacket(
                    to = pkt.from,
                    kind = PacketKind.PONG,
                    payload = JSONObject().put("sentAt", pkt.payload.optLong("sentAt"))
                )
            }

            PacketKind.PONG -> {
                val sentAt = pkt.payload.optLong("sentAt", 0L)
                val rtt = if (sentAt > 0L) (System.currentTimeMillis() - sentAt).coerceAtLeast(1L) else null
                if (rtt != null) {
                    _stats.value = _stats.value.copy(lastRttMs = rtt)
                    peersMap[pkt.from]?.let { p ->
                        val smooth = rssiSmoother.update(p.nodeId, RssiSmoother.estimateRssi(p.transport.label, p.hops, rtt))
                        peersMap[pkt.from] = p.copy(latencyMs = rtt, rssiDbm = smooth, signalBars = RssiSmoother.barsForRssi(smooth))
                        publishPeers()
                    }
                    if (_callState.value.phase == CallPhase.CONNECTED && _callState.value.peerId == pkt.from) {
                        _callTelemetry.value = _callTelemetry.value.copy(rttMs = rtt)
                        callRttSum += rtt
                        callRttCount++
                    }
                    addLog("PONG ${pkt.fromName}: ${rtt}ms (${pkt.hops + 1}h)")
                }
                pushPulse(pkt.from, s.nodeId, "#10B981")
            }

            PacketKind.CALL_OFFER -> {
                if (_callState.value.phase != CallPhase.IDLE) {
                    sendPacket(pkt.from, PacketKind.CALL_REJECT, JSONObject().put("reason", "busy"))
                    return
                }
                audioEngine.startRingtone()
                _callState.value = CallUiState(
                    phase = CallPhase.RINGING,
                    peerId = pkt.from,
                    peerName = pkt.fromName,
                    peerColor = pkt.fromColor,
                    isVideo = pkt.payload.optBoolean("video", false),
                    outgoing = false,
                    routeLabel = if (pkt.hops > 0) "Mesh Relay (${pkt.hops + 1} hops)" else transport.label,
                    callId = pkt.payload.optString("callId", newId("c")),
                    qualityPreset = _settings.value.defaultQuality
                )
                vibrateStrong()
                notifyUser(pkt.fromName, if (pkt.payload.optBoolean("video")) "Incoming Video Call…" else "Incoming Audio Call…")
            }

            PacketKind.CALL_ANSWER -> {
                val cs = _callState.value
                if (cs.phase == CallPhase.OUTGOING && cs.peerId == pkt.from) {
                    activateConnectedCall(cs)
                }
            }

            PacketKind.CALL_REJECT, PacketKind.CALL_HANGUP -> {
                if (_callState.value.peerId == pkt.from) {
                    endCall(notifyPeer = false)
                }
            }

            PacketKind.CHAT, PacketKind.SOS -> {
                var body = pkt.payload.optString("text", "")
                if (pkt.encrypted && pkt.to == s.nodeId) {
                    val peerPub = peersMap[pkt.from]?.pubKeyBase64
                    val iv = pkt.payload.optString("iv")
                    val ct = pkt.payload.optString("ct")
                    if (peerPub != null && iv.isNotEmpty() && ct.isNotEmpty()) {
                        body = crypto.decrypt(iv, ct, peerPub) ?: "[Encrypted message]"
                    }
                }
                val chatId = if (pkt.to == "*" || pkt.kind == PacketKind.SOS) "*" else pkt.from
                val msg = ChatMessage(
                    id = pkt.id,
                    chatId = chatId,
                    from = pkt.from,
                    fromName = pkt.fromName,
                    fromColor = pkt.fromColor,
                    mine = false,
                    kind = pkt.kind,
                    text = body,
                    ts = pkt.ts,
                    hops = pkt.hops + 1,
                    transport = transport.label,
                    encrypted = pkt.encrypted
                )
                storeIncomingMessage(msg, pkt)
                if (pkt.kind == PacketKind.SOS) {
                    vibrateStrong()
                    emitToast("🆘 SOS from ${pkt.fromName}!")
                }
                notifyUser(pkt.fromName, if (pkt.kind == PacketKind.SOS) "🆘 $body" else body)
            }

            PacketKind.MEDIA, PacketKind.VOICE, PacketKind.FILE -> {
                val b64 = pkt.payload.optString("data")
                val name = pkt.payload.optString("name", "mesh_file")
                val mime = pkt.payload.optString("mime", "application/octet-stream")
                val dur = pkt.payload.optInt("durationSec", 0)
                val savedFile = if (b64.isNotEmpty()) {
                    FileUtils.saveInternal(appContext, name, E2ECrypto.decodeB64(b64))
                } else null
                val chatId = if (pkt.to == "*") "*" else pkt.from
                val msg = ChatMessage(
                    id = pkt.id,
                    chatId = chatId,
                    from = pkt.from,
                    fromName = pkt.fromName,
                    fromColor = pkt.fromColor,
                    mine = false,
                    kind = pkt.kind,
                    text = "",
                    mediaPath = savedFile?.absolutePath,
                    mediaName = name,
                    mediaMime = mime,
                    mediaSize = savedFile?.length() ?: 0L,
                    durationSec = dur,
                    ts = pkt.ts,
                    hops = pkt.hops + 1,
                    transport = transport.label
                )
                storeIncomingMessage(msg, pkt)
                notifyUser(pkt.fromName, when (pkt.kind) {
                    PacketKind.MEDIA -> "📷 Photo received"
                    PacketKind.VOICE -> "🎤 Voice note (${dur}s)"
                    else -> "📎 $name"
                })
            }
        }
    }

    private fun activateConnectedCall(base: CallUiState) {
        val s = _settings.value
        resetTelemetryCounters()
        effectiveQuality = if (base.qualityPreset == VideoQualityPreset.AUTO) VideoQualityPreset.BALANCED else base.qualityPreset
        _callState.value = base.copy(phase = CallPhase.CONNECTED, connectedAtMs = System.currentTimeMillis())
        audioEngine.start(
            speakerOn = base.speakerOn,
            enableEchoCancel = s.echoCancellation,
            enableNoiseSuppress = s.noiseSuppression
        )
        if (base.isVideo) {
            videoEngine.start(front = base.frontCamera, preset = effectiveQuality)
        }
        startCallTelemetryLoop()
    }

    private fun resetTelemetryCounters() {
        audioSeq.set(0)
        videoSeq.set(0)
        lastRxAudioSeq.set(-1)
        rxAudioExpected.set(0)
        rxAudioLost.set(0)
        videoFramesWindow.set(0)
        bytesWindow.set(0L)
        framesDroppedTotal.set(0)
        lastAudioRxMs = 0L
        smoothedJitterMs = 0.0
        callRttSum = 0L
        callRttCount = 0
        callFpsSum = 0
        callFpsCount = 0
        _callTelemetry.value = CallTelemetry()
    }

    private fun startCallTelemetryLoop() {
        if (telemetryRunning) return
        telemetryRunning = true
        scope.launch {
            while (_callState.value.phase == CallPhase.CONNECTED) {
                delay(1000L)
                val cs = _callState.value
                if (cs.phase != CallPhase.CONNECTED) break

                // Send lightweight RTT probe to active peer during live call
                if (!cs.isLoopback && cs.peerId.isNotBlank()) {
                    sendPacket(
                        to = cs.peerId,
                        kind = PacketKind.PING,
                        payload = JSONObject().put("sentAt", System.currentTimeMillis()),
                        ttl = 1
                    )
                }

                val fps = videoFramesWindow.getAndSet(0)
                val kbps = ((bytesWindow.getAndSet(0L) * 8L) / 1000L).toInt()
                val exp = rxAudioExpected.get().coerceAtLeast(1)
                val lossPct = (rxAudioLost.get() * 100f) / exp
                val rtt = if (cs.isLoopback) 12L else (_callTelemetry.value.rttMs.takeIf { it > 0 } ?: (_stats.value.lastRttMs ?: 25L))
                val jitter = if (cs.isLoopback) 2L else smoothedJitterMs.toLong()

                val decision = AdaptiveQualityController.evaluate(
                    selected = cs.qualityPreset,
                    currentEffective = effectiveQuality,
                    rttMs = rtt,
                    jitterMs = jitter,
                    lossPct = lossPct,
                    maintainFps = _settings.value.maintainFramerate
                )

                if (cs.isVideo && decision.recommended != effectiveQuality) {
                    effectiveQuality = decision.recommended
                    videoEngine.setQualityPreset(effectiveQuality)
                }

                if (fps > 0) {
                    callFpsSum += fps
                    callFpsCount++
                }

                _callTelemetry.value = CallTelemetry(
                    rttMs = rtt,
                    jitterMs = jitter,
                    packetLossPct = lossPct,
                    fps = fps,
                    bitrateKbps = kbps,
                    framesDropped = framesDroppedTotal.get(),
                    healthScore = decision.score,
                    healthGrade = decision.grade,
                    recoveryActive = decision.recoveryActive,
                    activeQuality = effectiveQuality
                )
                if (cs.recoveryActive != decision.recoveryActive) {
                    _callState.value = cs.copy(recoveryActive = decision.recoveryActive)
                }
            }
            telemetryRunning = false
        }
    }

    fun setActiveCallQuality(preset: VideoQualityPreset) {
        val cs = _callState.value
        _callState.value = cs.copy(qualityPreset = preset, recoveryActive = false)
        effectiveQuality = if (preset == VideoQualityPreset.AUTO) VideoQualityPreset.BALANCED else preset
        videoEngine.setQualityPreset(effectiveQuality)
        _callTelemetry.value = _callTelemetry.value.copy(activeQuality = effectiveQuality, recoveryActive = false)
    }

    fun startLoopbackTest(isVideo: Boolean) {
        if (_callState.value.phase != CallPhase.IDLE) return
        val base = CallUiState(
            phase = CallPhase.OUTGOING,
            peerId = "loopback",
            peerName = if (isVideo) "Video Loopback Lab" else "Audio Loopback Lab",
            peerColor = "#2DD4BF",
            isVideo = isVideo,
            outgoing = true,
            speakerOn = true,
            routeLabel = "Local Loopback",
            callId = newId("loop"),
            qualityPreset = _settings.value.defaultQuality,
            isLoopback = true
        )
        activateConnectedCall(base)
    }

    private fun storeIncomingMessage(msg: ChatMessage, pkt: MeshPacket) {
        db.insertMessage(msg)
        _messages.value = _messages.value + msg
        pushPulse(pkt.from, _settings.value.nodeId, if (pkt.kind == PacketKind.SOS) "#E11D48" else "#10B981")
        addLog("${pkt.kind.uppercase()} from ${pkt.fromName} (${pkt.hops + 1}h via ${msg.transport})")

        if (pkt.to == _settings.value.nodeId) {
            sendPacket(
                to = pkt.from,
                kind = PacketKind.ACK,
                payload = JSONObject().put("ackFor", pkt.id).put("hops", pkt.hops + 1)
            )
        }
    }

    fun sendChat(chatId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val s = _settings.value
        var encrypted = false
        val payload = JSONObject()

        if (chatId != "*") {
            val peerPub = peersMap[chatId]?.pubKeyBase64
            if (peerPub != null) {
                val pair = crypto.encrypt(clean, peerPub)
                if (pair != null) {
                    payload.put("iv", pair.first)
                    payload.put("ct", pair.second)
                    encrypted = true
                } else payload.put("text", clean)
            } else payload.put("text", clean)
        } else payload.put("text", clean)

        val pkt = MeshPacket(
            id = newId("msg"),
            from = s.nodeId,
            fromName = s.name,
            fromColor = s.colorHex,
            to = chatId,
            kind = PacketKind.CHAT,
            ttl = s.maxTtl,
            hops = 0,
            route = listOf(s.nodeId),
            encrypted = encrypted,
            payload = payload
        )
        val delivered = dispatchPacketBytes(pkt)
        val msg = ChatMessage(
            id = pkt.id,
            chatId = chatId,
            from = s.nodeId,
            fromName = s.name,
            fromColor = s.colorHex,
            mine = true,
            kind = PacketKind.CHAT,
            text = clean,
            ts = pkt.ts,
            hops = 1,
            transport = if (delivered) "Mesh" else "Queued",
            encrypted = encrypted,
            queued = !delivered && chatId != "*"
        )
        db.insertMessage(msg)
        _messages.value = _messages.value + msg
        pushPulse(s.nodeId, if (chatId == "*") "__hub__" else chatId, "#10B981")
        refreshStats()
    }

    fun sendSos(extraText: String = "") {
        val s = _settings.value
        val body = extraText.ifBlank {
            if (s.lang == "hi") "🆘 SOS आपातकालीन अलर्ट — कृपया तुरंत संपर्क करें!"
            else "🆘 SOS Emergency Alert — Please respond immediately!"
        }
        val pkt = MeshPacket(
            id = newId("sos"),
            from = s.nodeId,
            fromName = s.name,
            fromColor = "#E11D48",
            to = "*",
            kind = PacketKind.SOS,
            ttl = 10,
            route = listOf(s.nodeId),
            payload = JSONObject().put("text", body)
        )
        dispatchPacketBytes(pkt)
        val msg = ChatMessage(
            id = pkt.id,
            chatId = "*",
            from = s.nodeId,
            fromName = s.name,
            fromColor = "#E11D48",
            mine = true,
            kind = PacketKind.SOS,
            text = body,
            ts = pkt.ts,
            hops = 1,
            transport = "SOS TTL-10"
        )
        db.insertMessage(msg)
        _messages.value = _messages.value + msg
        vibrateStrong()
        emitToast("SOS Broadcast sent (TTL 10)")
    }

    fun sendMediaUri(chatId: String, uri: Uri, isPhoto: Boolean) {
        scope.launch {
            val raw = FileUtils.readBytes(appContext, uri) ?: run {
                emitToast("File too large (max 8 MB)")
                return@launch
            }
            val name = FileUtils.queryFileName(appContext, uri)
            val mime = appContext.contentResolver.getType(uri) ?: if (isPhoto) "image/jpeg" else "application/octet-stream"
            val processed = if (isPhoto) FileUtils.compressImage(raw, _settings.value.dataSaver) else raw
            val file = FileUtils.saveInternal(appContext, name, processed)
            sendBinaryAttachment(chatId, if (isPhoto) PacketKind.MEDIA else PacketKind.FILE, file, name, mime, 0)
        }
    }

    fun sendVoiceNote(chatId: String, file: File, durationSec: Int) {
        scope.launch {
            sendBinaryAttachment(chatId, PacketKind.VOICE, file, file.name, "audio/mp4", durationSec)
        }
    }

    private fun sendBinaryAttachment(chatId: String, kind: String, file: File, name: String, mime: String, durationSec: Int) {
        val bytes = try { file.readBytes() } catch (_: Exception) { return }
        val s = _settings.value
        val pkt = MeshPacket(
            id = newId("att"),
            from = s.nodeId,
            fromName = s.name,
            fromColor = s.colorHex,
            to = chatId,
            kind = kind,
            ttl = s.maxTtl,
            route = listOf(s.nodeId),
            payload = JSONObject().apply {
                put("name", name)
                put("mime", mime)
                put("durationSec", durationSec)
                put("data", E2ECrypto.encodeB64(bytes))
            }
        )
        val delivered = dispatchPacketBytes(pkt)
        val msg = ChatMessage(
            id = pkt.id,
            chatId = chatId,
            from = s.nodeId,
            fromName = s.name,
            fromColor = s.colorHex,
            mine = true,
            kind = kind,
            mediaPath = file.absolutePath,
            mediaName = name,
            mediaMime = mime,
            mediaSize = file.length(),
            durationSec = durationSec,
            ts = pkt.ts,
            hops = 1,
            transport = if (delivered) "Mesh" else "Queued",
            queued = !delivered && chatId != "*"
        )
        db.insertMessage(msg)
        _messages.value = _messages.value + msg
        emitToast(if (delivered) "Sent (${FileUtils.formatBytes(file.length())})" else "Queued for delivery")
    }

    fun sendTyping(chatId: String) {
        if (chatId == "*") return
        sendPacket(chatId, PacketKind.TYPING, JSONObject(), ttl = 3)
    }

    fun sendPingProbe() {
        sendPacket("*", PacketKind.PING, JSONObject().put("sentAt", System.currentTimeMillis()), ttl = _settings.value.maxTtl)
        pushPulse(_settings.value.nodeId, "__hub__", "#2DD4BF")
        addLog("PING probe sent (TTL=${_settings.value.maxTtl})")
    }

    fun startCall(peer: MeshPeer, isVideo: Boolean) {
        if (_callState.value.phase != CallPhase.IDLE) return
        val callId = newId("call")
        _callState.value = CallUiState(
            phase = CallPhase.OUTGOING,
            peerId = peer.nodeId,
            peerName = peer.name,
            peerColor = peer.colorHex,
            isVideo = isVideo,
            outgoing = true,
            speakerOn = isVideo,
            routeLabel = if (peer.hops > 1) "Mesh Relay (${peer.hops}h)" else peer.transport.label,
            callId = callId,
            qualityPreset = _settings.value.defaultQuality
        )
        sendPacket(
            to = peer.nodeId,
            kind = PacketKind.CALL_OFFER,
            payload = JSONObject().put("video", isVideo).put("callId", callId),
            ttl = 2
        )
    }

    fun acceptIncomingCall() {
        val cs = _callState.value
        if (cs.phase != CallPhase.RINGING) return
        audioEngine.stopRingtone()
        sendPacket(cs.peerId, PacketKind.CALL_ANSWER, JSONObject().put("callId", cs.callId), ttl = 2)
        activateConnectedCall(cs.copy(speakerOn = cs.isVideo))
    }

    fun rejectIncomingCall() {
        val cs = _callState.value
        if (cs.peerId.isNotBlank()) {
            sendPacket(cs.peerId, PacketKind.CALL_REJECT, JSONObject().put("callId", cs.callId), ttl = 2)
        }
        audioEngine.stopRingtone()
        _callState.value = CallUiState()
    }

    fun endCall(notifyPeer: Boolean = true) {
        val cs = _callState.value
        if (cs.phase == CallPhase.IDLE) return
        if (notifyPeer && !cs.isLoopback && cs.peerId.isNotBlank()) {
            sendPacket(cs.peerId, PacketKind.CALL_HANGUP, JSONObject().put("callId", cs.callId), ttl = 2)
        }
        audioEngine.stop()
        videoEngine.stop()
        pendingVideoDecode.set(null)
        pendingVideoSend.set(null)

        val dur = if (cs.connectedAtMs > 0L) (((System.currentTimeMillis() - cs.connectedAtMs) / 1000L).toInt()).coerceAtLeast(1) else 0
        val avgRtt = if (callRttCount > 0) callRttSum / callRttCount else _callTelemetry.value.rttMs
        val avgFps = if (callFpsCount > 0) callFpsSum / callFpsCount else _callTelemetry.value.fps

        val record = CallRecord(
            id = cs.callId.ifBlank { newId("c") },
            peerId = cs.peerId,
            peerName = cs.peerName,
            video = cs.isVideo,
            outgoing = cs.outgoing,
            durationSec = dur,
            route = cs.routeLabel,
            ts = System.currentTimeMillis(),
            avgRttMs = avgRtt,
            lossPct = _callTelemetry.value.packetLossPct,
            avgFps = avgFps,
            healthGrade = _callTelemetry.value.healthGrade
        )
        db.insertCall(record)
        _calls.value = listOf(record) + _calls.value
        _localVideoFrame.value = null
        _remoteVideoFrame.value = null
        _audioLevel.value = 0f
        _callState.value = CallUiState()
    }

    fun toggleMute() {
        val cs = _callState.value
        val next = !cs.muted
        audioEngine.setMuted(next)
        _callState.value = cs.copy(muted = next)
    }

    fun toggleSpeaker() {
        val cs = _callState.value
        val next = !cs.speakerOn
        audioEngine.setSpeaker(next)
        _callState.value = cs.copy(speakerOn = next)
    }

    fun toggleCamera() {
        val cs = _callState.value
        val next = !cs.cameraOff
        _callState.value = cs.copy(cameraOff = next)
    }

    fun switchCamera() {
        val cs = _callState.value
        if (!cs.isVideo) return
        videoEngine.switchCamera()
        _callState.value = cs.copy(frontCamera = !cs.frontCamera)
    }

    private fun sendCallAudioBinary(peerId: String, pcm: ByteArray) {
        val frame = BinaryCallFrame.encode(
            type = BinaryCallFrame.TYPE_AUDIO,
            seq = audioSeq.getAndIncrement() and 0xFFFF,
            from = _settings.value.nodeId,
            to = peerId,
            payload = pcm
        )
        bytesWindow.addAndGet(frame.size.toLong())
        dispatchDirectCallBytes(peerId, frame, isVideo = false)
    }

    private fun sendCallVideoBinary(peerId: String, jpeg: ByteArray) {
        val frame = BinaryCallFrame.encode(
            type = BinaryCallFrame.TYPE_VIDEO,
            seq = videoSeq.getAndIncrement() and 0xFFFF,
            from = _settings.value.nodeId,
            to = peerId,
            payload = jpeg
        )
        dispatchDirectCallBytes(peerId, frame, isVideo = true)
    }

    private fun dispatchDirectCallBytes(peerId: String, bytes: ByteArray, isVideo: Boolean) {
        val peer = peersMap[peerId]
        val sentLan = peer?.lanAddress != null && lanTransport.sendBytes(peer.lanAddress, bytes, isVideoFrame = isVideo)
        if (sentLan) return
        val sentNearby = peer?.endpointId != null && nearbyTransport.sendBytes(peer.endpointId, bytes)
        if (sentNearby) return
        // Only broadcast if no direct peer link is registered (ttl=1 relay fallback)
        if (!isVideo) {
            lanTransport.broadcastBytes(bytes, isVideoFrame = false)
            nearbyTransport.broadcastBytes(bytes)
        }
    }

    private fun sendPacket(to: String, kind: String, payload: JSONObject, ttl: Int = _settings.value.maxTtl) {
        val s = _settings.value
        val pkt = MeshPacket(
            id = newId("p"),
            from = s.nodeId,
            fromName = s.name,
            fromColor = s.colorHex,
            to = to,
            kind = kind,
            ttl = ttl,
            route = listOf(s.nodeId),
            payload = payload
        )
        dispatchPacketBytes(pkt)
    }

    private fun dispatchPacketBytes(pkt: MeshPacket): Boolean {
        router.markSent(pkt.id)
        val bytes = pkt.toJsonString().toByteArray(Charsets.UTF_8)
        var sent = false
        if (pkt.to != "*") {
            val peer = peersMap[pkt.to]
            if (peer?.endpointId != null && nearbyTransport.sendBytes(peer.endpointId, bytes)) sent = true
            if (peer?.lanAddress != null && lanTransport.sendBytes(peer.lanAddress, bytes)) sent = true
        }
        if (!sent) {
            if (nearbyTransport.broadcastBytes(bytes)) sent = true
            if (lanTransport.broadcastBytes(bytes)) sent = true
        }
        if (!sent && pkt.to != "*") {
            router.enqueueOffline(pkt.to, pkt)
        }
        return sent
    }

    fun clearAllMessages() {
        db.clearMessages()
        _messages.value = emptyList()
        emitToast("Chat history cleared")
    }

    fun clearAllCalls() {
        db.clearCalls()
        _calls.value = emptyList()
    }

    fun exportBackupJson(): String {
        val root = JSONObject()
        root.put("app", "MeshLink")
        root.put("version", "1.2.0")
        root.put("developer", "https://akashdehariya.github.io/Akash-Dehariya/")
        root.put("nodeId", _settings.value.nodeId)
        root.put("messageCount", _messages.value.size)
        val arr = org.json.JSONArray()
        _messages.value.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("chatId", m.chatId)
                    .put("fromName", m.fromName)
                    .put("kind", m.kind)
                    .put("text", m.text)
                    .put("ts", m.ts)
                    .put("hops", m.hops)
            )
        }
        root.put("messages", arr)
        return root.toString(2)
    }

    fun saveMediaToDownloads(msg: ChatMessage) {
        val path = msg.mediaPath ?: return
        val ok = FileUtils.saveToDownloads(appContext, path, msg.mediaName ?: "meshlink_file", msg.mediaMime)
        emitToast(if (ok) "Saved to Downloads/MeshLink!" else "Save failed")
    }

    private fun publishPeers() {
        _peers.value = peersMap.values.sortedWith(compareBy({ it.hops }, { it.name.lowercase() }))
    }

    private fun refreshStats() {
        _stats.value = _stats.value.copy(
            sent = router.packetsSent,
            received = router.packetsReceived,
            relayed = router.packetsRelayed,
            droppedDup = router.packetsDroppedDup,
            queuedOffline = router.offlineCount()
        )
    }

    private fun addLog(line: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _routeLogs.value = (listOf("[$time] $line") + _routeLogs.value).take(50)
    }

    private fun pushPulse(fromId: String, toId: String, colorHex: String) {
        val ev = PulseEvent(newId("pl"), fromId, toId, colorHex)
        _pulses.value = (_pulses.value + ev).takeLast(24)
    }

    private fun emitToast(msg: String) {
        _toasts.tryEmit(msg)
    }

    private fun vibrateStrong() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(450)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun notifyUser(title: String, body: String) {
        try {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
            val pi = PendingIntent.getActivity(
                appContext, 0,
                Intent(appContext, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(appContext, MeshLinkApp.CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify((System.currentTimeMillis() and 0x7FFF).toInt(), notif)
        } catch (_: Exception) {
        }
    }

    private fun newId(prefix: String): String =
        "$prefix-${UUID.randomUUID().toString().replace("-", "").take(10)}"

    companion object {
        @Volatile private var instance: MeshManager? = null

        fun getInstance(context: Context): MeshManager {
            return instance ?: synchronized(this) {
                instance ?: MeshManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
