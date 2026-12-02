package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * #1583: the template scanner reads by code point. Keywords, `@` names, paths and argument names
 * follow upstream's `expression_parser.py`.
 */
class ExpressionTemplateParserIdentifierTest {

    private fun refused(template: String, expected: String) {
        val e =
            assertFailsWith<ExpressionParseException>(template) {
                ExpressionTemplateParser.parse(template)
            }
        assertTrue(expected in e.message.orEmpty(), "$template: ${e.message}")
    }

    private fun parsed(template: String) = ExpressionTemplateParser.parse(template)

    @Test
    fun aCharacterOutsideXidContinueEndsAPathAndIsLeftOver() {
        for (t in
            listOf(
                "\${a\u00BD}",
                "\${a\uD83D\uDE80}",
                "\${true\u00BD}",
                "\${true/x}",
                "\${null.x}",
            )) {
            refused(t, "Unexpected characters")
        }
        refused("\${/a~1b}", "Unexpected characters")
        refused("\${a\uD835}", "Unexpected characters")
        refused("\${\uD835}", "Unexpected characters")
    }

    @Test
    fun anArgumentNameIsXidContinueFollowedByAColon() {
        refused("\${add(\u00BD: 1)}", "after argument name")
        refused("\${f(: 1)}", "Expected an argument name")
    }

    @Test
    fun anAtNameIsAsciiAndNeedsParentheses() {
        refused("\${@1()}", "Invalid identifier starting with '@'")
        refused("\${@\u00E4()}", "Invalid identifier starting with '@'")
        refused("\${@index}", "Expected '(' after function name")
        refused("\${@foo}", "Expected '(' after function name")
        // L14: upstream reports a name followed by anything but `(` the same way.
        refused("\${@index.x}", "Expected '(' after function name")
    }

    @Test
    fun validTokensAreKept() {
        assertEquals(
            listOf<ExpressionPart>(ExpressionPart.Path("\uD842\uDFB7")),
            parsed("\${\uD842\uDFB7}"),
        )
        for (path in
            listOf("/a\u0301", ".\u0301", "null\u00DF", "trueish", "/items/-1", "../x", "-.")) {
            assertEquals(
                listOf<ExpressionPart>(ExpressionPart.Path(path)),
                parsed("\${$path}"),
                path,
            )
        }
        val call = parsed("\${@index(offset: 1)}").single() as ExpressionPart.Call
        assertEquals("@index", call.name)
        assertEquals(listOf("offset"), call.args.keys.toList())
        assertEquals("@index", (parsed("\${@index()}").single() as ExpressionPart.Call).name)
    }
}
