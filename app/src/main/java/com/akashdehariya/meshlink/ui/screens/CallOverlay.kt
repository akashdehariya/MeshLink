package com.akashdehariya.meshlink.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import com.akashdehariya.meshlink.model.CallUiState
import com.akashdehariya.meshlink.ui.components.NodeAvatar
import com.akashdehariya.meshlink.ui.components.StatusPill
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import com.akashdehariya.meshlink.ui.theme.parseHexColor
import kotlinx.coroutines.delay

@Composable
fun CallOverlay(
    manager: MeshManager,
    state: CallUiState,
    localFrame: Bitmap?,
    remoteFrame: Bitmap?
) {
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
            .background(Brush.verticalGradient(listOf(Color(0xFF0A2030), Color(0xFF04080E))))
    ) {
        if (state.isVideo && remoteFrame != null) {
            Image(
                bitmap = remoteFrame.asImageBitmap(),
                contentDescription = "Remote Video",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (state.isVideo && localFrame != null && !state.cameraOff) {
            Image(
                bitmap = localFrame.asImageBitmap(),
                contentDescription = "Local Video",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 56.dp, end = 16.dp)
                    .size(width = 104.dp, height = 144.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(2.dp, Emerald, RoundedCornerShape(14.dp))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 42.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            StatusPill(state.routeLabel, Emerald)

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (!(state.isVideo && remoteFrame != null)) {
                    NodeAvatar(state.peerName, parseHexColor(state.peerColor), size = 94.dp)
                    Spacer(Modifier.height(16.dp))
                }
                Text(state.peerName, color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    when (state.phase) {
                        CallPhase.OUTGOING -> if (state.isVideo) "Video Calling…" else "Audio Calling…"
                        CallPhase.RINGING -> if (state.isVideo) "Incoming Video Call…" else "Incoming Audio Call…"
                        CallPhase.CONNECTED -> "Connected"
                        CallPhase.IDLE -> ""
                    },
                    color = TextMuted,
                    fontSize = 15.sp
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
                }
            }

            if (state.phase == CallPhase.RINGING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    RoundCallBtn(Icons.Rounded.CallEnd, Danger, Color.White, 68.dp) { manager.rejectIncomingCall() }
                    RoundCallBtn(Icons.Rounded.Call, Emerald, Color(0xFF04130F), 68.dp) { manager.acceptIncomingCall() }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundCallBtn(
                        if (state.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        if (state.muted) Amber else Color(0x88152438),
                        if (state.muted) Color(0xFF090C10) else Color.White,
                        54.dp
                    ) { manager.toggleMute() }

                    RoundCallBtn(
                        Icons.Rounded.VolumeUp,
                        if (state.speakerOn) Emerald else Color(0x88152438),
                        if (state.speakerOn) Color(0xFF04130F) else Color.White,
                        54.dp
                    ) { manager.toggleSpeaker() }

                    if (state.isVideo) {
                        RoundCallBtn(
                            if (state.cameraOff) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                            if (state.cameraOff) Amber else Color(0x88152438),
                            if (state.cameraOff) Color(0xFF090C10) else Color.White,
                            54.dp
                        ) { manager.toggleCamera() }
                        RoundCallBtn(Icons.Rounded.Cameraswitch, Color(0x88152438), Color.White, 54.dp) {
                            manager.switchCamera()
                        }
                    }

                    RoundCallBtn(Icons.Rounded.CallEnd, Danger, Color.White, 64.dp) { manager.endCall(true) }
                }
            }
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
