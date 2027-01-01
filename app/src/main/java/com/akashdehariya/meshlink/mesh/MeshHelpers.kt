package com.akashdehariya.meshlink.mesh

import com.akashdehariya.meshlink.model.VideoQualityPreset
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Compact binary call-frame framing to eliminate ~35% Base64 + JSON allocation overhead
 * for real-time 20ms PCM audio chunks and Camera2 JPEG video frames.
 *
 * Wire format:
 *   [0]      0x4D ('M') magic
 *   [1]      0x4C ('L') magic
 *   [2]      type: 0x01 = AUDIO, 0x02 = VIDEO
 *   [3..4]   16-bit sequence number (big-endian)
 *   [5]      senderId UTF-8 byte length (N)
 *   [6..6+N) senderId bytes
 *   [6+N]    targetId UTF-8 byte length (M)
 *   [...]    targetId bytes
 *   [...]    raw PCM or JPEG payload bytes
 */
object BinaryCallFrame {
    const val MAGIC_0: Byte = 0x4D // 'M'
    const val MAGIC_1: Byte = 0x4C // 'L'
    const val TYPE_AUDIO: Byte = 0x01
    const val TYPE_VIDEO: Byte = 0x02

    data class Decoded(
        val type: Byte,
        val seq: Int,
        val from: String,
        val to: String,
        val payload: ByteArray
    )

    fun isBinaryFrame(bytes: ByteArray): Boolean =
        bytes.size >= 8 && bytes[0] == MAGIC_0 && bytes[1] == MAGIC_1 &&
            (bytes[2] == TYPE_AUDIO || bytes[2] == TYPE_VIDEO)

