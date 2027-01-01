package com.akashdehariya.meshlink.data

import android.content.Context
import android.os.Build
import com.akashdehariya.meshlink.model.AppSettings
import com.akashdehariya.meshlink.model.VideoQualityPreset
import java.util.UUID

class PrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("meshlink_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        var nodeId = prefs.getString("node_id", null)
        if (nodeId.isNullOrBlank()) {
            nodeId = "m-" + UUID.randomUUID().toString().replace("-", "").take(10)
            prefs.edit().putString("node_id", nodeId).apply()
        }
        val defaultName = Build.MODEL?.take(18)?.ifBlank { "Android" } ?: "Android"
        val defaultColor = PALETTE[Math.abs(nodeId.hashCode()) % PALETTE.size]
        val presetName = prefs.getString("quality_preset", VideoQualityPreset.AUTO.name) ?: VideoQualityPreset.AUTO.name
        val preset = try { VideoQualityPreset.valueOf(presetName) } catch (_: Exception) { VideoQualityPreset.AUTO }

        return AppSettings(
            nodeId = nodeId,
            name = prefs.getString("name", defaultName) ?: defaultName,
            colorHex = prefs.getString("color", defaultColor) ?: defaultColor,
            lang = prefs.getString("lang", "hi") ?: "hi",
            relayEnabled = prefs.getBoolean("relay", true),
            dataSaver = prefs.getBoolean("data_saver", true),
            lowBitrateVideo = prefs.getBoolean("low_bitrate", false),
            maxTtl = prefs.getInt("max_ttl", 6).coerceIn(1, 10),
            nearbyEnabled = prefs.getBoolean("nearby", true),
            lanEnabled = prefs.getBoolean("lan", true),
            defaultQuality = preset,
            maxBitrateKbps = prefs.getInt("max_bitrate_kbps", 450).coerceIn(150, 1200),
            echoCancellation = prefs.getBoolean("echo_cancel", true),
            noiseSuppression = prefs.getBoolean("noise_suppress", true),
            maintainFramerate = prefs.getBoolean("maintain_fps", true),
            fastBurstScan = prefs.getBoolean("fast_burst_scan", true),
            dedupWindowSec = prefs.getInt("dedup_window_sec", 30).coerceIn(10, 120),
            staleTimeoutSec = prefs.getInt("stale_timeout_sec", 90).coerceIn(30, 300)
        )
    }

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("node_id", settings.nodeId)
            .putString("name", settings.name)
            .putString("color", settings.colorHex)
            .putString("lang", settings.lang)
            .putBoolean("relay", settings.relayEnabled)
            .putBoolean("data_saver", settings.dataSaver)
            .putBoolean("low_bitrate", settings.lowBitrateVideo)
            .putInt("max_ttl", settings.maxTtl.coerceIn(1, 10))
            .putBoolean("nearby", settings.nearbyEnabled)
            .putBoolean("lan", settings.lanEnabled)
            .putString("quality_preset", settings.defaultQuality.name)
            .putInt("max_bitrate_kbps", settings.maxBitrateKbps.coerceIn(150, 1200))
            .putBoolean("echo_cancel", settings.echoCancellation)
            .putBoolean("noise_suppress", settings.noiseSuppression)
            .putBoolean("maintain_fps", settings.maintainFramerate)
            .putBoolean("fast_burst_scan", settings.fastBurstScan)
            .putInt("dedup_window_sec", settings.dedupWindowSec.coerceIn(10, 120))
            .putInt("stale_timeout_sec", settings.staleTimeoutSec.coerceIn(30, 300))
            .apply()
    }

    companion object {
        val PALETTE = listOf(
            "#10B981", "#2DD4BF", "#A78BFA", "#F59E0B",
            "#FB7185", "#34D399", "#38BDF8", "#FACC15"
        )
    }
}
