package com.akashdehariya.meshlink.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.CallPhase
import com.akashdehariya.meshlink.ui.components.StatusPill
import com.akashdehariya.meshlink.ui.screens.CallOverlay
import com.akashdehariya.meshlink.ui.screens.CallsScreen
import com.akashdehariya.meshlink.ui.screens.ChatsScreen
import com.akashdehariya.meshlink.ui.screens.MeshMapScreen
import com.akashdehariya.meshlink.ui.screens.NetworkScreen
import com.akashdehariya.meshlink.ui.screens.SettingsScreen
import com.akashdehariya.meshlink.ui.theme.BgObsidian
import com.akashdehariya.meshlink.ui.theme.BgSurface
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.EmeraldDim
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary

@Composable
fun MeshAppRoot(
    manager: MeshManager,
    onRequestPermissionsAndStart: () -> Unit
) {
    val settings by manager.settings.collectAsState()
    val peers by manager.peers.collectAsState()
    val messages by manager.messages.collectAsState()
    val calls by manager.calls.collectAsState()
    val stats by manager.stats.collectAsState()
    val pulses by manager.pulses.collectAsState()
    val logs by manager.routeLogs.collectAsState()
    val nearbyStatus by manager.nearbyStatus.collectAsState()
    val lanStatus by manager.lanStatus.collectAsState()
    val isRadioRunning by manager.isRadioRunning.collectAsState()
    val scanMetrics by manager.scanMetrics.collectAsState()
    val callState by manager.callState.collectAsState()
    val callTelemetry by manager.callTelemetry.collectAsState()
    val audioLevel by manager.audioLevel.collectAsState()
    val localFrame by manager.localVideoFrame.collectAsState()
    val remoteFrame by manager.remoteVideoFrame.collectAsState()
    val updateInfo by manager.updateInfo.collectAsState()
    val updateProgress by manager.updateProgress.collectAsState()
    val updateDismissed by manager.updateDismissed.collectAsState()

    val hi = settings.lang == "hi"
    var tab by remember { mutableIntStateOf(0) }
    var activeChatId by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        manager.toasts.collect { msg -> snackbarHostState.showSnackbar(msg) }
    }

    Box(modifier = Modifier.fillMaxSize().background(BgObsidian)) {
        Scaffold(
            containerColor = BgObsidian,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Surface(color = BgSurface, tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(EmeraldDim),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Hub, null, tint = Emerald, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("MeshLink", color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (isRadioRunning) Emerald else Danger)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        if (isRadioRunning) {
                                            if (hi) "मेश लाइव • ${peers.size} नोड्स" else "Mesh Live • ${peers.size} peers"
                                        } else {
                                            if (hi) "ऑफ़लाइन (शुरू करें)" else "Offline (Tap Start)"
                                        },
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { manager.forceRescan() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Fast Scan", tint = Emerald, modifier = Modifier.size(20.dp))
                            }
                            StatusPill("${peers.size}", Emerald)
                            Spacer(Modifier.width(2.dp))
                            Surface(
                                color = Danger.copy(alpha = 0.24f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Danger.copy(alpha = 0.7f)),
                                modifier = Modifier.clickable {
                                    manager.sendSos()
                                    tab = 0
                                    activeChatId = "*"
                                }
                            ) {
                                Text(
                                    "SOS",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (activeChatId == null || tab != 0) {
                    NavigationBar(containerColor = BgSurface, tonalElevation = 4.dp) {
                        val navItems = listOf(
                            Triple(if (hi) "चैट" else "Chats", Icons.Rounded.Chat, 0),
                            Triple(if (hi) "मैप" else "Radar", Icons.Rounded.Hub, 1),
                            Triple(if (hi) "कॉल" else "Calls", Icons.Rounded.Call, 2),
                            Triple(if (hi) "नेटवर्क" else "Network", Icons.Rounded.WifiTethering, 3),
                            Triple(if (hi) "सेटिंग्स" else "Setup", Icons.Rounded.Settings, 4)
                        )
                        navItems.forEach { (label, icon, idx) ->
                            NavigationBarItem(
                                selected = tab == idx,
                                onClick = { tab = idx },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label, fontSize = 10.5.sp, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Emerald,
                                    selectedTextColor = Emerald,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted,
                                    indicatorColor = EmeraldDim
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (tab) {
                    0 -> ChatsScreen(
                        manager = manager,
                        peers = peers,
                        messages = messages,
                        lang = settings.lang,
                        activeChatId = activeChatId,
                        onOpenChat = { activeChatId = it }
                    )
                    1 -> MeshMapScreen(
                        manager = manager,
                        selfName = settings.name,
                        selfId = settings.nodeId,
                        peers = peers,
                        stats = stats,
                        pulses = pulses,
                        logs = logs,
                        isScanning = scanMetrics.isBurstScanning || (isRadioRunning && peers.isEmpty()),
                        lang = settings.lang,
                        onOpenPeerChat = { peerId ->
                            activeChatId = peerId
                            tab = 0
                        }
                    )
                    2 -> CallsScreen(manager = manager, peers = peers, calls = calls, lang = settings.lang)
                    3 -> NetworkScreen(
                        manager = manager,
                        peers = peers,
                        scanMetrics = scanMetrics,
                        isRadioRunning = isRadioRunning,
                        nearbyStatus = nearbyStatus,
                        lanStatus = lanStatus,
                        lang = settings.lang,
                        onRequestPermissionsAndStart = onRequestPermissionsAndStart
                    )
                    4 -> SettingsScreen(manager = manager, settings = settings)
                }
            }
        }

        if (callState.phase != CallPhase.IDLE) {
            CallOverlay(
                manager = manager,
                state = callState,
                telemetry = callTelemetry,
                audioLevel = audioLevel,
                localFrame = localFrame,
                remoteFrame = remoteFrame,
                lang = settings.lang
            )
        }

        // In-App Auto-Update Dialog (GitHub Releases)
        val pendingUpdate = updateInfo
        if (pendingUpdate != null && !updateDismissed) {
            AlertDialog(
                onDismissRequest = { if (updateProgress == null) manager.dismissUpdateDialog() },
                containerColor = BgSurface,
                icon = { Icon(Icons.Rounded.SystemUpdate, null, tint = Emerald) },
                title = {
                    Text(
                        if (hi) "नया अपडेट उपलब्ध: ${pendingUpdate.tagName}" else "Update Available: ${pendingUpdate.tagName}",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (hi) "नए फ़ीचर्स और तेज़ कनेक्शन के लिए MeshLink को तुरंत अपडेट करें।"
                            else "A newer version of MeshLink is ready to download and install.",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                        if (updateProgress != null) {
                            LinearProgressIndicator(
                                progress = { (updateProgress ?: 0) / 100f },
                                color = Emerald,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                "${if (hi) "डाउनलोड हो रहा है" else "Downloading"}… ${updateProgress}%",
                                color = Emerald,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = updateProgress == null,
                        onClick = { manager.downloadAndInstallUpdate() },
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald, contentColor = Color(0xFF04130F))
                    ) {
                        Text(if (hi) "अपडेट करें" else "Update Now", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    if (updateProgress == null) {
                        TextButton(onClick = { manager.dismissUpdateDialog() }) {
                            Text(if (hi) "बाद में" else "Later", color = TextMuted)
                        }
                    }
                }
            )
        }
    }
}
