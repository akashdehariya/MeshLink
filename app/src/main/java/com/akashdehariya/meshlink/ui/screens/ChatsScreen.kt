package com.akashdehariya.meshlink.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.media.FileUtils
import com.akashdehariya.meshlink.media.VoiceNoteRecorder
import com.akashdehariya.meshlink.mesh.MeshManager
import com.akashdehariya.meshlink.model.ChatMessage
import com.akashdehariya.meshlink.model.MeshPeer
import com.akashdehariya.meshlink.model.PacketKind
import com.akashdehariya.meshlink.ui.components.NodeAvatar
import com.akashdehariya.meshlink.ui.components.StatusPill
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.BgCard
import com.akashdehariya.meshlink.ui.theme.BgSurface
import com.akashdehariya.meshlink.ui.theme.BorderHairline
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.akashdehariya.meshlink.ui.theme.EmeraldDim
import com.akashdehariya.meshlink.ui.theme.TextMuted
import com.akashdehariya.meshlink.ui.theme.TextPrimary
import com.akashdehariya.meshlink.ui.theme.parseHexColor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatsScreen(
    manager: MeshManager,
    peers: List<MeshPeer>,
    messages: List<ChatMessage>,
    lang: String,
    activeChatId: String?,
    onOpenChat: (String?) -> Unit
) {
    val hi = lang == "hi"
    if (activeChatId == null) {
        ConversationListView(peers, messages, hi, onOpenChat)
    } else {
        ChatThreadView(
            manager = manager,
            chatId = activeChatId,
            peer = peers.firstOrNull { it.nodeId == activeChatId },
            messages = messages.filter { it.chatId == activeChatId },
            peerCount = peers.size,
            hi = hi,
            onBack = { onOpenChat(null) }
        )
    }
}

