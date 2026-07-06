package com.syncstream.app.player

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

private class AndroidPlayerDriver(private val webView: WebView) : PlayerDriver {
    private fun js(script: String) {
        webView.post { webView.evaluateJavascript(script, null) }
    }

    override fun loadVideo(videoId: String, startSeconds: Double) =
        js("jsLoadVideo('${videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}', $startSeconds)")

    override fun play() = js("jsPlay()")
    override fun pause() = js("jsPause()")
    override fun seekTo(seconds: Double) = js("jsSeekTo($seconds)")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun YouTubePlayer(controller: YouTubePlayerController, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                // Senkronize başlatma için kullanıcı jesti beklenmemeli.
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = WebViewClient()

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun postMessage(message: String) {
                            // WebView thread'inden UI thread'ine geç.
                            post { controller.handleMessage(message) }
                        }
                    },
                    "AndroidBridge",
                )

                controller.attachDriver(AndroidPlayerDriver(this))

                // IFrame API'nin çalışması için YouTube origin'i baz alınır;
                // içerik indirilmez, yalnızca resmî embed yüklenir.
                loadDataWithBaseURL(
                    "https://www.youtube.com",
                    YOUTUBE_PLAYER_HTML,
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        },
    )

    DisposableEffect(controller) {
        onDispose { controller.detachDriver() }
    }
}
