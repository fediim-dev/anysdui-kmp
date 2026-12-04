package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ErrorPart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.TextPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Partial results, `isInBlock` and the continuing entries of the Direct JSON stream. */
class DirectJsonStreamingRecoveryTest {
    @Test
    fun aFailureCarriesTheTextBeforeTheFailingBlock() {
        val failure =
            assertFailsWith<A2uiParseException> {
                streaming().parseChunk("Before ${OPEN}not json$CLOSE")
            }
        assertEquals(listOf(TextPart("Before")), failure.partialResults)
    }

    @Test
    fun aFailureCarriesABlockFinishedInTheSameChunkAndTheTextAfterIt() {
        val message = messageOfLength(80)
        val failure =
            assertFailsWith<A2uiParseException> {
                streaming().parseChunk("$OPEN[$message]$CLOSE Then ${OPEN}not json$CLOSE")
            }
        val parts = failure.partialResults
        assertEquals(2, parts.size)
        assertTrue((parts[0] as A2uiPart).isFinal)
        assertEquals(TextPart("Then"), parts[1])
    }

    @Test
    fun anEarlierChunksPartsAreNotRepeated() {
        val parser = streaming()
        assertEquals(listOf(TextPart("One")), parser.parseChunk("One "))
        val failure =
            assertFailsWith<A2uiParseException> { parser.parseChunk("Two ${OPEN}not json$CLOSE") }
        assertEquals(listOf(TextPart(" Two")), failure.partialResults)
    }

    @Test
    fun aLimitRefusalCarriesTheTextBeforeItAndTheNextCallCarriesNothing() {
        val parser = streaming(limits = AgentLimits(maxBlockChars = 32))
        val failure =
            assertFailsWith<A2uiParseException> {
                parser.parseChunk("t $OPEN" + "x".repeat(40))
            }
        assertEquals(listOf(TextPart("t")), failure.partialResults)
        val later = assertFailsWith<A2uiParseException> { parser.parseChunk("more") }
        assertEquals(emptyList(), later.partialResults)
    }

    @Test
    fun finishingInsideABlockCarriesNoPartialResults() {
        val parser = streaming()
        parser.parseChunk("$OPEN[")
        assertEquals(
            emptyList(),
            assertFailsWith<A2uiParseException> { parser.finishChunks() }.partialResults,
        )
    }

    @Test
    fun isInBlockFollowsTheTags() {
        val parser = streaming()
        assertFalse(parser.isInBlock)
        parser.parseChunk("Text <a2ui-js")
        assertFalse(parser.isInBlock)
        parser.parseChunk("on>")
        assertTrue(parser.isInBlock)
        parser.parseChunk("[")
        assertTrue(parser.isInBlock)
        parser.parseChunk("${messageOfLength(60)}]$CLOSE after")
        assertFalse(parser.isInBlock)
    }

    @Test
    fun anUnwrappedPayloadIsInABlockUntilTheStreamEnds() {
        val parser = streaming()
        parser.parseChunk("[${messageOfLength(60)}]", wrapped = false)
        assertTrue(parser.isInBlock)
        parser.finishChunks()
        assertFalse(parser.isInBlock)
    }

    @Test
    fun aFailedStreamIsNotInABlock() {
        val parser = streaming()
        assertFailsWith<A2uiParseException> { parser.parseChunk("$OPEN not json$CLOSE") }
        assertFalse(parser.isInBlock)
    }

    @Test
    fun continuingReadsPastAnUnreadableBlock() {
        val parser = streaming()
        val parts = parser.parseChunkContinuing("a ${OPEN}not json$CLOSE b")
        assertEquals(3, parts.size)
        assertEquals(ReadPart(TextPart("a")), parts[0])
        assertIs<A2uiParseException>(assertIs<ErrorPart>(parts[1]).error)
        assertEquals(
            emptyList(),
            (parts[1] as ErrorPart).error.let { (it as A2uiParseException).partialResults },
        )
        assertEquals(ReadPart(TextPart("b")), parts[2])
        val good = parser.parseChunkContinuing("$OPEN[${messageOfLength(60)}]$CLOSE")
        assertTrue(((good.single() as ReadPart).part as A2uiPart).isFinal)
    }

    @Test
    fun anErrorPartCarriesAnyThrowable() {
        val error = IllegalStateException("x")
        assertTrue(ErrorPart(error).error === error)
    }

    @Test
    fun aCloseTagInsideAStringDoesNotEndTheRejectedBlock() {
        val parser = streaming()
        val parts = parser.parseChunkContinuing("""$OPEN{"t":"$CLOSE"  not json$CLOSE c""")
        assertEquals(2, parts.size)
        assertIs<ErrorPart>(parts[0])
        assertEquals(ReadPart(TextPart("c")), parts[1])
    }

    @Test
    fun aBlockWithAnOddQuoteNeverResumesAndEndsAsOneErrorPart() {
        val parser = streaming()
        assertEquals(emptyList(), parser.parseChunkContinuing("""$OPEN not "json$CLOSE more"""))
        assertTrue(parser.isInBlock)
        assertIs<ErrorPart>(parser.finishChunksContinuing().single())
    }

    @Test
    fun aLimitStillRefusesTheContinuingParser() {
        val big = streaming(limits = AgentLimits(maxBlockChars = 32))
        assertFailsWith<A2uiParseException> { big.parseChunkContinuing("$OPEN" + "x".repeat(40)) }
        assertFailsWith<A2uiParseException> { big.parseChunkContinuing("more") }

        val message = messageOfLength(60)
        val many = streaming(limits = AgentLimits(maxMessagesPerResponse = 1))
        many.parseChunkContinuing("$OPEN[$message]$CLOSE")
        assertFailsWith<A2uiParseException> { many.parseChunkContinuing("$OPEN[$message]$CLOSE") }
        assertFailsWith<A2uiParseException> { many.parseChunkContinuing("more") }

        // An unreadable block counts as one message, so a flood of them ends at the limit.
        val unreadable = streaming(limits = AgentLimits(maxMessagesPerResponse = 2))
        val twice = unreadable.parseChunkContinuing("$OPEN x$CLOSE$OPEN y$CLOSE")
        assertEquals(2, twice.count { it is ErrorPart })
        assertFailsWith<A2uiParseException> { unreadable.parseChunkContinuing("$OPEN z$CLOSE") }
        assertFailsWith<A2uiParseException> { unreadable.parseChunkContinuing("more") }
    }

    @Test
    fun finishingInsideABlockGivesAnErrorPart() {
        val parser = streaming()
        parser.parseChunkContinuing("$OPEN[")
        val error = assertIs<ErrorPart>(parser.finishChunksContinuing().single())
        assertIs<A2uiParseException>(error.error)
        assertFalse(parser.isInBlock)
    }

    @Test
    fun parseChunkStillThrowsOnTheSameInputs() {
        assertFailsWith<A2uiParseException> { streaming().parseChunk("a ${OPEN}not json$CLOSE b") }
        assertFailsWith<A2uiParseException> {
            streaming().parseChunk("""$OPEN{"t":"$CLOSE"  not json$CLOSE c""")
        }
        val parser = streaming()
        parser.parseChunk("$OPEN not \"json$CLOSE more")
        assertFailsWith<A2uiParseException> { parser.finishChunks() }
    }
}
