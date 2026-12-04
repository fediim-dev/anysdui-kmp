package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.StreamPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.UpdateComponents
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A message is returned in the call where it closes, not when its block does (#1603 part 3). */
class DirectJsonStreamingMessagesTest {
    private val d = streaming().compile(DELETE_S1)

    @Test
    fun aMessageComesInTheCallWhereItClosesAndTheCloseAddsNothing() {
        assertEquals(
            listOf(listOf(A2uiPart(d)), emptyList()),
            streaming().feed("$OPEN[$DELETE_S1,", "]$CLOSE"),
        )
    }

    @Test
    fun messagesClosingInOneCallComeAsOnePart() {
        assertEquals(
            listOf(listOf(A2uiPart(d + d)), emptyList()),
            streaming().feed("$OPEN[$DELETE_S1,$DELETE_S1,", "]$CLOSE"),
        )
    }

    @Test
    fun anEmptyBlockIsAnEmptyPart() {
        assertEquals(
            listOf(listOf(A2uiPart(emptyList<A2uiMessage>()))),
            streaming().feed("$OPEN[]$CLOSE"),
        )
    }

    @Test
    fun aBlockThatArrivesWholeComesAtItsClosingTag() {
        assertEquals(
            listOf(listOf(A2uiPart(d + d))),
            streaming().feed("$OPEN[$DELETE_S1,$DELETE_S1]$CLOSE"),
        )
    }

    @Test
    fun aTopLevelObjectIsReturnedAtItsOwnClose() {
        assertEquals(
            listOf(emptyList(), listOf(A2uiPart(d)), emptyList()),
            streaming().feed("$OPEN${DELETE_S1.dropLast(1)}", "}", CLOSE),
        )
    }

    @Test
    fun aBlockOpenedWithABacktickComesAtItsClosingTag() {
        assertEquals(
            listOf(emptyList(), emptyList(), listOf(A2uiPart(d + d))),
            streaming().feed("$OPEN`[$DELETE_S1,\n", DELETE_S1, "]`$CLOSE"),
        )
    }

    @Test
    fun aFencedBlockComesAtItsClosingTag() {
        assertEquals(
            listOf(emptyList(), emptyList(), listOf(A2uiPart(d + d))),
            streaming().feed("$OPEN```\n[$DELETE_S1,", DELETE_S1, "]\n```$CLOSE"),
        )
    }

    @Test
    fun nothingIsReturnedPastAnElementThatIsNotLegal() {
        assertEquals(emptyList(), streaming().parseChunk("$OPEN[5, $DELETE_S1,"))
        assertEquals(
            listOf(A2uiPart(d)),
            streaming().parseChunk("$OPEN[$DELETE_S1 $DELETE_S1,"),
        )
        assertEquals(emptyList(), streaming().parseChunk("$OPEN[$DELETE_S1,,$DELETE_S1,").drop(1))
    }

    @Test
    fun aListElementAtTheDepthLimitIsNotReturnedAndTheCloseRefuses() {
        val limits = AgentLimits(maxJsonDepth = 3)
        val message = dataModel("{}")
        // Alone it fits, so it is returned; in a list it is one level deeper than allowed.
        assertEquals(1, streaming(limits = limits).parseChunk("$OPEN$message").size)
        val parser = streaming(limits = limits)
        assertEquals(emptyList(), parser.parseChunk("$OPEN[$message,"))
        assertFailsWith<A2uiParseException> { parser.parseChunk("]$CLOSE") }
    }

    @Test
    fun anElementThatDoesNotDecodeReturnsNothingAndTheCloseThrowsWithTheEarlierPartsOnly() {
        val parser = streaming()
        assertEquals(emptyList(), parser.parseChunk("$OPEN[{version:1},"))
        assertFailsWith<A2uiParseException> { parser.parseChunk("]$CLOSE") }
        val failure =
            assertFailsWith<A2uiParseException> {
                streaming().parseChunk("hi $OPEN[$DELETE_S1,{version:1}]$CLOSE")
            }
        // The message that closed in the failing call is neither returned nor in the partials.
        assertEquals(listOf(TextPart("hi")), failure.partialResults)
    }

    @Test
    fun theMessageLimitCountsEachMessageOnce() {
        val parser = streaming(limits = AgentLimits(maxMessagesPerResponse = 2))
        assertEquals(listOf(A2uiPart(d)), parser.parseChunk("$OPEN[$DELETE_S1,"))
        assertEquals(listOf(A2uiPart(d)), parser.parseChunk("$DELETE_S1]$CLOSE"))
        assertFailsWith<A2uiParseException> { parser.parseChunk("$OPEN[$DELETE_S1,") }
    }

    @Test
    fun textInsideAValueNeverEndsAMessage() {
        val value = "\"x}],\\\"y\""
        val message = dataModel(value)
        val expected = A2uiPart(streaming().compile(message))
        for (block in listOf(message, "[$message]")) {
            val parts =
                (OPEN + block + CLOSE)
                    .map { it.toString() }
                    .let { streaming().feed(*it.toTypedArray()) }
            assertEquals(
                listOf<Any>(expected),
                outcome(parts.flatten()).map { A2uiPart(it as List<A2uiMessage>) },
            )
            assertEquals(1, parts.flatten().size)
        }
    }

    @Test
    fun theComponentCheckSeesExactlyTheComponentsClosedSoFar() {
        val tricky = "\"x}],\\\"y\""
        val padded = "\"" + "p".repeat(5_000) + "\""
        fun component(id: String, text: String) = """{"id":"$id","component":"Text","text":$text}"""
        val block =
            """[{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[""" +
                component("c1", tricky) +
                "," +
                component("c2", padded) +
                "," +
                component("c3", tricky) +
                "]}}]"
        val seen = ArrayList<List<String>>()
        val parser = streaming()
        val judge = BlockJudge { messages, kind ->
            if (kind == JudgeKind.CLOSED_COMPONENTS) {
                seen +=
                    (messages.single() as UpdateComponents).components.map { it["id"].toString() }
            }
            null
        }
        val parts = ArrayList<StreamPart>()
        for (char in OPEN + block + CLOSE) parts.addAll(
            parser.parseChunkJudged(char.toString(), judge)
        )
        assertEquals(listOf(listOf("\"c1\""), listOf("\"c1\"", "\"c2\"")), seen)
        // The message itself comes once, whole, as it closes.
        val messages = parts.filterIsInstance<ReadPart>().map { it.part }
        assertEquals(1, messages.size)
    }
}
