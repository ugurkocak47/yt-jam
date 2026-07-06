package com.syncstream.app

import com.syncstream.app.model.QueueItem
import com.syncstream.app.sync.RoomSyncClient
import com.syncstream.app.sync.SignalRProtocol
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** QueueUpdated / StateSnapshot.queue JSON ayrıştırması (backend camelCase üretir). */
class QueueParsingTest {

    private fun element(json: String) = SignalRProtocol.json.parseToJsonElement(json)

    @Test
    fun parsesQueueItems_withPriorityFlag() {
        val queue = RoomSyncClient.parseQueue(element("""
            [
              {"videoId":"prio1","requestedBy":"mehmet","priority":true,"enqueuedAtUtc":"2026-07-05T12:00:00Z"},
              {"videoId":"vid1","requestedBy":"ayse","priority":false,"enqueuedAtUtc":"2026-07-05T12:01:00Z"}
            ]
        """))

        assertEquals(
            listOf(QueueItem("prio1", "mehmet", priority = true), QueueItem("vid1", "ayse")),
            queue,
        )
    }

    @Test
    fun snapshotQueue_isParsed_andMissingQueueMeansEmpty() {
        val withQueue = RoomSyncClient.parseRoomState(element("""
            {"roomCode":"ABC234","videoId":"v","status":2,"positionSeconds":1.5,
             "members":["ayse"],"queue":[{"videoId":"next","requestedBy":"ayse","priority":false}]}
        """))
        assertEquals(listOf(QueueItem("next", "ayse")), withQueue?.queue)

        // Eski backend / queue alanı yok → boş kuyruk, çökme yok.
        val withoutQueue = RoomSyncClient.parseRoomState(element(
            """{"roomCode":"ABC234","status":0,"positionSeconds":0,"members":[]}"""))
        assertEquals(emptyList(), withoutQueue?.queue)
    }

    @Test
    fun malformedEntries_areSkippedNotFatal() {
        val queue = RoomSyncClient.parseQueue(element("""
            [{"requestedBy":"videoId-eksik"}, {"videoId":"ok","requestedBy":"ayse"}, 42]
        """))

        assertEquals(1, queue.size)
        assertTrue(queue[0].videoId == "ok")
    }
}
