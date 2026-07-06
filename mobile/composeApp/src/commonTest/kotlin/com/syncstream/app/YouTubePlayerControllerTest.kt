package com.syncstream.app

import com.syncstream.app.player.PlayerDriver
import com.syncstream.app.player.PlayerState
import com.syncstream.app.player.YouTubePlayerController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class RecordingDriver : PlayerDriver {
    val calls = mutableListOf<String>()
    override fun loadVideo(videoId: String, startSeconds: Double) { calls += "load:$videoId:$startSeconds" }
    override fun play() { calls += "play" }
    override fun pause() { calls += "pause" }
    override fun seekTo(seconds: Double) { calls += "seek:$seconds" }
}

class YouTubePlayerControllerTest {

    @Test
    fun readyMessageFlushesPendingLoad() {
        val controller = YouTubePlayerController()
        val driver = RecordingDriver()

        controller.loadVideo("dQw4w9WgXcQ", 42.0)   // driver yokken istenen video
        controller.attachDriver(driver)
        assertTrue(driver.calls.isEmpty())           // henüz ready değil

        controller.handleMessage("ready")

        assertTrue(controller.isReady)
        assertEquals(listOf("load:dQw4w9WgXcQ:42.0"), driver.calls)
    }

    @Test
    fun stateMessageUpdatesStateAndPosition() {
        val controller = YouTubePlayerController()
        var received: Pair<PlayerState, Double>? = null
        controller.onStateChange = { state, pos -> received = state to pos }

        controller.handleMessage("state:1:12.5")

        assertEquals(PlayerState.PLAYING, controller.currentState)
        assertEquals(12.5, controller.currentTimeSeconds)
        assertEquals(PlayerState.PLAYING to 12.5, received)
    }

    @Test
    fun timeMessageUpdatesCurrentTime() {
        val controller = YouTubePlayerController()
        controller.handleMessage("time:99.25")
        assertEquals(99.25, controller.currentTimeSeconds)
    }

    @Test
    fun malformedMessagesAreIgnored() {
        val controller = YouTubePlayerController()
        controller.handleMessage("state:abc")
        controller.handleMessage("time:xyz")
        controller.handleMessage("garbage")
        assertEquals(PlayerState.UNSTARTED, controller.currentState)
        assertEquals(0.0, controller.currentTimeSeconds)
    }

    @Test
    fun commandsAreForwardedToDriver() {
        val controller = YouTubePlayerController()
        val driver = RecordingDriver()
        controller.attachDriver(driver)
        controller.handleMessage("ready")

        controller.play()
        controller.pause()
        controller.seekTo(33.0)

        assertEquals(listOf("play", "pause", "seek:33.0"), driver.calls)
    }
}
