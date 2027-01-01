package com.akashdehariya.meshlink.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.CallPhase
import com.akashdehariya.meshlink.model.CallTelemetry
import com.akashdehariya.meshlink.model.CallUiState
import com.akashdehariya.meshlink.model.VideoQualityPreset
import com.akashdehariya.meshlink.ui.components.HealthGradeBadge
import com.akashdehariya.meshlink.ui.components.NodeAvatar
import com.akashdehariya.meshlink.ui.components.StatusPill
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.BgSurface
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import com.akashdehariya.meshlink.ui.theme.parseHexColor
import kotlinx.coroutines.delay
import kotlin.math.sin

@Composable
fun CallOverlay(
    manager: MeshManager,
    state: CallUiState,
    telemetry: CallTelemetry,
    audioLevel: Float,
    localFrame: Bitmap?,
    remoteFrame: Bitmap?,
    lang: String
) {
    val hi = lang == "hi"
    var showTelemetry by remember { mutableStateOf(true) }
    var elapsedSec by remember(state.connectedAtMs, state.phase) { mutableLongStateOf(0L) }

    LaunchedEffect(state.phase, state.connectedAtMs) {
        if (state.phase == CallPhase.CONNECTED && state.connectedAtMs > 0L) {
            while (true) {
                elapsedSec = (System.currentTimeMillis() - state.connectedAtMs) / 1000L
                delay(1000)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0D1F21), Color(0xFF080D0F))))
    ) {
        if (state.isVideo && remoteFrame != null) {
            Image(
                bitmap = remoteFrame.asImageBitmap(),
                contentDescription = "Remote Video",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Crisp un-mirrored front/back PiP preview
        if (state.isVideo && localFrame != null && !state.cameraOff) {
            Image(
                bitmap = localFrame.asImageBitmap(),
                contentDescription = "Local Video",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 112.dp, end = 16.dp)
                    .size(width = 104.dp, height = 142.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(2.dp, Emerald, RoundedCornerShape(14.dp))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: route badge + telemetry toggle + recovery banner
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(state.routeLabel, Emerald)
                    if (state.phase == CallPhase.CONNECTED) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HealthGradeBadge(telemetry.healthGrade)
                            Surface(
                                color = if (showTelemetry) Emerald.copy(alpha = 0.2f) else BgSurface.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (showTelemetry) Emerald else Color(0x33FFFFFF)),
                                modifier = Modifier.clickable { showTelemetry = !showTelemetry }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Speed, null, tint = Emerald, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${telemetry.rttMs}ms", color = TextPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Auto-recovery banner
                AnimatedVisibility(visible = state.recoveryActive && state.phase == CallPhase.CONNECTED) {
                    Surface(
                        color = Amber.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Amber.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = if (hi) "⚡ ऑटो-रिकवरी: स्मूथ ऑडियो के लिए क्वालिटी कम की गई (${telemetry.activeQuality.label(true)})"
                            else "⚡ Auto-Recovery: Scaling video (${telemetry.activeQuality.label(false)}) for smooth audio",
                            color = Color(0xFFFDE68A),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // Live toggleable telemetry strip
                AnimatedVisibility(visible = showTelemetry && state.phase == CallPhase.CONNECTED) {
                    Surface(
                        color = Color(0xCC0D1F21),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0x3310B981)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryItem("RTT", "${telemetry.rttMs}ms")
                            TelemetryItem("Jitter", "${telemetry.jitterMs}ms")
                            TelemetryItem("Loss", String.format("%.1f%%", telemetry.packetLossPct))
                            TelemetryItem("Rate", "${telemetry.bitrateKbps}k")
                            if (state.isVideo) TelemetryItem("FPS", "${telemetry.fps}")
                            TelemetryItem("Drop", "${telemetry.framesDropped}")
                            TelemetryItem("Score", "${telemetry.healthScore}")
                        }
                    }
                }
            }

            // Center identity + live RMS waveform meter
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (!(state.isVideo && remoteFrame != null)) {
                    NodeAvatar(state.peerName, parseHexColor(state.peerColor), size = 94.dp)
                    Spacer(Modifier.height(14.dp))
                }
                Text(state.peerName, color = TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    when (state.phase) {
                        CallPhase.OUTGOING -> if (state.isVideo) (if (hi) "वीडियो कॉल लग रही है…" else "Video Calling…") else (if (hi) "ऑडियो कॉल लग रही है…" else "Audio Calling…")
                        CallPhase.RINGING -> if (state.isVideo) (if (hi) "इनकमिंग वीडियो कॉल…" else "Incoming Video Call…") else (if (hi) "इनकमिंग ऑडियो कॉल…" else "Incoming Audio Call…")
                        CallPhase.CONNECTED -> if (state.isLoopback) (if (hi) "लूपबैक टेस्ट चालू" else "Loopback Test Live") else (if (hi) "कॉल कनेक्टेड" else "Connected")
                        CallPhase.IDLE -> ""
                    },
                    color = TextMuted,
                    fontSize = 14.sp
                )
                if (state.phase == CallPhase.CONNECTED) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        String.format("%02d:%02d", elapsedSec / 60, elapsedSec % 60),
                        color = Emerald,
                        fontSize = 18.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    AudioWaveformMeter(level = audioLevel, muted = state.muted)
                }
            }

            // Bottom: Quality preset switcher + call control buttons
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (state.phase == CallPhase.CONNECTED && state.isVideo) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoQualityPreset.entries.forEach { preset ->
                            val selected = state.qualityPreset == preset
                            Surface(
                                color = if (selected) Emerald else Color(0xAA0D1F21),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (selected) Emerald else Color(0x33FFFFFF)),
                                modifier = Modifier.clickable { manager.setActiveCallQuality(preset) }
                            ) {
                                Text(
                                    text = preset.label(hi),
                                    color = if (selected) Color(0xFF031710) else TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (state.phase == CallPhase.RINGING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        RoundCallBtn(Icons.Rounded.CallEnd, Danger, Color.White, 68.dp) { manager.rejectIncomingCall() }
                        RoundCallBtn(Icons.Rounded.Call, Emerald, Color(0xFF031710), 68.dp) { manager.acceptIncomingCall() }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RoundCallBtn(
                            if (state.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            if (state.muted) Amber else Color(0xBB0D1F21),
                            if (state.muted) Color(0xFF090C10) else Color.White,
                            54.dp
                        ) { manager.toggleMute() }

                        RoundCallBtn(
                            Icons.Rounded.VolumeUp,
                            if (state.speakerOn) Emerald else Color(0xBB0D1F21),
                            if (state.speakerOn) Color(0xFF031710) else Color.White,
                            54.dp
                        ) { manager.toggleSpeaker() }

                        if (state.isVideo) {
                            RoundCallBtn(
                                if (state.cameraOff) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                                if (state.cameraOff) Amber else Color(0xBB0D1F21),
                                if (state.cameraOff) Color(0xFF090C10) else Color.White,
                                54.dp
                            ) { manager.toggleCamera() }
                            RoundCallBtn(Icons.Rounded.Cameraswitch, Color(0xBB0D1F21), Color.White, 54.dp) {
                                manager.switchCamera()
                            }
                        }

                        RoundCallBtn(Icons.Rounded.CallEnd, Danger, Color.White, 64.dp) { manager.endCall(true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Cyan, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Text(label, color = TextMuted, fontSize = 9.5.sp)
    }
}

@Composable
private fun AudioWaveformMeter(level: Float, muted: Boolean) {
    val barCount = 18
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(30.dp)
    ) {
        for (i in 0 until barCount) {
            val wave = if (muted) 0.1f else ((sin(i * 0.65) + 1.0) / 2.0).toFloat()
            val heightDp = (5 + (wave * level * 24f)).coerceIn(4f, 28f).dp
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(heightDp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (muted) Color(0xFF475569) else Emerald.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
private fun RoundCallBtn(
    icon: ImageVector,
    bg: Color,
    tint: Color,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.45f))
    }
}
