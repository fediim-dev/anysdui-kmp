package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** #959: [ChecksEvaluator] over a [CheckScope] that is not the runtime's `RenderScope`. */
class CheckScopeTest {

    /**
     * A scope over a map of paths. [routed] answers calls by `name@catalogId`, which
     * [calledFunctions] records; reading [unansweredPath] inside a check leaves it unanswered.
     */
    private class MapScope(
        private val values: Map<String, JsonElement> = emptyMap(),
        private val routed: Map<String, JsonElement> = emptyMap(),
        private val unansweredPath: String? = null,
        private val textLimit: Int = Int.MAX_VALUE,
    ) : CheckScope {
        override val regexBudget: RegexStepBudget? = null
        val calledFunctions = mutableListOf<String>()
        private var unanswered: Boolean? = null

        override fun resolveValue(element: JsonElement?): JsonElement? {
            val obj = element as? JsonObject ?: return element
            val path = (obj["@path"] as? JsonPrimitive)?.content
            if (path != null) {
                if (path == unansweredPath && unanswered != null) unanswered = true
                return values[path]
            }
            val call = (obj["@call"] as? JsonPrimitive)?.content ?: return element
            val key = "$call@${(obj["catalogId"] as? JsonPrimitive)?.content}"
            calledFunctions += key
            return routed[key]
        }

        override fun requiringAgentAnswers(block: () -> Boolean): Boolean {
            val outer = unanswered
            unanswered = false
            try {
                return block() && unanswered != true
            } finally {
                unanswered = if (outer == null) null else outer || unanswered == true
            }
        }

        override fun refusesText(text: String): Boolean = text.length > textLimit
    }

    private val node = ComponentNode("field", "TextField", buildJsonObject {})

    private fun path(path: String) = buildJsonObject { put("@path", path) }

    private fun requiredRule(valuePath: String) = buildJsonObject {
        putJsonObject("condition") {
            put("@call", "required")
            putJsonObject("args") { put("value", path(valuePath)) }
        }
        put("message", "Name is required")
    }

    private fun routedRule(message: String) = buildJsonObject {
        putJsonObject("condition") {
            put("@call", "isUnique")
            put("catalogId", "urn:test:catalog")
        }
        put("message", message)
    }

    @Test
    fun aBuiltInCheckReadsItsValueThroughTheScope() {
        val filled = MapScope(values = mapOf("/name" to JsonPrimitive("Ada")))
        assertTrue(ChecksEvaluator.evaluateRule(requiredRule("/name"), node, filled).isValid)

        val result = ChecksEvaluator.evaluateRule(requiredRule("/name"), node, MapScope())
        assertEquals(CheckResult(isValid = false, message = "Name is required"), result)
        assertTrue(
            filled.calledFunctions.isEmpty(),
            "a check the evaluator implements is never read as a call through the scope",
        )
    }

    @Test
    fun aMessageTheScopeRefusesIsPassedOver() {
        val answer = buildJsonObject {
            put("valid", false)
            put("message", "This name is already taken")
        }
        val routed = mapOf("isUnique@urn:test:catalog" to answer)

        val ruleMessageFits =
            ChecksEvaluator.evaluateRule(
                routedRule("Taken"),
                node,
                MapScope(routed = routed, textLimit = 5),
            )
        assertEquals("Taken", ruleMessageFits.message)

        val neitherFits =
            ChecksEvaluator.evaluateRule(
                routedRule("Not unique"),
                node,
                MapScope(routed = routed, textLimit = 5),
            )
        assertEquals("Invalid value", neitherFits.message)
    }

    /**
     * A name outside the check functions is read through [CheckScope.resolveValue] with the rule's
     * `catalogId`, or none; a scope with no value for it fails the rule with the rule's message.
     *
     * A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation & Check
     * Rules › `DynamicBoolean` and `CheckRule` Coercion, rule 2 (ba4c47ba)
     */
    @Test
    fun anUnknownCheckIsRoutedWithTheRulesCatalogIdAndItsAnswerIsRead() {
        val answer = buildJsonObject {
            put("valid", false)
            put("message", "Taken")
            put("code", "DUPLICATE")
            put("severity", "warning")
        }
        val scope = MapScope(routed = mapOf("isUnique@urn:test:catalog" to answer))

        val result = ChecksEvaluator.evaluateRule(routedRule("fallback"), node, scope)

        // L5: the rule's message wins over the routed answer's.
        assertEquals(CheckResult(false, "fallback", "DUPLICATE", CheckSeverity.WARNING), result)
        assertEquals(listOf("isUnique@urn:test:catalog"), scope.calledFunctions)

        val notRouted = ChecksEvaluator.evaluateRule(routedRule("fallback"), node, MapScope())
        assertEquals(CheckResult(isValid = false, message = "fallback"), notRouted)

        // A rule that names no catalog asks with null: the scope's own catalog.
        val ownCatalog = MapScope(routed = mapOf("isUnique@null" to JsonPrimitive(true)))
        val unnamed = buildJsonObject { putJsonObject("condition") { put("@call", "isUnique") } }
        assertTrue(ChecksEvaluator.evaluateRule(unnamed, node, ownCatalog).isValid)
        assertEquals(listOf("isUnique@null"), ownCatalog.calledFunctions)
    }

    @Test
    fun aConditionThatWouldPassFailsWhileAnAgentCallItReadHasNoAnswer() {
        val rule = buildJsonObject {
            put("condition", path("/ok"))
            put("message", "Still checking")
        }
        val values = mapOf("/ok" to JsonPrimitive(true))

        assertTrue(ChecksEvaluator.evaluateRule(rule, node, MapScope(values = values)).isValid)

        val pending = MapScope(values = values, unansweredPath = "/ok")
        assertEquals(
            CheckResult(isValid = false, message = "Still checking"),
            ChecksEvaluator.evaluateRule(rule, node, pending),
        )
        assertFalse(ChecksEvaluator.evaluateCondition(path("/ok"), node, pending))
    }

    /**
     * #1075: the value of `numeric` is a number when it is a JSON number or text written as one, as
     * its bounds have been since #751. Before, the platform parser read it: `.5`, `5.`, `+5` and `
     * 5` passed on every target, `8f` on JVM only and `0x10` on Kotlin/JS only.
     */
    @Test
    fun theValueOfNumericIsReadByTheNumberGrammar() {
        val rule = buildJsonObject {
            put("@call", "numeric")
            putJsonObject("args") {
                put("value", path("/n"))
                put("min", 0)
            }
        }
        fun passes(value: JsonElement) =
            ChecksEvaluator.evaluateCondition(rule, node, MapScope(mapOf("/n" to value)))
        for (value in
            listOf(
                JsonPrimitive(5),
                JsonPrimitive(0.5),
                JsonPrimitive("5"),
                JsonPrimitive("12345"),
                JsonPrimitive("0.5"),
                JsonPrimitive("1e2"),
            )) {
            assertTrue(passes(value), "$value")
        }
        for (text in
            listOf(
                ".5",
                "5.",
                "+5",
                " 5",
                "5 ",
                "010",
                "8f",
                "0x10",
                "NaN",
                "Infinity",
                "",
            )) assertFalse(passes(JsonPrimitive(text)), "\"$text\"")
    }
}
