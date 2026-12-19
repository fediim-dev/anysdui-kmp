package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LEAF_BASE_UNITS
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.MAX_LEAF_PATTERN_STEPS
import dev.fediim.anysdui.validation.validation.NOT_A_LEAF
import dev.fediim.anysdui.validation.validation.leafDefinitionError
import dev.fediim.anysdui.validation.validation.validateTreeImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** #1577: a property value is checked against the catalog `$defs` leaf it reaches. */
class LeafDefinitionValidationTest {

    /** `§` stands for `$` so the JSON below stays readable. */
    private fun json(text: String): JsonObject =
        Json.parseToJsonElement(text.replace('§', '$')).jsonObject

    private val types = "https://a2ui.org/specification/v1_0/common_types.json#/§defs"

    private fun validator(
        defs: String,
        properties: String = """"p": {"§ref": "#/§defs/Leaf"}""",
    ): CatalogValidator =
        CatalogValidator.fromJsonObject(
            json(
                """{"catalogId": "c",
                    "components": {"Box": {"type": "object",
                        "properties": {"id": {"type": "string"}, "component": {"const": "Box"}, $properties},
                        "required": ["id", "component"]}},
                    "§defs": {$defs}}"""
            )
        )

    private fun check(
        validator: CatalogValidator,
        body: String,
        componentId: String = "b",
    ): List<A2uiError.Validation> =
        validator.validateComponent(
            json("""{"id": "$componentId", "component": "Box", $body}"""),
            "s",
            null,
            "c",
        )

    private fun valid(validator: CatalogValidator, body: String) {
        assertEquals(emptyList(), check(validator, body), body)
    }

    private fun invalid(validator: CatalogValidator, body: String) {
        val errors = check(validator, body)
        assertEquals(1, errors.size, "$body: $errors")
        assertEquals(A2uiError.INVALID_VALUE, errors[0].detailCode, body)
        assertTrue("does not match its catalog definition" in errors[0].message, errors[0].message)
    }

    private val selectBox by lazy {
        validator(
            defs =
                """
                "Weight": {"type": "number", "minimum": 1},
                "ColorToken": {"type": "string", "enum": ["primary", "secondary", "accent"]},
                "ColorValue": {"anyOf": [{"§ref": "#/§defs/ColorToken"},
                    {"type": "string", "pattern": "^#[0-9a-fA-F]{6}$"}]},
                "SelectOption": {"type": "object",
                    "properties": {"label": {"type": "string"}, "value": {"type": "string"}, "component": {"type": "string"}},
                    "required": ["label", "value"]},
                "CompositeOption": {"type": "object",
                    "allOf": [{"§ref": "#/§defs/SelectOption"},
                        {"type": "object", "properties": {"disabled": {"type": "boolean"}}}],
                    "unevaluatedProperties": false}
                """,
            properties =
                """
                "label": {"§ref": "$types/DynamicString"},
                "color": {"§ref": "#/§defs/ColorValue"},
                "weight": {"§ref": "#/§defs/Weight"},
                "options": {"type": "array", "items": {"§ref": "#/§defs/SelectOption"}},
                "composite": {"§ref": "#/§defs/CompositeOption"}
                """,
        )
    }

