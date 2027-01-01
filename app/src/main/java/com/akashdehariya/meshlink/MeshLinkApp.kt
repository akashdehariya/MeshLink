package com.akashdehariya.meshlink

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class MeshLinkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SERVICE,
                "MeshLink Relay Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Bluetooth & WiFi mesh relay active"
                setShowBadge(false)
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MESSAGES,
                "Messages & Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming mesh messages, calls & SOS alerts"
                enableVibration(true)
            }
        )
    }

    companion object {
        const val CHANNEL_SERVICE = "meshlink_service"
        const val CHANNEL_MESSAGES = "meshlink_messages"
    }
}
