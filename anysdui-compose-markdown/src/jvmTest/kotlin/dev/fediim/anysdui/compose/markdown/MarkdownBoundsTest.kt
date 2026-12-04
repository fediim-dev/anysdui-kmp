package dev.fediim.anysdui.compose.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * #1640: the limits of [parseMarkdownDocument] on untrusted input. Every over-limit input gives the
 * plain fallback and every accepted extreme gives its parsed document. There is no wall-clock
 * assertion (the basic MarkdownTest convention): timings are taken outside the test suite.
 */
class MarkdownBoundsTest {

    private fun plain(text: String) =
        MarkdownDocument(listOf(MdBlock.Paragraph(listOf(MdSpan(text)))))

    private fun parse(text: String) = parseMarkdownDocument(text, deadline = Duration.INFINITE)

    private fun assertPlain(text: String, message: String) =
        assertEquals(plain(text), parse(text), message)

    private fun assertParsed(text: String, message: String) =
        assertTrue(parse(text) != plain(text), message)

    // --- limits --------------------------------------------------------------------------------

    @Test
    fun theLimitsAreTheIssuesNumbers() {
        // The other tests derive their inputs from these constants, so a changed constant would
        // move both sides of each boundary; this pins the values #1640 states.
        assertEquals(64_000, MAX_MARKDOWN_CHARS)
        assertEquals(32, MAX_MARKDOWN_NESTING)
        assertEquals(2_000, MAX_MARKDOWN_BLOCKS)
        assertEquals(1_000, MAX_TABLE_CELLS)
        assertEquals(8_000, ASYNC_PARSE_CHARS)
    }

    @Test
    fun tooDeepALineIsPlainBeforeTheParserRuns() {
        // isActive is the parser's cancellation check: no call means the library never started.
        var checks = 0
        val deep = "> ".repeat(MAX_MARKDOWN_NESTING + 1) + "x"
        assertEquals(plain(deep), parseMarkdownDocument(deep, isActive = { checks++ > -1 }))
        assertEquals(0, checks, "the prescan returns before the parser")
        for (marker in listOf(">\t", "-\t", "1.\t")) {
            val tabbed = marker.repeat(MAX_MARKDOWN_NESTING + 1) + "x"
            checks = 0
            assertEquals(plain(tabbed), parseMarkdownDocument(tabbed, isActive = { checks++ > -1 }))
            assertEquals(0, checks, "a tab after ${marker.trim()} counts as a level")
        }
        val shallow = "> ".repeat(MAX_MARKDOWN_NESTING) + "x"
        parseMarkdownDocument(shallow, isActive = { checks++ > -1 })
        assertTrue(checks > 0, "an accepted text reaches the parser")
    }

    // --- length --------------------------------------------------------------------------------

    @Test
    fun sixtyFourThousandCharactersParseAndOneMoreIsPlain() {
        val at = "# " + "a".repeat(MAX_MARKDOWN_CHARS - 2)
        assertEquals(MAX_MARKDOWN_CHARS, at.length)
        assertParsed(at, "64,000 characters parse")
        val over = at + "a"
        assertPlain(over, "64,001 characters are plain")
    }

    // --- nesting -------------------------------------------------------------------------------

    private fun quotes(depth: Int) = "> ".repeat(depth) + "x"

    private fun bullets(depth: Int) = (0 until depth).joinToString("\n") { "  ".repeat(it) + "- x" }

    private fun emphasis(depth: Int) = "*a ".repeat(depth) + "x" + " a*".repeat(depth)

    @Test
    fun quoteNestingOfThirtyTwoParsesAndThirtyThreeIsPlain() {
        assertParsed(quotes(MAX_MARKDOWN_NESTING), "32 quote levels")
        assertPlain(quotes(MAX_MARKDOWN_NESTING + 1), "33 quote levels")
    }

