package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.DeleteSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DirectJsonStreamingTextTest {
    private val final = A2uiPart(listOf(DeleteSurface("s1")))

    @Test
    fun streams() {
        assertTrue(streaming().supportsStreaming)
    }

    @Test
    fun textIsReturnedAsItArrives() {
        assertEquals(
            listOf(listOf(TextPart("Here is the sur")), listOf(TextPart("face."))),
            streaming().feed("Here is the sur", "face."),
        )
    }

    @Test
    fun whitespaceIsHeldAndComesWithWhatFollows() {
        assertEquals(
            listOf(listOf(TextPart("Hello")), listOf(TextPart(" world"))),
            streaming().feed("Hello ", "world"),
        )
        assertEquals(
            listOf(emptyList(), listOf(TextPart("lead"))),
            streaming().feed(" \n", " lead"),
        )
    }

    @Test
    fun whitespaceAroundABlockIsDropped() {
        val parts = streaming().feed("Hi \n", "$OPEN[$DELETE_S1]$CLOSE", " \n after ")
        assertEquals(
            listOf(listOf(TextPart("Hi")), listOf(final), listOf(TextPart("after"))),
            parts,
        )
    }

    @Test
    fun anAngleBracketThatOpensNoTagIsReleasedByTheNextCharacter() {
        assertEquals(
            listOf(listOf(TextPart("a")), listOf(TextPart(" < b"))),
            streaming().feed("a <", " b"),
        )
    }

    @Test
    fun aSplitOpeningTagNeverLeaksIntoText() {
        val response = "Hi $OPEN[$DELETE_S1]$CLOSE"
        for (cut in 1 until response.length) {
            val parts =
                streaming().feed(response.substring(0, cut), response.substring(cut)).flatten()
            assertFalse(parts.any { it is TextPart && '<' in it.text }, "cut at $cut: $parts")
            assertEquals(listOf("Hi", listOf(DeleteSurface("s1"))), outcome(parts), "cut at $cut")
        }
    }

    @Test
    fun proseThatMentionsTheTagIsReleasedOnceItsRunIsDecided() {
        val parts = streaming().feed("The <a2ui-json tag is", " used when x > 3.")
        assertEquals(
            listOf(
                listOf(TextPart("The")),
                listOf(TextPart(" <a2ui-json tag is used when x > 3.")),
            ),
            parts,
        )
    }

    @Test
    fun aClosingTagInsideAStringSplitAcrossChunksDoesNotEndTheBlock() {
        val block = """[{"version":"1.0","deleteSurface":{"surfaceId":"a</a2ui-json>b"}}]"""
        val parts =
            streaming()
                .feed(
                    "$OPEN[{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"a</a2ui",
                    "-json>b\"}}]",
                    CLOSE,
                )
        assertEquals(
            listOf(
                emptyList(),
                // The message closes in the second call; the closing tag adds nothing.
                listOf(A2uiPart(listOf(DeleteSurface("a</a2ui-json>b")))),
                emptyList(),
            ),
            parts,
        )
        assertEquals(
            listOf(A2uiPart(listOf(DeleteSurface("a</a2ui-json>b")))),
            streaming().parseResponse("$OPEN$block$CLOSE"),
        )
    }

    @Test
    fun twoBlocksKeepTheTextBetweenThem() {
        val parts = streaming().feed("$OPEN[$DELETE_S1]$CLOSE and then", " $OPEN[$DELETE_S1]$CLOSE")
        assertEquals(listOf(listOf(final, TextPart("and then")), listOf(final)), parts)
    }

    @Test
    fun anUnwrappedStreamIsOnePayload() {
        assertEquals(
            listOf(emptyList(), emptyList(), listOf(final)),
            streaming().feed("[", DELETE_S1, "]", wrapped = false),
        )
        val fenced = streaming().feed("```json\n[", "$DELETE_S1]", "\n``", "`\n", wrapped = false)
        assertEquals(listOf(emptyList(), listOf(final), emptyList(), emptyList()), fenced)
    }

    @Test
    fun textAfterAnUnwrappedPayloadIsRefusedInTheSameCallOrALaterOne() {
        assertFailsWith<A2uiParseException> {
            streaming().parseChunk("[$DELETE_S1] x", wrapped = false)
        }
        val parser = streaming()
        assertEquals(listOf(final), parser.parseChunk("[$DELETE_S1]", wrapped = false))
        assertFailsWith<A2uiParseException> { parser.parseChunk(" x", wrapped = false) }
        // The stream has failed; the parser itself has not passed a limit.
        assertFailsWith<A2uiParseException> { parser.parseChunk(" ", wrapped = false) }
        assertEquals(1, parser.compile(DELETE_S1).size)
    }

    @Test
    fun anUnwrappedStreamRefusesWhatParseResponseRefuses() {
        for (response in
            listOf(
                "]",
                "[$DELETE_S1]\n```",
                "```json\n[$DELETE_S1]\n````",
                "```json\n[$DELETE_S1]\n`` `",
            )) {
            assertFailsWith<A2uiParseException>(response) {
                streaming().parseResponse(response, wrapped = false)
            }
            assertFailsWith<A2uiParseException>(response) {
                streaming().parseChunk(response, wrapped = false)
            }
        }
    }

    @Test
    fun aBlockLosesOneFenceInAStreamAndInParseResponse() {
        val twice = "$OPEN```json\n```json\n[$DELETE_S1]$CLOSE"
        assertFailsWith<A2uiParseException> { streaming().parseResponse(twice) }
        assertFailsWith<A2uiParseException> { streaming().parseChunk(twice) }
    }

    @Test
    fun aStreamCannotChangeBetweenWrappedAndUnwrapped() {
        val parser = streaming()
        parser.parseChunk("a")
        assertFailsWith<A2uiParseException> { parser.parseChunk("b", wrapped = false) }
        assertFailsWith<A2uiParseException> { parser.parseChunk("c") }
    }

    @Test
    fun aBlockThatFailsAtItsCloseFailsTheStream() {
        val parser = streaming()
        assertFailsWith<A2uiParseException> {
            parser.parseChunk("${OPEN}here is your surface$CLOSE")
        }
        assertFailsWith<A2uiParseException> { parser.parseChunk("more") }
    }

    @Test
    fun aBlockWithAnOddNumberOfQuotesNeverClosesAsParseResponseSaysToo() {
        val response = "$OPEN[{\"a\": \"x}]$CLOSE"
        assertEquals(listOf(emptyList()), streaming(setOf("a")).feed(response))
        assertFailsWith<A2uiParseException> { streaming().parseResponse(response) }
    }

    @Test
    fun aQuoteOnAFenceLineEndsTheBlockWhereParseResponseEndsIt() {
        val odd = "$OPEN```js\"on\n[$DELETE_S1]$CLOSE"
        assertEquals(listOf(emptyList()), streaming(setOf("surfaceId")).feed(odd))
        assertFailsWith<A2uiParseException> { streaming().parseResponse(odd) }
        val even = "$OPEN```j\"s\"on\n[$DELETE_S1]$CLOSE"
        assertEquals(
            streaming().parseResponse(even),
            streaming(setOf("surfaceId")).feed(even).flatten(),
        )
    }

    @Test
    fun aFencedBlockIsHealed() {
        val parts =
            streaming(setOf("value")).feed("$OPEN\n```json\n[" + dataModel("\"Hel").dropLast(2))
        assertEquals(
            listOf(listOf(A2uiPart(streaming().compile(dataModel("\"Hel\"")), isFinal = false))),
            parts,
        )
    }

    @Test
    fun aTrailingBacktickIsHeldUntilTheStreamEnds() {
        val parser = streaming()
        assertEquals(listOf(TextPart("Run `ls")), parser.parseChunk("Run `ls`"))
        assertEquals(listOf(TextPart("`")), parser.finishChunks())
    }

    @Test
    fun aBacktickRunBeforeAnOpenTagOrAtTheEndIsDropped() {
        assertEquals(
            listOf(emptyList(), listOf(final)),
            streaming().feed("`", "$OPEN[$DELETE_S1]$CLOSE"),
        )
        val afterBlock = streaming()
        assertEquals(listOf(final), afterBlock.parseChunk("$OPEN[$DELETE_S1]$CLOSE\n```"))
        assertEquals(emptyList(), afterBlock.finishChunks())
        assertEquals(
            listOf(emptyList(), listOf(final)),
            streaming().feed("``", "`\n$OPEN[$DELETE_S1]$CLOSE"),
        )
    }

    @Test
    fun aBacktickBeforeATagStartThatIsNotATagIsKeptInOrder() {
        assertEquals(
            listOf(listOf(TextPart("Write")), listOf(TextPart(" `<a>` tags"))),
            streaming().feed("Write `<a", ">` tags"),
        )
    }

    @Test
    fun aStreamWithoutAnOpeningTagStaysText() {
        val response = "[$DELETE_S1]$CLOSE"
        assertEquals(listOf(TextPart(response)), streaming().parseChunk(response))
    }

    @Test
    fun manyOneBacktickChunksAreCountedNotCopied() {
        val parser = streaming()
        repeat(100_000) { assertEquals(emptyList(), parser.parseChunk("`")) }
        assertEquals(0L, parser.streamCopiedChars)
        assertEquals(emptyList(), parser.finishChunks())
    }
}
