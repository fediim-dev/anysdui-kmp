package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal const val DELETE_S1 = """{"version":"1.0","deleteSurface":{"surfaceId":"s1"}}"""

internal fun text(value: String) = RawResponsePart(TextPart(value))

internal fun raw(value: String, isFinal: Boolean = true) =
    RawResponsePart(RawA2uiPart(value), isFinal)

class DirectJsonParserTest {
    private fun parser() = DirectJsonParser(emptyList())

    @Test
    fun aTagWithALongerNameOrOfAnotherFormatIsText() {
        val content = "<a2ui-jsonx>[1]</a2ui-jsonx> and <a2ui-express>x</a2ui-express>"
        assertEquals(listOf(text(content)), parser().unwrap(content))
        assertFalse(parser().hasFormatContent(content))
    }

    @Test
    fun anOpenTagCutOffAtTheEndIsText() {
        assertEquals(listOf(text("before <a2ui-json")), parser().unwrap("before <a2ui-json"))
        assertEquals(
            listOf(text("before <a2ui-json version=1")),
            parser().unwrap("before <a2ui-json version=1"),
        )
    }

    @Test
    fun anEscapedQuoteDoesNotEndTheStringACloseTagSitsIn() {
        val block = """[{"text": "a \" </a2ui-json> b"}]"""
        assertEquals(
            listOf(raw(block), text("after")),
            parser().unwrap("<a2ui-json>$block</a2ui-json> after"),
        )
    }

    @Test
    fun aFenceWithoutALanguageIsRemoved() {
        assertEquals(
            listOf(raw("[1]")),
            parser().unwrap("<a2ui-json>\n```\n[1]\n```\n</a2ui-json>"),
        )
    }

    @Test
    fun wrapWritesANonFinalPartWithoutItsClosingTag() {
        val parts = listOf(text("Here."), raw("[1", isFinal = false))
        assertEquals("Here.\n<a2ui-json>[1", parser().wrap(parts))
        assertEquals(parts, parser().unwrap(parser().wrap(parts)))
    }

    @Test
    fun hasFormatContentReadsTagsOnly() {
        assertTrue(parser().hasFormatContent("text <a2ui-json>not json"))
        assertFalse(parser().hasFormatContent("text <a2ui-json>not json", complete = true))
        assertTrue(parser().hasFormatContent("<a2ui-json>not json</a2ui-json>", complete = true))
        assertFalse(parser().hasFormatContent("no tags"))
    }

    @Test
    fun compileWrapsOneMessageAndRefusesAnythingThatIsNotAMessage() {
        assertEquals(listOf(DeleteSurface("s1")), parser().compile(DELETE_S1))
        assertEquals(listOf(DeleteSurface("s1")), parser().compile("```json\n[$DELETE_S1]\n```"))
        assertFailsWith<A2uiParseException> { parser().compile("[$DELETE_S1, 5]") }
        assertFailsWith<A2uiParseException> { parser().compile("5") }
        assertFailsWith<A2uiParseException> { parser().compile("   ") }
    }

    @Test
    fun compileDropsTrailingCommasOutsideStringsOnly() {
        val block =
            """[{"version":"1.0","deleteSurface":{"surfaceId":"a,]",} , } ,
            ]"""
        assertEquals(listOf(DeleteSurface("a,]")), parser().compile(block))
        assertFailsWith<A2uiParseException> { parser().compile("[$DELETE_S1,,]") }
    }

    @Test
    fun curlyQuotesAreNotStringDelimiters() {
        val left = Char(0x201C)
        val right = Char(0x201D)
        // A model cannot escape a curly quote inside a value, so reading them would let echoed text
        // add keys.
        assertFailsWith<A2uiParseException> {
            parser()
                .compile(
                    "{${left}version$right: ${left}v1.0$right, ${left}deleteSurface$right: {${left}surfaceId$right: ${left}s1$right}}"
                )
        }
        assertEquals(
            listOf(DeleteSurface("$left$right")),
            parser().compile("""{"version":"1.0","deleteSurface":{"surfaceId":"$left$right"}}"""),
        )
    }

    @Test
    fun aMissingOrOtherVersionIsRefused() {
        assertFailsWith<A2uiParseException> {
            parser().compile("""[{"deleteSurface":{"surfaceId":"s1"}}]""")
        }
        assertFailsWith<A2uiParseException> {
            parser().compile("""[{"version":"v0.9","deleteSurface":{"surfaceId":"s1"}}]""")
        }
    }