    @Test
    fun listNestingOfThirtyTwoParsesAndThirtyThreeIsPlain() {
        assertParsed(bullets(MAX_MARKDOWN_NESTING), "32 list levels")
        assertPlain(bullets(MAX_MARKDOWN_NESTING + 1), "33 list levels")
    }

    @Test
    fun inlineNestingOfThirtyTwoParsesAndThirtyThreeIsPlain() {
        val at = parse(emphasis(MAX_MARKDOWN_NESTING))
        assertTrue((at.blocks.single() as MdBlock.Paragraph).spans.all { it.italic }, "32 levels")
        assertPlain(emphasis(MAX_MARKDOWN_NESTING + 1), "33 levels")
    }

    // --- blocks --------------------------------------------------------------------------------

    @Test
    fun twoThousandBlocksParseAndOneMoreIsPlain() {
        val at = "---\n\n".repeat(MAX_MARKDOWN_BLOCKS)
        assertEquals(MAX_MARKDOWN_BLOCKS, parse(at).blocks.size)
        assertPlain("---\n\n".repeat(MAX_MARKDOWN_BLOCKS + 1), "2,001 blocks")
    }

    // --- table cells ---------------------------------------------------------------------------

    private fun table(columns: Int, rows: Int): String {
        val line = "|" + "a|".repeat(columns)
        val separator = "|" + "-|".repeat(columns)
        return (listOf(line, separator) + List(rows - 1) { line }).joinToString("\n")
    }

    @Test
    fun aTableOfOneThousandCellsIsKeptWhole() {
        val parsed = parse(table(columns = 8, rows = 125)).blocks.single() as MdBlock.Table
        assertEquals(124, parsed.rows.size)
        assertEquals(MAX_TABLE_CELLS, parsed.header.size + parsed.rows.sumOf { it.size })
    }

    @Test
    fun rowsPastOneThousandCellsAreDropped() {
        val parsed = parse(table(columns = 8, rows = 126)).blocks.single() as MdBlock.Table
        assertEquals(124, parsed.rows.size)
        val wide = parse(table(columns = 1_001, rows = 2)).blocks.single() as MdBlock.Table
        assertEquals(MAX_TABLE_CELLS, wide.alignments.size)
        assertEquals(emptyList(), wide.rows)
    }

    private fun cellCount(blocks: List<MdBlock>): Int =
        blocks.filterIsInstance<MdBlock.Table>().sumOf { t ->
            t.header.size + t.rows.sumOf { it.size }
        }

    @Test
    fun theCellBudgetIsSharedByEveryTableOfTheDocument() {
        val columns = 31
        val header = "|" + "a|".repeat(columns)
        val separator = "|" + "-|".repeat(columns)
        val padded = "$header\n$separator\n|a|\n\n"
        val text = padded.repeat(300)
        assertTrue(text.length <= MAX_MARKDOWN_CHARS, "${text.length}")
        val blocks = parse(text).blocks
        val cells = cellCount(blocks)
        assertTrue(cells in 1..MAX_TABLE_CELLS, "cells: $cells")
        assertTrue(blocks.filterIsInstance<MdBlock.Table>().size < 300)
    }

    @Test
    fun twoSmallTablesUnderTheBudgetStayWhole() {
        val small = "|a|b|\n|-|-|\n|c|d|\n|e|f|\n\n"
        val tables = parse(small + small).blocks.filterIsInstance<MdBlock.Table>()
        assertEquals(2, tables.size)
        assertTrue(tables.all { it.rows.size == 2 })
    }

    @Test
    fun everyListItemCountsAsABlock() {
        val text = "-\n".repeat(32_000)
        assertEquals(plain(text), parse(text))
        val few = "- a\n".repeat(100)
        assertEquals(100, (parse(few).blocks.single() as MdBlock.ListBlock).items.size)
    }

    /** Expires after [reads] reads of the clock, so only a later check can see it expire. */
    private class ExpiringClock(private val reads: Int) : TimeSource {
        var count = 0

