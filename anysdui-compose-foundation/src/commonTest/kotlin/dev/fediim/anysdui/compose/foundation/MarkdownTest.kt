package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #340: the Markdown subset of RFC-0004 A.7.2 and its bounds. */
class MarkdownTest {

    private fun inline(input: String): List<MdSpan> = parseMarkdown(input).single().spans

    private fun raw(input: String) = listOf(MdBlock(listOf(MdSpan(input))))

    @Test
    fun emphasisStrongCodeAndLinkBecomeSpans() {
        assertEquals(
            listOf(
                MdSpan("a "),
                MdSpan("b", italic = true),
                MdSpan(" "),
                MdSpan("c", bold = true),
                MdSpan(" "),
                MdSpan("d", code = true),
                MdSpan(" "),
                MdSpan("e", link = "https://a.example/x"),
            ),
            inline("a *b* __c__ `d` [e](https://a.example/x)"),
        )
    }

    @Test
    fun strongNestsInsideEmphasis() {
        assertEquals(
            listOf(
                MdSpan("a ", italic = true),
                MdSpan("b", bold = true, italic = true),
                MdSpan(" c", italic = true),
            ),
            inline("*a **b** c*"),
        )
    }

    @Test
    fun aStarBetweenSpacesAndAnIntrawordUnderscoreAreText() {
        assertEquals(
            listOf(MdSpan("2 * 3 and snake_case_name")),
            inline("2 * 3 and snake_case_name"),
        )
    }

    @Test
    fun paragraphsAndHardBreaksBecomeNewlines() {
        assertEquals(
            listOf(MdSpan("one two\nthree\n\nfour")),
            inline("one\ntwo  \nthree\n\n\nfour"),
        )
        assertEquals(listOf(MdSpan("a\nb")), inline("a\\\nb"))
    }

    @Test
    fun blocksCarryTheirMarkers() {
        val blocks =
            parseMarkdown("# Title\n> quoted\n- item\n1. numbered\n```kotlin\ncode\n```\n---")
        assertEquals(
            listOf(
                MdBlock(listOf(MdSpan("Title")), heading = 1),
                MdBlock(listOf(MdSpan("quoted")), "\n", quote = 1),
                MdBlock(listOf(MdSpan("item")), "\n", marker = "\u2022"),
                MdBlock(listOf(MdSpan("numbered")), "\n", marker = "1."),
                MdBlock(listOf(MdSpan("code", code = true)), "\n", fence = true),
            ),
            blocks,
        )
    }

    @Test
    fun aListKeepsOneItemPerLineAndAParagraphStillFlows() {
        assertEquals(
            listOf(
                MdBlock(listOf(MdSpan("a")), marker = "\u2022"),
                MdBlock(listOf(MdSpan("b")), "\n", marker = "\u2022"),
                MdBlock(listOf(MdSpan("c")), "\n", marker = "\u2022"),
            ),
            parseMarkdown("- a\n- b\n- c"),
        )
        assertEquals(
            listOf(
                MdBlock(listOf(MdSpan("Title")), heading = 1),
                MdBlock(listOf(MdSpan("body text")), "\n"),
            ),
            parseMarkdown("# Title\nbody\ntext"),
        )
    }

    @Test
    fun anUnclosedMarkerStaysInTheTextAndStylesNothing() {
        assertEquals(listOf(MdSpan("*"), MdSpan("Terms apply")), inline("*Terms apply"))
        assertEquals(
            listOf(MdSpan("**"), MdSpan("Note: "), MdSpan("x", code = true), MdSpan(" unclosed")),
            inline("**Note: `x` unclosed"),
        )
        assertEquals(
            listOf(
                MdSpan("a ", bold = true),
                MdSpan("_", bold = true),
                MdSpan("b", bold = true),
                MdSpan(" c"),
            ),
            inline("**a _b** c"),
        )
        for (text in listOf("**_a", "_**a", "***a", "*a **b", "__a *b")) {
            val spans = inline(text)
            assertEquals(text, spans.joinToString("") { it.text }, "markers stay in order")
            assertTrue(spans.none { it.bold || it.italic }, "nothing is styled in $text")
        }
    }

