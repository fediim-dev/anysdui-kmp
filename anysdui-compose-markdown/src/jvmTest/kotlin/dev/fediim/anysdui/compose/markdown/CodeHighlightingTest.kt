package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import dev.snipme.highlights.model.SyntaxLanguage
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #1641: fenced code in a known language is coloured from the theme, within a bounded cost. */
@OptIn(ExperimentalTestApi::class)
class CodeHighlightingTest {

    private val kotlinLine = "val x = \"s\" // c"
    private val annotated = "@A val n = 1 /* c */"
    private val yamlLine = "set: \"s\" # c"

    private val document =
        listOf(
                fence("kotlin", kotlinLine),
                fence("nope", kotlinLine),
                fence("kotlin", annotated),
                fence("yaml", yamlLine),
            )
            .joinToString("\n\n")

    private fun fence(language: String, code: String) = "```$language\n$code\n```"

    private fun spansOf(node: SemanticsNode): List<AnnotatedString.Range<SpanStyle>> =
        node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.spanStyles.orEmpty()

    private fun List<AnnotatedString.Range<SpanStyle>>.has(color: Color, start: Int, end: Int) =
        any {
            it.item.color == color && it.start == start && it.end == end
        }

    private fun nodesWithText(
        test: ComposeUiTest,
        text: String,
    ): List<SemanticsNode> = test.onAllNodesWithText(text).fetchSemanticsNodes()

    @Test
    fun kotlinAnnotationNumberYamlAndPlainBlocksGetTheirRoles() = runComposeUiTest {
        val runs = AtomicInteger()
        val scheme = lightColorScheme()
        setContent {
            CompositionLocalProvider(
                LocalCodeAnalysisObserver provides { runs.incrementAndGet() }
            ) {
                MaterialTheme(scheme) { Markdown(document) }
            }
        }
        waitUntil(timeoutMillis = 10_000) {
            nodesWithText(this, kotlinLine).firstOrNull()?.let { spansOf(it).isNotEmpty() } ==
                true &&
                nodesWithText(this, annotated).firstOrNull()?.let { spansOf(it).isNotEmpty() } ==
                    true &&
                nodesWithText(this, yamlLine).firstOrNull()?.let { spansOf(it).isNotEmpty() } ==
                    true
        }
        waitForIdle()

        val kotlin = spansOf(nodesWithText(this, kotlinLine)[0])
        assertTrue(kotlin.has(scheme.primary, 0, 3), "$kotlin")
        assertTrue(kotlin.has(scheme.tertiary, 8, 11), "$kotlin")
        assertTrue(kotlin.has(scheme.outline, 12, 16), "$kotlin")
        assertTrue(kotlin.has(scheme.onSurfaceVariant, 6, 7), "$kotlin")

        assertTrue(spansOf(nodesWithText(this, kotlinLine)[1]).isEmpty())

        val second = spansOf(nodesWithText(this, annotated).single())
        assertTrue(second.has(scheme.primary, 0, 2), "$second")
        assertTrue(second.has(scheme.secondary, 11, 12), "$second")
        assertTrue(second.has(scheme.outline, 13, 20), "$second")

        val yaml = spansOf(nodesWithText(this, yamlLine).single())
        assertTrue(yaml.has(scheme.tertiary, 5, 8), "$yaml")
        assertTrue(yaml.has(scheme.outline, 9, 12), "$yaml")
        assertFalse(yaml.has(scheme.primary, 0, 3), "$yaml")

        assertEquals(3, runs.get())
    }

