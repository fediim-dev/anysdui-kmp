package dev.fediim.anysdui.validation

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * FN-01 #337 bound tests (C6): an over-long expression, over-deep nesting and an over-long
 * evaluation each fail with a diagnostic and never crash.
 */
class ExpressionEvaluatorTest {

    private val diagnostics = mutableListOf<String>()
    private lateinit var previousHandler: (String) -> Unit

    @BeforeTest
    fun captureDiagnostics() {
        previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
    }

    @AfterTest
    fun restoreDiagnostics() {
        SduiDiagnostics.handler = previousHandler
    }

    private fun formatString(template: String): JsonElement = buildJsonObject {
        put("@call", "formatString")
        put("args", buildJsonObject { put("value", template) })
    }

    private fun evaluate(value: JsonElement): JsonElement =
        ExpressionEvaluator.evaluate(value, EvalContext(resolvePath = { JsonPrimitive("x") }))

    private fun callWith(name: String, args: Map<String, JsonElement>): JsonElement =
        evaluate(
            buildJsonObject {
                put("@call", name)
                put("args", JsonObject(args))
            }
        )

    private fun values(vararg v: JsonElement): Map<String, JsonElement> =
        mapOf("values" to JsonArray(v.toList()))

    private fun valid(b: Boolean): JsonElement = buildJsonObject { put("valid", b) }

    @Test
    fun testAndOrNotReadOperandsByTheDynamicBooleanTable() {
        assertEquals(
            JsonPrimitive(false),
            callWith("and", values(JsonPrimitive(1), JsonPrimitive("non-empty"))),
        )
        assertEquals(
            JsonPrimitive(false),
            callWith("or", values(JsonPrimitive(0), JsonPrimitive("yes"))),
        )
        assertEquals(JsonPrimitive(false), callWith("or", values(JsonNull, buildJsonObject {})))
        assertEquals(JsonPrimitive(true), callWith("not", mapOf("value" to JsonPrimitive("hello"))))
        assertEquals(
            JsonPrimitive(true),
            callWith("and", values(JsonPrimitive("TRUE"), JsonPrimitive(2))),
        )
        assertEquals(
            JsonPrimitive(false),
            callWith("and", values(JsonPrimitive(1), JsonPrimitive(""))),
        )
        assertEquals(JsonPrimitive(true), callWith("and", values(valid(true), JsonPrimitive(true))))
        assertEquals(JsonPrimitive(true), callWith("or", values(valid(false), valid(true))))
        assertEquals(
            JsonPrimitive(false),
            callWith("and", values(valid(false), JsonPrimitive(true))),
        )
    }

    @Test
    fun testGroupingReadsTheDynamicBooleanTableAndAbsentIsGrouped() {
        fun format(grouping: JsonElement?): JsonElement =
            callWith(
                "formatNumber",
                buildMap {
                    put("value", JsonPrimitive(1234567))
                    put("decimals", JsonPrimitive(0))
                    if (grouping != null) put("grouping", grouping)
                },
            )
        val grouped = format(null)
        assertTrue((grouped as JsonPrimitive).content.length > 7)
        val plain = JsonPrimitive("1234567")
        assertEquals(plain, format(JsonPrimitive(0)))
        assertEquals(plain, format(JsonPrimitive("false")))
        assertEquals(plain, format(valid(false)))
        assertEquals(grouped, format(JsonPrimitive(true)))
    }

    // #1205 L4: an object that breaks the reserved-key grammar is a literal, not a binding or call.
    @Test
    fun testObjectBreakingTheReservedKeyGrammarIsALiteral() {
        val mixedPath = buildJsonObject {
            put("@path", "/x")
            put("extra", 1)
        }
        val extraCallKey = buildJsonObject {
            put("@call", "formatString")
            put("args", buildJsonObject { put("value", "hi") })
            put("extra", 1)
        }
        val bothKeys = buildJsonObject {
            put("@path", "/x")
            put("@call", "formatString")
        }
        for (shape in listOf(mixedPath, extraCallKey, bothKeys)) {
            assertEquals(shape, evaluate(shape), "$shape")
        }
    }

    // Test specification (b): a 10,001-character expression.
    @Test
    fun testExpressionLongerThanLimitFailsWithDiagnostic() {
        val result = evaluate(formatString("a".repeat(10_001)))

        assertEquals(JsonNull, result)
        assertTrue(
            diagnostics.any { "length" in it },
            "Expected a length diagnostic, got $diagnostics",
        )
    }

