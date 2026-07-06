package com.syncstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.syncstream.app.model.QueueItem

/**
 * Kompakt kuyruk şeridi: sıradaki parça + kalan sayısı + "Geç" düğmesi.
 * Kuyruk boşken hiç render edilmez (yer kaplamaz).
 */
@Composable
fun QueueStrip(
    queue: List<QueueItem>,
    onPlayNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val next = queue.firstOrNull() ?: return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildString {
                if (next.priority) append("★ ")
                append("Sıradaki: ${next.videoId} · ${next.requestedBy}")
                if (queue.size > 1) append("  (+${queue.size - 1})")
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (next.priority) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onPlayNext) { Text("Geç ▶") }
    }
}
