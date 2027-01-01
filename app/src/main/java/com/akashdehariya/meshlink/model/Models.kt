package com.akashdehariya.meshlink.model

import org.json.JSONArray
import org.json.JSONObject

object PacketKind {
    const val HELLO = "hello"
    const val CHAT = "chat"
    const val MEDIA = "media"
    const val VOICE = "voice"
    const val FILE = "file"
    const val SOS = "sos"
    const val ACK = "ack"
    const val PING = "ping"
    const val PONG = "pong"
    const val TYPING = "typing"
    const val CALL_OFFER = "call_offer"
    const val CALL_ANSWER = "call_answer"
    const val CALL_REJECT = "call_reject"
    const val CALL_HANGUP = "call_hangup"
    const val CALL_AUDIO = "call_audio"
    const val CALL_VIDEO = "call_video"
}

enum class TransportType(val label: String) {
    NEARBY("BT/WiFi Direct"),
    LAN("WiFi/Hotspot"),
    RELAY("Mesh Relay")
}

enum class VideoQualityPreset(
    val labelEn: String,
    val labelHi: String,
    val minIntervalMs: Long,
    val jpegQuality: Int,
    val targetWidth: Int,
    val targetHeight: Int
) {
    AUTO("Auto Smart", "ऑटो स्मार्ट", 66L, 52, 320, 240),
    LOW_LATENCY("Ultra Low-Lag", "लो-लैग", 100L, 38, 240, 180),
    BALANCED("Balanced", "बैलेंस्ड", 66L, 50, 320, 240),
    HD("HD Clear", "HD क्लियर", 66L, 62, 480, 360);

    fun label(hi: Boolean): String = if (hi) labelHi else labelEn
}

data class MeshPeer(
    val nodeId: String,
    val name: String,
    val colorHex: String,
    val device: String = "Android",
    val pubKeyBase64: String? = null,
    val transport: TransportType = TransportType.NEARBY,
    val endpointId: String? = null,
    val lanAddress: String? = null,
    val hops: Int = 1,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val relayEnabled: Boolean = true,
    val rssiDbm: Int = -62,
    val signalBars: Int = 3,
    val latencyMs: Long? = null,
    val batteryPct: Int? = null,
    val route: List<String> = emptyList()
)

data class MeshPacket(
    val id: String,
    val from: String,
    val fromName: String,
    val fromColor: String,
    val to: String, // "*" for broadcast or target nodeId
    val kind: String,
    val ttl: Int = 6,
    val hops: Int = 0,
    val route: List<String> = emptyList(),
    val ts: Long = System.currentTimeMillis(),
    val encrypted: Boolean = false,
    val payload: JSONObject = JSONObject()
) {
    fun toJsonString(): String {
        val obj = JSONObject()
        obj.put("id", id)
        obj.put("from", from)
        obj.put("fromName", fromName)
        obj.put("fromColor", fromColor)
        obj.put("to", to)
        obj.put("kind", kind)
        obj.put("ttl", ttl)
        obj.put("hops", hops)
        val arr = JSONArray()
        route.forEach { arr.put(it) }
        obj.put("route", arr)
        obj.put("ts", ts)
        obj.put("encrypted", encrypted)
        obj.put("payload", payload)
        return obj.toString()
    }

    companion object {
        fun fromJsonString(raw: String): MeshPacket? = try {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("route") ?: JSONArray()
            val routeList = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                routeList.add(arr.optString(i))
            }
            MeshPacket(
                id = obj.getString("id"),
                from = obj.getString("from"),
                fromName = obj.optString("fromName", obj.getString("from")),
                fromColor = obj.optString("fromColor", "#10B981"),
                to = obj.optString("to", "*"),
                kind = obj.getString("kind"),
                ttl = obj.optInt("ttl", 6),
                hops = obj.optInt("hops", 0),
                route = routeList,
                ts = obj.optLong("ts", System.currentTimeMillis()),
                encrypted = obj.optBoolean("encrypted", false),
                payload = obj.optJSONObject("payload") ?: JSONObject()
            )
        } catch (_: Exception) {
            null
        }
    }
}