    @Test
    fun proseThatMentionsTheTagIsText() {
        val prose = "The <a2ui-json tag is used when x > 3. Important text."
        val parts = parser().unwrap("$prose <a2ui-json>[1]</a2ui-json>")
        assertEquals(listOf(text(prose), raw("[1]")), parts)
        assertEquals(
            listOf(raw("[1]")),
            parser().unwrap("""<a2ui-json version="1.0">[1]</a2ui-json>"""),
        )
        assertEquals(listOf(raw("[1]")), parser().unwrap("<a2ui-json >[1]</a2ui-json>"))
        assertEquals(listOf(raw("[1]")), parser().unwrap("<a2ui-json\n>[1]</a2ui-json>"))
        assertEquals(
            listOf(text("<a2ui-json foo>[1]</a2ui-json>")),
            parser().unwrap("<a2ui-json foo>[1]</a2ui-json>"),
        )
        val longAttribute = "<a2ui-json note=\"" + "x".repeat(200) + "\">[1]</a2ui-json>"
        assertEquals(listOf(text(longAttribute)), parser().unwrap(longAttribute))
    }

    private fun dataModel(value: String) =
        """{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":$value}}"""

    @Test
    fun anUnquotedValueThatIsNotAWritableJsonNumberIsRefused() {
        val refused =
            listOf(
                "hello",
                "01",
                "1.",
                "+1",
                "1e",
                "-",
                "tru",
                ".5",
                "0x10",
                "NaN",
                "1e999",
                "-1e999",
                "9".repeat(400),
            )
        for (value in refused) {
            assertFailsWith<A2uiParseException>(value) { parser().compile(dataModel(value)) }
        }
        val message =
            assertFailsWith<A2uiParseException> {
                    parser().compile(dataModel("{\"" + Char(0x202E) + "\":1e999}"))
                }
                .message
        assertEquals("A block holds a number too large to be written", message)
    }

    @Test
    fun aNumberIsSpelledAsItWillBeWritten() {
        val accepted =
            listOf(
                "0",
                "-0",
                "12",
                "-1.5e+3",
                "1E9",
                "0.25",
                "1e-400",
                "18446744073709551615",
                "123456789012345678901234567890",
                "0.1000000000000000000000001",
                "true",
                "false",
                "null",
                "\"hello\"",
                "[1e2, {\"k\": -0}]",
            )
        for (value in accepted) {
            val messages = parser().compile(dataModel(value))
            assertEquals(messages, parser().compile(parser().decompile(messages)), value)
        }
        assertEquals(
            "[" + dataModel("0") + "]",
            parser().decompile(parser().compile(dataModel("-0"))),
        )
        assertEquals(
            "[" + dataModel("12") + "]",
            parser().decompile(parser().compile(dataModel("12"))),
        )
    }

    @Test
    fun decompileMapsAnEncoderRefusal() {
        // Decoded past compile, as a developer's own example could be.
        val message = A2uiJson.decodeFromString(A2uiMessageSerializer, dataModel("1e999"))
        val refusal = assertFailsWith<A2uiParseException> { parser().decompile(listOf(message)) }
        assertEquals(null, refusal.cause)
    }

    @Test
    fun decompileWritesWhatCompileReads() {
        val block =
            """[{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[{"id":"root","component":"Text","text":"Hello"}]}}]"""
        val messages = parser().compile(block)
        assertIs<UpdateComponents>(messages.single())
        assertEquals(messages, parser().compile(parser().decompile(messages)))
    }

    @Test
    fun parseResponseCompilesBlocksInOrder() {
        val parts = parser().parseResponse("Hi.\n<a2ui-json>[$DELETE_S1]</a2ui-json>\nBye.")
        assertEquals(
            listOf(TextPart("Hi."), A2uiPart(listOf(DeleteSurface("s1"))), TextPart("Bye.")),
            parts,
        )
        assertEquals(
            listOf(A2uiPart(listOf(DeleteSurface("s1")))),
            parser().parseResponse(DELETE_S1, wrapped = false),
        )
    }

    @Test
    fun parseResponseRefusesABlockThatIsNotClosed() {
        val content = "Hi.\n<a2ui-json>[$DELETE_S1]"
        assertEquals(
            listOf(text("Hi."), raw("[$DELETE_S1]", isFinal = false)),
            parser().unwrap(content),
        )
        assertFailsWith<A2uiParseException> { parser().parseResponse(content) }
    }

    // --- #1603: joined line breaks, edge backticks, recovery of a missing opening tag.

    private val surface =
        """{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[{"id":"root","component":"Card","child":"body","children":["a"]},{"id":"body","component":"Text","text":"Hello"}]}}"""

    private fun surfaceWith(from: String, to: String): String {
        assertTrue(from in surface, from)
        return surface.substring(0, surface.indexOf(from)) +
            to +
            surface.substring(surface.indexOf(from) + from.length)
    }

    @Test
    fun compileJoinsLineBreaksInKeysAndIdentifiers() {
        val expected = parser().compile(surface)
        for ((from, to) in
            listOf(
                "\"surfaceId\"" to "\"surface\nId\"",
                "\"s1\"" to "\"s\r\n1\"",
                "\"root\"" to "\"ro\\not\"",
                "\"a\"" to "\"\na\"",
                "\"Card\"" to "\"Ca\nrd\"",
                "\"body\"," to "\"bo\ndy\",",
                "\"version\"" to "\"ver\nsion\"",
            )) {
            assertEquals(expected, parser().compile(surfaceWith(from, to)), to)
        }
        val create = """{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"c1"}}"""
        assertEquals(
            parser().compile(create),
            parser()
                .compile(
                    """{"ver\nsion":"1.0","create\nSurface":{"surfaceId":"s\r\n1","catalogId":"c\n1"}}"""
                ),
        )
    }