    // #1205 L22: upstream's interpolation limit, 100: the limit evaluates, one more fails.
    @Test
    fun testInterpolationDepth100EvaluatesAndDepth101FailsWithDiagnostic() {
        fun nested(levels: Int) = "\${".repeat(levels) + "'x'" + "}".repeat(levels)

        assertEquals(JsonPrimitive("x"), evaluate(formatString(nested(100))))
        assertTrue(diagnostics.isEmpty(), "$diagnostics")

        assertEquals(JsonNull, evaluate(formatString(nested(101))))
        assertTrue(
            diagnostics.any { "Max recursion depth of 100" in it },
            "Expected a depth diagnostic, got $diagnostics",
        )
    }

    // #1917: the bound is the most calls a message can carry (25): it evaluates, one more fails.
    @Test
    fun testCallDepthAtTheBoundEvaluatesAndOneMoreFailsWithDiagnostic() {
        fun chain(calls: Int): JsonElement {
            var value: JsonElement = JsonPrimitive("x")
            repeat(calls) {
                val inner = value
                value = buildJsonObject {
                    put("@call", "formatString")
                    put("args", buildJsonObject { put("value", inner) })
                }
            }
            return value
        }

        assertEquals(JsonPrimitive("x"), evaluate(chain(ExpressionEvaluator.MAX_CALL_DEPTH)))
        assertTrue(diagnostics.isEmpty(), "$diagnostics")

        assertEquals(JsonNull, evaluate(chain(ExpressionEvaluator.MAX_CALL_DEPTH + 1)))
        assertTrue(
            diagnostics.any { "Max recursion depth of 25" in it },
            "Expected a depth diagnostic, got $diagnostics",
        )
    }

    // #1917: template calls count toward the same bound; formatString itself is the first.
    @Test
    fun testTemplateCallsAtTheBoundEvaluateAndOneMoreFails() {
        fun template(calls: Int) = buildJsonObject {
            put("@call", "formatString")
            put(
                "args",
                buildJsonObject {
                    put(
                        "value",
                        "\${" + "not(value: ".repeat(calls) + "true" + ")".repeat(calls) + "}",
                    )
                },
            )
        }

        assertEquals(
            JsonPrimitive("true"),
            evaluate(template(ExpressionEvaluator.MAX_CALL_DEPTH - 1)),
        )
        assertTrue(diagnostics.isEmpty(), "$diagnostics")

        assertEquals(JsonNull, evaluate(template(ExpressionEvaluator.MAX_CALL_DEPTH)))
        assertTrue(
            diagnostics.any { "Max recursion depth of 25" in it },
            "Expected a depth diagnostic, got $diagnostics",
        )
    }

    // Test specification (b): a step count over the limit.
    @Test
    fun testStepCountOverLimitFailsWithDiagnostic() {
        val template = "\${/a}".repeat(1_001)

        val result = evaluate(formatString(template))

        assertEquals(JsonNull, result)
        assertTrue(
            diagnostics.any { "steps" in it },
            "Expected a step-limit diagnostic, got $diagnostics",
        )
    }

    // Test specification (b), "no crash": an unsupported, non-ASCII formatDate token fails with a
    // diagnostic.
    @Test
    fun testUnsupportedDateTokenFailsWithDiagnosticAndNoCrash() {
        val call = buildJsonObject {
            put("@call", "formatDate")
            put(
                "args",
                buildJsonObject {
                    put("value", "2026-09-04T12:00:00Z")
                    put("format", "é")
                },
            )
        }

        val result = evaluate(call)

        assertEquals(JsonNull, result)
        assertTrue(
            diagnostics.any { "not supported" in it },
            "Expected a token diagnostic, got $diagnostics",
        )
    }

    // PR #386 review: a template read from the data model is plain text, never interpolated.
    @Test
    fun testTemplateFromDataModelIsNotInterpolated() {
        val paths =
            mapOf("/t" to JsonPrimitive("\${/secret}"), "/secret" to JsonPrimitive("hidden"))
        val call = buildJsonObject {
            put("@call", "formatString")
            put("args", buildJsonObject { put("value", buildJsonObject { put("@path", "/t") }) })
        }

        val result = ExpressionEvaluator.evaluate(call, EvalContext(resolvePath = { paths[it] }))

        assertEquals(JsonPrimitive("\${/secret}"), result)
    }

    /**
     * Every expression form the generated `formatString` description names
     * (`FormatFunctionDefs.kt`): a path, both quote styles, a number, both booleans, the escape, a
     * nested expression, and a call whose named argument is one.
     */
    @Test
    fun testTheExpressionFormsTheCatalogDescribes() {
        val template =
            "\${/p} \${'a'} \${\"b\"} \${-3.14} \${true} \${false} \\\${x} \${\${'n'}} \${formatString(value: \${/p})}"
        assertEquals(
            JsonPrimitive("x a b -3.14 true false \${x} n x"),
            evaluate(formatString(template)),
        )
    }

