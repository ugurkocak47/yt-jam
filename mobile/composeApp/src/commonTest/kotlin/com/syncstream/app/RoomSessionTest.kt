package com.syncstream.app

import com.syncstream.app.model.RoomState
import com.syncstream.app.player.PlayerState
import com.syncstream.app.player.YouTubePlayerController
import com.syncstream.app.sync.RoomSession
import com.syncstream.app.sync.RoomSyncApi
import com.syncstream.app.sync.RoomSyncEvents
import com.syncstream.app.sync.SyncPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class FakeSync : RoomSyncApi {
    val calls = mutableListOf<String>()
    var enqueueResult = true
    override var events: RoomSyncEvents? = null
    override suspend fun connect() { calls += "connect" }
    override suspend fun close() { calls += "close" }
    override suspend fun joinRoom(roomCode: String, username: String): RoomState? {
        calls += "join:$roomCode:$username"
        return RoomState(roomCode = roomCode)
    }
    override suspend fun setVideo(roomCode: String, videoId: String) { calls += "setVideo:$videoId" }
    override suspend fun play(roomCode: String, positionSeconds: Double) { calls += "play:$positionSeconds" }
    override suspend fun pause(roomCode: String, positionSeconds: Double) { calls += "pause:$positionSeconds" }
    override suspend fun seek(roomCode: String, positionSeconds: Double) { calls += "seek:$positionSeconds" }
    override suspend fun reportAdStarted(roomCode: String, positionSeconds: Double) { calls += "adStart:$positionSeconds" }
    override suspend fun reportAdEnded(roomCode: String, positionSeconds: Double) { calls += "adEnd:$positionSeconds" }
    override suspend fun sendChat(roomCode: String, username: String, text: String) { calls += "chat:$text" }
    override suspend fun enqueueVideo(roomCode: String, videoId: String, username: String, priority: Boolean): Boolean {
        calls += "enqueue:$videoId:$priority"
        return enqueueResult
    }
    override suspend fun playNextVideo(roomCode: String) { calls += "playNext" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RoomSessionTest {

    private fun buildSession(
        scope: CoroutineScope,
        sync: FakeSync,
        player: YouTubePlayerController = YouTubePlayerController(),
        nowMs: () -> Long = { 0L },
    ) = RoomSession(
        roomCode = "ABC234",
        username = "ayse",
        player = player,
        sync = sync,
        scope = scope,
        policy = SyncPolicy(seekToleranceSeconds = 1.0, echoWindowMs = 800),
        nowMs = nowMs,
    )

    @Test
    fun startConnectsAndJoins() = runTest {
        val sync = FakeSync()
        val session = buildSession(this, sync)

        session.start()
        advanceUntilIdle()

        assertEquals("connect", sync.calls[0])
        assertEquals("join:ABC234:ayse", sync.calls[1])
    }

    @Test
    fun localPlayIsBroadcast() = runTest {
        val sync = FakeSync()
        var now = 0L
        val session = buildSession(this, sync, nowMs = { now })
        session.start()
        advanceUntilIdle()

        now = 10_000   // snapshot uygulamasının echo penceresi dışına çık
        session.handleLocalStateChange(PlayerState.PLAYING, 12.0)
        advanceUntilIdle()

        assertTrue(sync.calls.contains("play:12.0"), "calls: ${sync.calls}")
    }

    @Test
    fun remoteCommandDoesNotEchoBack() = runTest {
        val sync = FakeSync()
        var now = 0L
        val session = buildSession(this, sync, nowMs = { now })
        session.start()
        advanceUntilIdle()

        // Sunucudan Play geldi → yerel oynatıcı PLAYING'e geçer ve
        // onStateChange tetiklenir; echo penceresi bunu bastırmalı.
        now = 10_000
        session.onPlay(50.0)
        now = 10_200   // pencere içi (800 ms)
        session.handleLocalStateChange(PlayerState.PLAYING, 50.1)
        advanceUntilIdle()

        assertTrue(
            sync.calls.none { it.startsWith("play:") },
            "Uzak komut yankı olarak geri yayınlanmamalı: ${sync.calls}",
        )
    }

    @Test
    fun adStallSendsPauseSyncAdSignal() = runTest {
        val sync = FakeSync()
        val player = YouTubePlayerController()
        var now = 0L
        val session = buildSession(this, sync, player, nowMs = { now })
        session.start()
        advanceUntilIdle()

        // Oynatıcı PLAYING ama içerik zamanı 30.0'da takılı → reklam.
        player.handleMessage("state:1:30.0")
        session.handleTimeUpdate(30.0)                 // referans tick
        now = 2500
        session.handleTimeUpdate(30.0)                 // eşik aşıldı → AdStarted
        advanceUntilIdle()
        assertTrue(sync.calls.contains("adStart:30.0"), "calls: ${sync.calls}")

        // Zaman yeniden akıyor → AdEnded en güncel pozisyonla gönderilir.
        now = 3000
        session.handleTimeUpdate(30.5)
        advanceUntilIdle()
        assertTrue(sync.calls.contains("adEnd:30.5"), "calls: ${sync.calls}")
    }

    @Test
    fun enqueue_reportsServerDecision_andQueueEventsReachUi() = runTest {
        val sync = FakeSync()
        val session = buildSession(this, sync)
        session.start()
        advanceUntilIdle()

        var accepted: Boolean? = null
        session.enqueueVideo("vid1", priority = false) { accepted = it }
        advanceUntilIdle()
        assertEquals(true, accepted)
        assertTrue(sync.calls.contains("enqueue:vid1:false"), "calls: ${sync.calls}")

        // Priority hakkı yok → sunucu reddediyor; UI false görmeli.
        sync.enqueueResult = false
        session.enqueueVideo("vid2", priority = true) { accepted = it }
        advanceUntilIdle()
        assertEquals(false, accepted)

        var queue: List<com.syncstream.app.model.QueueItem>? = null
        session.onQueueChanged = { queue = it }
        session.onQueueUpdated(listOf(com.syncstream.app.model.QueueItem("vid1", "ayse")))
        assertEquals(1, queue?.size)

        session.playNext()
        advanceUntilIdle()
        assertTrue(sync.calls.contains("playNext"), "calls: ${sync.calls}")
    }

    @Test
    fun adWaitSignalsReachUi() = runTest {
        val sync = FakeSync()
        val player = YouTubePlayerController()
        val session = buildSession(this, sync, player)
        session.start()
        advanceUntilIdle()

        var adWait: Boolean? = null
        session.onAdWaitChanged = { adWait = it }

        session.onAdWaitStarted(1)
        assertEquals(true, adWait)

        player.handleMessage("time:10.0")
        session.onAdWaitEnded(45.0)
        assertEquals(false, adWait)
    }
}
