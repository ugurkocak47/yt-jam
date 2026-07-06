package com.syncstream.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.syncstream.app.player.PlayerState
import com.syncstream.app.player.YouTubePlayerController

/**
 * Oynatıcı kontrol satırı: play/pause/+10sn ve video yükleme.
 * Adım 3 doğrulaması: tüm temel fonksiyonlar (play, pause, seek, current_time)
 * programatik olarak controller üzerinden tetiklenir.
 * Adım 4'te bu eylemler SignalR yayınlarına bağlanacak.
 */
@Composable
fun PlayerControls(
    controller: YouTubePlayerController,
    currentTimeSeconds: Double,
    playerState: PlayerState,
    onLoadVideo: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Kuyruğa ekleme; priority=true bir "priority-song" hakkı harcar. */
    onEnqueue: ((videoId: String, priority: Boolean) -> Unit)? = null,
) {
    var videoIdDraft by remember { mutableStateOf("") }

    fun consumeDraft(action: (String) -> Unit) {
        val id = videoIdDraft.trim()
        if (id.isNotEmpty()) {
            action(id)
            videoIdDraft = ""
        }
    }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = { controller.play() }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Oynat")
            }
            IconButton(onClick = { controller.pause() }) {
                Icon(Icons.Filled.Pause, contentDescription = "Duraklat")
            }
            IconButton(onClick = { controller.seekTo(currentTimeSeconds + 10) }) {
                Icon(Icons.Filled.Forward10, contentDescription = "10 sn ileri")
            }
            Text(
                text = formatTime(currentTimeSeconds) + "  ·  " + playerState.name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = videoIdDraft,
                onValueChange = { videoIdDraft = it },
                label = { Text("YouTube video ID") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { consumeDraft(onLoadVideo) },   // odaya yayınlanır (SetVideo)
            ) { Text("Yükle") }
        }
        if (onEnqueue != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { consumeDraft { onEnqueue(it, false) } },
                ) { Text("Sıraya Ekle") }
                TextButton(
                    onClick = { consumeDraft { onEnqueue(it, true) } },
                ) { Text("★ Öncelikli (1 hak)") }
            }
        }
    }
}

private fun formatTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "$m:${s.toString().padStart(2, '0')}"
}