    @Test
    fun tooManySpansFallBackToOnePlainSpan() {
        val many = "*a* ".repeat(MAX_MARKDOWN_SPANS)
        assertEquals(raw(many), parseMarkdown(many))
        assertTrue(inline("*a* ".repeat(100)).size > 1)
    }

    @Test
    fun anImageRendersItsAltTextWithoutALink() {
        assertEquals(
            listOf(MdSpan("see "), MdSpan("a cat")),
            inline("see ![a cat](https://a.example/cat.png)"),
        )
    }

    @Test
    fun referenceLinksAndHtmlStayTextAndAnAutolinkIsALink() {
        assertEquals(
            listOf(
                MdSpan("https://a.example", link = "https://a.example"),
                MdSpan(" [ref][1] <b>bold</b> [alone]"),
            ),
            inline("<https://a.example> [ref][1] <b>bold</b> [alone]"),
        )
    }

    @Test
    fun aRefusedDestinationKeepsTheLabelWithoutALink() {
        assertEquals(listOf(MdSpan("click")), inline("[click](javascript:alert(1))").take(1))
        assertEquals(listOf(MdSpan("mail")), inline("[mail](mailto:a@b.example)"))
    }

    @Test
    fun oversizedOrDeeplyNestedInputIsOnePlainSpan() {
        val long = "*a*" + "x".repeat(MAX_MARKDOWN_CHARS)
        assertEquals(raw(long), parseMarkdown(long))
        val nested =
            "[".repeat(MAX_MARKDOWN_NESTING + 1) + "x" + "]".repeat(MAX_MARKDOWN_NESTING + 1)
        assertEquals(raw(nested), parseMarkdown(nested))
    }

    @Test
    fun aLongRunOfDelimitersReturns() {
        // Worst cases for each scan (PR #539 reviews). No wall-clock assertion: it would be flaky
        // and too
        // loose to catch a regression; these pin the results, and the reviews hold the
        // measurements.
        assertEquals(emptyList(), parseMarkdown(">".repeat(MAX_MARKDOWN_CHARS)))
        assertEquals(emptyList(), parseMarkdown("> ".repeat(MAX_MARKDOWN_CHARS / 2)))
        val noClose = "[](".repeat(MAX_MARKDOWN_CHARS / 3)
        assertEquals(raw(noClose), parseMarkdown(noClose))
        assertTrue(parseMarkdown("[a](".repeat(MAX_MARKDOWN_CHARS / 4 - 1) + "ab)").isNotEmpty())
        assertTrue(parseMarkdown("*a".repeat(MAX_MARKDOWN_CHARS / 2)).isNotEmpty())
        assertEquals(
            MAX_MARKDOWN_CHARS,
            parseMarkdown("a" + "*".repeat(MAX_MARKDOWN_CHARS - 1))
                .flatMap { it.spans }
                .sumOf { it.text.length },
        )
        assertTrue(parseMarkdown("a`".repeat(MAX_MARKDOWN_CHARS / 2 - 1) + "`").isNotEmpty())
        assertTrue(parseMarkdown("[a]".repeat(MAX_MARKDOWN_CHARS / 3)).isNotEmpty())
    }

    /** #592: a destination is a link exactly when `openUrl` would hand it off. */
    @Test
    fun onlyAbsoluteHttpDestinationsWithAPlainHostAreLinks() {
        fun link(destination: String) =
            inline("[x]($destination)").first().also { assertEquals("x", it.text) }.link
        for (accepted in
            listOf(
                "https://a.example/x",
                "HTTP://a.example",
                "https://a.example:8443/x?q=%20#f",
                "https://192.0.2.1/",
                "https://xn--80ak6aa92e.com",
            )) {
            assertEquals(accepted, link(accepted))
        }
        for (refused in
            listOf(
                "javascript:alert(1)",
                "mailto:a@b.example",
                "/relative",
                "a.example",
                "https://user@evil.example",
                "https://\u0430.example",
                "https://",
                "https://a\\b",
                "https://%61.example",
                "https:/x",
                "https:x",
                "https://[::1]/",
                "https://a.example:port",
                "https://a.example:/x",
                "http://2130706433",
                "http://0x7f.1",
                "https://a.example:70000",
                "https://a.example:0",
                "https://-",
                "https://a..example",
            )) {
            assertNull(link(refused), refused)
        }
    }

