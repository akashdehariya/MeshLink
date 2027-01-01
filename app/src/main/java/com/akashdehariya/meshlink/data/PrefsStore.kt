package com.akashdehariya.meshlink.data

import android.content.Context
import android.os.Build
import com.akashdehariya.meshlink.model.AppSettings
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
            lanEnabled = prefs.getBoolean("lan", true)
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
            .apply()
    }

    companion object {
        val PALETTE = listOf(
            "#00E5A0", "#38BDF8", "#A78BFA", "#F59E0B",
            "#FB7185", "#34D399", "#60A5FA", "#FACC15"
        )
    }
}