@Composable
private fun ConversationListView(
    peers: List<MeshPeer>,
    messages: List<ChatMessage>,
    hi: Boolean,
    onOpenChat: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val bcastLast = messages.lastOrNull { it.chatId == "*" }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text(if (hi) "दोस्त या चैट खोजें…" else "Search peers or chats…", color = TextMuted) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BgCard,
                unfocusedContainerColor = BgCard,
                focusedBorderColor = Emerald,
                unfocusedBorderColor = BorderHairline,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "broadcast") {
                ConversationRow(
                    title = "Mesh Broadcast",
                    subtitle = bcastLast?.let { summarize(it) }
                        ?: if (hi) "सभी जुड़े डिवाइस (${peers.size})" else "All reachable devices (${peers.size})",
                    time = bcastLast?.let { fmtClock(it.ts) } ?: "",
                    badge = if (peers.isNotEmpty()) "${peers.size}" else "ALL",
                    badgeColor = Emerald,
                    avatarColor = Emerald,
                    isBroadcast = true,
                    onClick = { onOpenChat("*") }
                )
            }

            val filtered = peers.filter {
                search.isBlank() || it.name.contains(search, ignoreCase = true)
            }

            if (filtered.isEmpty()) {
                item {
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderHairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, start = 4.dp, end = 4.dp)
                    ) {
                        Text(
                            text = if (hi)
                                "आसपास अभी कोई दूसरा फ़ोन नहीं मिला। दोनों फ़ोन में MeshLink खोलें (Bluetooth / WiFi चालू रखें) — वे अपने-आप जुड़ जाएँगे।"
                            else
                                "No nearby peers discovered yet. Open MeshLink on another phone with Bluetooth/WiFi enabled.",
                            color = TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(filtered, key = { it.nodeId }) { peer ->
                    val last = messages.lastOrNull { it.chatId == peer.nodeId }
                    val badgeTxt = if (peer.hops > 1) "${peer.hops} hops" else peer.transport.label
                    val badgeClr = if (peer.hops > 1) Amber else Cyan
                    ConversationRow(
                        title = peer.name,
                        subtitle = last?.let { summarize(it) } ?: "${peer.device} • ${peer.transport.label}",
                        time = last?.let { fmtClock(it.ts) } ?: "",
                        badge = badgeTxt,
                        badgeColor = badgeClr,
                        avatarColor = parseHexColor(peer.colorHex),
                        isBroadcast = false,
                        onClick = { onOpenChat(peer.nodeId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    title: String,
    subtitle: String,
    time: String,
    badge: String,
    badgeColor: Color,
    avatarColor: Color,
    isBroadcast: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = BgCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderHairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NodeAvatar(label = title, color = avatarColor, size = 44.dp, isBroadcast = isBroadcast)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (time.isNotEmpty()) {
                        Text(text = time, color = TextMuted, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = subtitle,
                        color = TextMuted,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(badge, badgeColor)
                }
            }
        }
    }
}

@Composable
private fun ChatThreadView(
    manager: MeshManager,
    chatId: String,
    peer: MeshPeer?,
    messages: List<ChatMessage>,
    peerCount: Int,
    hi: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    val recorder = remember { VoiceNoteRecorder(context) }
    val listState = rememberLazyListState()

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) manager.sendMediaUri(chatId, uri, isPhoto = true)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) manager.sendMediaUri(chatId, uri, isPhoto = false)
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Surface(color = BgSurface, tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                NodeAvatar(
                    label = peer?.name ?: "#",
                    color = parseHexColor(peer?.colorHex ?: "#00E5A0"),
                    size = 36.dp,
                    isBroadcast = chatId == "*"
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (chatId == "*") "Mesh Broadcast" else (peer?.name ?: chatId),
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (chatId == "*") {
                            if (hi) "$peerCount जुड़े डिवाइस" else "$peerCount connected peers"
                        } else {
                            peer?.let { "${it.transport.label} • ${it.hops}h" } ?: "Offline (Queue Active)"
                        },
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                }
                if (chatId != "*" && peer != null) {
                    IconButton(onClick = { manager.startCall(peer, isVideo = false) }) {
                        Icon(Icons.Rounded.Call, contentDescription = "Audio Call", tint = Emerald)
                    }
                    IconButton(onClick = { manager.startCall(peer, isVideo = true) }) {
                        Icon(Icons.Rounded.Videocam, contentDescription = "Video Call", tint = Cyan)
                    }
                }
            }
        }

        // Messages
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    msg = msg,
                    isBroadcast = chatId == "*",
                    isPlaying = playingPath == msg.mediaPath,
                    onToggleVoice = { path ->
                        if (playingPath == path) {
                            VoiceNoteRecorder.stopPlayback()
                            playingPath = null
                        } else {
                            playingPath = path
                            VoiceNoteRecorder.togglePlay(path) { playingPath = null }
                        }
                    },
                    onDownload = { manager.saveMediaToDownloads(msg) }
                )
            }
        }

        // Recording strip OR composer
        if (isRecording) {
            Surface(color = Danger.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(Danger))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (hi) "वॉइस नोट रिकॉर्ड हो रहा है…" else "Recording voice note…",
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        recorder.cancel()
                        isRecording = false
                    }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = TextPrimary)
                    }
                    IconButton(onClick = {
                        val res = recorder.stop()
                        isRecording = false
                        if (res != null) manager.sendVoiceNote(chatId, res.first, res.second)
                    }) {
                        Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Emerald)
                    }
                }
            }
        } else {
            Surface(color = BgSurface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { photoPicker.launch("image/*") }) {
                        Icon(Icons.Rounded.Image, contentDescription = "Photo", tint = TextMuted)
                    }
                    IconButton(onClick = { filePicker.launch("*/*") }) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = "File", tint = TextMuted)
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = {
                            draft = it
                            if (chatId != "*") manager.sendTyping(chatId)
                        },
                        placeholder = { Text(if (hi) "मेश संदेश लिखें…" else "Type message…", color = TextMuted, fontSize = 13.5.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = BgCard,
                            unfocusedContainerColor = BgCard,
                            focusedBorderColor = Emerald,
                            unfocusedBorderColor = BorderHairline,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(4.dp))
                    if (draft.isBlank()) {
                        IconButton(onClick = {
                            if (recorder.start()) isRecording = true
                        }) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice Note", tint = Cyan)
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Emerald)
                                .clickable {
                                    manager.sendChat(chatId, draft)
                                    draft = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color(0xFF04130F), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    msg: ChatMessage,
    isBroadcast: Boolean,
    isPlaying: Boolean,
    onToggleVoice: (String) -> Unit,
    onDownload: () -> Unit
) {
    val isMine = msg.mine
    val isSos = msg.kind == PacketKind.SOS
    val bg = when {
        isSos -> Danger.copy(alpha = 0.25f)
        isMine -> Color(0xFF0B4438)
        else -> BgCard
    }
    val border = when {
        isSos -> Danger.copy(alpha = 0.7f)
        isMine -> Emerald.copy(alpha = 0.35f)
        else -> BorderHairline
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = bg,
            shape = RoundedCornerShape(
                topStart = 15.dp,
                topEnd = 15.dp,
                bottomStart = if (isMine) 15.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 15.dp
            ),
            border = BorderStroke(1.dp, border),
            modifier = Modifier.widthIn(max = 285.dp)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                if (!isMine && isBroadcast) {
                    Text(
                        text = msg.fromName,
                        color = parseHexColor(msg.fromColor),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(2.dp))
                }

                when (msg.kind) {
                    PacketKind.MEDIA -> {
                        val bmp = remember(msg.mediaPath) {
                            msg.mediaPath?.let { p ->
                                if (File(p).exists()) BitmapFactory.decodeFile(p)?.asImageBitmap() else null
                            }
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = msg.mediaName ?: "Photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 230.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(onClick = onDownload)
                        ) {
                            Icon(Icons.Rounded.Download, null, tint = Cyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Save (${FileUtils.formatBytes(msg.mediaSize)})",
                                color = Cyan,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    PacketKind.VOICE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { msg.mediaPath?.let(onToggleVoice) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldDim)
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    null, tint = Emerald
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Voice Note • ${msg.durationSec}s", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(FileUtils.formatBytes(msg.mediaSize), color = TextMuted, fontSize = 11.sp)
                            }
                            IconButton(onClick = onDownload) {
                                Icon(Icons.Rounded.Download, null, tint = Cyan, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    PacketKind.FILE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(msg.mediaName ?: "File", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(FileUtils.formatBytes(msg.mediaSize), color = TextMuted, fontSize = 11.sp)
                            }
                            IconButton(onClick = onDownload) {
                                Icon(Icons.Rounded.Download, null, tint = Cyan)
                            }
                        }
                    }

                    else -> {
                        Text(msg.text, color = TextPrimary, fontSize = 14.sp, lineHeight = 19.sp)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (msg.encrypted) {
                Icon(Icons.Rounded.Lock, null, tint = Emerald, modifier = Modifier.size(11.dp))
            }
            Text(fmtClock(msg.ts), color = TextMuted, fontSize = 10.sp)
            if (msg.hops > 1) {
                Text("• ${msg.hops}h", color = Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            if (isMine && !isBroadcast) {
                val mark = when {
                    msg.acked -> "✓✓"
                    msg.queued -> "⏳"
                    else -> "✓"
                }
                Text(mark, color = if (msg.acked) Emerald else TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun summarize(m: ChatMessage): String = when (m.kind) {
    PacketKind.MEDIA -> "📷 ${m.mediaName ?: "Photo"}"
    PacketKind.VOICE -> "🎤 Voice (${m.durationSec}s)"
    PacketKind.FILE -> "📎 ${m.mediaName ?: "File"}"
    PacketKind.SOS -> "🆘 ${m.text}"
    else -> m.text
}

private fun fmtClock(ts: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))
