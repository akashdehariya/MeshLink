package com.akashdehariya.meshlink.ui.screens

import android.graphics.Paint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.MeshPeer
import com.akashdehariya.meshlink.model.MeshStats
import com.akashdehariya.meshlink.model.PulseEvent
import com.akashdehariya.meshlink.model.TransportType
import com.akashdehariya.meshlink.ui.components.NodeAvatar
import com.akashdehariya.meshlink.ui.components.SignalBars
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.BgCard
import com.akashdehariya.meshlink.ui.theme.BorderHairline
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import com.akashdehariya.meshlink.ui.theme.parseHexColor
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun MeshMapScreen(
    manager: MeshManager,
    selfName: String,
    selfId: String,
    peers: List<MeshPeer>,
    stats: MeshStats,
    pulses: List<PulseEvent>,
    logs: List<String>,
    isScanning: Boolean,
    lang: String,
    onOpenPeerChat: (String) -> Unit
) {
    val hi = lang == "hi"
    var selectedPeerId by remember { mutableStateOf<String?>(null) }
    val selectedPeer = peers.firstOrNull { it.nodeId == selectedPeerId } ?: peers.firstOrNull()

    // Animate sweep ONLY while actively scanning (saves CPU/battery at idle!)
    val anim = rememberInfiniteTransition(label = "radar")
    val animPhase by anim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep"
    )
    val phase = if (isScanning) animPhase else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (hi) "लाइव मेश रडार मैप" else "Mesh Topology Radar",
                            color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp
                        )
                        Text(
                            if (isScanning) (if (hi) "स्कैनिंग चालू…" else "Actively scanning…")
                            else (if (hi) "निष्क्रिय (बैटरी सेवर)" else "Idle (battery saver)"),
                            color = if (isScanning) Emerald else TextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                    Button(
                        onClick = { manager.sendPingProbe() },
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald, contentColor = Color(0xFF031710)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (hi) "पिंग टेस्ट" else "Ping", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(290.dp)
                        .background(Color(0xFF080D0F), RoundedCornerShape(14.dp))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxR = minOf(size.width, size.height) * 0.44f

                        // Crosshairs
                        drawLine(
                            color = Emerald.copy(alpha = 0.08f),
                            start = Offset(center.x - maxR, center.y),
                            end = Offset(center.x + maxR, center.y),
                            strokeWidth = 1.5f
                        )
                        drawLine(
                            color = Emerald.copy(alpha = 0.08f),
                            start = Offset(center.x, center.y - maxR),
                            end = Offset(center.x, center.y + maxR),
                            strokeWidth = 1.5f
                        )

                        val labelPaint = Paint().apply {
                            isAntiAlias = true
                            textSize = 24f
                            color = android.graphics.Color.parseColor("#8AA8A4")
                            textAlign = Paint.Align.CENTER
                        }
                        val badgePaint = Paint().apply {
                            isAntiAlias = true
                            textSize = 23f
                            color = android.graphics.Color.parseColor("#2DD4BF")
                            textAlign = Paint.Align.CENTER
                            isFakeBoldText = true
                        }
                        val nodeLabelPaint = Paint().apply {
                            isAntiAlias = true
                            textSize = 25f
                            color = android.graphics.Color.parseColor("#EEF7F5")
                            textAlign = Paint.Align.CENTER
                            isFakeBoldText = true
                        }

                        // Distance rings: 15m, 40m, 80m
                        listOf(0.35f to "15m", 0.67f to "40m", 0.98f to "80m").forEach { (scale, lbl) ->
                            val r = maxR * scale
                            drawCircle(
                                color = Emerald.copy(alpha = 0.16f),
                                radius = r,
                                center = center,
                                style = Stroke(width = 1.5f)
                            )
                            drawContext.canvas.nativeCanvas.drawText(lbl, center.x, center.y - r + 22f, labelPaint)
                        }

                        // Sweep ring animated ONLY when actively scanning
                        if (isScanning) {
                            drawCircle(
                                color = Emerald.copy(alpha = (1f - phase) * 0.42f),
                                radius = maxR * phase,
                                center = center,
                                style = Stroke(width = 3f)
                            )
                        }

                        val count = peers.size.coerceAtLeast(1)
                        peers.forEachIndexed { idx, p ->
                            val angle = (2.0 * Math.PI * idx / count) - Math.PI / 2.0
                            val radiusFactor = when {
                                p.hops > 1 -> 0.94f
                                p.rssiDbm >= -56 -> 0.38f
                                else -> 0.67f
                            }
                            val pos = Offset(
                                center.x + (cos(angle) * maxR * radiusFactor).toFloat(),
                                center.y + (sin(angle) * maxR * radiusFactor).toFloat()
                            )

                            val linkColor = when (p.transport) {
                                TransportType.NEARBY -> Cyan
                                TransportType.LAN -> Emerald
                                TransportType.RELAY -> Amber
                            }
                            drawLine(
                                color = linkColor.copy(alpha = 0.72f),
                                start = center,
                                end = pos,
                                strokeWidth = 3f,
                                pathEffect = if (p.hops > 1) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null
                            )

                            // Latency badge shifted toward peer (0.62) so it never overlaps center "YOU" label
                            val badgePos = Offset(
                                center.x + (pos.x - center.x) * 0.62f,
                                center.y + (pos.y - center.y) * 0.62f - 8f
                            )
                            val latencyTxt = p.latencyMs?.let { "${it}ms" } ?: "${p.hops}h"
                            drawContext.canvas.nativeCanvas.drawText(latencyTxt, badgePos.x, badgePos.y, badgePaint)

                            val isSelected = selectedPeer?.nodeId == p.nodeId
                            if (isSelected) {
                                drawCircle(color = Emerald.copy(alpha = 0.35f), radius = 23f, center = pos)
                            }
                            drawCircle(color = parseHexColor(p.colorHex), radius = 14f, center = pos)
                            drawCircle(color = Color(0xFF080D0F), radius = 14f, center = pos, style = Stroke(3f))
                            drawContext.canvas.nativeCanvas.drawText(p.name.take(10), pos.x, pos.y + 34f, nodeLabelPaint)
                        }

                        // Center YOU node
                        drawCircle(color = Emerald, radius = 17f, center = center)
                        drawCircle(color = Color(0xFF080D0F), radius = 17f, center = center, style = Stroke(3.5f))
                        drawContext.canvas.nativeCanvas.drawText(if (hi) "आप" else "YOU", center.x, center.y + 38f, nodeLabelPaint)
                    }
                }

                // Peer selector chips
                if (peers.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        peers.take(4).forEach { p ->
                            val sel = selectedPeer?.nodeId == p.nodeId
                            Surface(
                                color = if (sel) Emerald.copy(alpha = 0.2f) else Color(0xFF0D1F21),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (sel) Emerald else BorderHairline),
                                modifier = Modifier.clickable { selectedPeerId = p.nodeId }
                            ) {
                                Text(p.name.take(12), color = if (sel) Emerald else TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }
        }

        // Peer Inspector Panel
        if (selectedPeer != null) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Emerald.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NodeAvatar(selectedPeer.name, parseHexColor(selectedPeer.colorHex), size = 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(selectedPeer.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("${selectedPeer.transport.label} • ${selectedPeer.rssiDbm} dBm • ${selectedPeer.latencyMs?.let { "${it}ms" } ?: "—"}", color = TextMuted, fontSize = 11.5.sp)
                        }
                        SignalBars(selectedPeer.signalBars)
                        if (selectedPeer.batteryPct != null) {
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Rounded.BatteryStd, null, tint = Emerald)
                            Text("${selectedPeer.batteryPct}%", color = TextPrimary, fontSize = 11.5.sp)
                        }
                    }
                    val routeTxt = if (selectedPeer.route.isNotEmpty()) selectedPeer.route.joinToString(" → ") else "Direct (${selectedPeer.hops}h)"
                    Text("${if (hi) "पाथ" else "Route"}: $routeTxt", color = Cyan, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        IconButton(onClick = { onOpenPeerChat(selectedPeer.nodeId) }) {
                            Icon(Icons.Rounded.Chat, contentDescription = "Chat", tint = Emerald)
                        }
                        IconButton(onClick = { manager.startCall(selectedPeer, false) }) {
                            Icon(Icons.Rounded.Call, contentDescription = "Audio", tint = Emerald)
                        }
                        IconButton(onClick = { manager.startCall(selectedPeer, true) }) {
                            Icon(Icons.Rounded.Videocam, contentDescription = "Video", tint = Cyan)
                        }
                    }
                }
            }
        }

        // Stats tiles
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox(if (hi) "नोड्स" else "Nodes", "${1 + peers.size}", Modifier.weight(1f))
            StatBox(if (hi) "रिले" else "Relayed", "${stats.relayed}", Modifier.weight(1f))
            StatBox(if (hi) "डुप्लीकेट" else "Dedup", "${stats.droppedDup}", Modifier.weight(1f))
            StatBox("RTT", stats.lastRttMs?.let { "${it}ms" } ?: "—", Modifier.weight(1f))
        }

        // Route Log
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(if (hi) "पैकेट रूट लॉग" else "Packet Route Log", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                if (logs.isEmpty()) {
                    Text(if (hi) "अभी कोई पैकेट गतिविधि नहीं…" else "No packet events yet…", color = TextMuted, fontSize = 12.sp)
                } else {
                    logs.take(15).forEach { line ->
                        Text(line, color = Color(0xFFBFD7D3), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = BgCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderHairline),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 11.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = Emerald, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
            Text(label, color = TextMuted, fontSize = 11.sp)
        }
    }
}