    fun encode(type: Byte, seq: Int, from: String, to: String, payload: ByteArray): ByteArray {
        val fromB = from.toByteArray(Charsets.UTF_8).take(64).toByteArray()
        val toB = to.toByteArray(Charsets.UTF_8).take(64).toByteArray()
        val out = ByteArrayOutputStream(7 + fromB.size + toB.size + payload.size)
        out.write(MAGIC_0.toInt())
        out.write(MAGIC_1.toInt())
        out.write(type.toInt())
        out.write((seq shr 8) and 0xFF)
        out.write(seq and 0xFF)
        out.write(fromB.size)
        out.write(fromB)
        out.write(toB.size)
        out.write(toB)
        out.write(payload)
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): Decoded? {
        if (!isBinaryFrame(bytes)) return null
        return try {
            val type = bytes[2]
            val seq = ((bytes[3].toInt() and 0xFF) shl 8) or (bytes[4].toInt() and 0xFF)
            var idx = 5
            val fromLen = bytes[idx++].toInt() and 0xFF
            if (idx + fromLen + 1 > bytes.size) return null
            val from = String(bytes, idx, fromLen, Charsets.UTF_8)
            idx += fromLen
            val toLen = bytes[idx++].toInt() and 0xFF
            if (idx + toLen > bytes.size) return null
            val to = String(bytes, idx, toLen, Charsets.UTF_8)
            idx += toLen
            val payload = bytes.copyOfRange(idx, bytes.size)
            Decoded(type = type, seq = seq, from = from, to = to, payload = payload)
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Exponential moving average RSSI smoother so 4-bar signal strength meters do not flicker.
 */
class RssiSmoother(private val alpha: Double = 0.35) {
    private val map = HashMap<String, Double>()

    @Synchronized
    fun update(nodeId: String, rawDbm: Int): Int {
        val clamped = rawDbm.coerceIn(-105, -25).toDouble()
        val prev = map[nodeId]
        val next = if (prev == null) clamped else (alpha * clamped + (1.0 - alpha) * prev)
        map[nodeId] = next
        return next.toInt()
    }

    @Synchronized
    fun clear(nodeId: String) {
        map.remove(nodeId)
    }

    companion object {
        fun barsForRssi(dbm: Int): Int = when {
            dbm >= -55 -> 4
            dbm >= -67 -> 3
            dbm >= -78 -> 2
            dbm >= -90 -> 1
            else -> 0
        }

        fun estimateRssi(transport: String, hops: Int, latencyMs: Long?): Int {
            val base = when (transport) {
                "WiFi/Hotspot" -> -48
                "BT/WiFi Direct" -> -58
                else -> -72
            }
            val hopPenalty = (hops - 1).coerceAtLeast(0) * 11
            val rttPenalty = ((latencyMs ?: 25L) / 25L).coerceAtMost(18L).toInt()
            return (base - hopPenalty - rttPenalty).coerceIn(-98, -30)
        }
    }
}

/**
 * Calculates live call health score/grade and drives AUTO video quality scaling
 * to keep audio smooth & eliminate video lag spikes.
 */
object AdaptiveQualityController {

    data class Decision(
        val score: Int,
        val grade: String,
        val recommended: VideoQualityPreset,
        val recoveryActive: Boolean
    )

    fun evaluate(
        selected: VideoQualityPreset,
        currentEffective: VideoQualityPreset,
        rttMs: Long,
        jitterMs: Long,
        lossPct: Float,
        maintainFps: Boolean
    ): Decision {
        val rttPenalty = (rttMs / 10L).coerceIn(0L, 40L).toInt()
        val jitterPenalty = (jitterMs / 4L).coerceIn(0L, 25L).toInt()
        val lossPenalty = (lossPct * 4f).coerceIn(0f, 35f).toInt()
        val score = (100 - rttPenalty - jitterPenalty - lossPenalty).coerceIn(0, 100)
        val grade = when {
            score >= 82 -> "A"
            score >= 62 -> "B"
            score >= 40 -> "C"
            else -> "D"
        }

        if (selected != VideoQualityPreset.AUTO) {
            return Decision(score, grade, selected, recoveryActive = false)
        }

        val severelyDegraded = rttMs >= 260 || jitterMs >= 55 || lossPct >= 6f
        val moderatelyDegraded = rttMs >= 130 || jitterMs >= 30 || lossPct >= 2.5f
        val healthy = rttMs in 0..75 && jitterMs <= 16 && lossPct < 1f

        val next = when {
            severelyDegraded -> VideoQualityPreset.LOW_LATENCY
            moderatelyDegraded -> if (maintainFps) VideoQualityPreset.LOW_LATENCY else VideoQualityPreset.BALANCED
            healthy -> if (currentEffective == VideoQualityPreset.LOW_LATENCY) VideoQualityPreset.BALANCED else VideoQualityPreset.HD
            else -> if (currentEffective == VideoQualityPreset.AUTO) VideoQualityPreset.BALANCED else currentEffective
        }

        return Decision(
            score = score,
            grade = grade,
            recommended = next,
            recoveryActive = severelyDegraded || (moderatelyDegraded && next == VideoQualityPreset.LOW_LATENCY)
        )
    }
}

/**
 * Shareable QR Pairing URI builder & strict parser (`meshlink://pair?id=...&name=...&ip=...&port=...`).
 */
object PairingUri {
    data class Parsed(
        val nodeId: String?,
        val name: String?,
        val ip: String?,
        val port: Int?
    )

    fun build(nodeId: String, name: String, ip: String?, port: Int?): String {
        val sb = StringBuilder("meshlink://pair?id=")
            .append(URLEncoder.encode(nodeId, "UTF-8"))
            .append("&name=")
            .append(URLEncoder.encode(name, "UTF-8"))
        if (!ip.isNullOrBlank()) {
            sb.append("&ip=").append(URLEncoder.encode(ip, "UTF-8"))
        }
        if (port != null && port in 1..65535) {
            sb.append("&port=").append(port)
        }
        return sb.toString()
    }

    fun parse(raw: String): Parsed? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("meshlink://pair", ignoreCase = true)) {
            val qIdx = trimmed.indexOf('?')
            if (qIdx < 0) return null
            val params = HashMap<String, String>()
            trimmed.substring(qIdx + 1).split('&').forEach { pair ->
                val parts = pair.split('=', limit = 2)
                if (parts.size == 2) {
                    params[parts[0].lowercase()] = URLDecoder.decode(parts[1], "UTF-8")
                }
            }
            val id = params["id"]?.takeIf { it.isNotBlank() }
            val ip = params["ip"]?.takeIf { isValidIpv4(it) }
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 }
            if (id == null && ip == null) return null
            return Parsed(id, params["name"]?.takeIf { it.isNotBlank() }, ip, port)
        }

        // Accept raw IP or IP:port
        if (trimmed.contains('.')) {
            val parts = trimmed.split(':', limit = 2)
            val ip = parts[0].trim()
            if (!isValidIpv4(ip)) return null
            val port = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 45455
            return Parsed(nodeId = null, name = null, ip = ip, port = port)
        }

        // Accept raw nodeId (e.g. m-ab12cd34ef)
        if (trimmed.matches(Regex("^[a-zA-Z0-9_-]{4,32}$"))) {
            return Parsed(nodeId = trimmed, name = null, ip = null, port = null)
        }
        return null
    }

    fun isValidIpv4(ip: String): Boolean {
        val parts = ip.split('.')
        if (parts.size != 4) return false
        return parts.all {
            val n = it.toIntOrNull()
            n != null && n in 0..255
        }
    }
}
