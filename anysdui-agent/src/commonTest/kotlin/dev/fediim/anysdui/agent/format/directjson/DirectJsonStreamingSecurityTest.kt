package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** RFC-0008 §10.2 rows 1, 2 and 5 for a streamed response. */
class DirectJsonStreamingSecurityTest {
    private fun refused(block: () -> Unit) {
        assertFailsWith<A2uiParseException> { block() }
    }

    private fun assertRefusesEverything(parser: DirectJsonParser) {
        refused { parser.parseChunk("x") }
        refused { parser.hasFormatContent("x") }
        refused { parser.wrap(emptyList()) }
        refused { parser.unwrap("x") }
        refused { parser.compile(DELETE_S1) }
        refused { parser.decompile(emptyList()) }
        refused { parser.parseResponse("x") }
    }

    // --- row 1

    @Test
    fun anUnterminatedBlockIsRefusedAtTheBlockLimit() {
        val limits = AgentLimits(maxBlockChars = 100)
        // Exactly at the bound, with the closing tag split: the matched part of the tag is not
        // block text.
        val accepted =
            streaming(limits = limits).feed(OPEN + messageOfLength(100), "</a2ui", "-json>")
        // The message is returned in the call where it closes; the closing tag adds nothing.
        assertEquals(1, accepted.first().size)
        assertEquals(emptyList(), accepted.last())
        val parser = streaming(limits = limits)
        parser.feed(OPEN, messageOfLength(100).dropLast(1))
        parser.parseChunk("}")
        refused { parser.parseChunk("}") }
        assertRefusesEverything(parser)
    }

    @Test
    fun anEndlessRunOfSmallBlocksIsRefusedAtTheMessageLimit() {
        val limits = AgentLimits(maxMessagesPerResponse = 3)
        val block = "$OPEN[$DELETE_S1]$CLOSE"
        val parser = streaming(limits = limits)
        repeat(3) { assertEquals(1, parser.parseChunk(block).size) }
        refused { parser.parseChunk(block) }
        assertRefusesEverything(parser)
    }

    @Test
    fun anEndlessRunOfSmallBlocksIsRefusedAtTheResponseLimit() {
        val block = "$OPEN[$DELETE_S1]$CLOSE"
        val limits =
            AgentLimits(maxResponseChars = 2 * block.length, maxMessagesPerResponse = 1_000)
        val parser = streaming(limits = limits)
        repeat(2) { assertEquals(1, parser.parseChunk(block).size) }
        refused { parser.parseChunk(" ") }
        assertRefusesEverything(parser)
    }

    @Test
    fun theResponseTotalIsSharedWithParseResponse() {
        val block = "$OPEN[$DELETE_S1]$CLOSE"
        val limits = AgentLimits(maxResponseChars = 2 * block.length)
        val both = streaming(limits = limits)
        both.parseResponse(block)
        assertEquals(1, both.parseChunk(block).size)
        val chunkLast = streaming(limits = limits)
        chunkLast.parseResponse(block)
        refused { chunkLast.parseChunk("$block ") }
        assertRefusesEverything(chunkLast)
        val responseLast = streaming(limits = limits)
        responseLast.parseChunk("$block ")
        refused { responseLast.parseResponse(block) }
        assertRefusesEverything(responseLast)
    }

    // --- row 2

    private fun openValue(arrays: Int) =
        OPEN +
            """[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":""" +
            "[".repeat(arrays)

    @Test
    fun aHealedBlockNestedPastTheLimitIsNotDecoded() {
        // The list, the envelope and the body are three levels; the value's arrays come on top.
        // Nothing but the
        // depth guard stands between the deeper block and the decoder, which would read it.
        val limits = AgentLimits(maxJsonDepth = 6)
        val atBound = streaming(setOf("value"), limits).parseChunk(openValue(3))
        assertEquals(
            listOf(A2uiPart(streaming().compile(dataModel("[[[]]]")), isFinal = false)),
            atBound,
        )
        assertEquals(emptyList(), streaming(setOf("value"), limits).parseChunk(openValue(4)))
    }

    @Test
    fun aHealedBlockOnlyALenientDecoderAcceptsReturnsNothing() {
        val parts =
            streaming(setOf("surfaceId"))
                .parseChunk("""$OPEN[{version: "1.0", "deleteSurface": {"surfaceId": "s1"}},""")
        assertEquals(emptyList(), parts)
    }

    // --- row 5

    private val growing =
        arrayOf(
            "$OPEN[$DELETE_S1,",
            dataModel("\"" + "a".repeat(5_000)).dropLast(2),
            "b".repeat(5_000),
            "c".repeat(5_000) + "\"}}]",
            CLOSE,
        )

    @Test
    fun withoutProgressiveKeysOnlyFinalPartsAreReturned() {
        val parts = streaming().feed(*growing)
        assertEquals(listOf(1, 0, 0, 1, 0), parts.map { it.size })
        assertTrue(parts.flatten().all { (it as A2uiPart).isFinal })
    }

    @Test
    fun aPartReadFromAnOpenMessageIsNeverFinal() {
        val parts = streaming(setOf("value")).feed(*growing).filter { it.isNotEmpty() }
        assertEquals(listOf(1, 1, 1, 1), parts.map { it.size })
        assertEquals(
            listOf(true, false, false, true),
            parts.map { (it.single() as A2uiPart).isFinal },
        )
        assertEquals(listOf(1, 1, 1, 1), parts.map { (it.single() as A2uiPart).a2ui.size })
    }

    @Test
    fun aNonFinalPartIsNotCountedAgainstTheMessageLimit() {
        // Two messages, the second re-emitted three times while it grows, with room for exactly
        // two.
        val parts =
            streaming(setOf("value"), AgentLimits(maxMessagesPerResponse = 2)).feed(*growing)
        val final = parts.flatten().filterIsInstance<A2uiPart>().filter { it.isFinal }
        assertEquals(2, final.sumOf { it.a2ui.size })
    }

    @Test
    fun aHealedBlockOverTheMessageLimitRefusesTheInstance() {
        val parser = streaming(setOf("value"), AgentLimits(maxMessagesPerResponse = 1))
        parser.parseChunk(growing[0])
        refused { parser.parseChunk(growing[1]) }
        assertRefusesEverything(parser)
    }
}