    private val colors = lightColorScheme()
    private val typography = Typography()

    private fun styled(input: String, click: ((String) -> Unit)? = null) =
        markdownAnnotatedString(parseMarkdown(input), colors, typography, click)

    private fun AnnotatedString.links() = getLinkAnnotations(0, length)

    private fun allSpans(input: String) = parseMarkdown(input).flatMap { it.spans }

    private fun linkOf(input: String) = allSpans(input).single { it.link != null }.link

    /** T11: the text the flat reader at HEAD produced, pinned for inputs without the new syntax. */
    @Test
    fun theTextOfInputsWithoutNewSyntaxIsUnchanged() {
        val pins =
            listOf(
                "# Basic catalog" to "Basic catalog",
                "Every component of the A2UI basic catalog on one surface." to
                    "Every component of the A2UI basic catalog on one surface.",
                "Submit" to "Submit",
                "## Items" to "Items",
                "About this surface" to "About this surface",
                "Inputs write to `/form`; the name check fails until a name is entered." to
                    "Inputs write to /form; the name check fails until a name is entered.",
                "a *b* __c__ `d` [e](https://a.example/x)" to "a b c d e",
                "*a **b** c*" to "a b c",
                "2 * 3 and snake_case_name" to "2 * 3 and snake_case_name",
                "one\ntwo  \nthree\n\n\nfour" to "one two\nthree\n\nfour",
                "a\\\nb" to "a\nb",
                "# Title\nbody\ntext" to "Titlebody text",
                "*Terms apply" to "*Terms apply",
                "**Note: `x` unclosed" to "**Note: x unclosed",
                "**a _b** c" to "a _b c",
                "**_a" to "**_a",
                "_**a" to "_**a",
                "***a" to "***a",
                "*a **b" to "*a **b",
                "__a *b" to "__a *b",
                "see ![a cat](https://a.example/cat.png)" to "see a cat",
                "[click](javascript:alert(1))" to "click)",
                "[mail](mailto:a@b.example)" to "mail",
                "<b>bold</b> [ref][1] [alone]" to "<b>bold</b> [ref][1] [alone]",
            )
        for ((input, text) in pins) assertEquals(text, styled(input).text, input)
    }

    @Test
    fun headingsAreBoldAndSizedFromTheTitleStyles() {
        val annotated = styled("# A\n## B\n### C\n###### F")
        // A paragraph range ends its line itself, so no "\n" sits between blocks (L11).
        assertEquals("ABCF", annotated.text)
        assertEquals(
            listOf(
                typography.titleLarge.lineHeight,
                typography.titleMedium.lineHeight,
                typography.titleSmall.lineHeight,
                typography.titleSmall.lineHeight,
            ),
            annotated.paragraphStyles.map { it.item.lineHeight },
        )
        for (style in
            listOf(typography.titleLarge, typography.titleMedium, typography.titleSmall)) {
            assertTrue(
                annotated.spanStyles.any {
                    it.item.fontSize == style.fontSize && it.item.fontWeight == FontWeight.Bold
                },
                "$style",
            )
        }
        for (text in listOf("####### x", "#x")) {
            assertTrue(parseMarkdown(text).all { it.heading == 0 }, text)
            assertEquals(text, styled(text).text)
        }
    }

    @Test
    fun listItemsNestByIndentAndKeepTheirMarkers() {
        val levels = parseMarkdown("- a\n  - b\n    - c\n- d").map { it.listLevel }
        assertEquals(listOf(0, 1, 2, 0), levels)
        val indents = styled("- a\n  - b").paragraphStyles.map { it.item.textIndent!! }
        assertTrue(indents[1].firstLine.value > indents[0].firstLine.value)
        for (indent in indents) assertTrue(indent.restLine.value > indent.firstLine.value)
        assertEquals("1.", parseMarkdown("1. a").single().marker)
        assertEquals("3)", parseMarkdown("3) x").single().marker)
        // DoD1: the markers are in the returned AnnotatedString, not only in the parse.
        assertEquals("1. a", styled("1. a").text)
        assertEquals("\u2611 a", styled("- [x] a").text)
        assertEquals(
            listOf("\u2610", "\u2611", "\u2611"),
            parseMarkdown("- [ ] t\n- [x] u\n- [X] v").map { it.marker },
        )
        val notATask = parseMarkdown("- [x](https://a.example)").single()
        assertEquals("\u2022", notATask.marker)
        assertEquals("https://a.example", notATask.spans.single().link)
        fun nested(count: Int) = (0 until count).joinToString("\n") { " ".repeat(it * 2) + "- x" }
        assertEquals(32, parseMarkdown(nested(32)).size)
        assertEquals(31, parseMarkdown(nested(32)).last().listLevel)
        assertEquals(1, parseMarkdown(nested(33)).size)
        assertEquals(nested(33), parseMarkdown(nested(33)).single().spans.single().text)
    }

