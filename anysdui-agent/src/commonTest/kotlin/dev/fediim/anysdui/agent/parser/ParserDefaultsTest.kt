package dev.fediim.anysdui.agent.parser

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * AGT-02: the three members of [Parser] that have a default, against a parser that
 * implements only the rest.
 */
class ParserDefaultsTest {

    /**
     * Blocks sit between `<<` and `>>`; a block's content is the surface id of the one message it
     * compiles to.
     */
    private class FakeParser : Parser {
        override fun hasFormatContent(content: String, complete: Boolean): Boolean = "<<" in content

        override fun wrap(blocks: List<RawResponsePart>): String = error("not used")

        override fun unwrap(content: String): List<RawResponsePart> =
            content
                .split("<<", ">>")
                .filter { it.isNotEmpty() }
                .mapIndexed { index, piece ->
                    val inBlock = content.startsWith("<<") == (index % 2 == 0)
                    RawResponsePart(if (inBlock) RawA2uiPart(piece) else TextPart(piece))
                }

        override fun compile(formatContent: String): List<A2uiMessage> =
            listOf(CreateSurface(surfaceId = formatContent))

        override fun decompile(a2uiPayload: List<A2uiMessage>): String = error("not used")
    }

    @Test
    fun parseResponseKeepsOrderAndCompilesEachBlockAsFinal() {
        val parts = FakeParser().parseResponse("hello <<one>> between <<two>>")
        assertEquals(
            listOf(
                TextPart("hello "),
                A2uiPart(listOf(CreateSurface(surfaceId = "one")), isFinal = true),
                TextPart(" between "),
                A2uiPart(listOf(CreateSurface(surfaceId = "two")), isFinal = true),
            ),
            parts,
        )
    }

    @Test
    fun parseResponseUnwrappedCompilesTheWholeContent() {
        assertEquals(
            listOf<ResponsePart>(A2uiPart(listOf(CreateSurface(surfaceId = "hello <<one>>")))),
            FakeParser().parseResponse("hello <<one>>", wrapped = false),
        )
    }

    @Test
    fun streamingIsOffByDefaultAndParseChunkRefuses() {
        val parser = FakeParser()
        assertFalse(parser.supportsStreaming)
        assertFailsWith<UnsupportedOperationException> { parser.parseChunk("<<one") }
    }

    @Test
    fun isInBlockIsOffByDefaultAndAParseFailureCarriesNoPartialResults() {
        assertFalse(FakeParser().isInBlock)
        assertEquals(emptyList(), A2uiParseException("x").partialResults)
    }
}
