package com.akashdehariya.meshlink.ui.screens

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
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.LanTransport
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.ui.components.StatusPill
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.BgCard
import com.akashdehariya.meshlink.ui.theme.BorderHairline
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary

@Composable
fun NetworkScreen(
    manager: MeshManager,
    isRadioRunning: Boolean,
    nearbyStatus: String,
    lanStatus: String,
    lang: String,
    onRequestPermissionsAndStart: () -> Unit
) {
    val hi = lang == "hi"
    val context = LocalContext.current
    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf(LanTransport.PORT.toString()) }
    val localIp = remember(isRadioRunning, lanStatus) { LanTransport.getLocalIpAddress() ?: "WiFi / Hotspot Off" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Radio Power Card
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
                        if (hi) "मेश रेडियो कंट्रोल" else "Mesh Radio Control",
                        color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp
                    )
                    StatusPill(
                        if (isRadioRunning) "LIVE" else "OFF",
                        if (isRadioRunning) Emerald else Danger
                    )
                }

                RadioStatusLine("Bluetooth + BLE + WiFi Direct", nearbyStatus, if (nearbyStatus.startsWith("Active")) Emerald else Amber)
                RadioStatusLine("WiFi LAN / Hotspot Mesh", lanStatus, if (lanStatus.startsWith("LAN Live")) Emerald else Amber)
                RadioStatusLine("Local IP", "$localIp : ${manager.lanTransport.localPort}", Cyan)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (isRadioRunning) manager.stopRadios() else onRequestPermissionsAndStart()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRadioRunning) Danger else Emerald,
                            contentColor = if (isRadioRunning) Color.White else Color(0xFF04130F)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (isRadioRunning) (if (hi) "मेश बंद करें" else "Stop Mesh")
                            else (if (hi) "मेश चालू करें" else "Start Mesh"),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Manual LAN / Hotspot Bridge Peer Connect
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (hi) "मैनुअल WiFi / हॉटस्पॉट ब्रिज" else "Manual WiFi / Hotspot Bridge",
                    color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp
                )
                Text(
                    if (hi) "अगर किसी राउटर/हॉटस्पॉट में ऑटो-डिस्कवरी ब्लॉक हो, तो दोस्त का IP और Port डालकर सीधे जोड़ें।"
                    else "If mDNS is blocked on a hotspot, connect directly using the peer’s IP and port.",
                    color = TextMuted, fontSize = 12.sp
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        placeholder = { Text("192.168.43.1", color = TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Emerald,
                            unfocusedBorderColor = BorderHairline,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it },
                        placeholder = { Text("45455", color = TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Emerald,
                            unfocusedBorderColor = BorderHairline,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.width(96.dp)
                    )
                }
                Button(
                    onClick = {
                        if (manualIp.isNotBlank()) {
                            manager.connectLanIp(manualIp, manualPort.toIntOrNull() ?: LanTransport.PORT)
                            manualIp = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color(0xFF04111C)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (hi) "सीधे कनेक्ट करें" else "Connect Direct", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Developer Credit Card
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