    @Test
    fun aThemeChangeRecoloursWithoutAnalysingAgain() = runComposeUiTest {
        val runs = AtomicInteger()
        var scheme by mutableStateOf(lightColorScheme())
        var sentinel by mutableStateOf("val a = 1")
        setContent {
            CompositionLocalProvider(
                LocalCodeAnalysisObserver provides { runs.incrementAndGet() }
            ) {
                MaterialTheme(scheme) {
                    Markdown(fence("kotlin", kotlinLine) + "\n\n" + fence("kotlin", sentinel))
                }
            }
        }
        val light = lightColorScheme()
        waitUntil(timeoutMillis = 10_000) {
            nodesWithText(this, kotlinLine).firstOrNull()?.let { spansOf(it).isNotEmpty() } ==
                true &&
                nodesWithText(this, "val a = 1").firstOrNull()?.let { spansOf(it).isNotEmpty() } ==
                    true
        }
        assertTrue(spansOf(nodesWithText(this, kotlinLine).single()).has(light.primary, 0, 3))
        assertEquals(2, runs.get())

        // The sentinel changes in the same step, so a second run of the first block (if the
        // colours were part of the analysis key) has a real chance to land before the assertion.
        val dark = darkColorScheme()
        scheme = dark
        sentinel = "val b = 2"
        mainClock.advanceTimeBy(HIGHLIGHT_DEBOUNCE.inWholeMilliseconds + 100)
        waitUntil(timeoutMillis = 10_000) {
            nodesWithText(this, "val b = 2").firstOrNull()?.let { spansOf(it).isNotEmpty() } == true
        }
        waitForIdle()
        Thread.sleep(300)
        val spans = spansOf(nodesWithText(this, kotlinLine).single())
        assertTrue(spans.has(dark.primary, 0, 3), "$spans")
        assertEquals(3, runs.get())
    }

