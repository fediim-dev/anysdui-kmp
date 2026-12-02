package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.protocol.A2uiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * RFC-0008 §10.2 row 3 for a streamed response: a growing block is not decoded again on every
 * chunk.
 */
class DirectJsonStreamingCostTest {
    private val limits = AgentLimits(maxMessagesPerResponse = 2_000)

    /**
     * A block of data-model messages, exactly 262,144 characters. Most of each message is its
     * value, because a block cut before a message's value does not decode and returns nothing.
     */
    private fun block(): String {
        val text = StringBuilder("[")
        var index = 0
        while (text.length < 262_144 - 4_500) {
            text.append(dataModel("\"" + "v".repeat(2_000) + "\"", "/k${index++}")).append(',')
        }
        val last = dataModel("\"\"", "/last")
        val padding = 262_144 - text.length - last.length - 1
        text.append(dataModel("\"" + "p".repeat(padding) + "\"", "/last")).append(']')
        check(text.length == 262_144)
        return text.toString()
    }

    @Test
    fun aBlockFedOneCharacterAtATimeIsDecodedAtMostNineMillionCharacters() {
        val block = block()
        val parser = streaming(setOf("value"), limits)
        var nonFinal = 0
        val final = ArrayList<A2uiMessage>()
        for (char in OPEN + block + CLOSE) {
            for (part in parser.parseChunk(char.toString())) {
                part as A2uiPart
                if (part.isFinal) final += part.a2ui else nonFinal++
            }
            // Asserted here, not after the loop: without the interval this fails at once instead of
            // running for hours.
            assertTrue(
                parser.decodedChars <= 9_100_000,
                "decoded ${parser.decodedChars} characters",
            )
        }
        // The bound is not met by never decoding.
        assertTrue(nonFinal >= 50, "$nonFinal non-final parts")
        assertEquals<Any?>(
            (streaming(limits = limits).parseResponse(OPEN + block + CLOSE).single() as A2uiPart)
                .a2ui,
            final,
        )
    }

    @Test
    fun theComponentCheckOfAnOpenMessageIsDecodedOncePerInterval() {
        val head = """[{"version":"1.0","updateComponents":{"surfaceId":"s1","components":["""
        val body = StringBuilder(head)
        var index = 0
        while (body.length < 262_144 - 200) {
            val start = """{"id":"c$index","component":"Text","text":""""
            val pad = "p".repeat(100 - start.length - 2)
            body.append(if (index > 0) "," else "").append(start).append(pad).append("\"}")
            index++
        }
        val block = body.append("]}}]").toString()
        val parser = streaming(limits = limits)
        val judge = BlockJudge { _, _ -> null }
        for (char in OPEN + block + CLOSE) {
            parser.parseChunkJudged(char.toString(), judge)
            assertTrue(
                parser.decodedChars <= 9_100_000,
                "decoded ${parser.decodedChars} characters",
            )
        }
        assertTrue(parser.decodedChars > block.length, "no check ran")
    }

    @Test
    fun aBlockThatArrivesWholeIsDecodedOnce() {
        val block = block()
        val parser = streaming(setOf("value"), limits)
        assertEquals(1, parser.parseChunk(OPEN + block + CLOSE).size)
        assertEquals(block.length.toLong(), parser.decodedChars)
    }

    @Test
    fun aDeepStackFedOneCharacterAtATimeIsNotCopiedPerCall() {
        // The brackets open where healing is allowed, as a data model's value. Past about 131,000
        // of them the healed
        // block would be longer than the block limit. Nothing the size of the block may then happen
        // on every call:
        // the copies stay within what one attempt per interval allows.
        val parser = streaming(setOf("value"))
        parser.parseChunk(
            OPEN + """[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":"""
        )
        repeat(200_000) {
            parser.parseChunk("[")
            assertTrue(
                parser.streamCopiedChars <= 9_000_000,
                "copied ${parser.streamCopiedChars} characters",
            )
        }
    }

    @Test
    fun manyBlocksInOneChunkAreScannedInPlace() {
        // Blocks without messages, so that no message limit ends the run.
        val response = "$OPEN[]$CLOSE".repeat(40_000)
        val parser = streaming()
        assertEquals(40_000, parser.parseChunk(response).size)
        assertEquals(0L, parser.streamCopiedChars)
        // Cut inside a tag: the held start is joined to the next chunk once, not once per block.
        val cut = streaming()
        cut.parseChunk(response.substring(0, 5))
        cut.parseChunk(response.substring(5))
        assertEquals((response.length - 5 + 5).toLong(), cut.streamCopiedChars)
    }

    @Test
    fun smokeAProgressiveStringOfSpacesFedOneAtATime() {
        // What bounds this is that canBeHealed has no loop (DirectJsonSourceTest); a loop here made
        // it take minutes.
        val parser = streaming(setOf("value"))
        parser.parseChunk(OPEN + dataModel("\"").dropLast(2))
        repeat(200_000) { assertEquals(emptyList(), parser.parseChunk(" ")) }
    }

    @Test
    fun smokeManySingleSpaceChunks() {
        val outside = streaming(setOf("value"))
        repeat(100_000) { assertEquals(emptyList(), outside.parseChunk(" ")) }
        val inside = streaming(setOf("value"))
        inside.parseChunk("$OPEN[")
        repeat(100_000) { assertEquals(emptyList(), inside.parseChunk(" ")) }
    }
}
