package com.akashdehariya.meshlink.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.MeshPeer
import com.akashdehariya.meshlink.model.MeshStats
import com.akashdehariya.meshlink.model.PulseEvent
import com.akashdehariya.meshlink.model.TransportType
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
    lang: String
) {
    val hi = lang == "hi"
    val anim = rememberInfiniteTransition(label = "radar")
    val phase by anim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )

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
                            if (hi) "लाइव मेश रडार" else "Live Mesh Radar",
                            color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp
                        )
                        Text(
                            if (hi) "BT / BLE / WiFi Direct / LAN नोड्स" else "BT / BLE / WiFi Direct / LAN nodes",
                            color = TextMuted, fontSize = 12.sp
                        )
                    }
                    Button(
                        onClick = { manager.sendPingProbe() },
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald, contentColor = Color(0xFF04130F)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (hi) "पिंग टेस्ट" else "Ping", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .background(Color(0xFF07111D), RoundedCornerShape(14.dp))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxR = minOf(size.width, size.height) * 0.44f

                        // Radar rings
                        listOf(0.35f, 0.68f, 1f).forEach { scale ->
                            drawCircle(
                                color = Emerald.copy(alpha = 0.14f),
                                radius = maxR * scale,
                                center = center,
                                style = Stroke(width = 1.5f)
                            )
                        }

                        // Expanding ping sweep ring
                        drawCircle(
                            color = Emerald.copy(alpha = (1f - phase) * 0.35f),
                            radius = maxR * phase,
                            center = center,
                            style = Stroke(width = 2.5f)
                        )

                        val positions = HashMap<String, Offset>()
                        positions[selfId] = center
                        positions["__hub__"] = center

                        val count = peers.size.coerceAtLeast(1)
                        peers.forEachIndexed { idx, p ->
                            val angle = (2.0 * Math.PI * idx / count) - Math.PI / 2.0
                            val radiusFactor = if (p.hops > 1) 0.96f else 0.66f
                            val pos = Offset(
                                center.x + (cos(angle) * maxR * radiusFactor).toFloat(),
                                center.y + (sin(angle) * maxR * radiusFactor).toFloat()
                            )
                            positions[p.nodeId] = pos

                            val linkColor = when (p.transport) {
                                TransportType.NEARBY -> Cyan
                                TransportType.LAN -> Emerald
                                TransportType.RELAY -> Amber
                            }
                            drawLine(
                                color = linkColor.copy(alpha = 0.6f),
                                start = center,
                                end = pos,
                                strokeWidth = 3f,
                                pathEffect = if (p.hops > 1) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null
                            )
                            drawCircle(color = parseHexColor(p.colorHex), radius = 14f, center = pos)
                            drawCircle(color = Color(0xFF060B12), radius = 14f, center = pos, style = Stroke(3f))
                        }

                        // Animated packet pulses
                        pulses.takeLast(8).forEach { ev ->
                            val a = positions[ev.fromId] ?: center
                            val b = positions[ev.toId] ?: center
                            val x = a.x + (b.x - a.x) * phase
                            val y = a.y + (b.y - a.y) * phase
                            drawCircle(color = parseHexColor(ev.colorHex), radius = 7f, center = Offset(x, y))
                        }

                        // Self center node
                        drawCircle(color = Emerald, radius = 17f, center = center)
                        drawCircle(color = Color(0xFF060B12), radius = 17f, center = center, style = Stroke(3.5f))
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "● $selfName   ● ${peers.size} ${if (hi) "नोड्स" else "peers"}   ● ${if (hi) "पीला = रिले" else "Amber = Relay"}",
                    color = TextMuted,
                    fontSize = 11.5.sp
                )
            }
        }

        // Stats tiles
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox(if (hi) "नोड्स" else "Nodes", "${1 + peers.size}", Modifier.weight(1f))
            StatBox(if (hi) "रिले" else "Relayed", "${stats.relayed}", Modifier.weight(1f))
            StatBox(if (hi) "क्यू" else "Queue", "${stats.queuedOffline}", Modifier.weight(1f))
            StatBox("RTT", stats.lastRttMs?.let { "${it}ms" } ?: "—", Modifier.weight(1f))
        }

        // Route log
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(if (hi) "पैकेट रूट लॉग" else "Packet Route Log", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                if (logs.isEmpty()) {
                    Text(if (hi) "अभी कोई पैकेट गतिविधि नहीं…" else "No packet events yet…", color = TextMuted, fontSize = 12.sp)
                } else {
                    logs.take(15).forEach { line ->
                        Text(line, color = Color(0xFFCBD5E1), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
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
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = Emerald, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            Text(label, color = TextMuted, fontSize = 11.sp)
        }
    }
}