    @Test
    fun textChangingInsideTheDebounceIsAnalysedOnceForTheFinalText() = runComposeUiTest {
        val runs = AtomicInteger()
        var code by mutableStateOf("val a = 1")
        val scheme = lightColorScheme()
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(
                LocalCodeAnalysisObserver provides { runs.incrementAndGet() }
            ) {
                MaterialTheme(scheme) { Markdown(fence("kotlin", code)) }
            }
        }
        mainClock.advanceTimeBy(100)
        code = "val b = 2"
        mainClock.advanceTimeBy(100)
        code = "val c = 3"
        mainClock.advanceTimeBy(100)
        assertEquals(0, runs.get())
        mainClock.advanceTimeBy(HIGHLIGHT_DEBOUNCE.inWholeMilliseconds + 100)
        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 10_000) {
            nodesWithText(this, "val c = 3").firstOrNull()?.let { spansOf(it).isNotEmpty() } == true
        }
        waitForIdle()
        Thread.sleep(300)
        assertEquals(1, runs.get())
        assertTrue(spansOf(nodesWithText(this, "val c = 3").single()).has(scheme.primary, 0, 3))
    }

    @Test
    fun theCapAndTheBudgetAreWhatTheIssueAndPlanSay() {
        assertEquals(20_000, MAX_HIGHLIGHT_CHARS)
        assertEquals(25_000_000L, HIGHLIGHT_BUDGET)
        assertEquals(5_000, MAX_HIGHLIGHT_TOKENS)
    }

    private fun blocksOf(markdown: String) =
        parseMarkdownDocument(markdown).blocks.filterIsInstance<MdBlock.CodeBlock>()

    @Test
    fun theCharacterCapIsMeasuredOnTheShownText() {
        assertTrue(blocksOf(fence("kotlin", "a".repeat(20_000))).single().highlighted)
        assertFalse(blocksOf(fence("kotlin", "a".repeat(20_001))).single().highlighted)
        val zeroWidth = 0x200B.toChar().toString()
        val sneaky = "a".repeat(18_850) + zeroWidth.repeat(150)
        assertEquals(19_000, sneaky.length)
        assertFalse(blocksOf(fence("kotlin", sneaky)).single().highlighted)
    }

    @Test
    fun theBudgetAdmitsAtItsCostAndNotOneBelow() {
        val x = "val x = 1; val y = 2"
        val cost = highlightCost(x)
        assertTrue(HighlightBudget(left = cost).admit("kotlin", x))
        assertFalse(HighlightBudget(left = cost - 1).admit("kotlin", x))
    }

    @Test
    fun aRejectedBlockSpendsNothingAndAnAdmittedOneSpends() {
        val big = ";".repeat(460)
        assertTrue(highlightCost(big) > HIGHLIGHT_BUDGET / 2)
        val budget = HighlightBudget()
        assertFalse(budget.admit("nope", big))
        assertFalse(budget.admit(null, big))
        assertTrue(budget.admit("kotlin", big))
        assertFalse(budget.admit("kotlin", big))
        assertTrue(budget.admit("kotlin", "val y = 1"))
    }

    @Test
    fun theBudgetIsSharedByTheWholeDocumentGreedily() {
        val big = ";".repeat(460)
        val blocks =
            blocksOf(
                listOf(
                        fence("kotlin", big),
                        fence("kotlin", big),
                        fence("kotlin", "val y = 1"),
                    )
                    .joinToString("\n\n")
            )
        assertEquals(listOf(true, false, true), blocks.map { it.highlighted })
    }

    @Test
    fun unknownMissingMermaidIndentedAndMathBlocksAreNeverHighlightedAndSpendNothing() {
        val big = ";".repeat(460)
        val text =
            listOf(
                    fence("nope", big),
                    fence("mermaid", big),
                    "```\n$big\n```",
                    "    $big",
                    "\$\$$big\$\$",
                    fence("kotlin", big),
                    fence("kotlin", big),
                )
                .joinToString("\n\n")
        val blocks = parseMarkdownDocument(text).blocks
        assertTrue(blocks.any { it is MdBlock.MathBlock })
        val code = blocks.filterIsInstance<MdBlock.CodeBlock>()
        assertEquals(6, code.size)
        assertEquals(listOf(false, false, false, false, true, false), code.map { it.highlighted })
    }

    @Test
    fun codeOverTheCapRendersWithoutSpansAndIsNeverAnalysed() = runComposeUiTest {
        val runs = AtomicInteger()
        // Full of tokens, so it would be coloured if it were analysed.
        val long = "val x = 1;".repeat(2_100)
        assertTrue(long.length > MAX_HIGHLIGHT_CHARS)
        setContent {
            CompositionLocalProvider(
                LocalCodeAnalysisObserver provides { runs.incrementAndGet() }
            ) {
                MaterialTheme(lightColorScheme()) { Markdown(fence("kotlin", long)) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { nodesWithText(this, long).isNotEmpty() }
        mainClock.advanceTimeBy(HIGHLIGHT_DEBOUNCE.inWholeMilliseconds + 100)
        waitForIdle()
        Thread.sleep(300)
        assertTrue(spansOf(nodesWithText(this, long).single()).isEmpty())
        assertEquals(0, runs.get())
    }

    @Test
    fun codeWithMoreTokensThanTheCapStaysPlain() {
        val kotlin = highlightLanguage("kotlin")!!
        assertNull(analyzeCode(kotlin, "in\n".repeat(6_666)))
        assertNotNull(analyzeCode(kotlin, "in\n".repeat(100)))
        assertEquals(MAX_HIGHLIGHT_TOKENS, analyzeCode(kotlin, "in\n".repeat(5_000))?.size)
        assertNull(analyzeCode(kotlin, "in\n".repeat(5_001)))
    }

    @Test
    fun languagesAndAliasesMapCaseInsensitively() {
        fun syntax(name: String?) = highlightLanguage(name)?.syntax?.name
        for (name in listOf("kotlin", "kt", "kts", "KT")) assertEquals("KOTLIN", syntax(name))
        for (name in listOf("js", "javascript", "jsx", "mjs", "cjs")) {
            assertEquals("JAVASCRIPT", syntax(name))
        }
        for (name in listOf("ts", "tsx", "typescript")) assertEquals("TYPESCRIPT", syntax(name))
        for (name in listOf("py", "python")) assertEquals("PYTHON", syntax(name))
        for (name in listOf("sh", "bash", "shell", "zsh")) assertEquals("SHELL", syntax(name))
        val others =
            mapOf(
                "java" to "JAVA",
                "swift" to "SWIFT",
                "rs" to "RUST",
                "rust" to "RUST",
                "golang" to "GO",
                "go" to "GO",
                "h" to "C",
                "c" to "C",
                "hpp" to "CPP",
                "c++" to "CPP",
                "cc" to "CPP",
                "cxx" to "CPP",
                "cpp" to "CPP",
                "cs" to "CSHARP",
                "csharp" to "CSHARP",
                "dart" to "DART",
                "rb" to "RUBY",
                "ruby" to "RUBY",
                "php" to "PHP",
                "pl" to "PERL",
                "perl" to "PERL",
                "coffee" to "COFFEESCRIPT",
                "coffeescript" to "COFFEESCRIPT",
            )
        for ((name, expected) in others) assertEquals(expected, syntax(name), name)
        for (name in listOf("yml", "yaml", "YAML")) {
            assertEquals(
                HighlightLanguage(SyntaxLanguage.SHELL, false),
                highlightLanguage(name),
            )
        }
        assertTrue(highlightLanguage("kotlin")!!.keywords)
        assertTrue(highlightLanguage("sh")!!.keywords)
        for (name in listOf("mermaid", "nope", "", null)) assertNull(
            highlightLanguage(name),
            "$name",
        )
    }

    @Test
    fun highlightCostHasItsHandComputedValues() {
        assertEquals(0L, highlightCost(""))
        // Linear term only: 100 * 4.
        assertEquals(400L, highlightCost("word"))
        // n=2, s=2: 2*2 + 100*2 + 60 * 2^2.
        assertEquals(444L, highlightCost(";;"))
        // n=3, s=2: 3*2 + 100*3 + 60 * (1 + 1); letters are not symbols.
        assertEquals(426L, highlightCost(";a,"))
        // n=3, s=2 (digits count, the space does not): 3*2 + 300 + 60 * 2^2.
        assertEquals(546L, highlightCost("1 1"))
        // n=6, s=1: 6*1 + 600 + 60 * 1, plus 6 * |a@| for the one annotation word.
        assertEquals(678L, highlightCost("aaa a@"))
        // n=4, s=1, one '#', longest line 2 ("a#"): 4*1 + 400 + 60 * 1 + 10 * 2 * 1.
        assertEquals(484L, highlightCost("a#\nb"))
        // A carriage return also ends a line: n=5, s=2 ('"' twice), longest line 2:
        // 5*2 + 500 + 60 * 4 + 10 * 2 * 2.
        assertEquals(790L, highlightCost("\"a\r\"b"))
    }

    private val colors =
        CodeColors(Color.Red, Color.Green, Color.Blue, Color.Cyan, Color.Magenta, Color.Gray)

    private fun surrogatePair() = "${0xD83D.toChar()}${0xDE00.toChar()}"

    @Test fun analyzingAwkwardAndWorstCaseKotlinNeverThrows() = neverThrows("kotlin")

    @Test fun analyzingAwkwardAndWorstCaseYamlNeverThrows() = neverThrows("yaml")

    @Test fun analyzingAwkwardAndWorstCasePythonNeverThrows() = neverThrows("python")

    @Test fun analyzingAwkwardAndWorstCaseCNeverThrows() = neverThrows("c")

    /** Every input gives tokens that lie in range, so [highlightedCode] drops none. */
    private fun neverThrows(language: String) {
        val inputs =
            listOf(
                "",
                "0x",
                "-",
                "@",
                "\"",
                "/* never closed",
                "\"\"\" never closed",
                "val a = 1\r\nval b = 2\r\n",
                "val s = \"${surrogatePair()}\" // ${surrogatePair()}",
                "val s = \"<U+202E>\" // <U+200B>",
                ";".repeat(2_000),
                ".,:;".repeat(500),
                "@a ".repeat(667),
                "\"\";".repeat(667),
                "\"\"(".repeat(667),
                "\"\" in ".repeat(334),
                "\"\" 1 ".repeat(400),
                "x1 " + "1 ".repeat(999),
                "a".repeat(1_000) + "\n" + "#\n".repeat(500),
                "\"" + "\\\"".repeat(999),
                "/*a".repeat(667),
                "inininin\"\"".repeat(200),
                "a".repeat(1_000) + " " + "a".repeat(998) + "@",
                "a".repeat(1_000) + " aaaaaaa@".repeat(111),
            )
        for (input in inputs) {
            val tokens = analyzeCode(highlightLanguage(language)!!, input)
            assertNotNull(tokens, input.take(20))
            assertTrue(tokens.all { it.start >= 0 && it.start < it.end && it.end <= input.length })
            assertEquals(input, highlightedCode(input, tokens, colors).text)
        }
    }

    @Test
    fun highlightedCodeDropsTokensOutsideTheText() {
        val tokens =
            listOf(
                CodeToken(-1, 2, TokenKind.Keyword),
                CodeToken(2, 2, TokenKind.Keyword),
                CodeToken(1, 9, TokenKind.Keyword),
                CodeToken(0, 1, TokenKind.Keyword),
            )
        val styled = highlightedCode("abc", tokens, colors)
        assertEquals(1, styled.spanStyles.size)
        assertEquals(0, styled.spanStyles.single().start)
    }

    @Test
    fun yamlKeepsItsCommentsAndStringsButNotShellKeywords() {
        val tokens = analyzeCode(highlightLanguage("yaml")!!, yamlLine)!!
        assertFalse(tokens.any { it.kind == TokenKind.Keyword })
        assertTrue(tokens.any { it.kind == TokenKind.Comment })
        assertTrue(tokens.any { it.kind == TokenKind.Str })
    }
}
