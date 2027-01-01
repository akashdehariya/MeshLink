package com.akashdehariya.meshlink.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.BuildConfig
import com.akashdehariya.meshlink.data.PrefsStore
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.AppSettings
import com.akashdehariya.meshlink.ui.theme.BgCard
import com.akashdehariya.meshlink.ui.theme.BorderHairline
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import com.akashdehariya.meshlink.ui.theme.parseHexColor

@Composable
fun SettingsScreen(
    manager: MeshManager,
    settings: AppSettings
) {
    val hi = settings.lang == "hi"
    val context = LocalContext.current
    var nameDraft by remember(settings.name) { mutableStateOf(settings.name) }
    val updateChecking by manager.updateChecking.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Profile
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (hi) "आपकी पहचान (Node Profile)" else "Node Profile", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(28) },
                    label = { Text(if (hi) "आपका नाम" else "Display Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Emerald,
                        unfocusedBorderColor = BorderHairline,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Node ID: ${settings.nodeId}", color = Cyan, fontSize = 12.sp)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrefsStore.PALETTE.forEach { hex ->
                        val selected = hex.equals(settings.colorHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .then(
                                    if (selected) Modifier.border(2.5.dp, Color.White, CircleShape)
                                    else Modifier
                                )
                                .clickable { manager.updateSettings(settings.copy(colorHex = hex)) }
                        )
                    }
                }

                Button(
                    onClick = {
                        if (nameDraft.isNotBlank()) manager.updateSettings(settings.copy(name = nameDraft.trim()))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Emerald, contentColor = Color(0xFF04130F)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (hi) "सेव करें" else "Save Profile", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Mesh & Bandwidth
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (hi) "मेश और कॉल सेटिंग्स" else "Mesh & Call Settings", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)

                SettingSwitch(
                    title = if (hi) "रिले नोड बनें (High Range)" else "Act as Relay Node",
                    subtitle = if (hi) "दूसरों के पैकेट अपने फ़ोन से फ़ॉरवर्ड करें" else "Forward other devices’ packets for extra range",
                    checked = settings.relayEnabled,
                    onChange = { manager.updateSettings(settings.copy(relayEnabled = it)) }
                )
                SettingSwitch(
                    title = if (hi) "Bluetooth + WiFi Direct (Nearby)" else "Bluetooth + WiFi Direct",
                    subtitle = if (hi) "Google Nearby cluster mesh" else "Google Nearby cluster mesh",
                    checked = settings.nearbyEnabled,
                    onChange = { manager.updateSettings(settings.copy(nearbyEnabled = it)) }
                )
                SettingSwitch(
                    title = if (hi) "WiFi LAN / Hotspot Socket" else "WiFi LAN / Hotspot Mesh",
                    subtitle = if (hi) "बिना Play Services भी काम करता है" else "mDNS + direct TCP sockets",
                    checked = settings.lanEnabled,
                    onChange = { manager.updateSettings(settings.copy(lanEnabled = it)) }
                )
                SettingSwitch(
                    title = if (hi) "फ़ोटो डेटा सेवर" else "Photo Compression",
                    subtitle = if (hi) "कमज़ोर सिग्नल पर तेज़ ट्रांसफ़र" else "Compress photos for fast relay hops",
                    checked = settings.dataSaver,
                    onChange = { manager.updateSettings(settings.copy(dataSaver = it)) }
                )
                SettingSwitch(
                    title = if (hi) "लो-बिटरेट वीडियो कॉल" else "Low-Bitrate Video Mode",
                    subtitle = if (hi) "धीमे कनेक्शन पर स्थिर वीडियो" else "Smoother calls on weak links",
                    checked = settings.lowBitrateVideo,
                    onChange = { manager.updateSettings(settings.copy(lowBitrateVideo = it)) }
                )

                Spacer(Modifier.height(4.dp))
                Text("${if (hi) "अधिकतम हॉप (TTL)" else "Max Hops (TTL)"}: ${settings.maxTtl}", color = TextPrimary, fontSize = 13.sp)
                Slider(
                    value = settings.maxTtl.toFloat(),
                    onValueChange = { manager.updateSettings(settings.copy(maxTtl = it.toInt())) },
                    valueRange = 1f..10f,
                    steps = 8,
                    colors = SliderDefaults.colors(thumbColor = Emerald, activeTrackColor = Emerald)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { manager.updateSettings(settings.copy(lang = "hi")) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hi) Emerald else BgCard,
                            contentColor = if (hi) Color(0xFF04130F) else TextMuted
                        ),
                        border = BorderStroke(1.dp, if (hi) Emerald else BorderHairline)
                    ) { Text("हिंदी", fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = { manager.updateSettings(settings.copy(lang = "en")) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (!hi) Emerald else BgCard,
                            contentColor = if (!hi) Color(0xFF04130F) else TextMuted
                        ),
                        border = BorderStroke(1.dp, if (!hi) Emerald else BorderHairline)
                    ) { Text("English", fontWeight = FontWeight.Bold) }
                }
            }
        }

        // Data controls
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (hi) "डेटा और सुरक्षा" else "Data & Security", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    if (hi) "🔒 डायरेक्ट चैट ECDH P-256 + AES-256-GCM से सुरक्षित है।"
                    else "🔒 Direct chats are encrypted with ECDH P-256 + AES-256-GCM.",
                    color = Emerald, fontSize = 12.sp
                )
                Button(
                    onClick = { manager.checkForUpdates(manual = true) },
                    enabled = !updateChecking,
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan.copy(alpha = 0.18f), contentColor = Cyan),
                    border = BorderStroke(1.dp, Cyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (updateChecking) (if (hi) "चेक हो रहा है…" else "Checking…")
                        else "${if (hi) "अपडेट चेक करें" else "Check for Updates"} (v${BuildConfig.VERSION_NAME})",
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val json = manager.exportBackupJson()
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_TEXT, json)
                            }
                            context.startActivity(Intent.createChooser(share, "Export MeshLink Backup"))
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (hi) "बैकअप शेयर" else "Export JSON", color = Cyan) }
                    Button(
                        onClick = { manager.clearAllMessages() },
                        colors = ButtonDefaults.buttonColors(containerColor = Danger.copy(alpha = 0.2f), contentColor = Danger),
                        border = BorderStroke(1.dp, Danger.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (hi) "चैट साफ़ करें" else "Clear Chats") }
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
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Emerald, checkedThumbColor = Color(0xFF04130F))
        )
    }
}
