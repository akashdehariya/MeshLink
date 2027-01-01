package com.akashdehariya.meshlink.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.LanTransport
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.mesh.PairingUri
import com.akashdehariya.meshlink.model.MeshPeer
import com.akashdehariya.meshlink.model.ScanMetrics
import com.akashdehariya.meshlink.ui.components.QrCodeImage
import com.akashdehariya.meshlink.ui.components.SignalBars
import com.akashdehariya.meshlink.ui.components.StatusPill
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.BgCard
import com.akashdehariya.meshlink.ui.theme.BorderHairline
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NetworkScreen(
    manager: MeshManager,
    peers: List<MeshPeer>,
    scanMetrics: ScanMetrics,
    isRadioRunning: Boolean,
    nearbyStatus: String,
    lanStatus: String,
    lang: String,
    onRequestPermissionsAndStart: () -> Unit
) {
    val hi = lang == "hi"
    val context = LocalContext.current
    var pairingInput by remember { mutableStateOf("") }
    var pairingError by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(true) }
    val localIp = remember(isRadioRunning, lanStatus) { LanTransport.getLocalIpAddress() ?: "WiFi / Hotspot Off" }
    val myPairUri = remember(isRadioRunning, lanStatus) { manager.getPairingUri() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Fast Burst Scanner Card
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (hi) "मेश रेडियो & फ़ास्ट स्कैनर" else "Fast Burst Scanner",
                        color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp
                    )
                    StatusPill(
                        if (isRadioRunning) "LIVE" else "OFF",
                        if (isRadioRunning) Emerald else Danger
                    )
                }

                if (scanMetrics.isBurstScanning) {
                    LinearProgressIndicator(
                        progress = { scanMetrics.burstProgress.coerceIn(0f, 1f) },
                        color = Emerald,
                        trackColor = Color(0xFF1A3134),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val lastScanText = if (scanMetrics.lastScanMs > 0L) {
                    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(scanMetrics.lastScanMs))
                } else "—"

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ScanMetricMini(if (hi) "मिले" else "Found", "${peers.size}")
                    ScanMetricMini(if (hi) "डुप्लीकेट" else "Dedup", "${scanMetrics.duplicatesBlocked}")
                    ScanMetricMini(if (hi) "इंटरवल" else "Interval", "${scanMetrics.adaptiveIntervalMs / 1000}s")
                    ScanMetricMini(if (hi) "पिछला" else "Last", lastScanText)
                }

                RadioStatusLine("Bluetooth + BLE + WiFi Direct", nearbyStatus, if (nearbyStatus.startsWith("Active")) Emerald else Amber)
                RadioStatusLine("WiFi LAN / Hotspot Mesh", lanStatus, if (lanStatus.startsWith("LAN Live")) Emerald else Amber)
                RadioStatusLine("Local IP", "$localIp : ${manager.lanTransport.localPort}", Cyan)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { manager.forceRescan() },
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color(0xFF031516)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (hi) "बर्स्ट स्कैन" else "Burst Scan", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            if (isRadioRunning) manager.stopRadios() else onRequestPermissionsAndStart()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRadioRunning) Danger else Emerald,
                            contentColor = if (isRadioRunning) Color.White else Color(0xFF031710)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (isRadioRunning) (if (hi) "बंद करें" else "Stop")
                            else (if (hi) "चालू करें" else "Start"),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Nearby Signal Bars List (Smoothed EMA RSSI)
        if (peers.isNotEmpty()) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (hi) "सिग्नल स्ट्रेंथ (EMA Smoothed)" else "Signal Strength (EMA Smoothed)",
                        color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp
                    )
                    peers.forEach { p ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                Text("${p.transport.label} • ${p.rssiDbm} dBm • ${p.latencyMs?.let { "${it}ms" } ?: "${p.hops}h"}", color = TextMuted, fontSize = 11.sp)
                            }
                            SignalBars(p.signalBars)
                        }
                    }
                }
            }
        }

        // QR Code Pairing & Manual Peer ID / URI Pairing
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QrCode2, null, tint = Emerald)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (hi) "QR पेयरिंग & मैनुअल कनेक्ट" else "QR & Manual Pairing",
                            color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp
                        )
                    }
                    OutlinedButton(onClick = { showQr = !showQr }) {
                        Text(if (showQr) "Hide" else "Show", color = Cyan, fontSize = 11.5.sp)
                    }
                }

                if (showQr) {
                    QrCodeImage(content = myPairUri, size = 176.dp)
                    Text(
                        myPairUri,
                        color = TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cb?.setPrimaryClip(ClipData.newPlainText("MeshLink Pair URI", myPairUri))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, tint = Emerald)
                        Spacer(Modifier.width(6.dp))
                        Text(if (hi) "पेयरिंग लिंक कॉपी करें" else "Copy Pairing Link", color = Emerald)
                    }
                }

                OutlinedTextField(
                    value = pairingInput,
                    onValueChange = {
                        pairingInput = it
                        pairingError = null
                    },
                    placeholder = { Text("meshlink://pair?… | 192.168.43.1 | m-nodeid", color = TextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    isError = pairingError != null,
                    supportingText = pairingError?.let { msg -> { Text(msg, color = Danger, fontSize = 11.sp) } },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Emerald,
                        unfocusedBorderColor = BorderHairline,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (PairingUri.parse(pairingInput) == null) {
                            pairingError = if (hi) "मान्य meshlink:// लिंक, IP या Node ID डालें" else "Enter a valid meshlink:// URI, IPv4, or Node ID"
                        } else if (manager.pairWithInput(pairingInput)) {
                            pairingInput = ""
                            pairingError = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Emerald, contentColor = Color(0xFF031710)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (hi) "पेयर / कनेक्ट करें" else "Pair / Connect", fontWeight = FontWeight.Bold)
                }
            }
        }

        DeveloperCreditCard(
            hi = hi,
            onOpenUrl = { url ->
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                }
            }
        )
    }
}

@Composable
private fun ScanMetricMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Emerald, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        Text(label, color = TextMuted, fontSize = 10.5.sp)
    }
}

@Composable
private fun RadioStatusLine(title: String, detail: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = TextMuted, fontSize = 11.5.sp)
        }
        Spacer(Modifier.width(8.dp))
        StatusPill(if (color == Emerald) "OK" else "INFO", color)
    }
}

@Composable
fun DeveloperCreditCard(hi: Boolean, onOpenUrl: (String) -> Unit) {
    val devUrl = "https://akashdehariya.github.io/Akash-Dehariya/"
    val repoUrl = "https://github.com/akashdehariya/MeshLink"

    Surface(
        color = BgCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Emerald.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (hi) "डेवलपर & ओपन-सोर्स" else "Developer & Open Source",
                color = Emerald, fontWeight = FontWeight.Bold, fontSize = 13.sp
            )
            Text("Akash Dehariya", color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenUrl(devUrl) }
                    .padding(vertical = 4.dp)
            ) {
                Icon(Icons.Rounded.Language, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text(devUrl, color = Cyan, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.OpenInNew, null, tint = TextMuted)
            }
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = { onOpenUrl(repoUrl) },
                colors = ButtonDefaults.buttonColors(containerColor = Emerald.copy(alpha = 0.16f), contentColor = Emerald),
                border = BorderStroke(1.dp, Emerald.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("GitHub: akashdehariya/MeshLink", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }
    }
}
