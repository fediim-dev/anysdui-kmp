package dev.fediim.anysdui.a2a

import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class A2aSseReaderTest {

    private fun reader(text: String, maxEvent: Int = 1024, maxLine: Int = 1024) =
        reader(text.encodeToByteArray(), maxEvent, maxLine)

    private fun reader(bytes: ByteArray, maxEvent: Int = 1024, maxLine: Int = 1024) =
        A2aSseReader(ByteReadChannel(bytes), maxEvent, maxLine, idleTimeoutMs = 5_000)

    private fun all(reader: A2aSseReader): List<String> = runBlocking {
        buildList { while (true) add(reader.next() ?: break) }
    }

    @Test
    fun lfCrlfAndBareCrEndLinesAndBlankLinesDispatch() {
        assertEquals(listOf("a", "b", "c"), all(reader("data: a\r\n\r\ndata: b\n\ndata: c\r\r")))
    }

    @Test
    fun multiLineDataJoinsWithNewline() {
        assertEquals(listOf("x\ny"), all(reader("data: x\ndata: y\n\n")))
    }

    @Test
    fun commentsAndOtherFieldsAreIgnoredAndOneLeadingSpaceIsStripped() {
        assertEquals(
            listOf("z", " two"),
            all(reader(": keep-alive\nevent: update\nid: 7\nretry: 10\ndata:z\n\ndata:  two\n\n")),
        )
    }

    @Test
    fun leadingBomIsSkipped() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(listOf("a"), all(reader(utf8Bom + "data: a\n\n".encodeToByteArray())))
    }

    @Test
    fun unterminatedFinalEventIsDropped() {
        assertEquals(listOf("a"), all(reader("data: a\n\ndata: b\n")))
        assertEquals(listOf("a"), all(reader("data: a\n\ndata: b")))
    }

    @Test
    fun eventCapCountsUtf8BytesAndJoiningNewlines() {
        assertEquals(listOf("0123456789"), all(reader("data: 0123456789\n\n", maxEvent = 10)))
        assertEquals(
            listOf("01234\n5678"),
            all(reader("data: 01234\ndata: 5678\n\n", maxEvent = 10)),
        )
        assertEquals(
            listOf("é".repeat(5)),
            all(reader("data: ${"é".repeat(5)}\n\n", maxEvent = 10)),
        )
        for (over in
            listOf(
                "data: 0123456789A\n\n",
                "data: 01234\ndata: 56789\n\n",
                "data: ${"é".repeat(5)}x\n\n",
            )) {
            val error = assertFailsWith<A2aException> { all(reader(over, maxEvent = 10)) }
            assertEquals(A2aErrorKind.TOO_LARGE, error.error.kind, over)
        }
    }

    @Test
    fun lineCapIsEnforcedWhileReading() {
        // "data: 0123456789" is 16 bytes.
        assertEquals(listOf("0123456789"), all(reader("data: 0123456789\n\n", maxLine = 16)))
        val error =
            assertFailsWith<A2aException> { all(reader("data: 0123456789A\n\n", maxLine = 16)) }
        assertEquals(A2aErrorKind.TOO_LARGE, error.error.kind)
    }

    @Test
    fun silenceLongerThanTheIdleTimeoutFails() {
        val silent = A2aSseReader(ByteChannel(), 1024, 1024, idleTimeoutMs = 50)
        val error = assertFailsWith<A2aException> { runBlocking { silent.next() } }
        assertEquals(A2aErrorKind.TIMEOUT, error.error.kind)
    }

    @Test
    fun endOfStreamReturnsNull() {
        assertNull(runBlocking { reader("").next() })
    }
}
