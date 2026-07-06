package com.syncstream.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSURL
import platform.WebKit.WKAudiovisualMediaTypeNone
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.darwin.NSObject

private class IosPlayerDriver(private val webView: WKWebView) : PlayerDriver {
    private fun js(script: String) = webView.evaluateJavaScript(script, null)

    override fun loadVideo(videoId: String, startSeconds: Double) =
        js("jsLoadVideo('${videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}', $startSeconds)")

    override fun play() = js("jsPlay()")
    override fun pause() = js("jsPause()")
    override fun seekTo(seconds: Double) = js("jsSeekTo($seconds)")
}

private class PlayerMessageHandler(
    private val controller: YouTubePlayerController,
) : NSObject(), WKScriptMessageHandlerProtocol {
    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        (didReceiveScriptMessage.body as? String)?.let(controller::handleMessage)
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun YouTubePlayer(controller: YouTubePlayerController, modifier: Modifier) {
    UIKitView(
        modifier = modifier,
        factory = {
            val configuration = WKWebViewConfiguration().apply {
                allowsInlineMediaPlayback = true
                // Senkronize başlatma için kullanıcı jesti beklenmemeli.
                mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone
                userContentController.addScriptMessageHandler(
                    PlayerMessageHandler(controller),
                    name = "player",
                )
            }
            WKWebView(frame = CGRectZero.readValue(), configuration = configuration).apply {
                controller.attachDriver(IosPlayerDriver(this))
                loadHTMLString(
                    YOUTUBE_PLAYER_HTML,
                    baseURL = NSURL(string = "https://www.youtube.com"),
                )
            }
        },
    )

    DisposableEffect(controller) {
        onDispose { controller.detachDriver() }
    }
}
