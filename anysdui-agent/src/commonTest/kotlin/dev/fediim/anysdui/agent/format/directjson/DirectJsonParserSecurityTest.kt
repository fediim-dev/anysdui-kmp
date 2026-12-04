package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * RFC-0008 §10.2 rows 1, 2, 3 (smoke only; the failing test is `DirectJsonSourceTest`), 11 and 12.
 */
class DirectJsonParserSecurityTest {
    private fun refused(block: () -> Unit): String =
        assertFailsWith<A2uiParseException> { block() }.message.orEmpty()

    /** One valid message whose JSON text is exactly [length] characters. */
    private fun message(length: Int): String {
        val frame = """{"version":"1.0","deleteSurface":{"surfaceId":""}}"""
        return frame.replaceFirst("\"\"}}", "\"" + "s".repeat(length - frame.length) + "\"}}")
    }

    private fun tagged(block: String) = "<a2ui-json>$block</a2ui-json>"

    private fun assertRefusesEverything(parser: DirectJsonParser) {
        refused { parser.hasFormatContent("x") }
        refused { parser.wrap(emptyList()) }
        refused { parser.unwrap("x") }
        refused { parser.compile(DELETE_S1) }
        refused { parser.decompile(emptyList()) }
        refused { parser.parseResponse("x") }
    }

    // --- row 1

    @Test
    fun aResponseOverTheLimitIsRefusedAndTheInstanceWithIt() {
        val limits = AgentLimits(maxResponseChars = 200)
        val atBound = tagged(message(177))
        assertEquals(200, atBound.length)
        assertEquals(1, DirectJsonParser(emptyList(), limits = limits).parseResponse(atBound).size)
        for (call in
            listOf<(DirectJsonParser, String) -> Unit>(
                { parser, content -> parser.parseResponse(content) },
                { parser, content -> parser.unwrap(content) },
                { parser, content -> parser.hasFormatContent(content) },
            )) {
            val parser = DirectJsonParser(emptyList(), limits = limits)
            refused { call(parser, tagged(message(178))) }
            assertRefusesEverything(parser)
        }
    }

    @Test
    fun responsesOverTheLimitTogetherAreRefused() {
        val limits = AgentLimits(maxResponseChars = 200)
        val half = tagged(message(77))
        val accepted = DirectJsonParser(emptyList(), limits = limits)
        accepted.parseResponse(half)
        accepted.parseResponse(half)
        val parser = DirectJsonParser(emptyList(), limits = limits)
        parser.parseResponse(half)
        refused { parser.parseResponse(tagged(message(78))) }
        assertRefusesEverything(parser)
    }

    @Test
    fun aBlockOverTheLimitIsRefusedAndTheInstanceWithIt() {
        val limits = AgentLimits(maxBlockChars = 120)
        assertEquals(1, DirectJsonParser(emptyList(), limits = limits).compile(message(120)).size)
        assertEquals(
            1,
            DirectJsonParser(emptyList(), limits = limits).unwrap(tagged(message(120))).size,
        )
        val compiling = DirectJsonParser(emptyList(), limits = limits)
        refused { compiling.compile(message(121)) }
        assertRefusesEverything(compiling)
        val unwrapping = DirectJsonParser(emptyList(), limits = limits)
        refused { unwrapping.unwrap(tagged(message(121))) }
        assertRefusesEverything(unwrapping)
        // The bound is on the block as written, padding included.
        refused {
            DirectJsonParser(emptyList(), limits = limits)
                .unwrap(tagged(" ".repeat(40) + message(100)))
        }
    }

    @Test
    fun moreMessagesThanTheLimitAreRefusedAndTheInstanceWithIt() {
        val limits = AgentLimits(maxMessagesPerResponse = 3)
        fun list(count: Int) = List(count) { DELETE_S1 }.joinToString(",", "[", "]")
        assertEquals(3, DirectJsonParser(emptyList(), limits = limits).compile(list(3)).size)
        val oneBlock = DirectJsonParser(emptyList(), limits = limits)
        refused { oneBlock.compile(list(4)) }
        assertRefusesEverything(oneBlock)
        val twoBlocks = DirectJsonParser(emptyList(), limits = limits)
        twoBlocks.parseResponse(tagged(list(2)))
        twoBlocks.compile(list(1))
        refused { twoBlocks.parseResponse(tagged(list(1))) }
        assertRefusesEverything(twoBlocks)
    }

    @Test
    fun aDepthOrDecodeRefusalLeavesTheInstanceUsable() {
        val parser = DirectJsonParser(emptyList(), limits = AgentLimits(maxJsonDepth = 3))
        refused { parser.compile("[[[[1]]]]") }
        refused { parser.compile("not json") }
        refused { parser.parseResponse("<a2ui-json>[") }
        assertEquals(1, parser.compile(DELETE_S1).size)
    }