    @Test
    fun theLeafDefsConformanceCaseValidsAreAccepted() {
        valid(
            selectBox,
            """"label": "Choose", "color": "primary", "weight": 3,
               "options": [{"label": "Dark", "value": "dark", "component": "Icon"}],
               "composite": {"label": "Default", "value": "default", "disabled": false}""",
        )
        valid(selectBox, """"label": "Hex", "color": "#1a2b3c"""")
    }

    @Test
    fun theLeafDefsConformanceCaseInvalidsAreRejectedOnceEach() {
        invalid(selectBox, """"label": "x", "color": "not-a-color"""")
        invalid(selectBox, """"label": "x", "weight": 0""")
        invalid(selectBox, """"label": "x", "options": [{"label": "Only label"}]""")
        invalid(
            selectBox,
            """"label": "x", "composite": {"label": "d", "value": "d", "extra": true}""",
        )
    }

    @Test
    fun oneOfNeedsExactlyOneMatch() {
        val v =
            validator(
                """"Leaf": {"oneOf": [{"type": "string"}, {"type": "string", "enum": ["a"]}]}"""
            )
        invalid(v, """"p": "a"""")
        valid(v, """"p": "b"""")
    }

    @Test
    fun constAndClosedObjectsAreChecked() {
        val v =
            validator(
                """"Leaf": {"type": "object", "properties": {"k": {"const": {"a": [1, "x"]}}},
                    "additionalProperties": false}"""
            )
        valid(v, """"p": {"k": {"a": [1, "x"]}}""")
        invalid(v, """"p": {"k": {"a": [1, "y"]}}""")
        invalid(v, """"p": {"other": 1}""")
    }

    @Test
    fun aChainOfLeafRefsIsFollowed() {
        val v =
            validator(
                """"Weight": {"type": "number", "minimum": 0},
                   "PrimaryWeight": {"§ref": "#/§defs/Weight", "maximum": 10},
                   "Leaf": {"§ref": "#/§defs/PrimaryWeight"}"""
            )
        valid(v, """"p": 5""")
        invalid(v, """"p": 11""")
        invalid(v, """"p": -1""")
    }

    @Test
    fun aPathOrCallObjectIsNotJudged() {
        val v = validator(""""Leaf": {"type": "string", "enum": ["a"]}""")
        valid(v, """"p": {"@path": "/x"}""")
        invalid(v, """"p": "b"""")
    }

    private val tabs by lazy {
        validator(
            defs =
                """
                "TabList": {"type": "array", "items": {"§ref": "#/§defs/TabItem"}},
                "TabItem": {"type": "object",
                    "properties": {"title": {"§ref": "#/§defs/DynamicString"},
                                   "child": {"§ref": "$types/ComponentId"}},
                    "required": ["title", "child"]},
                "DynamicString": {"oneOf": [{"type": "string"}, {"type": "object"}]}
                """,
            properties = """"tabs": {"§ref": "#/§defs/TabList"}""",
        )
    }

    @Test
    fun aTabItemAcceptsALiteralOrABindingTitleAndNeedsItsChild() {
        valid(tabs, """"tabs": [{"title": "A", "child": "c1"}]""")
        valid(tabs, """"tabs": [{"title": {"@path": "/t"}, "child": "c1"}]""")
        invalid(tabs, """"tabs": [{"title": "A"}]""")
    }

    @Test
    fun insideALeafAReferenceToAnotherKindOfDefinitionMatches() {
        val never = """{"type": "string", "enum": ["never"]}"""
        val targets =
            NOT_A_LEAF.map { "#/§defs/$it" } +
                listOf(
                    "#/§defs/Missing",
                    "anysdui_types.m3.json#/§defs/ColorRef",
                    "$types/ComponentId",
                )
        for (target in targets) {
            val definitions = NOT_A_LEAF.joinToString(",") { """"$it": $never""" }
            val v =
                validator(
                    """"Leaf": {"type": "object", "properties": {"a": {"§ref": "$target"}}},
                       $definitions"""
                )
            // The shape rules of the existing walks may object to the value; the leaf check does
            // not.
            val leaf = check(v, """"p": {"a": 1}""").filter { "catalog definition" in it.message }
            assertEquals(emptyList(), leaf, target)
        }
    }

    private val basicWeight by lazy {
        validator(
            """"Weight": {"type": "number"}""",
            properties = """"weight": {"§ref": "#/§defs/Weight"}""",
        )
    }

    @Test
    fun theBasicCatalogWeightKeepsItsExistingVerdicts() {
        valid(basicWeight, """"weight": 0""")
        valid(basicWeight, """"weight": 2.5""")
        val errors = check(basicWeight, """"weight": "abc"""")
        assertEquals(1, errors.size, errors.toString())
        assertTrue(errors[0].message.startsWith("Invalid weight for component property 'weight'"))
        assertEquals(A2uiError.TYPE_MISMATCH, errors[0].detailCode)
    }

    // --- bounds (T5): one message is a validateTreeImpl of 200 components with one allowance

    private class Measured(
        val errors: List<A2uiError.Validation>,
        val allowance: LeafAllowance,
        val elapsed: Duration,
        val name: String,
    ) {
        /** The leaf errors the message gave (the tree caps its errors at 256). */
        val leaf: List<A2uiError.Validation> = errors.filter {
            "does not match its catalog definition" in it.message
        }

        /** The first component with a leaf error, or null. */
        val firstFailure: Int? = leaf.firstOrNull()?.path?.split('/')?.get(2)?.toInt()
    }

    private fun components(count: Int, body: (Int) -> String): List<JsonObject> =
        (0 until count).map { json("""{"id": "b$it", "component": "Box", ${body(it)}}""") }

    private fun measure(
        name: String,
        v: CatalogValidator,
        components: List<JsonObject>,
        allowance: LeafAllowance = LeafAllowance(null),
    ): Measured {
        lateinit var result: ValidationResult
        val elapsed = measureTime {
            result = v.validateTreeImpl(components, "s", ValidationMode.STRICT, "c", allowance)
        }
        println(
            "T5 $name: ${elapsed.inWholeMilliseconds} ms, units ${allowance.unitsSpent}/" +
                "${allowance.unitsCredited}, regex ${allowance.regexCharged}"
        )
        // Every case holds to the counters' bounds, whatever the verdicts.
        assertTrue(allowance.unitsSpent <= allowance.unitsCredited, "$name: units")
        assertTrue(allowance.regexCharged <= MAX_LEAF_PATTERN_STEPS, "$name: regex steps")
        return Measured(result.errors, allowance, elapsed, name)
    }

    /**
     * A wall-clock ceiling per 256 KB, double the slowest target's 2 s (L22): beside other test
     * JVMs on CI the worst case took 2.4 s on the JVM (0.72 s alone). The allowances above are the
     * real bound.
     */
    private fun within(m: Measured, bytes: Long) {
        val seconds = 4.0 * maxOf(1L, (bytes + 262_143) / 262_144)
        assertTrue(m.elapsed < seconds.seconds, "${m.name}: took ${m.elapsed}, bound ${seconds}s")
    }

    /** The size of a message of identical components, from one of them. */
    private fun size(components: List<JsonObject>): Long =
        components.first().toString().length.toLong() * components.size

    private fun message(count: Int = 200, same: String): List<JsonObject> =
        components(count) { same }

    /** The largest `n` for which `(?:[ab]?){n}c` is accepted: the weight-worst accepted pattern. */
    private val worstPattern: String by lazy {
        var low = 1
        var high = SafeRegex.MAX_PROGRAM_WEIGHT
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (SafeRegex.compile("(?:[ab]?){$middle}c") is SafeRegex.Verdict.Accepted) low = middle
            else high = middle - 1
        }
        "(?:[ab]?){$low}c"
    }

    private fun worstRegex(): A2uiRegex =
        (SafeRegex.compile(worstPattern) as SafeRegex.Verdict.Accepted).regex

    private val shortValue = "abababababababababab" + "c"

    private fun worstPatternCatalog(properties: Int): CatalogValidator =
        validator(
            """"Leaf": {"type": "string", "pattern": "$worstPattern"}""",
            (0 until properties).joinToString(",") { """"p$it": {"§ref": "#/§defs/Leaf"}""" },
        )

    private fun worstPatternBody(properties: Int): String =
        (0 until properties).joinToString(",") { """"p$it": "$shortValue"""" }

    @Test
    fun theTwentyTwoSecondCaseIsBoundedByTheMessagesRegexAllowance() {
        val v = worstPatternCatalog(64)
        val msg = message(same = worstPatternBody(64))
        val regex = worstRegex()
        val perTest = regex.stepBound(shortValue) + shortValue.length
        val analysis = SafeRegex.analysisSteps(worstPattern).toLong()
        val warmK = (MAX_LEAF_PATTERN_STEPS / perTest).toInt()
        val coldK = ((MAX_LEAF_PATTERN_STEPS - analysis - regex.buildVisits) / perTest).toInt()

        val first = measure("22.5 s case", v, msg)
        val k = leafIndex(first)
        assertTrue(k in coldK..warmK, "k $k outside $coldK..$warmK")
        assertTrue(first.allowance.unitsSpent <= 167_936, "units ${first.allowance.unitsSpent}")
        within(first, size(msg))

        // Warm: the cache holds the pattern, so the cut is exactly the warm one.
        val tree = measure("22.5 s case, warm", v, msg)
        assertEquals(warmK, leafIndex(tree))
        val composite =
            LeafAllowance(null).let { leaf ->
                val result =
                    CompositeCatalogValidator.of(v)
                        .validateTree(msg, "s", ValidationMode.STRICT, "c", leaf)
                Measured(result.errors, leaf, Duration.ZERO, "composite")
            }
        assertEquals(tree.errors, composite.errors)
        assertEquals(tree.allowance.unitsSpent, composite.allowance.unitsSpent)
        assertEquals(tree.allowance.regexCharged, composite.allowance.regexCharged)
    }

    @Test
    fun theWorstForTheAnalysisAt256KbSpendsBothAllowances() {
        val patterns = 120
        val zeros = (0 until 120_000).joinToString(",") { "0" }
        // The last branch is the one that matches, so every element walks all 5,000.
        val branches =
            (0 until 5_000).joinToString(",") {
                if (it == 4_999) """{"type": "number"}""" else """{"type": "string"}"""
            }
        val v =
            validator(
                """"Leaf": {"type": "array", "items": {"§ref": "#/§defs/Branches"}},
                   "Branches": {"anyOf": [$branches]},
                   "Pat": {"type": "string", "pattern": "$worstPattern"}""",
                """"arr": {"§ref": "#/§defs/Leaf"}, """ +
                    (0 until patterns).joinToString(",") { """"p$it": {"§ref": "#/§defs/Pat"}""" },
            )
        val msg = message(count = 1, same = """${worstPatternBody(patterns)}, "arr": [$zeros]""")
        val m = measure("worst for the analysis", v, msg)
        val a = m.allowance
        println(
            "T5 worst for the analysis: units ${a.unitsSpent}/${a.unitsCredited}, regex ${a.regexCharged}"
        )
        assertTrue(a.regexCharged > MAX_LEAF_PATTERN_STEPS / 2, "regex ${a.regexCharged}")
        assertTrue(a.unitsSpent > a.unitsCredited / 2, "units ${a.unitsSpent}/${a.unitsCredited}")
        assertTrue(m.leaf.isNotEmpty(), "fails closed")
        assertTrue(m.errors.any { it.message == SCHEMA_WALK_EXHAUSTED }, "walk bounded")
        within(m, size(msg))
    }

    /** The index of the first failing property over the message: component x 64 + property. */
    private fun leafIndex(m: Measured): Int {
        val first = m.leaf.first()
        val parts = first.path.split('/')
        val consecutive = m.leaf.take(10).map { it.path }
        assertTrue(consecutive.isNotEmpty(), "no leaf error")
        return parts[2].toInt() * 64 + parts[3].removePrefix("p").toInt()
    }

    @Test
    fun theWeightWorstPatternOnALongValueFailsClosedAfterOneScanCharge() {
        val long = "ab".repeat(2048)
        for (distinct in listOf(false, true)) {
            val branches =
                (0 until 64).joinToString(",") {
                    val tail = if (distinct) "c" + "d".repeat(it) else "c"
                    """{"type": "string", "pattern": "${worstPattern.dropLast(1)}$tail"}"""
                }
            val v = validator(""""Leaf": {"anyOf": [$branches]}""")
            val m = measure("long value, distinct=$distinct", v, message(same = """"p": "$long""""))
            assertEquals(200, m.leaf.size)
            val bound = 200L * 4_096 + 64L * SafeRegex.analysisSteps(worstPattern)
            assertTrue(m.allowance.regexCharged <= bound, "regex ${m.allowance.regexCharged}")
            // Each value pays one scan of its 4,096 code points before it fails closed.
            assertTrue(
                m.allowance.regexCharged >= 200L * 4_096,
                "regex ${m.allowance.regexCharged}",
            )
            within(m, size(message(same = """"p": "$long"""")))
        }
    }

    @Test
    fun aPatternTestedTwiceOnOneValueIsScannedAndRunOnce() {
        val twice = "{\"type\": \"string\", \"pattern\": \"$worstPattern\"}"
        val v = validator(""""Leaf": {"allOf": [$twice, $twice]}""")
        val msg = message(count = 1, same = """"p": "$shortValue"""")
        measure("warm-up", v, msg)
        val m = measure("tested twice", v, msg)
        assertEquals(emptyList(), m.leaf)
        // Warm: no analysis, the programs are built. One scan of the value and one run bound.
        val expected = shortValue.length + worstRegex().stepBound(shortValue)
        assertEquals(expected, m.allowance.regexCharged)
    }

    @Test
    fun aTenThousandNameSchemaUnderAllOfAndAnyOfIsExactAndWithinItsCredit() {
        val names = (0 until 10_000).joinToString(",") { """"n$it": {}""" }
        val v =
            validator(
                """"Leaf": {"allOf": [{"properties": {$names}}], "anyOf": [{"properties": {$names}}],
                    "unevaluatedProperties": false}"""
            )
        val keys = (0 until 10_000).joinToString(",") { """"n$it": 1""" }
        val ok = measure("10k names", v, message(same = """"p": {$keys}"""))
        assertEquals(emptyList(), ok.leaf)
        assertTrue(ok.allowance.unitsSpent <= 200L * 80_008 + LEAF_BASE_UNITS)
        val bad = measure("10k names, one extra", v, message(same = """"p": {$keys, "extra": 1}"""))
        assertEquals(200, bad.leaf.size)
        // About 22 MB per component: 86 x 256 KB in all, at most 2 s each on the slowest target.
        within(ok, size(message(same = """"p": {$keys}""")))
        within(bad, size(message(same = """"p": {$keys, "extra": 1}""")))
    }

    @Test
    fun aFourThousandTokenEnumIsHashedOncePerMessage() {
        val tokens = (0 until 4_000).joinToString(",") { "\"token$it\"" }
        val v = validator(""""Leaf": {"enum": [$tokens]}""")
        val ok = measure("4000 tokens, last", v, message(same = """"p": "token3999""""))
        assertEquals(emptyList(), ok.leaf)
        assertTrue(ok.allowance.unitsSpent < 50_000, "units ${ok.allowance.unitsSpent}")
        val bad = measure("4000 tokens, absent", v, message(same = """"p": "token4000""""))
        assertEquals(200, bad.leaf.size)
        within(ok, size(message(same = """"p": "token3999"""")))
    }

    @Test
    fun aFiveThousandNameRequiredListIsExactAndACopiedOneFailsClosed() {
        val required = (0 until 5_000).joinToString(",") { "\"r$it\"" }
        val present = (0 until 5_000).joinToString(",") { "\"r$it\": 1" }
        val v = validator(""""Leaf": {"type": "object", "required": [$required]}""")
        val ok = measure("5000 required, all present", v, message(same = """"p": {$present}"""))
        assertEquals(emptyList(), ok.leaf)
        assertTrue(ok.allowance.unitsSpent <= 200L * 40_008 + LEAF_BASE_UNITS)
        val bad = measure("5000 required, one present", v, message(same = """"p": {"r0": 1}"""))
        assertEquals(200, bad.leaf.size)

        val copies = (0 until 5_000).joinToString(",") { "\"r0\"" }
        val adversarial = validator(""""Leaf": {"type": "object", "required": [$copies]}""")
        val m =
            measure("5000 copies of one name", adversarial, message(same = """"p": {"r0": 1}"""))
        assertEquals(13, m.firstFailure)
    }

    @Test
    fun aFiveThousandBranchAnyOfFailsClosedAfterSixComponents() {
        val members = (0 until 5_000).joinToString(",") { "{}" }
        val v = validator(""""Leaf": {"anyOf": [$members]}""")
        val m = measure("anyOf of 5000", v, message(same = """"p": "x""""))
        assertEquals(6, m.firstFailure)
    }

    @Test
    fun deepRefChainsAndWideRefTreesAreAcceptedInEveryComponent() {
        val chain =
            (0 until 64).joinToString(",") {
                val body =
                    if (it == 63) """{"type": "string"}""" else """{"§ref": "#/§defs/c${it + 1}"}"""
                """"c$it": $body"""
            }
        val deep = validator(""""Leaf": {"§ref": "#/§defs/c0"}, $chain""")
        assertEquals(
            emptyList(),
            measure("64-deep chain", deep, message(same = """"p": "x"""")).leaf,
        )
        val tree =
            (0 until 30).joinToString(",") {
                """"t$it": {"allOf": [{"§ref": "#/§defs/t${it + 1}"}, {"§ref": "#/§defs/t${it + 1}"}]}"""
            }
        val wide = validator(""""Leaf": {"§ref": "#/§defs/t0"}, $tree, "t30": {"type": "string"}""")
        assertEquals(emptyList(), measure("2-wide tree", wide, message(same = """"p": "x"""")).leaf)
    }

    @Test
    fun anEnumAndAConstOfTenThousandLeavesDifferingAtTheLastLeaf() {
        fun leaves(last: Int) =
            (0 until 10_000).joinToString(",") { """"k$it": ${if (it == 9_999) last else 1}""" }
        val v =
            validator(
                """"Leaf": {"enum": [{${leaves(2)}}]}, "Same": {"const": {${leaves(2)}}}""",
                """"p": {"§ref": "#/§defs/Leaf"}, "q": {"§ref": "#/§defs/Same"}""",
            )
        for (name in listOf("p", "q")) {
            val bad = measure("$name differs", v, message(same = """"$name": {${leaves(3)}}"""))
            assertEquals(200, bad.leaf.size)
            val same = measure("$name equal", v, message(same = """"$name": {${leaves(2)}}"""))
            assertEquals(emptyList(), same.leaf)
        }
    }

    @Test
    fun anEnumOfFiveThousandLongTokensFailsEveryValueClosedInAOneComponentMessage() {
        val tokens =
            (0 until 5_000).joinToString(",") {
                "\"" + "t".repeat(11) + it.toString().padStart(4, '0') + "\""
            }
        val v = validator(""""Leaf": {"enum": [$tokens]}""")
        val m = measure("5000 long tokens", v, message(count = 1, same = """"p": "x""""))
        assertEquals(1, m.leaf.size)
    }

    @Test
    fun hashedAndPairwiseEnumsGiveTheSameVerdicts() {
        val filler = (0 until 20).joinToString(",") { "\"f$it\"" }
        val digits41 = "12345678901234567890123456789012345678901"
        val common = """1, 0, $digits41, "1", true, null, {"a": 1}"""
        val v =
            validator(
                """"Big": {"enum": [$filler, $common]}, "Small": {"enum": [$common]}""",
                """"p": {"§ref": "#/§defs/Big"}, "q": {"§ref": "#/§defs/Small"}""",
            )
        val cases =
            mapOf(
                "1" to true,
                "1.0" to true,
                "1e0" to true,
                "10e-1" to true,
                "-0" to true,
                "0.0" to true,
                "\"1\"" to true,
                "\"1.0\"" to false,
                "$digits41.0" to true,
                "12345678901234567890123456789012345678902" to false,
                "2" to false,
                "true" to true,
                "\"true\"" to false,
                "null" to true,
                """{"a": 1.0}""" to true,
                """{"a": 2}""" to false,
                "\"f19\"" to true,
            )
        for ((value, expected) in cases) {
            val big = check(v, """"p": $value""")
            val small = check(v, """"q": $value""")
            val smallMatches = small.isEmpty()
            // "f19" is only in the large enum.
            val expectedSmall = if (value == "\"f19\"") false else expected
            assertEquals(expected, big.isEmpty(), "hashed: $value")
            assertEquals(expectedSmall, smallMatches, "pairwise: $value")
        }
    }

    @Test
    fun aValueAtTheJsonDepthLimitUnderAFiveHundredTwelveDeepChainFailsClosed() {
        val chain =
            (0 until 512).joinToString(",") {
                val body =
                    if (it == 511) """{"type": "object"}"""
                    else """{"§ref": "#/§defs/c${it + 1}"}"""
                """"c$it": $body"""
            }
        val defs = json("""{"Leaf": {"§ref": "#/§defs/c0"}, $chain}""")
        val nested = (0 until MAX_JSON_DEPTH - 4).fold("1") { inner, _ -> """{"a": $inner}""" }
        val value = Json.parseToJsonElement(nested)
        // The leaf walk alone: it stops at its own depth bound, without a stack overflow.
        val error =
            leafDefinitionError(
                "p",
                json(""""{"§ref": "#/§defs/Leaf"}""".trim('"')),
                value,
                defs,
                "s",
                "/p",
                LeafAllowance(null),
            )
        assertEquals(A2uiError.INVALID_VALUE, error?.detailCode)
        // Through the validator the call walk reports the bound first; the one error stands.
        val v = validator(defs.toString().removePrefix("{").removeSuffix("}"))
        assertEquals(1, check(v, """"p": $nested""").size)
    }

    // --- length-proportional charges

    private fun failsClosedFast(m: Measured) {
        assertEquals(1, m.leaf.size, "${m.name}: ${m.errors}")
        assertTrue(m.elapsed < 2.seconds, "${m.name}: took ${m.elapsed}")
    }

    @Test
    fun aQuarterMillionDigitValueUnderAWideAnyOfFailsClosedFast() {
        val members = (0 until 32_768).joinToString(",") { """{"minimum": 0}""" }
        val v = validator(""""Leaf": {"anyOf": [$members]}""")
        val digits = "7".repeat(250_000)
        failsClosedFast(
            measure("250k digit value", v, message(count = 1, same = """"p": $digits"""))
        )
    }

    @Test
    fun aHugeBoundLiteralAgainstAHundredThousandNumbersFailsClosedFast() {
        val v =
            validator(
                """"Leaf": {"type": "array", "items": {"type": "number", "minimum": ${"1".repeat(128_000)}}}"""
            )
        val numbers = (0 until 100_000).joinToString(",") { "1" }
        failsClosedFast(
            measure("128k digit minimum", v, message(count = 1, same = """"p": [$numbers]"""))
        )
    }

    @Test
    fun aQuarterMillionCharKeyUnderManyOneKeyObjectsFailsClosedFast() {
        val key = "k".repeat(250_000)
        val members = (0 until 1_000).joinToString(",") { """{"m$it": 1}""" }
        val byEnum = validator(""""Leaf": {"enum": [$members]}""")
        failsClosedFast(
            measure("long key, enum", byEnum, message(count = 1, same = """"p": {"$key": 1}"""))
        )
        val anyOf = (0 until 100).joinToString(",") { """{"properties": {"a": {}}}""" }
        val byAnyOf = validator(""""Leaf": {"anyOf": [$anyOf]}""")
        failsClosedFast(
            measure("long key, anyOf", byAnyOf, message(count = 1, same = """"p": {"$key": 1}"""))
        )
    }

    @Test
    fun aLongNestedRequiredNameOverManyElementsFailsClosedFast() {
        val name = "r".repeat(200_000)
        val v =
            validator(
                """"Leaf": {"type": "array", "items": {"anyOf": [{"required": ["$name"]}]}}"""
            )
        val elements = (0 until 30_000).joinToString(",") { """{"a": 0}""" }
        failsClosedFast(
            measure("long nested required", v, message(count = 1, same = """"p": [$elements]"""))
        )
        // Values that hold the name are valid, and each lookup is charged by the name's length
        // (L34); a flat charge of 1 would spend far less.
        val holders = (0 until 3).joinToString(",") { """{"$name": 0}""" }
        val valid =
            measure("long required, valid", v, message(count = 1, same = """"p": [$holders]"""))
        assertEquals(emptyList(), valid.leaf)
        assertTrue(
            valid.allowance.unitsSpent >= 3L * (name.length / 64),
            "spent ${valid.allowance.unitsSpent}",
        )
    }

    @Test
    fun aLongRefUnderAWideAnyOfOverALargeArrayStaysWithinItsCredit() {
        val name = "D".repeat(1_000)
        val members = (0 until 100).joinToString(",") { """{"§ref": "#/§defs/$name"}""" }
        val v = validator(""""Leaf": {"anyOf": [$members]}, "$name": {}""")
        val numbers = (0 until 100_000).joinToString(",") { "1" }
        val m = measure("1000 char ref", v, message(count = 1, same = """"p": [$numbers]"""))
        assertEquals(emptyList(), m.leaf)
        assertTrue(m.elapsed < 2.seconds, "took ${m.elapsed}")
    }

    @Test
    fun legitimateLongKeysAndLongNumbersAreStillAccepted() {
        val key = "k".repeat(200)
        val v =
            validator(
                """"Leaf": {"type": "object", "properties": {"$key": {"type": "number", "minimum": 0,
                    "maximum": 1e50}}, "additionalProperties": false}"""
            )
        val forty = "1".repeat(40)
        val m = measure("long key and number", v, message(same = """"p": {"$key": $forty}"""))
        assertEquals(emptyList(), m.errors)
    }

    @Test
    fun aWalkPastTheDepthLimitFailsClosed() {
        val depth = 8 * MAX_JSON_DEPTH + 8
        var schema: JsonElement = JsonObject(emptyMap())
        var value: JsonElement = JsonPrimitive(1)
        repeat(depth) {
            schema = JsonObject(mapOf("items" to schema))
            value = JsonArray(listOf(value))
        }
        val error =
            leafDefinitionError(
                "p",
                schema as JsonObject,
                value,
                JsonObject(emptyMap()),
                "s",
                "/p",
                LeafAllowance(null),
            )
        assertEquals(A2uiError.INVALID_VALUE, error?.detailCode)
    }
}