    // PR #386 security review: formatString output is bounded (ledger fn01-bounds).
    @Test
    fun testOutputOverLimitFailsWithDiagnostic() {
        val big = JsonPrimitive("b".repeat(100))
        val call = formatString("\${/b}".repeat(995))

        val result = ExpressionEvaluator.evaluate(call, EvalContext(resolvePath = { big }))

        assertEquals(JsonNull, result)
        assertTrue(
            diagnostics.any { "output" in it },
            "Expected an output diagnostic, got $diagnostics",
        )
    }

    // PR #386 security review, iteration 2: array nesting is depth-bounded, not only step-bounded.
    @Test
    fun testDeepArrayNestingFailsWithDiagnostic() {
        var value: JsonElement = JsonPrimitive(true)
        repeat(990) { value = JsonArray(listOf(value)) }

        val result = evaluate(value)

        assertEquals(JsonNull, result)
        assertTrue(
            diagnostics.any { "array nesting" in it },
            "Expected an array-depth diagnostic, got $diagnostics",
        )
    }

    // PR #386 security review, iteration 2: bidi overrides and line separators cannot spoof
    // diagnostics.
    @Test
    fun testSanitizeReplacesFormatAndSeparatorCharacters() {
        assertEquals(
            "a\uFFFDb\uFFFDc\uFFFDd",
            ExpressionEvaluator.sanitize("a\u202Eb\u2028c\u2029d", 20),
        )
    }

    /**
     * #387: composition evaluates a value on every pass; the diagnostic for it is reported once,
     * not once per pass.
     */
    @Test
    fun aRepeatedEvaluatorDiagnosticIsReportedOnce() {
        fun unknown(name: String) = buildJsonObject { put("@call", name) }

        repeat(3) { evaluate(unknown("nope")) }
        assertEquals(
            1,
            diagnostics.count { "unknown function 'nope'" in it },
            diagnostics.toString(),
        )
        evaluate(unknown("other"))
        assertEquals(
            1,
            diagnostics.count { "unknown function 'other'" in it },
            "a different message is reported",
        )

        repeat(3) { evaluate(formatString("a".repeat(10_001))) }
        assertEquals(1, diagnostics.count { "evaluation stopped" in it }, diagnostics.toString())

        val throwing =
            EvalContext(
                resolvePath = { null },
                functions = mapOf("boom" to ExpressionFunction { _, _ -> error("defect") }),
            )
        repeat(3) { ExpressionEvaluator.evaluate(unknown("boom"), throwing) }
        assertEquals(1, diagnostics.count { "evaluation failed" in it }, diagnostics.toString())

        SduiDiagnostics.handler = { diagnostics += it }
        evaluate(unknown("nope"))
        assertEquals(
            2,
            diagnostics.count { "unknown function 'nope'" in it },
            "a newly installed sink hears it again",
        )

        repeat(65) { evaluate(unknown("f$it")) }
        evaluate(unknown("nope"))
        assertEquals(
            3,
            diagnostics.count { "unknown function 'nope'" in it },
            "64 messages are remembered, not more",
        )
    }

    private fun token(text: String): JsonPrimitive =
        (kotlinx.serialization.json.Json.parseToJsonElement("[$text]") as JsonArray)[0]
            as JsonPrimitive

    /**
     * #1075: an unquoted token that is no JSON number is text to a template and no number to a
     * function, on every target.
     */
    @Test
    fun anUnquotedTokenThatIsNoJsonNumberIsNotReadAsANumber() {
        assertEquals("8", ExpressionEvaluator.stringify(token("8.0")))
        assertEquals("8.5", ExpressionEvaluator.stringify(token("8.5")))
        for (text in listOf("8f", "+8", "08", "8.", "0x8")) assertEquals(
            text,
            ExpressionEvaluator.stringify(token(text)),
            text,
        )

        fun formatNumber(value: JsonPrimitive) =
            evaluate(
                buildJsonObject {
                    put("@call", "formatNumber")
                    put(
                        "args",
                        buildJsonObject {
                            put("value", value)
                            put("decimals", 0)
                        },
                    )
                }
            )
        assertEquals(JsonPrimitive("8"), formatNumber(token("8")))
        // #1948: a value that is no number formats as "" (upstream functions.yaml).
        for (text in listOf("+8", "08", "8.", "8f", "0x8")) assertEquals(
            JsonPrimitive(""),
            formatNumber(token(text)),
            text,
        )
    }

