package com.syncstream.app

import com.syncstream.app.sync.SignalRProtocol
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignalRProtocolTest {

    private val rs = SignalRProtocol.RECORD_SEPARATOR

    @Test
    fun handshakeIsTerminatedByRecordSeparator() {
        val handshake = SignalRProtocol.encodeHandshake()
        assertTrue(handshake.endsWith(rs))
        assertEquals("""{"protocol":"json","version":1}""", handshake.dropLast(1))
    }

    @Test
    fun splitRecordsSeparatesCompleteAndPartial() {
        val buffer = "{\"type\":6}$rs{\"type\":1,\"target\":\"Play\"}$rs{\"par"
        val (records, rest) = SignalRProtocol.splitRecords(buffer)
        assertEquals(2, records.size)
        assertEquals("{\"par", rest)
    }

    @Test
    fun splitRecordsWithNoSeparatorKeepsBuffer() {
        val (records, rest) = SignalRProtocol.splitRecords("{\"type\":")
        assertTrue(records.isEmpty())
        assertEquals("{\"type\":", rest)
    }

    @Test
    fun parseInvocationExtractsTargetAndArguments() {
        val message = SignalRProtocol.parseMessage(
            """{"type":1,"target":"SeekTo","arguments":[42.5]}"""
        )
        assertIs<SignalRProtocol.Message.Invocation>(message)
        assertEquals("SeekTo", message.target)
        assertEquals("42.5", message.arguments.single().jsonPrimitive.content)
    }

    @Test
    fun parseCompletionWithResultAndError() {
        val ok = SignalRProtocol.parseMessage(
            """{"type":3,"invocationId":"7","result":{"roomCode":"ABC234"}}"""
        )
        assertIs<SignalRProtocol.Message.Completion>(ok)
        assertEquals("7", ok.invocationId)
        assertNull(ok.error)

        val fail = SignalRProtocol.parseMessage(
            """{"type":3,"invocationId":"8","error":"boom"}"""
        )
        assertIs<SignalRProtocol.Message.Completion>(fail)
        assertEquals("boom", fail.error)
    }

    @Test
    fun parsePingAndClose() {
        assertIs<SignalRProtocol.Message.Ping>(SignalRProtocol.parseMessage("""{"type":6}"""))
        val close = SignalRProtocol.parseMessage("""{"type":7,"error":"bye"}""")
        assertIs<SignalRProtocol.Message.Close>(close)
        assertEquals("bye", close.error)
    }

    @Test
    fun encodeInvocationRoundTrips() {
        val encoded = SignalRProtocol.encodeInvocation(
            "Play",
            listOf(SignalRProtocol.arg("ABC234"), SignalRProtocol.arg(12.5)),
            invocationId = "3",
        )
        assertTrue(encoded.endsWith(rs))
        val parsed = SignalRProtocol.parseMessage(encoded.dropLast(1))
        assertIs<SignalRProtocol.Message.Invocation>(parsed)
        assertEquals("Play", parsed.target)
        assertEquals("3", parsed.invocationId)
        assertEquals(2, parsed.arguments.size)
    }

    @Test
    fun handshakeResponseParsing() {
        assertNull(SignalRProtocol.parseHandshakeResponse("{}"))
        assertEquals(
            "unsupported",
            SignalRProtocol.parseHandshakeResponse("""{"error":"unsupported"}"""),
        )
    }
}