    @Test
    fun quotesAreIndentedInTheVariantColor() {
        val annotated = styled("> q")
        assertTrue(annotated.spanStyles.any { it.item.color == colors.onSurfaceVariant })
        val indent = annotated.paragraphStyles.single().item.textIndent!!
        assertEquals(indent.firstLine, indent.restLine)
        assertEquals(listOf(1, 2), parseMarkdown("> a\n>> b").map { it.quote })
        val inner = parseMarkdown("> # h").single()
        assertEquals(1, inner.quote)
        assertEquals(1, inner.heading)
        assertEquals(32, parseMarkdown(">".repeat(32) + " x").single().quote)
        val tooDeep = ">".repeat(33) + " x"
        assertEquals(raw(tooDeep), parseMarkdown(tooDeep))
    }

    @Test
    fun aFenceIsOneVerbatimMonospaceBlock() {
        val code = "**b** [x](https://a.example)\n  # k\n"
        val annotated = styled("```\n**b** [x](https://a.example)\n  # k\n\n```") {}
        assertEquals(code, annotated.text)
        assertTrue(
            annotated.spanStyles.any {
                it.item.fontFamily == FontFamily.Monospace &&
                    it.item.background == colors.surfaceVariant
            }
        )
        assertTrue(annotated.links().isEmpty())
        assertEquals("a\nb", allSpans("```\na\nb").single().text)
        assertEquals("x\n~~~\ny", allSpans("~~~~\nx\n~~~\ny\n~~~~").single().text)
        assertEquals("x\n~~~", allSpans("```\nx\n~~~").single().text)
        assertEquals(emptyList(), parseMarkdown("```\n```"))
    }