    // --- row 2

    private fun nestedValue(arrays: Int) =
        """[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":""" +
            "[".repeat(arrays) +
            "1" +
            "]".repeat(arrays) +
            "}}]"

    @Test
    fun aBlockNestedPastTheLimitIsRefusedBeforeItIsDecoded() {
        // The list, the envelope and the body are three levels; the value's arrays come on top.
        val limits = AgentLimits(maxJsonDepth = 6)
        assertEquals(1, DirectJsonParser(emptyList(), limits = limits).compile(nestedValue(3)).size)
        val message = refused {
            DirectJsonParser(emptyList(), limits = limits).compile(nestedValue(4))
        }
        assertTrue("nested deeper" in message, message)
    }

    @Test
    fun textOnlyALenientDecoderAcceptsIsRefused() {
        refused {
            DirectJsonParser(emptyList())
                .compile("""[{version: "1.0", "deleteSurface": {"surfaceId": "s1"}}]""")
        }
        refused { DirectJsonParser(emptyList()).compile("""[/* note */ $DELETE_S1]""") }
        refused { DirectJsonParser(emptyList()).compile("""[$DELETE_S1] // note""") }
    }

    // --- row 3: smoke only. These inputs are quadratic for a scan that restarts; they prove
    // nothing about time.

    @Test
    fun smokeManyTagOpeningsThatNeverClose() {
        val content = "<a2ui-json ".repeat(90_000)
        assertEquals(listOf(text(content.trim())), DirectJsonParser(emptyList()).unwrap(content))
    }

    @Test
    fun smokeManyClosingTagsWithoutAnOpening() {
        val content = "</a2ui-json>".repeat(80_000)
        assertEquals(listOf(text(content)), DirectJsonParser(emptyList()).unwrap(content))
    }

    @Test
    fun smokeManyClosingTagsMidLineAfterAPayloadLine() {
        val content = "[\n" + "x$CLOSE".repeat(80_000)
        assertEquals(listOf(text(content)), DirectJsonParser(emptyList()).unwrap(content))
    }

    @Test
    fun aRecoveredBlockOverTheBlockLimitRefusesTheInstance() {
        val parser = DirectJsonParser(emptyList(), limits = AgentLimits(maxBlockChars = 50))
        refused { parser.unwrap("[" + "1,".repeat(60) + "1]\n$CLOSE") }
        refused { parser.unwrap("x") }
    }

    @Test
    fun smokeManyCommasBeforeABracket() {
        refused { DirectJsonParser(emptyList()).compile("[1" + ",".repeat(200_000) + "]") }
    }

    // --- row 11

    @Test
    fun aDuplicateKeyIsDecodedOnceAndWhatWasDecodedIsWhatIsWrittenBack() {
        val parser = DirectJsonParser(emptyList())
        val messages =
            parser.compile(
                """{"version":"1.0","deleteSurface":{"surfaceId":"first","surfaceId":"second"}}"""
            )
        assertEquals(
            """[{"version":"1.0","deleteSurface":{"surfaceId":"second"}}]""",
            parser.decompile(messages),
        )
    }

    // --- row 12

    @Test
    fun aDecodeFailureEchoesTheDecodersMessageSanitisedAndCut() {
        val hostile = Char(0x202E).toString() + Char(0xE000) + "x".repeat(500)
        val block = """{"version":"$hostile","deleteSurface":{"surfaceId":"s1"}}"""
        // The decoder's own message already replaces the format character but not the
        // private-use one, so the sanitiser below is still what removes it.
        val decoders =
            assertFailsWith<IllegalArgumentException> {
                    A2uiJson.decodeFromString(A2uiMessageSerializer, block)
                }
                .message
                .orEmpty()
        assertTrue(Char(0xE000) in decoders.take(64), decoders.take(64))

        val fixed = "A block is not valid A2UI JSON: "
        val failure =
            assertFailsWith<A2uiParseException> { DirectJsonParser(emptyList()).compile(block) }
        val message = failure.message.orEmpty()
        assertTrue(message.startsWith(fixed) && message.length <= fixed.length + 64 + 1, message)
        assertFalse(Char(0x202E) in message || Char(0xE000) in message)
        assertTrue("xxxx" in message, message)
        assertEquals(null, failure.cause)

        val short = refused {
            DirectJsonParser(emptyList(), limits = AgentLimits(maxEchoedValueChars = 8))
                .compile(block)
        }
        assertEquals(fixed.length + 8 + 1, short.length)
    }

    @Test
    fun textPartsAreNotCounted() {
        assertEquals(
            listOf(TextPart("just text")),
            DirectJsonParser(emptyList(), limits = AgentLimits(maxMessagesPerResponse = 1))
                .parseResponse("just text"),
        )
    }
}
