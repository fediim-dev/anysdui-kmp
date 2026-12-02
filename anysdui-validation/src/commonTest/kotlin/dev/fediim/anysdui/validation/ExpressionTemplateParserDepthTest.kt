package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * #1205 L22: the parser accepts interpolations and call arguments nested to upstream's limit, 100,
 * and refuses one more. Runs on every target, so it also shows the recursion fits each one's stack.
 */
class ExpressionTemplateParserDepthTest {

    private fun interpolations(levels: Int) = "\${".repeat(levels) + "x" + "}".repeat(levels)

    private fun callArguments(levels: Int) =
        "\${" + "f(a: ".repeat(levels - 1) + "x" + ")".repeat(levels - 1) + "}"

    @Test
    fun interpolationsAtTheLimitParseAndOneMoreIsRefused() {
        assertEquals(100, ExpressionTemplateParser.MAX_DEPTH)
        assertEquals(
            listOf<ExpressionPart>(ExpressionPart.Path("x")),
            ExpressionTemplateParser.parse(interpolations(100)),
        )
        val e =
            assertFailsWith<ExpressionParseException> {
                ExpressionTemplateParser.parse(interpolations(101))
            }
        assertTrue("Max recursion depth" in e.message.orEmpty(), e.message)
    }

    @Test
    fun callArgumentsAtTheLimitParseAndOneMoreIsRefused() {
        ExpressionTemplateParser.parse(callArguments(100))
        val e =
            assertFailsWith<ExpressionParseException> {
                ExpressionTemplateParser.parse(callArguments(101))
            }
        assertTrue("Max recursion depth" in e.message.orEmpty(), e.message)
    }
}