data class ChatMessage(
    val id: String,
    val chatId: String, // "*" for broadcast or peer nodeId
    val from: String,
    val fromName: String,
    val fromColor: String,
    val mine: Boolean,
    val kind: String,
    val text: String = "",
    val mediaPath: String? = null,
    val mediaName: String? = null,
    val mediaMime: String? = null,
    val mediaSize: Long = 0L,
    val durationSec: Int = 0,
    val ts: Long = System.currentTimeMillis(),
    val hops: Int = 1,
    val transport: String = "Mesh",
    val encrypted: Boolean = false,
    val acked: Boolean = false,
    val queued: Boolean = false
)

data class CallRecord(
    val id: String,
    val peerId: String,
    val peerName: String,
    val video: Boolean,
    val outgoing: Boolean,
    val durationSec: Int,
    val route: String,
    val ts: Long,
    val avgRttMs: Long = 0L,
    val lossPct: Float = 0f,
    val avgFps: Int = 0,
    val healthGrade: String = "A"
)

data class AppSettings(
    val nodeId: String,
    val name: String,
    val colorHex: String,
    val lang: String = "hi", // "hi" or "en"
    val relayEnabled: Boolean = true,
    val dataSaver: Boolean = true,
    val lowBitrateVideo: Boolean = false,
    val maxTtl: Int = 6,
    val nearbyEnabled: Boolean = true,
    val lanEnabled: Boolean = true,
    val defaultQuality: VideoQualityPreset = VideoQualityPreset.AUTO,
    val maxBitrateKbps: Int = 450,
    val echoCancellation: Boolean = true,
    val noiseSuppression: Boolean = true,
    val maintainFramerate: Boolean = true,
    val fastBurstScan: Boolean = true,
    val dedupWindowSec: Int = 30,
    val staleTimeoutSec: Int = 90
)

enum class CallPhase { IDLE, OUTGOING, RINGING, CONNECTED }

data class CallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val peerId: String = "",
    val peerName: String = "",
    val peerColor: String = "#10B981",
    val isVideo: Boolean = false,
    val outgoing: Boolean = false,
    val muted: Boolean = false,
    val speakerOn: Boolean = false,
    val cameraOff: Boolean = false,
    val frontCamera: Boolean = true,
    val routeLabel: String = "Direct Mesh",
    val connectedAtMs: Long = 0L,
    val callId: String = "",
    val qualityPreset: VideoQualityPreset = VideoQualityPreset.AUTO,
    val isLoopback: Boolean = false,
    val recoveryActive: Boolean = false
)

data class CallTelemetry(
    val rttMs: Long = 0L,
    val jitterMs: Long = 0L,
    val packetLossPct: Float = 0f,
    val fps: Int = 0,
    val bitrateKbps: Int = 0,
    val framesDropped: Int = 0,
    val healthScore: Int = 100,
    val healthGrade: String = "A",
    val recoveryActive: Boolean = false,
    val activeQuality: VideoQualityPreset = VideoQualityPreset.BALANCED
)

data class ScanMetrics(
    val isBurstScanning: Boolean = false,
    val burstProgress: Float = 0f,
    val nodesFound: Int = 0,
    val duplicatesBlocked: Int = 0,
    val adaptiveIntervalMs: Long = 2000L,
    val lastScanMs: Long = 0L
)

data class MeshStats(
    val sent: Int = 0,
    val received: Int = 0,
    val relayed: Int = 0,
    val droppedDup: Int = 0,
    val queuedOffline: Int = 0,
    val lastRttMs: Long? = null
)

data class PulseEvent(
    val id: String,
    val fromId: String,
    val toId: String,
    val colorHex: String,
    val ts: Long = System.currentTimeMillis()
)
