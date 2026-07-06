package com.syncstream.app.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Resmî YouTube IFrame Player'ı gösteren platform spesifik bileşen.
 * Android: WebView + JavascriptInterface, iOS: WKWebView + messageHandler.
 * Player HER ZAMAN görünür — ToS gereği gizlenemez.
 */
@Composable
expect fun YouTubePlayer(controller: YouTubePlayerController, modifier: Modifier)
