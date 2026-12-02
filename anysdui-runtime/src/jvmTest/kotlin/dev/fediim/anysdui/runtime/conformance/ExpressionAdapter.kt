package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.validation.ExpressionParseException
import dev.fediim.anysdui.validation.ExpressionPart
import dev.fediim.anysdui.validation.ExpressionTemplateParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Runs `parse_expression_template` cases (`core/expressions.yaml`) through
 * [ExpressionTemplateParser].
 *
 * Parts are compared in upstream's shape: a literal is a JSON scalar, a binding is `{path}`, and a
 * call is `{call, args, returnType: "any"}`. A parse failure is an [ObservedError] with category
 * `ParseError`, matched against `expect_error` by [ErrorExpectation].
 */
object ExpressionAdapter {

    fun run(case: ConformanceCase): CaseOutcome {
        val input =
            (case.raw["input"] as? JsonPrimitive)?.content
                ?: return CaseOutcome.Fail("case has no string `input`")
        val expectedError = case.raw["expect_error"]
        val parts =
            try {
                ExpressionTemplateParser.parse(input)
            } catch (e: ExpressionParseException) {
                if (expectedError == null)
                    return CaseOutcome.Fail("unexpected ParseError: ${e.message}")
                val mismatch =
                    ErrorExpectation.mismatch(
                        expectedError,
                        listOf(ObservedError("ParseError", null, e.message ?: "")),
                    )
                return if (mismatch == null) CaseOutcome.Pass() else CaseOutcome.Fail(mismatch)
            }
        if (expectedError != null)
            return CaseOutcome.Fail(
                "expected an error ($expectedError) but parsed to ${toJson(parts)}"
            )
        val expected =
            case.raw["expect"]
                ?: return CaseOutcome.Fail("case has neither `expect` nor `expect_error`")
        val actual = toJson(parts)
        return if (JsonCompare.equal(actual, expected)) CaseOutcome.Pass()
        else CaseOutcome.Fail("parsed to $actual, expected $expected")
    }

    private fun toJson(parts: List<ExpressionPart>): JsonArray = JsonArray(parts.map(::toJson))

    private fun toJson(part: ExpressionPart): JsonElement =
        when (part) {
            is ExpressionPart.Literal -> part.value
            is ExpressionPart.Path -> buildJsonObject { put("path", part.path) }
            is ExpressionPart.Call ->
                buildJsonObject {
                    put("call", part.name)
                    put("args", JsonObject(part.args.mapValues { (_, arg) -> toJson(arg) }))
                    put("returnType", "any")
                }
        }
}
