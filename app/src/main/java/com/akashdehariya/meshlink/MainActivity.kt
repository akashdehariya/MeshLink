package com.akashdehariya.meshlink

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.ui.MeshAppRoot
import com.akashdehariya.meshlink.ui.theme.MeshLinkTheme

class MainActivity : ComponentActivity() {

    private lateinit var meshManager: MeshManager
    private var promptedRadiosOnce = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        promptRadiosIfNeeded()
        meshManager.startRadios()
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        promptWifiIfNeeded()
        meshManager.forceRescan()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        meshManager = MeshManager.getInstance(this)

        setContent {
            MeshLinkTheme {
                MeshAppRoot(
                    manager = meshManager,
                    onRequestPermissionsAndStart = {
                        promptedRadiosOnce = false
                        requestAndStart()
                    }
                )
            }
        }

        requestAndStart()
        // Quietly check GitHub Releases for a newer APK (silently skips when offline)
        meshManager.checkForUpdates(manual = false)
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun requestAndStart() {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            promptRadiosIfNeeded()
            meshManager.startRadios()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    /**
     * Helps users turn on Bluetooth & Wi-Fi with one tap on launch.
     * Note: Android 10+ forbids silent background Wi-Fi toggling and Android 12+
     * requires the official system prompt for Bluetooth.
     */
    private fun promptRadiosIfNeeded() {
        if (promptedRadiosOnce) return
        promptedRadiosOnce = true

        try {
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val btAdapter = btManager?.adapter
            if (btAdapter != null && !btAdapter.isEnabled) {
                val hasBtConnect = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                if (hasBtConnect) {
                    enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    return
                }
            }
        } catch (_: Exception) {
        }

        promptWifiIfNeeded()
    }

    private fun promptWifiIfNeeded() {
        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null && !wifiManager.isWifiEnabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Android 10+ official inline Wi-Fi panel (one tap to toggle ON)
                    startActivity(Intent(Settings.Panel.ACTION_WIFI))
                } else {
                    @Suppress("DEPRECATION")
                    wifiManager.isWifiEnabled = true
                }
            }
        } catch (_: Exception) {
        }
    }
}
