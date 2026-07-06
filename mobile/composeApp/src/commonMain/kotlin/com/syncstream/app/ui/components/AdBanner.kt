package com.syncstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Görsel banner reklam alanı (sesli reklam YOK).
 *
 * İzolasyon garantisi: reklam rotasyonunun durumu (`adIndex`) yalnızca bu
 * composable'ın içinde yaşar. Her yenilenmede sadece bu alt ağaç recompose
 * olur; kardeş bileşenler — özellikle WebView tabanlı YouTube player
 * (AndroidView/UIKitView `factory` ile bir kez yaratılır) — etkilenmez ve
 * re-render OLMAZ. Adım 5'te gerçek reklam SDK görünümü bu kutuya,
 * aynı izolasyon sözleşmesiyle yerleştirilir.
 */
@Composable
fun AdBanner(
    modifier: Modifier = Modifier,
    rotationMs: Long = 8_000,
) {
    // Placeholder kampanyalar — gerçek SDK entegrasyonuna kadar döngüde gösterilir.
    val campaigns = remember {
        listOf(
            "Reklam alanı (görsel banner)",
            "SyncStream Premium yakında",
            "Arkadaşını davet et, coin kazan",
        )
    }
    var adIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(rotationMs) {
        while (true) {
            delay(rotationMs)
            adIndex = (adIndex + 1) % campaigns.size   // yalnızca AdBanner recompose olur
        }
    }

    Box(
        modifier = modifier
            .height(60.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            campaigns[adIndex],
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