    /**
     * A pin, with no change behind it: the template lexer admits only a minus, digits, a
     * point and an exponent before the platform parser converts the literal, and for such texts
     * JVM, Kotlin/JS and Wasm agree.
     */
    @Test
    fun aNumberLiteralOfATemplateIsReadAlikeOnEveryTarget() {
        assertEquals(JsonPrimitive("1"), evaluate(formatString("\${01}")))
        assertEquals(JsonPrimitive("1"), evaluate(formatString("\${1.}")))
        assertEquals(JsonPrimitive("-0.5"), evaluate(formatString("\${-.5}")))
        assertEquals(JsonPrimitive("100"), evaluate(formatString("\${1e2}")))
        // #1948: only an ASCII digit starts a number, so a full-width digit is a path segment.
        assertEquals(
            listOf<ExpressionPart>(ExpressionPart.Path("\uFF11")),
            ExpressionTemplateParser.parse("\${\uFF11}"),
        )
    }

    private fun call(name: String, args: JsonElement, catalogId: String? = null) = buildJsonObject {
        put("@call", name)
        catalogId?.let { put("catalogId", it) }
        put("args", args)
    }

    @Test
    fun aFunctionThatRefusesItsArgumentsStopsTheEvaluationAndTellsTheCallerOnce() {
        val failures = mutableListOf<EvaluationFailure>()
        val ctx = EvalContext(resolvePath = { JsonNull }, onFailure = { failures += it })
        val tooFew =
            call("and", buildJsonObject { put("values", JsonArray(listOf(JsonPrimitive(true)))) })

        assertEquals(JsonNull, ExpressionEvaluator.evaluate(tooFew, ctx))
        assertTrue(ctx.stopped)
        assertEquals(listOf(EvaluationFailureKind.EXPRESSION), failures.map { it.kind })
    }

    @Test
    fun eachCallAsksForItsOwnCatalog() {
        val asked = mutableListOf<String?>()
        val ctx =
            EvalContext(
                resolvePath = { JsonNull },
                catalogFailure = { id ->
                    asked += id
                    if (id == null) "no default" else null
                },
            )
        val nested =
            call(
                "formatString",
                buildJsonObject {
                    put("value", call("formatString", buildJsonObject { put("value", "hi") }))
                },
                "basic",
            )

        assertEquals(JsonNull, ExpressionEvaluator.evaluate(nested, ctx))
        assertEquals(listOf<String?>("basic", null), asked)
    }

    // --- #1582 ---

    @Test
    fun aTemplatePartNeverCallsAgentCallAndReportsOnceThroughOnFailure() {
        var offered = 0
        val failures = mutableListOf<EvaluationFailure>()
        val ctx =
            EvalContext(
                resolvePath = { JsonNull },
                agentCall = { _, _, _, _, _ ->
                    offered++
                    JsonPrimitive("answered")
                },
                onFailure = { failures += it },
            )

        val result = ExpressionEvaluator.evaluate(formatString("Rate: \${fetchRate(id: 7)}"), ctx)

        assertEquals(JsonPrimitive("Rate: "), result, "the part renders empty")
        assertEquals(0, offered)
        assertEquals(1, failures.size)
        assertTrue("fetchRate" in failures.single().message, failures.single().message)
        assertEquals(false, ctx.stopped, "the rest of the evaluation goes on")
    }

    @Test
    fun anUnknownAtNameThrowsAndIsNeverOffered() {
        var offered = 0
        val failures = mutableListOf<EvaluationFailure>()
        val ctx =
            EvalContext(
                resolvePath = { JsonNull },
                agentCall = { _, _, _, _, _ ->
                    offered++
                    JsonNull
                },
                onFailure = { failures += it },
            )

        val result =
            ExpressionEvaluator.evaluate(
                call("@unknownSystemFunction", JsonObject(emptyMap())),
                ctx,
            )

        assertEquals(JsonNull, result)
        assertEquals(0, offered)
        assertEquals(EvaluationFailureKind.EXPRESSION, failures.single().kind)
        assertTrue(ctx.stopped)
    }

    @Test
    fun anArgumentThatRaisedUnsettledSkipsTheEnclosingCall() {
        var ran = 0
        val ctx =
            EvalContext(
                resolvePath = { JsonNull },
                functions =
                    mapOf(
                        "probe" to
                            ExpressionFunction { _, _ ->
                                ran++
                                JsonPrimitive("ran")
                            }
                    ),
                agentCall = { _, _, _, context, _ ->
                    context.unsettled++
                    JsonNull
                },
            )
        val pending = call("waits", JsonObject(emptyMap()))

        val skipped =
            ExpressionEvaluator.evaluate(call("probe", buildJsonObject { put("x", pending) }), ctx)
        assertEquals(JsonNull, skipped)
        assertEquals(0, ran, "the enclosing call did not run")
        assertEquals(1, ctx.unsettled)

        val plain =
            ExpressionEvaluator.evaluate(call("probe", buildJsonObject { put("x", "lit") }), ctx)
        assertEquals(JsonPrimitive("ran"), plain)
        assertEquals(1, ran)
    }
}