    @Test
    fun compileKeepsLineBreaksInTextAndDataValues() {
        fun written(block: String) = parser().let { it.decompile(it.compile(block)) }
        assertTrue("""Hel\nlo""" in written(surfaceWith("Hello", """Hel\nlo""")))
        val model =
            """[{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"c","dataModel":{"a\nb":"x\ny"}}}]"""
        assertTrue("""a\nb""" in written(model))
        val value =
            """[{"version":"1.0","updateDataModel":{"surfaceId":"s1","path":"/x","value":{"i\nd":"x\ny"}}}]"""
        assertTrue("""i\nd""" in written(value))
        val args =
            """[{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[{"id":"r","component":"Button","action":{"functionCall":{"call":"f","args":{"id":"a\nb"}}}}]}}]"""
        assertTrue("""a\nb""" in written(args))
    }

    @Test
    fun compileRefusesKeysThatBecomeEqual() {
        val twice =
            surfaceWith("\"surfaceId\":\"s1\"", "\"surfaceId\":\"s1\",\"surface\nId\":\"s2\"")
        assertFailsWith<A2uiParseException> { parser().compile(twice) }
    }

    @Test
    fun compileDropsOneBacktickAtEachEdgeOnly() {
        assertEquals(parser().compile("[$DELETE_S1]"), parser().compile("`[$DELETE_S1]`"))
        assertEquals(parser().compile("[$DELETE_S1]"), parser().compile("`\n[$DELETE_S1]\n`"))
        for (block in
            listOf("`[$DELETE_S1]", "[$DELETE_S1]`", "``[$DELETE_S1]``", "`[$DELETE_S1]``")) {
            assertFailsWith<A2uiParseException>(block) { parser().compile(block) }
        }
    }

    private val bare = "[$DELETE_S1]"

    @Test
    fun unwrapRecoversABlockWithoutItsOpeningTag() {
        for (content in
            listOf("$bare\n$CLOSE", "```json\n$bare\n$CLOSE\n```", "```\n$bare\n```\n$CLOSE")) {
            val parts = parser().unwrap(content)
            assertEquals(raw(bare), parts.filter { it.part is RawA2uiPart }.single(), content)
        }
        assertEquals(listOf(text("Here."), raw(bare)), parser().unwrap("Here.\n$bare\n$CLOSE"))
        assertTrue(parser().hasFormatContent("$bare\n$CLOSE", complete = true))
        assertTrue(parser().hasFormatContent("```json\n$bare\n$CLOSE", complete = true))
    }

    @Test
    fun unwrapStartsARecoveredBlockAtAMarkdownLinkLine() {
        val content = "[docs](x)\n$bare\n$CLOSE"
        assertEquals(listOf(raw("[docs](x)\n$bare")), parser().unwrap(content))
    }

    @Test
    fun unwrapLeavesWhatIsNotARecoverableBlockAsText() {
        for (content in
            listOf(
                "Close with $CLOSE now.\nText",
                "$bare $CLOSE",
                "x\n$bare\nmore $CLOSE",
                "$bare\n",
            )) {
            assertEquals(listOf(text(content.trim())), parser().unwrap(content), content)
        }
        // A response with an opening tag recovers nothing; a second payload stays text.
        assertEquals(
            listOf(text("$bare\n$CLOSE\nx"), raw(bare)),
            parser().unwrap("$bare\n$CLOSE\nx\n$OPEN$bare$CLOSE"),
        )
        assertEquals(
            listOf(raw(bare), text("again\n$bare\n$CLOSE")),
            parser().unwrap("$bare\n$CLOSE\nagain\n$bare\n$CLOSE"),
        )
    }

    @Test
    fun unwrapSkipsACloseTagInsideAStringWhenRecovering() {
        val inside = """[{"text": "$CLOSE"}]"""
        assertEquals(listOf(raw(inside)), parser().unwrap("$inside\n$CLOSE"))
        val lineStart = "[{\"text\": \"a\n$CLOSE b\"}]"
        assertEquals(listOf(raw(lineStart)), parser().unwrap("$lineStart\n$CLOSE"))
    }

    @Test
    fun unwrapDropsTextMadeOnlyOfBackticksAndKeepsInlineCode() {
        assertEquals(listOf(raw(bare)), parser().unwrap("`$OPEN$bare$CLOSE`"))
        assertEquals(listOf(raw(bare)), parser().unwrap("```\n$OPEN$bare$CLOSE"))
        assertEquals(
            listOf(text("Use `Text`."), raw(bare), text("`a` b")),
            parser().unwrap("Use `Text`.\n$OPEN$bare$CLOSE `a` b"),
        )
    }
}
