package com.syncstream.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.syncstream.app.config.defaultHubUrl
import com.syncstream.app.model.ChatMessage
import com.syncstream.app.model.QueueItem
import com.syncstream.app.player.PlayerState
import com.syncstream.app.player.YouTubePlayerController
import com.syncstream.app.sync.AuthSession
import com.syncstream.app.sync.RoomSession
import com.syncstream.app.sync.RoomSyncClient
import com.syncstream.app.sync.SignalRConnection
import com.syncstream.app.ui.components.AdBanner
import com.syncstream.app.ui.components.ChatBubble
import com.syncstream.app.ui.components.MiniPlayerArea
import com.syncstream.app.ui.components.PlayerControls
import com.syncstream.app.ui.components.QueueStrip
import com.syncstream.app.util.monotonicNowMs

/**
 * Oda İçi Ekran düzeni (yukarıdan aşağıya):
 *  1. YouTube Mini Player — HER ZAMAN görünür (ToS gereği gizlenemez).
 *  2. Senkronize sohbet (esnek alan).
 *  3. Görsel banner reklam — oynatıcıdan ve sohbetten izole.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomScreen(
    roomCode: String,
    username: String,
    onLeave: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val messages = remember { mutableListOf<ChatMessage>().toMutableStateList() }
    var draft by remember { mutableStateOf("") }
    var currentTime by remember { mutableStateOf(0.0) }
    var playerState by remember { mutableStateOf(PlayerState.UNSTARTED) }
    var adWait by remember { mutableStateOf(false) }
    var statusLine by remember { mutableStateOf("Bağlanılıyor…") }
    var queue by remember { mutableStateOf(emptyList<QueueItem>()) }

    val playerController = remember { YouTubePlayerController() }
    val session = remember {
        RoomSession(
            roomCode = roomCode,
            username = username,
            player = playerController,
            sync = RoomSyncClient(SignalRConnection(defaultHubUrl(), scope,
                tokenProvider = AuthSession.tokenProvider)),
            scope = scope,
            nowMs = ::monotonicNowMs,
        )
    }

    DisposableEffect(session) {
        // RoomSession player.onStateChange/onTimeUpdate'i sahiplenir;
        // UI kendi göstergelerini üstüne ekler (delege zinciri).
        session.start()
        val sessionStateChange = playerController.onStateChange
        val sessionTimeUpdate = playerController.onTimeUpdate
        playerController.onStateChange = { state, position ->
            playerState = state
            currentTime = position
            sessionStateChange?.invoke(state, position)
        }
        playerController.onTimeUpdate = { position ->
            currentTime = position
            sessionTimeUpdate?.invoke(position)
        }

        session.onChatMessage = { messages += it }
        session.onMemberEvent = { user, joined ->
            messages += ChatMessage("SyncStream", if (joined) "$user katıldı" else "$user ayrıldı", 0L)
        }
        session.onAdWaitChanged = { adWait = it }
        session.onQueueChanged = { queue = it }
        session.onConnectionState = { connected, error ->
            statusLine = when {
                connected -> "Bağlı · Oda $roomCode"
                else -> "Bağlantı yok" + (error?.let { ": $it" } ?: "")
            }
        }

        onDispose { session.stop() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Oda $roomCode")
                        Text(
                            text = if (adWait) "Bir üyede reklam oynuyor, bekleniyor…" else statusLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (adWait) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onLeave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Odadan ayrıl")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {

            // 1) Mini Player — resmî YouTube IFrame Player (her zaman görünür).
            MiniPlayerArea(controller = playerController, modifier = Modifier.fillMaxWidth())

            PlayerControls(
                controller = playerController,
                currentTimeSeconds = currentTime,
                playerState = playerState,
                onLoadVideo = { videoId -> session.requestVideo(videoId) },
                onEnqueue = { videoId, priority ->
                    session.enqueueVideo(videoId, priority) { accepted ->
                        if (!accepted) {
                            messages += ChatMessage(
                                "SyncStream",
                                "Öncelikli ekleme için hakkın yok — mağazadan \"Öncelikli Şarkı Hakkı\" alabilirsin.",
                                0L,
                            )
                        }
                    }
                },
            )

            // Şarkı kuyruğu (boşken görünmez).
            QueueStrip(queue = queue, onPlayNext = { session.playNext() })

            // 2) Sohbet
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
            ) {
                items(messages) { message -> ChatBubble(message) }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Mesaj yaz…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        if (draft.isNotBlank()) {
                            session.sendChat(draft.trim())
                            draft = ""
                        }
                    },
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Gönder",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // 3) Banner reklam alanı — player'dan izole.
            AdBanner(modifier = Modifier.fillMaxWidth())
        }
    }
}
