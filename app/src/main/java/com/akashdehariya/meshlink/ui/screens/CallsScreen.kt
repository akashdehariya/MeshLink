package com.akashdehariya.meshlink.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.CallRecord
import com.akashdehariya.meshlink.model.MeshPeer
import com.akashdehariya.meshlink.ui.components.HealthGradeBadge
import com.akashdehariya.meshlink.ui.components.NodeAvatar
import com.akashdehariya.meshlink.ui.components.SignalBars
import com.akashdehariya.meshlink.ui.theme.BgCard
import com.akashdehariya.meshlink.ui.theme.BorderHairline
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import com.akashdehariya.meshlink.ui.theme.parseHexColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CallsScreen(
    manager: MeshManager,
    peers: List<MeshPeer>,
    calls: List<CallRecord>,
    lang: String
) {
    val hi = lang == "hi"
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Loopback Test Lab (test mic/cam/latency/auto-recovery with just 1 phone!)
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Cyan.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (hi) "लूपबैक टेस्ट लैब (1 फ़ोन से टेस्ट करें)" else "Loopback Test Lab",
                    color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp
                )
                Text(
                    if (hi) "बिना दूसरे फ़ोन के माइक, इको कैंसिल, कैमरा और कॉल लैग खुद टेस्ट करें।"
                    else "Test mic, echo cancel, camera, latency & auto-recovery without a second phone.",
                    color = TextMuted, fontSize = 12.sp
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { manager.startLoopbackTest(isVideo = false) },
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald, contentColor = Color(0xFF031710)),
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Mic, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (hi) "ऑडियो टेस्ट" else "Audio Test", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    Button(
                        onClick = { manager.startLoopbackTest(isVideo = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color(0xFF031516)),
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Videocam, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (hi) "वीडियो टेस्ट" else "Video Test", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }

        // Quick Dial Peers
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (hi) "क्विक डायल (लाइव नोड्स)" else "Quick Dial Peers",
                    color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp
                )
                if (peers.isEmpty()) {
                    Text(
                        if (hi) "अभी कोई दोस्त जुड़ा नहीं है। ऊपर Loopback टेस्ट चला सकते हैं।" else "No peers connected yet.",
                        color = TextMuted, fontSize = 12.5.sp, modifier = Modifier.padding(vertical = 6.dp)
                    )
                } else {
                    peers.forEach { peer ->
                        Surface(
                            color = BgCard.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderHairline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                NodeAvatar(peer.name, parseHexColor(peer.colorHex), size = 38.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SignalBars(peer.signalBars)
                                        Text(
                                            "${peer.transport.label} • ${peer.latencyMs?.let { "${it}ms" } ?: "${peer.hops}h"}",
                                            color = TextMuted, fontSize = 11.sp
                                        )
                                    }
                                }
                                IconButton(onClick = { manager.startCall(peer, false) }) {
                                    Icon(Icons.Rounded.Call, contentDescription = "Audio", tint = Emerald)
                                }
                                IconButton(onClick = { manager.startCall(peer, true) }) {
                                    Icon(Icons.Rounded.Videocam, contentDescription = "Video", tint = Cyan)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Call History with Health Grade & telemetry
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (hi) "कॉल हिस्ट्री & क्वालिटी" else "Call History & Quality", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    if (calls.isNotEmpty()) {
                        TextButton(onClick = { manager.clearAllCalls() }) {
                            Text(if (hi) "साफ़ करें" else "Clear", color = Cyan, fontSize = 12.sp)
                        }
                    }
                }
                if (calls.isEmpty()) {
                    Text(if (hi) "कोई कॉल हिस्ट्री नहीं है।" else "No calls yet.", color = TextMuted, fontSize = 12.5.sp)
                } else {
                    Spacer(Modifier.height(4.dp))
                    calls.forEach { rec ->
                        val time = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(rec.ts))
                        Surface(
                            color = BgCard.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(11.dp),
                            border = BorderStroke(1.dp, BorderHairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (rec.video) Icons.Rounded.Videocam else Icons.Rounded.Call,
                                    null, tint = if (rec.video) Cyan else Emerald
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(rec.peerName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                        HealthGradeBadge(rec.healthGrade)
                                    }
                                    Text(
                                        "${if (rec.outgoing) "↗" else "↙"} ${if (rec.durationSec > 0) "${rec.durationSec}s" else "Missed"} • RTT ${rec.avgRttMs}ms • Loss ${String.format("%.1f%%", rec.lossPct)}${if (rec.video) " • ${rec.avgFps}fps" else ""}",
                                        color = TextMuted, fontSize = 11.sp
                                    )
                                }
                                Text(time, color = TextMuted, fontSize = 10.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
