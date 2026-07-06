package com.syncstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.syncstream.app.player.YouTubePlayer
import com.syncstream.app.player.YouTubePlayerController

/**
 * YouTube Mini Player alanı. 16:9 oranında ve HER ZAMAN görünür —
 * YouTube ToS gereği player gizlenemez (display:none yasak).
 * İçerik indirilmez; yalnızca resmî IFrame Player embed edilir.
 */
@Composable
fun MiniPlayerArea(controller: YouTubePlayerController, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Oynatıcı yükleniyor…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        YouTubePlayer(controller = controller, modifier = Modifier.fillMaxSize())
    }
}
