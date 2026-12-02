package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.TextPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** `finishChunks`: what a stream still holds when the response ends. */
class DirectJsonStreamingEndTest {
    @Test
    fun aHeldTagStartComesBackAsTextWithTheWhitespaceInFrontOfIt() {
        val parser = streaming()
        assertEquals(listOf(listOf(TextPart("bye"))), parser.feed("bye  <a2ui-js"))
        assertEquals(listOf(TextPart("  <a2ui-js")), parser.finishChunks())
    }

    @Test
    fun nothingHeldNothingReturned() {
        assertEquals(emptyList(), streaming().finishChunks())
        val parser = streaming()
        parser.feed("text $OPEN[$DELETE_S1]$CLOSE  ")
        assertEquals(emptyList(), parser.finishChunks())
    }

    @Test
    fun aResponseThatEndsInsideABlockIsRefused() {
        val open = streaming()
        open.feed("$OPEN[$DELETE_S1")
        assertFailsWith<A2uiParseException> { open.finishChunks() }
        val closing = streaming()
        closing.feed("$OPEN[$DELETE_S1]</a2ui-")
        assertFailsWith<A2uiParseException> { closing.finishChunks() }
    }

    @Test
    fun anUnwrappedPayloadMustHaveClosedAndItsFenceToo() {
        val cut = streaming()
        cut.feed("[$DELETE_S1", wrapped = false)
        assertFailsWith<A2uiParseException> { cut.finishChunks() }

        val fence = "`".repeat(3)
        val halfFence = streaming()
        halfFence.feed("${fence}json\n[$DELETE_S1]\n``", wrapped = false)
        assertFailsWith<A2uiParseException> { halfFence.finishChunks() }

        val whole = streaming()
        whole.feed("${fence}json\n[$DELETE_S1]\n$fence", wrapped = false)
        assertEquals(emptyList(), whole.finishChunks())
    }

    @Test
    fun afterTheEndNothingIsRead() {
        val parser = streaming()
        parser.finishChunks()
        assertFailsWith<A2uiParseException> { parser.parseChunk("more") }
        assertFailsWith<A2uiParseException> { parser.finishChunks() }
    }

    @Test
    fun aParserThatFailedRefusesTheEndToo() {
        val parser = streaming()
        assertFailsWith<A2uiParseException> { parser.parseChunk("$OPEN[{$CLOSE") }
        assertFailsWith<A2uiParseException> { parser.finishChunks() }
    }
}
