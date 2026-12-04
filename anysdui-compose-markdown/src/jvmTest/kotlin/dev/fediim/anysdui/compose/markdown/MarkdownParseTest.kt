package dev.fediim.anysdui.compose.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #1640: the GFM fixture parses into the expected blocks, spans and links. */
class MarkdownParseTest {

    private val fixture: String =
        checkNotNull(MarkdownParseTest::class.java.getResource("/gfm-fixture.md")).readText()

    private val blocks: List<MdBlock> = parseMarkdownDocument(fixture).blocks

    private inline fun <reified T : MdBlock> all(): List<T> = blocks.filterIsInstance<T>()

    private fun List<MdSpan>.joined(): String = joinToString("") { it.text }

    private fun paragraphContaining(text: String): MdBlock.Paragraph =
        all<MdBlock.Paragraph>().first { it.spans.joined().contains(text) }

    @Test
    fun headingsKeepTheirLevelsAtxAndSetext() {
        val levels = all<MdBlock.Heading>().map { it.level }
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 1, 2), levels)
        val setext = all<MdBlock.Heading>().drop(6)
        assertEquals(listOf("Setext one", "Setext two"), setext.map { it.spans.joined() })
    }

    @Test
    fun aThreeDeepListNestsAndAnOrderedListStartsAtThree() {
        val lists = all<MdBlock.ListBlock>()
        var depth = 0
        var current: MdBlock.ListBlock? = lists.first()
        while (current != null) {
            depth++
            current =
                current.items.first().blocks.filterIsInstance<MdBlock.ListBlock>().firstOrNull()
        }
        assertEquals(3, depth)
        val ordered = lists.single { it.ordered }
        assertEquals(3, ordered.start)
        assertEquals(2, ordered.items.size)
    }

    @Test
    fun taskItemsKeepTheirCheckState() {
        val tasks =
            all<MdBlock.ListBlock>().single { list -> list.items.any { it.checked != null } }
        assertEquals(listOf(true, false), tasks.items.map { it.checked })
        val plain = all<MdBlock.ListBlock>().first()
        assertTrue(plain.items.all { it.checked == null })
    }

    @Test
    fun aQuoteInAQuoteIsTwoDeep() {
        val outer = all<MdBlock.Quote>().single()
        assertEquals(2, outer.blocks.size)
        val inner = outer.blocks.filterIsInstance<MdBlock.Quote>().single()
        assertEquals("quote two", (inner.blocks.single() as MdBlock.Paragraph).spans.joined())
        assertEquals("quote one", (outer.blocks.first() as MdBlock.Paragraph).spans.joined())
    }

    @Test
    fun aRuleIsOneBlock() {
        assertEquals(1, blocks.count { it == MdBlock.Rule })
    }

    @Test
    fun codeBlocksKeepTheirLanguageAndText() {
        val code = all<MdBlock.CodeBlock>()
        assertEquals(listOf("kotlin", null, "mermaid"), code.map { it.language })
        assertEquals("val x = 1", code[0].code)
        assertEquals("indented code", code[1].code)
        assertEquals("graph TD; A-->B", code[2].code)
    }

    @Test
    fun aTableHasThreeColumnsWithTheirAlignmentsAndCells() {
        val table = all<MdBlock.Table>().single()
        assertEquals(listOf(CellAlign.Start, CellAlign.Center, CellAlign.End), table.alignments)
        assertEquals(listOf("Left", "Mid", "Right"), table.header.map { it.joined() })
        assertEquals(2, table.rows.size)
        assertEquals(listOf("a", "b", "c"), table.rows[0].map { it.joined() })
        assertEquals(listOf("d", "e", "f"), table.rows[1].map { it.joined() })
        assertEquals(9, table.header.size + table.rows.sumOf { it.size })
    }

    @Test
    fun inlineStylesSetTheirFlags() {
        val spans = paragraphContaining("emphasis").spans
        assertTrue(spans.single { it.text == "emphasis" }.italic)
        assertTrue(spans.single { it.text == "strong" }.bold)
        assertTrue(spans.single { it.text == "strike" }.strike)
        assertTrue(spans.single { it.text == "code" }.code)
        assertEquals("https://example.com/pricing", spans.single { it.text == "pricing" }.link)
        assertNull(spans.single { it.text == "emphasis" }.link)
    }

    @Test
    fun anAutolinkAndABareAddressCarryTheirExactLink() {
        val spans = paragraphContaining("hard break").spans
        assertEquals("https://a.example/x", spans.single { it.text == "https://a.example/x" }.link)
        assertEquals("https://a.example/y", spans.single { it.text == "https://a.example/y" }.link)
    }

    @Test
    fun aHardBreakIsANewlineInTheText() {
        val text = paragraphContaining("hard break").spans.joined()
        assertTrue("hard break\nnext line" in text, text)
    }

    @Test
    fun inlineMathIsMathAndNotItalic() {
        val spans = paragraphContaining("inline.").spans
        val math = spans.single { it.math }
        assertEquals("a_b", math.text)
        assertFalse(math.italic)
        assertTrue(spans.none { it.italic })
    }

    @Test
    fun aParagraphOfBlockMathIsAMathBlock() {
        assertEquals("x", all<MdBlock.MathBlock>().single().text)
    }

    @Test
    fun anImageIsItsAltTextWithNoLink() {
        val spans = paragraphContaining("alt").spans
        assertEquals("alt", spans.joined())
        assertTrue(spans.all { it.link == null })
    }

    @Test
    fun rawHtmlAndHighlightStayAsWritten() {
        assertEquals("<b>raw</b> and ==hi==", paragraphContaining("raw").spans.joined())
    }

    @Test
    fun aRefusedDestinationAndAReferenceLinkAreTextWithNoLink() {
        val text =
            "[a](javascript:alert(1)) [b](/relative) www.example.com [c][r1]\n\n[r1]: https://x.example"
        val spans =
            parseMarkdownDocument(text).blocks.filterIsInstance<MdBlock.Paragraph>().flatMap {
                it.spans
            }
        assertTrue(spans.isNotEmpty())
        assertTrue(spans.all { it.link == null }, spans.toString())
        assertTrue("c" in spans.joined())
        assertFalse("r1" in spans.joined(), "the link definition is dropped")
    }

    @Test
    fun aBackslashBeforePunctuationIsRemoved() {
        val spans =
            parseMarkdownDocument("a \\*b\\* \\a")
                .blocks
                .filterIsInstance<MdBlock.Paragraph>()
                .single()
                .spans
        assertEquals("a *b* \\a", spans.joined())
    }

    @Test
    fun aGithubAlertIsAQuote() {
        val quote = parseMarkdownDocument("> [!NOTE]\n> careful").blocks.single()
        assertTrue(quote is MdBlock.Quote)
    }

    @Test
    fun anEmptyTextGivesAnEmptyDocument() {
        assertEquals(emptyList(), parseMarkdownDocument("").blocks)
    }
}