    @Test
    fun doubleTildesStrikeThrough() {
        assertEquals(
            listOf(MdSpan("a", strike = true), MdSpan(" b")),
            inline("~~a~~ b"),
        )
        assertTrue(
            styled("~~a~~ b").spanStyles.any {
                it.item.textDecoration == TextDecoration.LineThrough && it.start == 0 && it.end == 1
            }
        )
        for (text in listOf("~~a", "~a~", "~~~a~~~")) {
            assertEquals(text, inline(text).joinToString("") { it.text })
            assertTrue(inline(text).none { it.strike }, text)
        }
        val link = styled("~~[x](https://a.example)~~") {}.links().single().item
        val decoration = (link as LinkAnnotation.Clickable).styles?.style?.textDecoration
        assertEquals(
            TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough)),
            decoration,
        )
        val spans = allSpans("**a\n- b**")
        assertTrue(spans.none { it.bold })
        assertEquals("**ab**", spans.joinToString("") { it.text })
    }

    @Test
    fun anAutolinkIsALinkOnlyForAnAcceptedDestination() {
        assertEquals("https://a.example/p", linkOf("<https://a.example/p>"))
        for (text in
            listOf(
                "<javascript:x>",
                "<javascript:alert(1)>",
                "<mailto:a@b.example>",
                "<https://a.example x>",
                "<http://2130706433>",
                "<https://a.example/" + "x".repeat(2049 - 18) + ">",
            )) {
            assertEquals(listOf(MdSpan(text)), inline(text), text)
        }
        assertEquals(
            listOf(MdSpan("<"), MdSpan("x", link = "https://a.example"), MdSpan(">")),
            inline("<[x](https://a.example)>"),
        )
        assertEquals(
            listOf(MdSpan("<"), MdSpan("a", italic = true), MdSpan(">")),
            inline("<*a*>"),
        )
    }

    @Test
    fun aBareAddressIsALinkWithoutItsTrailingPunctuation() {
        assertEquals(
            listOf(
                MdSpan("see "),
                MdSpan("https://a.example/p", link = "https://a.example/p"),
                MdSpan("."),
            ),
            inline("see https://a.example/p."),
        )
        assertEquals("https://a.example/x_(y)", linkOf("(https://a.example/x_(y))"))
        assertEquals("https://a.example/x", linkOf("https://a.example/x)"))
        assertEquals("https://a.example/x", linkOf("https://a.example/x?!,:"))
        assertEquals("HTTPS://a.example", linkOf("HTTPS://a.example"))
        assertTrue(allSpans("xhttps://a.example").none { it.link != null })
        assertEquals(
            listOf(MdSpan("https://a.example", italic = true, link = "https://a.example")),
            inline("*https://a.example*"),
        )
        assertEquals(
            listOf(MdSpan("https://a.example", code = true)),
            inline("`https://a.example`"),
        )
        assertTrue(allSpans("```\nhttps://a.example\n```").none { it.link != null })
        assertEquals(listOf(MdSpan("http://2130706433")), inline("http://2130706433"))
        // The bare address cap: 2 048 characters link, 2 049 do not.
        val atCap = "https://a.example/" + "x".repeat(2048 - 18)
        assertEquals(atCap, inline(atCap).single().link)
        val overCap = "https://a.example/" + "x".repeat(2049 - 18)
        assertEquals(listOf(MdSpan(overCap)), inline(overCap))
        assertEquals(
            listOf(MdSpan("see http://2130706433", bold = true)),
            inline("**see http://2130706433**"),
        )
    }

    @Test
    fun everyAutolinkIsOneClickableAndNoneWithoutACallback() {
        val text = "<https://a.example/p> and https://b.example/q and [x](https://c.example)"
        val links = styled(text) {}.links()
        assertEquals(3, links.size)
        assertTrue(links.all { it.item is LinkAnnotation.Clickable })
        assertTrue(styled(text).links().isEmpty())
    }

    @Test
    fun listsAndSpansStayWithinTheCaps() {
        val ok = parseMarkdown("- a\n".repeat(511))
        assertEquals(511, ok.size)
        val over = "- a\n".repeat(513)
        assertEquals(raw(over), parseMarkdown(over))
        val many = "*a* ".repeat(MAX_MARKDOWN_SPANS)
        assertEquals(raw(many), parseMarkdown(many))
    }

    private fun crossingBothCaps(limit: Int): String {
        val text = StringBuilder()
        var k = 1
        while (true) {
            val line = ">".repeat(k) + " - *[\n"
            if (text.length + line.length > limit) return text.toString()
            text.append(line)
            k = k % 40 + 1
        }
    }

    /** T10: pinned results at the cap; the reviews hold the timings (see the PR). */
    @Test
    fun worstCasesForEachScanReturn() {
        val n = MAX_MARKDOWN_CHARS
        val cases =
            listOf(
                "> - *[".repeat(n / 6),
                crossingBothCaps(n),
                "<".repeat(n),
                "<https://a".repeat(n / 10),
                "https://".repeat(n / 8),
                "https://a.example/" + ".".repeat(n - 18),
                "https://a.example/" + ")".repeat(n - 18),
                "h".repeat(n),
                "```\n" + "a\n".repeat(n / 2 - 2),
                (0 until n / 40).joinToString("\n") { " ".repeat(it % 2 * 4) + "- a" },
                " ".repeat(n - 1) + "a",
                "- [ ] ".repeat(n / 6),
                "a~~".repeat(n / 3),
                "(https://a" + ")".repeat(n - 10),
            )
        for (case in cases) {
            assertTrue(case.length <= n)
            assertTrue(parseMarkdown(case).isNotEmpty(), case.take(20))
        }
        // A line of only fence characters opens a fence, and an empty fence is no block.
        assertEquals(emptyList(), parseMarkdown("~~".repeat(n / 2)))
        assertEquals(emptyList(), parseMarkdown("```\n".repeat(n / 4)))
    }
}