        override fun markNow(): TimeMark =
            object : TimeMark {
                override fun elapsedNow(): Duration =
                    if (++count > reads) 1.hours else Duration.ZERO
            }
    }

    @Test
    fun aClockThatExpiresAtTheLastCheckStillGivesTheFallback() {
        val text = "a *b* c\n\n".repeat(600)
        val counting = ExpiringClock(Int.MAX_VALUE)
        assertTrue(parseMarkdownDocument(text, timeSource = counting).blocks.size == 600)
        val total = counting.count
        assertTrue(total > 0)
        // The walk is the last to read the clock, so the last read decides.
        assertEquals(
            plain(text),
            parseMarkdownDocument(text, timeSource = ExpiringClock(total - 1)),
        )
        assertEquals(
            600,
            parseMarkdownDocument(text, timeSource = ExpiringClock(total)).blocks.size,
        )
    }

    // --- deadline and cancellation -------------------------------------------------------------

    private object ExpiredClock : TimeSource {
        override fun markNow(): TimeMark =
            object : TimeMark {
                override fun elapsedNow(): Duration = 1.hours
            }
    }

    @Test
    fun aParseThatIsPastItsDeadlineIsPlain() {
        val text = "# Title\n\nbody"
        assertParsed(text, "the same text parses with time to spare")
        assertEquals(plain(text), parseMarkdownDocument(text, timeSource = ExpiredClock))
    }

    @Test
    fun aParseThatIsNoLongerActiveIsPlain() {
        val text = "# Title\n\nbody"
        assertEquals(plain(text), parseMarkdownDocument(text, isActive = { false }))
    }

    // --- hostile input -------------------------------------------------------------------------

    private val hostile: Map<String, String> =
        mapOf(
            "tab quotes" to ">\t".repeat(32_000),
            "tab bullets" to "-\t".repeat(32_000),
            "tab numbers" to "1.\t".repeat(21_000),
            "empty items" to "-\n".repeat(32_000),
            "quotes" to "> ".repeat(32_000),
            "bullets" to "- ".repeat(32_000),
            "brackets" to "[".repeat(MAX_MARKDOWN_CHARS),
            "backticks" to "`".repeat(MAX_MARKDOWN_CHARS),
            "stars" to "*".repeat(MAX_MARKDOWN_CHARS),
            "tildes" to "~".repeat(MAX_MARKDOWN_CHARS),
            "dollars" to "$".repeat(MAX_MARKDOWN_CHARS),
            "underscores" to "_".repeat(MAX_MARKDOWN_CHARS),
            "mix" to "[*`~_> - \$".repeat(MAX_MARKDOWN_CHARS / 10),
            "link openers" to "[a](".repeat(MAX_MARKDOWN_CHARS / 4),
            "bracket pairs" to "[a]".repeat(MAX_MARKDOWN_CHARS / 3),
            "angle brackets" to "<".repeat(MAX_MARKDOWN_CHARS),
            "table pipes" to "|".repeat(MAX_MARKDOWN_CHARS),
            "deep indent" to (" ".repeat(60) + "- x\n").repeat(1_000),
        )

    @Test
    fun hostileInputNeverThrowsAndGivesADocument() {
        for ((name, text) in hostile) {
            val document = parseMarkdownDocument(text)
            assertTrue(document.blocks.isNotEmpty(), name)
        }
    }

    @Test
    fun theAcceptedExtremesGiveTheirDocuments() {
        val paragraph = "word ".repeat(12_800).trim()
        val fenced = "```\n" + "x\n".repeat(31_990) + "```"
        assertEquals(1, parse(paragraph).blocks.size)
        val fence = parse(fenced).blocks.single() as MdBlock.CodeBlock
        assertEquals(31_990 * 2 - 1, fence.code.length)
        for (text in listOf("[", "*", "`", "_", "~").map { it.repeat(ASYNC_PARSE_CHARS) }) {
            val document = parse(text)
            assertTrue(document == plain(text) || document.blocks.isNotEmpty())
        }
    }
}
