package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * FN-01 #337 ingress bounds for function calls (C6; PR #386 security and PR reviews): nesting is
 * capped exactly where evaluation caps it, hostile depth never overflows the stack, and every call
 * is checked, including calls inside literal templates.
 */
class FunctionCallValidationTest {

    private val dynamicBoolean =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicBoolean"
    private val dynamicString =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicString"
    private val dynamicValue =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicValue"

    private val validator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "urn:test:fn:1.0.0",
          "components": {
            "Toggle": { "type": "object", "properties": { "enabled": { "${'$'}ref": "$dynamicBoolean" } }, "required": [] },
            "Label": { "type": "object", "properties": { "text": { "${'$'}ref": "$dynamicString" } }, "required": [] },
            "Pick": { "type": "object", "properties": { "value": { "${'$'}ref": "$dynamicValue" } }, "required": [] }
          },
          "functions": {
            "formatString": { "returnType": "string", "properties": { "@call": { "const": "formatString" } } },
            "pick": {
              "returnType": "string",
              "properties": {
                "@call": { "const": "pick" },
                "args": { "type": "object", "properties": { "v": { "${'$'}ref": "$dynamicValue" } }, "required": ["v"] }
              }
            },
            "required": {
              "returnType": "validationResult",
              "properties": {
                "@call": { "const": "required" },
                "args": { "type": "object", "properties": { "value": { "${'$'}ref": "$dynamicValue" } }, "required": ["value"] }
              }
            },
            "not": {
              "returnType": "boolean",
              "properties": {
                "@call": { "const": "not" },
                "args": { "type": "object", "properties": { "value": { "${'$'}ref": "$dynamicBoolean" } }, "required": ["value"] }
              }
            }
          }
        }
        """
                .trimIndent()
        )

    /**
     * #423: with no default catalog, the component and the call are named by their cut id and name.
     */
    @Test
    fun testAnUnresolvedCatalogNamesTheComponentAndTheCallByTheirCutNames() {
        val long = "x\n" + "y".repeat(100_000)
        val component =
            validator.validateComponent(
                JsonObject(
                    mapOf("id" to JsonPrimitive(long), "component" to JsonPrimitive("Label"))
                ),
                "s1",
                0,
                null,
            )
        assertTrue(
            component.single().message.startsWith("Component 'x\uFFFDyyy") &&
                component.single().message.length < 200,
            component.single().message.take(120),
        )

        val call =
            validator.validateComponent(
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive("l"),
                        "component" to JsonPrimitive("Label"),
                        "catalogId" to JsonPrimitive("urn:test:fn:1.0.0"),
                        "text" to buildJsonObject { put("@call", long) },
                    )
                ),
                "s1",
                0,
                null,
            )
        assertTrue(
            call.single().message.startsWith("Function call 'x\uFFFDyyy") &&
                call.single().message.length < 200,
            call.single().message.take(120),
        )
    }

    private fun notChain(depth: Int): JsonElement {
        var value: JsonElement = JsonPrimitive(true)
        repeat(depth) {
            val inner = value
            value = buildJsonObject {
                put("@call", "not")
                put("args", buildJsonObject { put("value", inner) })
            }
        }
        return value
    }

    private fun toggle(enabled: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("t"),
                "component" to JsonPrimitive("Toggle"),
                "enabled" to enabled,
            )
        )

    private fun label(text: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("l"),
                "component" to JsonPrimitive("Label"),
                "text" to text,
            )
        )

    private fun formatString(vararg args: Pair<String, String>) = buildJsonObject {
        put("@call", "formatString")
        put("args", buildJsonObject { args.forEach { (k, v) -> put(k, v) } })
    }

    private fun call(name: String, vararg args: Pair<String, JsonElement>) = buildJsonObject {
        put("@call", name)
        put("args", JsonObject(args.toMap()))
    }

    /**
     * A DynamicBoolean slot accepts a call returning a `validationResult`, alone or as a boolean
     * function's argument; a string-returning call is still refused.
     *
     * A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation & Check
     * Rules › `DynamicBoolean` and `CheckRule` Coercion, rule 1 (ba4c47ba)
     */
    @Test
    fun testDynamicBooleanSlotAcceptsAValidationResultCall() {
        val required = call("required", "value" to buildJsonObject { put("@path", "/a") })
        fun strict(enabled: JsonElement) =
            validator.validateTree(listOf(toggle(enabled)), "s", ValidationMode.STRICT)

        assertTrue(strict(required).isValid, "Got ${strict(required).errors}")
        val negated = call("not", "value" to required)
        assertTrue(strict(negated).isValid, "Got ${strict(negated).errors}")
        assertFalse(strict(formatString("value" to "Hi")).isValid)
    }

    // #1917: calls have no limit of their own (upstream 6f15ebe7c6). In a component's top-level
    // property, 23 calls fit the global depth of 50 counted from the message and 24 do not.
    @Test
    fun testCallNestingAtTheGlobalDepthIsAcceptedAndOneMoreIsRejected() {
        val atTheLimit = listOf(toggle(notChain(23)))
        assertTrue(validator.validateTree(atTheLimit, "s", ValidationMode.STRICT).isValid)
        assertEquals(emptyList(), strictMessageErrors(atTheLimit, "s"))

        val past = listOf(toggle(notChain(24)))
        val error = strictMessageErrors(past, "s").single()
        assertEquals(dev.fediim.anysdui.protocol.A2uiError.RECURSION_LIMIT_EXCEEDED, error.code)
        assertTrue(error.message.startsWith("Global recursion limit exceeded"), error.message)
    }

    // #1917 (DEVIATIONS §17 L3): calls inside a template take no JSON depth, so the guard is the
    // limit there; the template's own formatString call is the first of the 25.
    @Test
    fun testTemplateCallsCountTowardTheGuard() {
        fun template(calls: Int) =
            formatString(
                "value" to "\${" + "not(value: ".repeat(calls) + "true" + ")".repeat(calls) + "}"
            )
        val atTheGuard =
            validator.validateTree(listOf(label(template(24))), "s", ValidationMode.STRICT)
        assertTrue(atTheGuard.isValid, "Got ${atTheGuard.errors}")

        val past = validator.validateTree(listOf(label(template(25))), "s", ValidationMode.STRICT)
        val error = past.errors.single()
        assertEquals(
            dev.fediim.anysdui.protocol.A2uiError.RECURSION_LIMIT,
            (error as dev.fediim.anysdui.protocol.A2uiError.Validation).detailCode,
        )
        assertTrue(error.message.startsWith("Global recursion limit exceeded"), error.message)
    }

    @Test
    fun testCallNestingPastTheGuardIsOneRecursionLimitError() {
        val past =
            validator.validateTree(
                listOf(toggle(notChain(ExpressionEvaluator.MAX_CALL_DEPTH + 1))),
                "s",
                ValidationMode.STRICT,
            )
        val error = past.errors.single()
        assertEquals("VALIDATION_FAILED", error.code)
        assertEquals(
            dev.fediim.anysdui.protocol.A2uiError.RECURSION_LIMIT,
            (error as dev.fediim.anysdui.protocol.A2uiError.Validation).detailCode,
        )
        assertTrue(error.message.startsWith("Global recursion limit exceeded"), error.message)

        val atTheGuard =
            validator.validateTree(
                listOf(toggle(notChain(ExpressionEvaluator.MAX_CALL_DEPTH))),
                "s",
                ValidationMode.STRICT,
            )
        assertTrue(atTheGuard.errors.isEmpty(), "Got ${atTheGuard.errors}")
    }

    // Upstream's case chains functions the catalog does not declare: the depth is judged first.
    @Test
    fun testUnrecognizedCallNestingPastTheLimitIsRejectedAsDepth() {
        fun chain(calls: Int): JsonElement {
            var value: JsonElement = JsonPrimitive(true)
            repeat(calls) {
                val inner = value
                value = buildJsonObject {
                    put("@call", "nope")
                    put("args", buildJsonObject { put("v", inner) })
                }
            }
            return value
        }

        val result =
            validator.validateTree(
                listOf(toggle(chain(ExpressionEvaluator.MAX_CALL_DEPTH + 1))),
                "s",
                ValidationMode.STRICT,
            )

        assertTrue(
            result.errors.any { "Global recursion limit exceeded" in it.message },
            "Got ${result.errors}",
        )
    }

    // #1205 L22: upstream's interpolation limit, 100, at ingress.
    @Test
    fun testInterpolationNestingAtTheLimitIsAcceptedAndOneMoreIsRejected() {
        fun template(levels: Int) = "\${".repeat(levels) + "/x" + "}".repeat(levels)

        val atTheLimit =
            validator.validateTree(
                listOf(label(formatString("value" to template(100)))),
                "s",
                ValidationMode.STRICT,
            )
        assertTrue(atTheLimit.isValid, "Got ${atTheLimit.errors}")

        val result =
            validator.validateTree(
                listOf(label(formatString("value" to template(101)))),
                "s",
                ValidationMode.STRICT,
            )
        assertTrue(
            result.errors.any { "Max recursion depth of 100" in it.message },
            "Got ${result.errors}",
        )
    }

    @Test
    fun testHostileCallNestingIsRejectedWithoutStackOverflow() {
        val result =
            validator.validateTree(listOf(toggle(notChain(5_000))), "s", ValidationMode.STRICT)
        assertFalse(result.isValid)
    }

    @Test
    fun testUndeclaredFunctionInsideTemplateIsRejectedAtIngress() {
        val result =
            validator.validateTree(
                listOf(label(formatString("value" to "Hi \${nope()}"))),
                "s",
                ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertTrue(
            result.errors.any { "Unrecognized function 'nope'" in it.message },
            "Got ${result.errors}",
        )
    }

    @Test
    fun testUndeclaredFormatStringArgumentIsRejected() {
        val result =
            validator.validateTree(
                listOf(label(formatString("value" to "Hi", "junk" to "x"))),
                "s",
                ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertTrue(
            result.errors.any { "Undeclared argument 'junk'" in it.message },
            "Got ${result.errors}",
        )
    }

    // PR #386 review, iteration 2: a call inside an array DynamicValue argument is checked like any
    // other call.
    @Test
    fun testUndeclaredFunctionInsideDynamicValueArrayArgumentIsRejected() {
        val call = buildJsonObject {
            put("@call", "pick")
            put(
                "args",
                buildJsonObject {
                    put("v", JsonArray(listOf(buildJsonObject { put("@call", "nope") })))
                },
            )
        }

        val result = validator.validateTree(listOf(label(call)), "s", ValidationMode.STRICT)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { "nope" in it.message }, "Got ${result.errors}")
    }

    // PR #386 review, iteration 3: a DynamicValue component property is never evaluated as an
    // array, so any array passes.
    @Test
    fun testNestedArrayInDynamicValuePropertyIsAccepted() {
        val matrix =
            JsonArray(
                listOf(
                    JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(2))),
                    JsonArray(listOf(JsonPrimitive(3), JsonPrimitive(4))),
                )
            )
        val pick =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("p"),
                    "component" to JsonPrimitive("Pick"),
                    "value" to matrix,
                )
            )

        val result = validator.validateTree(listOf(pick), "s", ValidationMode.STRICT)

        assertTrue(result.isValid, "Got ${result.errors}")
    }

    // --- #421: an agentOnly function cannot be bound in a component (RFC-0004 A.5) ---

    private val callerCatalog = "urn:test:callers:1.0.0"

    private fun types(name: String) =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/$name"

    private val callerValidator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "$callerCatalog",
          "components": {
            "Label": { "type": "object", "properties": { "text": { "${'$'}ref": "${types("DynamicString")}" } }, "required": [] },
            "Button": {
              "type": "object",
              "properties": {
                "action": { "${'$'}ref": "${types("Action")}" },
                "note": { "type": "string" },
                "custom": { "${'$'}ref": "${types("HostDefinedType")}" },
                "checks": { "${'$'}ref": "${types("Checkable")}" },
                "modifier": { "${'$'}ref": "${types("ModifierOps")}" }
              },
              "required": []
            }
          },
          "functions": {
            "formatString": { "returnType": "string", "properties": { "@call": { "const": "formatString" } } },
            "secret": {
              "returnType": "string", "allowedCallers": "agentOnly",
              "properties": { "@call": { "const": "secret" }, "args": { "type": "object", "properties": { "v": { "${'$'}ref": "${types("DynamicValue")}" } } } }
            },
            "open": {
              "returnType": "string", "allowedCallers": "rendererOrAgent",
              "properties": { "@call": { "const": "open" }, "args": { "type": "object", "properties": { "v": { "${'$'}ref": "${types("DynamicValue")}" } } } }
            }
          }
        }
        """
                .trimIndent()
        )

    private fun call(name: String, v: JsonElement? = null) = buildJsonObject {
        put("@call", name)
        if (v != null) put("args", buildJsonObject { put("v", v) })
    }

    private fun callerLabel(text: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("n"),
                "component" to JsonPrimitive("Label"),
                "text" to text,
            )
        )

    private fun button(vararg props: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive("n"), "component" to JsonPrimitive("Button")) + props
        )

    private fun event(vararg props: Pair<String, JsonElement>) =
        JsonObject(mapOf("event" to JsonObject(mapOf("name" to JsonPrimitive("go")) + props)))

    private fun clickable(action: JsonElement) =
        JsonArray(
            listOf(JsonObject(mapOf("type" to JsonPrimitive("clickable"), "action" to action)))
        )

    private fun check(condition: JsonElement) =
        JsonArray(
            listOf(JsonObject(mapOf("condition" to condition, "message" to JsonPrimitive("m"))))
        )

    /**
     * Every component position that carries a function call, built around [name]; the key is the
     * position.
     */
    private fun positions(name: String): Map<String, JsonObject> =
        mapOf(
            "a Dynamic property" to callerLabel(call(name)),
            "a nested argument" to callerLabel(call("open", call(name))),
            "a literal template" to callerLabel(formatString("value" to "Hi \${$name()}")),
            "an action" to button("action" to JsonObject(mapOf("functionCall" to call(name)))),
            "an action's argument" to
                button("action" to JsonObject(mapOf("functionCall" to call("open", call(name))))),
            "an array in an action's argument" to
                button(
                    "action" to
                        JsonObject(
                            mapOf("functionCall" to call("open", JsonArray(listOf(call(name)))))
                        )
                ),
            "a clickable op" to
                button("modifier" to clickable(JsonObject(mapOf("functionCall" to call(name))))),
            "a check condition" to button("checks" to check(call(name))),
            "an event context value" to
                button("action" to event("context" to JsonObject(mapOf("k" to call(name))))),
            "an event userMessage" to button("action" to event("userMessage" to call(name))),
            "a property without a schema reference" to button("note" to call(name)),
            "an argument in a property without a schema reference" to
                button("note" to call("open", call(name))),
            "a property whose schema references a type the validator has no rule for" to
                button("custom" to call(name)),
        )

    private val agentOnlyMessage =
        "Function 'secret' is agentOnly and cannot be bound in a component"

    @Test
    fun testAgentOnlyFunctionIsRejectedInEveryPositionThatCarriesACall() {
        for ((position, node) in positions("secret")) {
            val result = callerValidator.validateTree(listOf(node), "s", ValidationMode.STRICT)
            assertFalse(result.isValid, "secret in $position must fail STRICT")
            assertEquals(listOf(agentOnlyMessage), result.errors.map { it.message }, "in $position")
        }
    }

    /**
     * Security review 1 of PR #523: evaluation reads a `catalogId` that is not a string as absent,
     * so ingress must too.
     */
    @Test
    fun testAgentOnlyFunctionWithACatalogIdThatIsNotAStringIsStillRejected() {
        for (catalogId in listOf(JsonPrimitive(5), JsonNull, JsonObject(emptyMap()))) {
            val secret = JsonObject(call("secret") + ("catalogId" to catalogId))
            val nodes =
                listOf(
                    button("action" to JsonObject(mapOf("functionCall" to secret))),
                    button("modifier" to clickable(JsonObject(mapOf("functionCall" to secret)))),
                    button("checks" to check(secret)),
                    button("action" to event("context" to JsonObject(mapOf("k" to secret)))),
                    button("action" to event("userMessage" to secret)),
                )
            for (node in nodes) {
                val result = callerValidator.validateTree(listOf(node), "s", ValidationMode.STRICT)
                assertTrue(
                    agentOnlyMessage in result.errors.map { it.message },
                    "catalogId $catalogId in $node: ${result.errors}",
                )
            }
        }
    }

    @Test
    fun testAgentOnlyErrorsPointAtTheCall() {
        fun pathOf(position: String) =
            callerValidator
                .validateTree(
                    listOf(positions("secret").getValue(position)),
                    "s",
                    ValidationMode.STRICT,
                )
                .errors
                .single()
                .path

        assertEquals("/components/0/text", pathOf("a Dynamic property"))
        assertEquals("/components/0/text/args/v", pathOf("a nested argument"))
        assertEquals("/components/0/action/functionCall", pathOf("an action"))
        assertEquals("/components/0/action/functionCall/args/v", pathOf("an action's argument"))
        assertEquals(
            "/components/0/action/functionCall/args/v/0",
            pathOf("an array in an action's argument"),
        )
        assertEquals("/components/0/modifier/0/functionCall", pathOf("a clickable op"))
        assertEquals("/components/0/checks/0/condition", pathOf("a check condition"))
        assertEquals("/components/0/action/event/context/k", pathOf("an event context value"))
        assertEquals("/components/0/action/event/userMessage", pathOf("an event userMessage"))
    }

    @Test
    fun testRendererCallableFunctionPassesInTheSamePositions() {
        for ((position, node) in positions("open")) {
            val result = callerValidator.validateTree(listOf(node), "s", ValidationMode.STRICT)
            assertTrue(result.isValid, "open in $position must pass: ${result.errors}")
        }
    }

    @Test
    fun testLenientRemovesTheAgentOnlyBinding() {
        // A property: the node is replaced by the placeholder.
        val property =
            callerValidator.validateTree(
                listOf(positions("secret").getValue("an action")),
                "s",
                ValidationMode.LENIENT,
            )
        assertEquals(listOf(agentOnlyMessage), property.errors.map { it.message })
        assertFalse(
            "secret" in property.validComponents.single().toString(),
            "Got ${property.validComponents}",
        )
        assertFalse(
            (property.validComponents.single()["component"] as JsonPrimitive).content == "Button",
            "the node is a placeholder",
        )

        // A modifier op: the op is dropped and the node kept.
        val op =
            callerValidator.validateTree(
                listOf(positions("secret").getValue("a clickable op")),
                "s",
                ValidationMode.LENIENT,
            )
        assertEquals(listOf(agentOnlyMessage), op.errors.map { it.message })
        val kept = op.validComponents.single()
        assertEquals("Button", (kept["component"] as JsonPrimitive).content)
        assertFalse("secret" in kept.toString(), "Got $kept")
    }

    /**
     * #526: a rejected call under a key that only looks like a modifier op (`modifier/0`, or a
     * nested `modifier` list) is not a modifier-op error of the component, so LENIENT answers with
     * the placeholder.
     */
    @Test
    fun testLenientDoesNotKeepAComponentWhoseErrorOnlyLooksLikeAModifierOp() {
        val secret = call("secret")
        val lookalikes =
            mapOf(
                "an event context key" to
                    button(
                        "action" to event("context" to JsonObject(mapOf("modifier/0" to secret)))
                    ),
                "a nested modifier list" to
                    button("note" to JsonObject(mapOf("modifier" to JsonArray(listOf(secret))))),
                "a function argument" to
                    button(
                        "action" to
                            JsonObject(
                                mapOf(
                                    "functionCall" to
                                        JsonObject(
                                            mapOf(
                                                "@call" to JsonPrimitive("open"),
                                                "args" to JsonObject(mapOf("modifier/0" to secret)),
                                            )
                                        )
                                )
                            )
                    ),
                "a check argument" to
                    button(
                        "checks" to
                            check(
                                JsonObject(
                                    mapOf(
                                        "@call" to JsonPrimitive("required"),
                                        "args" to JsonObject(mapOf("modifier/0" to secret)),
                                    )
                                )
                            )
                    ),
                "a nested modifier list beside a real op" to
                    button(
                        "note" to JsonObject(mapOf("modifier" to JsonArray(listOf(secret)))),
                        "modifier" to clickable(JsonObject(mapOf("functionCall" to call("open")))),
                    ),
                // Without agentOnly: an argument the function does not declare.
                "an undeclared argument" to
                    callerLabel(
                        JsonObject(
                            mapOf(
                                "@call" to JsonPrimitive("open"),
                                "args" to
                                    JsonObject(mapOf("modifier/0" to JsonPrimitive("smuggled"))),
                            )
                        )
                    ),
                "a top-level key" to button("modifier/0" to secret),
                "a top-level key beside a real op" to
                    button(
                        "modifier/0" to secret,
                        "modifier" to clickable(JsonObject(mapOf("functionCall" to call("open")))),
                    ),
            )
        val report = lookalikes.map { (position, node) ->
            val result = callerValidator.validateTree(listOf(node), "s", ValidationMode.LENIENT)
            val kept = result.validComponents.single()
            Triple(position, kept, result.errors.map { "${it.path}: ${it.message}" })
        }
        assertTrue(report.all { it.third.isNotEmpty() }, "each must be reported: $report")
        val keptTheCall = report.filter {
            "secret" in it.second.toString() || "smuggled" in it.second.toString()
        }
        assertEquals(
            emptyList(),
            keptTheCall.map { "${it.first} -> ${it.second} | ${it.third}" },
            "LENIENT kept the rejected content",
        )
        // The placeholder, except where the offending key is an undeclared top-level property,
        // which is dropped.
        assertEquals(
            listOf(false, false, false, false, false, false, true, true),
            report.map {
                (it.second["component"] as JsonPrimitive).content in setOf("Button", "Label")
            },
            report.map { "${it.first} -> ${it.second}" }.toString(),
        )
        assertEquals(
            1,
            (report.last().second["modifier"] as JsonArray).size,
            "the real op beside the undeclared key stays: ${report.last().second}",
        )
    }

    /**
     * #741: the lookalike keys of the test above are escaped in every reported path, so none of
     * them reads as a pointer to op 0 of a `modifier` list.
     */
    @Test
    fun testAKeyThatLooksLikeAModifierOpIsEscapedInEveryPath() {
        val secret = call("secret")
        val lookalikes =
            mapOf(
                "an event context key" to
                    button(
                        "action" to event("context" to JsonObject(mapOf("modifier/0" to secret)))
                    ),
                "a function argument" to
                    button(
                        "action" to
                            JsonObject(
                                mapOf(
                                    "functionCall" to
                                        JsonObject(
                                            mapOf(
                                                "@call" to JsonPrimitive("open"),
                                                "args" to JsonObject(mapOf("modifier/0" to secret)),
                                            )
                                        )
                                )
                            )
                    ),
                "a top-level key" to button("modifier/0" to secret),
            )
        for ((position, node) in lookalikes) {
            val paths =
                callerValidator.validateTree(listOf(node), "s", ValidationMode.STRICT).errors.map {
                    it.path.orEmpty()
                }
            assertTrue(paths.isNotEmpty(), "$position is reported")
            for (path in paths) {
                assertTrue(ComponentIntegrity.isJsonPointer(path), "$position: $path")
                assertTrue("/modifier~10" in path, "$position: $path")
                assertFalse("modifier/0" in path, "$position: $path")
            }
        }
    }

    /** #526: a modifier error is acted on only when its index is an op the component has. */
    @Test
    fun testLenientIgnoresAModifierErrorPastTheComponentsOwnOps() {
        fun at(path: String) =
            listOf(
                dev.fediim.anysdui.protocol.A2uiError.Validation(
                    message = agentOnlyMessage,
                    surfaceId = "s",
                    path = path,
                )
            )
        fun recovered(component: JsonObject, path: String) =
            (LenientRecovery.recover(component, at(path), "Label", "/components/0")["component"]
                    as JsonPrimitive)
                .content
        val withOneOp =
            button("modifier" to clickable(JsonObject(mapOf("functionCall" to call("secret")))))

        assertEquals(
            "Label",
            recovered(withOneOp, "/components/0/modifier/5/action"),
            "an index past the component's ops",
        )
        assertEquals(
            "Label",
            recovered(button(), "/components/0/modifier/0/action"),
            "a component with no modifier",
        )
        val kept =
            LenientRecovery.recover(
                withOneOp,
                at("/components/0/modifier/0/action"),
                "Label",
                "/components/0",
            )
        assertEquals("Button", (kept["component"] as JsonPrimitive).content)
        assertFalse("secret" in kept.toString(), "the op itself is dropped: $kept")
    }

    /**
     * #741: each error has one class; an unsafe-regex error on a path under a modifier op is
     * neither a check nor an op.
     */
    @Test
    fun testLenientClassifiesAnUnsafeRegexErrorUnderAModifierOpAsNeither() {
        fun error(message: String, path: String) =
            dev.fediim.anysdui.protocol.A2uiError.Validation(
                message = message,
                surfaceId = "s",
                path = path,
            )
        val unsafe = SafeRegex.UNSAFE_CHECK_MESSAGE_PREFIX + "nested quantifier"
        val component =
            button(
                "modifier" to clickable(JsonObject(mapOf("functionCall" to call("open")))),
                "@checks" to check(call("required")),
            )
        fun recovered(vararg errors: dev.fediim.anysdui.protocol.A2uiError.Validation) =
            LenientRecovery.recover(component, errors.toList(), "Label", "/components/0")
        val underAnOp = error(unsafe, "/components/0/modifier/0/checks/0")

        assertEquals("Label", (recovered(underAnOp)["component"] as JsonPrimitive).content, "alone")
        val withAFatalOne = recovered(underAnOp, error(agentOnlyMessage, "/components/0/note"))
        assertEquals(
            "Label",
            (withAFatalOne["component"] as JsonPrimitive).content,
            "beside an error about another key",
        )
        // The message decides: on an op's path that names no check it is not an op error either.
        for (path in
            listOf(
                "/components/0/modifier/0",
                "/components/0/modifier/0/action",
                "/components/0/modifier/0/checks/0/condition",
            )) {
            assertEquals(
                "Label",
                (recovered(error(unsafe, path))["component"] as JsonPrimitive).content,
                path,
            )
        }

        // The same message on the component's own check drops that check and keeps the rest.
        val kept = recovered(error(unsafe, "/components/0/@checks/0"))
        assertEquals("Button", (kept["component"] as JsonPrimitive).content)
        assertEquals(0, (kept["@checks"] as JsonArray).size)
        assertEquals(1, (kept["modifier"] as JsonArray).size)
    }

    /**
     * #741: a `modifier` written as one object is op 0: an error there drops the property; index 1
     * is no op of the component.
     */
    @Test
    fun testLenientDropsASingleObjectModifierForAnErrorAtItsOnlyOp() {
        fun at(path: String) =
            listOf(
                dev.fediim.anysdui.protocol.A2uiError.Validation(
                    message = agentOnlyMessage,
                    surfaceId = "s",
                    path = path,
                )
            )
        val component =
            button(
                "modifier" to
                    clickable(JsonObject(mapOf("functionCall" to call("secret")))).single()
            )

        val kept =
            LenientRecovery.recover(
                component,
                at("/components/0/modifier/0/action"),
                "Label",
                "/components/0",
            )
        assertEquals("Button", (kept["component"] as JsonPrimitive).content)
        assertFalse("modifier" in kept, "the whole property is dropped: $kept")

        val placeholder =
            LenientRecovery.recover(
                component,
                at("/components/0/modifier/1/action"),
                "Label",
                "/components/0",
            )
        assertEquals("Label", (placeholder["component"] as JsonPrimitive).content)
        assertFalse("secret" in placeholder.toString())
    }

    // --- #388: a call in a nested item position is validated like a call in a Dynamic* property
    // ---

    private val nestedValidator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "urn:test:nested:1.0.0",
          "components": {
            "Tabs": { "type": "object", "properties": { "tabs": { "type": "array", "items": { "type": "object", "properties": {
              "title": { "${'$'}ref": "${types("DynamicString")}" }, "child": { "${'$'}ref": "${types("Child")}" } } } } }, "required": [] },
            "Picker": { "type": "object", "properties": { "options": { "type": "array", "items": { "type": "object", "properties": {
              "label": { "${'$'}ref": "${types("DynamicString")}" }, "value": { "type": "string" } } } } }, "required": [] },
            "Icon": { "type": "object", "properties": { "name": { "oneOf": [
              { "type": "string" },
              { "type": "object", "properties": { "svgPath": { "${'$'}ref": "${types("DynamicString")}" } } },
              { "${'$'}ref": "${types("DataBinding")}" } ] } }, "required": [] },
            "Date": { "type": "object", "properties": { "min": { "allOf": [ { "${'$'}ref": "${types("DynamicString")}" }, { "if": { "type": "string" }, "then": { "format": "date" } } ] } }, "required": [] },
            "List": { "type": "object", "properties": { "rows": { "type": "array" } }, "required": [] },
            "Button": { "type": "object", "properties": {
              "action": { "${'$'}ref": "${types("Action")}" }, "checks": { "${'$'}ref": "${types("Checkable")}" }, "modifier": { "${'$'}ref": "${types("ModifierOps")}" } }, "required": [] }
          },
          "functions": {
            "formatString": { "returnType": "string", "properties": { "@call": { "const": "formatString" } } },
            "open": { "returnType": "string", "properties": { "@call": { "const": "open" }, "args": { "type": "object", "properties": { "v": { "${'$'}ref": "${types("DynamicValue")}" } } } } },
            "rows": { "returnType": "array", "properties": { "@call": { "const": "rows" } } },
            "openUrl": { "returnType": "void", "properties": { "@call": { "const": "openUrl" }, "args": { "type": "object", "properties": { "url": { "${'$'}ref": "${types("DynamicString")}" } } } } },
            "secret": { "returnType": "string", "allowedCallers": "agentOnly", "properties": { "@call": { "const": "secret" } } }
          }
        }
        """
                .trimIndent()
        )

    private fun node(component: String, vararg props: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive("n"), "component" to JsonPrimitive(component)) + props
        )

    private fun fn(name: String, vararg args: Pair<String, JsonElement>) =
        JsonObject(
            mapOf(
                "functionCall" to
                    JsonObject(
                        mapOf("@call" to JsonPrimitive(name), "args" to JsonObject(args.toMap()))
                    )
            )
        )

    /**
     * Each nested position the renderer resolves by itself, holding [value]; the key is the error
     * path.
     */
    private fun nestedPositions(value: JsonElement): Map<String, JsonObject> =
        mapOf(
            "/components/0/tabs/0/title" to
                node(
                    "Tabs",
                    "tabs" to
                        JsonArray(
                            listOf(
                                JsonObject(mapOf("title" to value, "child" to JsonPrimitive("c")))
                            )
                        ),
                ),
            "/components/0/options/1/label" to
                node(
                    "Picker",
                    "options" to
                        JsonArray(
                            listOf(
                                JsonObject(
                                    mapOf(
                                        "label" to JsonPrimitive("A"),
                                        "value" to JsonPrimitive("a"),
                                    )
                                ),
                                JsonObject(mapOf("label" to value, "value" to JsonPrimitive("b"))),
                            )
                        ),
                ),
            "/components/0/name/svgPath" to
                node("Icon", "name" to JsonObject(mapOf("svgPath" to value))),
            "/components/0/min" to node("Date", "min" to value),
            "/components/0/action/event/context/k" to
                node("Button", "action" to event("context" to JsonObject(mapOf("k" to value)))),
            "/components/0/action/event/userMessage" to
                node("Button", "action" to event("userMessage" to value)),
            "/components/0/action/functionCall/args/v" to
                node("Button", "action" to fn("open", "v" to value)),
            "/components/0/action/functionCall/args/url" to
                node("Button", "action" to fn("openUrl", "url" to value)),
            "/components/0/modifier/0/event/context/k" to
                node(
                    "Button",
                    "modifier" to clickable(event("context" to JsonObject(mapOf("k" to value)))),
                ),
            "/components/0/checks/0/condition/args/value" to
                node(
                    "Button",
                    "checks" to
                        check(
                            JsonObject(
                                mapOf(
                                    "@call" to JsonPrimitive("required"),
                                    "args" to JsonObject(mapOf("value" to value)),
                                )
                            )
                        ),
                ),
            // An array argument of a check: a routed check evaluates each item.
            "/components/0/checks/0/condition/args/value/0" to
                node(
                    "Button",
                    "checks" to
                        check(
                            JsonObject(
                                mapOf(
                                    "@call" to JsonPrimitive("required"),
                                    "args" to
                                        JsonObject(mapOf("value" to JsonArray(listOf(value)))),
                                )
                            )
                        ),
                ),
            // An array the catalog gives no item schema for (the foundation catalog's `tabs` and
            // `options` before #743).
            "/components/0/rows/0/label" to
                node("List", "rows" to JsonArray(listOf(JsonObject(mapOf("label" to value))))),
            "/components/0/rows/1" to
                node("List", "rows" to JsonArray(listOf(JsonPrimitive("a"), value))),
        )

    @Test
    fun testAnUndeclaredFunctionInANestedPositionIsRejected() {
        val accepted =
            nestedPositions(call("nope")).filter { (path, component) ->
                val errors =
                    nestedValidator
                        .validateTree(listOf(component), "s", ValidationMode.STRICT)
                        .errors
                errors.map { it.path } != listOf(path) ||
                    "Unrecognized function 'nope'" !in errors.single().message
            }
        assertEquals(emptySet(), accepted.keys)
    }

    @Test
    fun testADeclaredCallAndPlainDataInANestedPositionAreAccepted() {
        val notACall = JsonObject(mapOf("@call" to JsonPrimitive(5)))
        for (value in
            listOf(
                formatString("value" to "Hi \${/name}"),
                call("open", JsonPrimitive("x")),
                JsonPrimitive("text"),
            )) {
            for ((path, component) in nestedPositions(value)) {
                val result =
                    nestedValidator.validateTree(listOf(component), "s", ValidationMode.STRICT)
                assertTrue(result.isValid, "$value at $path: ${result.errors}")
            }
        }
        // An object the renderer does not evaluate is data: a context value whose `call` is not a
        // string is sent as it is.
        val data = nestedPositions(notACall).getValue("/components/0/action/event/context/k")
        assertTrue(nestedValidator.validateTree(listOf(data), "s", ValidationMode.STRICT).isValid)
    }

    @Test
    fun testANestedPositionAcceptsOnlyAReturnTypeItsSlotTakes() {
        val asText =
            setOf(
                "/components/0/tabs/0/title",
                "/components/0/options/1/label",
                "/components/0/name/svgPath",
                "/components/0/min",
                "/components/0/action/event/userMessage",
                "/components/0/action/functionCall/args/url",
            )
        val rejected =
            nestedPositions(call("rows")).filter { (_, component) ->
                val errors =
                    nestedValidator
                        .validateTree(listOf(component), "s", ValidationMode.STRICT)
                        .errors
                errors.isNotEmpty().also {
                    if (it)
                        assertEquals(
                            listOf(
                                "Function 'rows' returns array, which DynamicString does not accept"
                            ),
                            errors.map { e -> e.message },
                        )
                }
            }
        assertEquals(asText, rejected.keys)
    }

    @Test
    fun testAnActionFunctionCallNamesADeclaredFunctionAndTakesNoOtherKey() {
        fun messages(action: JsonObject): List<String> =
            nestedValidator
                .validateTree(
                    listOf(node("Button", "action" to action)),
                    "s",
                    ValidationMode.STRICT,
                )
                .errors
                .map { it.message }

        val url = JsonPrimitive("https://example.com")
        assertEquals(emptyList(), messages(fn("openUrl", "url" to url)))
        assertEquals(
            listOf("Unrecognized function 'notAFunction' in a FunctionCall value"),
            messages(fn("notAFunction")),
        )
        val bogus =
            JsonObject(
                mapOf(
                    "functionCall" to
                        JsonObject(
                            fn("openUrl", "url" to url).getValue("functionCall").jsonObject +
                                ("bogus" to JsonPrimitive(1))
                        )
                )
            )
        assertEquals(listOf("A '@call' call takes only 'args' and 'catalogId'"), messages(bogus))
    }

    @Test
    fun testAComponentMetadataHoldsOnlyExtensionsWithIdentifierKeys() {
        fun messages(metadata: String): List<String> =
            nestedValidator
                .validateTree(
                    listOf(node("Button", "metadata" to Json.parseToJsonElement(metadata))),
                    "s",
                    ValidationMode.STRICT,
                )
                .errors
                .map { it.message }

        assertEquals(emptyList(), messages("""{"extensions": {"vendor": {"a": 1}, "_p": 1}}"""))
        assertEquals(emptyList(), messages("{}"))
        assertEquals(listOf("Unknown metadata property 'owner'"), messages("""{"owner": "me"}"""))
        assertEquals(
            listOf("Extension key 'bad-key' must be a UAX #31 identifier"),
            messages("""{"extensions": {"bad-key": 1}}"""),
        )
        assertEquals(1, messages("""{"extensions": {"@x": 1}}""").size)
        assertEquals(1, messages("[]").size)
    }

    @Test
    fun testAnAgentOnlyCallInANestedPositionIsReportedOnce() {
        for ((path, component) in nestedPositions(call("secret"))) {
            val result = nestedValidator.validateTree(listOf(component), "s", ValidationMode.STRICT)
            assertEquals(
                listOf(path to agentOnlyMessage),
                result.errors.map { it.path to it.message },
            )
        }
    }

    // ---- #743 part 3: the name of a check condition, and an action's arguments ----

    private fun conditionErrors(
        validator: CatalogValidator,
        condition: JsonElement,
        component: JsonObject = button("checks" to check(condition)),
        defaultCatalogId: String? = validator.catalogId,
    ) =
        validator
            .validateTree(listOf(component), "s", ValidationMode.STRICT, defaultCatalogId)
            .errors
            .map { it.path to it.message }

    private val conditionAt = "/components/0/checks/0/condition"

    @Test
    fun testACheckConditionNamesADeclaredFunctionThatReturnsSomething() {
        assertEquals(
            listOf(conditionAt to "Unrecognized function 'nope' in a CheckCondition value"),
            conditionErrors(nestedValidator, call("nope")),
        )
        assertEquals(
            listOf(
                conditionAt to
                    "Function 'openUrl' returns void, which CheckCondition does not accept"
            ),
            conditionErrors(nestedValidator, call("openUrl")),
        )
        assertEquals(emptyList(), conditionErrors(callerValidator, call("open")))
        assertEquals(
            listOf(conditionAt to agentOnlyMessage),
            conditionErrors(callerValidator, call("secret")),
        )
        assertEquals(
            emptyList(),
            conditionErrors(nestedValidator, JsonObject(mapOf("@path" to JsonPrimitive("/ok")))),
        )
    }

    @Test
    fun testTheFiveCheckFunctionsAreAcceptedUndeclaredWithOrWithoutAValue() {
        for (name in listOf("required", "regex", "length", "numeric", "email")) {
            for (condition in
                listOf(
                    buildJsonObject { put("@call", name) },
                    buildJsonObject {
                        put("@call", name)
                        put("args", buildJsonObject { put("value", "x") })
                    },
                )) assertEquals(emptyList(), conditionErrors(nestedValidator, condition), name)
        }
    }

    @Test
    fun testACheckConditionWithAnUnheldCatalogIdIsRefusedAtItsCatalogId() {
        for (name in listOf("nope", "required")) {
            val condition = JsonObject(call(name) + ("catalogId" to JsonPrimitive("urn:test:no:1")))
            assertEquals(
                listOf("$conditionAt/catalogId"),
                conditionErrors(nestedValidator, condition).map { it.first },
                name,
            )
        }
    }

    @Test
    fun testABuiltInCheckNeedsNoCatalogOnASurfaceWithNoDefault() {
        val component =
            button("catalogId" to JsonPrimitive(nestedValidator.catalogId)).let {
                JsonObject(it + ("checks" to check(call("required"))))
            }
        assertEquals(
            emptyList(),
            conditionErrors(nestedValidator, call("required"), component, defaultCatalogId = null),
        )
    }

    @Test
    fun testACheckConditionNestedTooDeepIsRefusedAtTheCondition() {
        val chain =
            (1..ExpressionEvaluator.MAX_CALL_DEPTH + 3).fold<Int, JsonElement?>(null) { inner, _ ->
                call("open", inner)
            }!!
        val errors = conditionErrors(callerValidator, chain)
        assertTrue(
            errors.any { (at, message) ->
                at == conditionAt && message.startsWith("Global recursion limit exceeded")
            },
            "$errors",
        )
    }

    private val actionValidator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "urn:test:action:1.0.0",
          "components": {
            "Button": { "type": "object", "properties": {
              "action": { "${'$'}ref": "${types("Action")}" }, "modifier": { "${'$'}ref": "${types("ModifierOps")}" } }, "required": [] }
          },
          "functions": {
            "formatString": { "returnType": "string", "properties": { "@call": { "const": "formatString" } } },
            "required": { "returnType": "validationResult", "properties": { "@call": { "const": "required" },
              "args": { "type": "object", "properties": { "value": { "${'$'}ref": "${types("DynamicValue")}" } }, "required": ["value"] } } },
            "ready": { "returnType": "boolean", "properties": { "@call": { "const": "ready" },
              "args": { "type": "object", "properties": { "value": { "${'$'}ref": "${types("DynamicValue")}" } }, "required": ["value"] } } },
            "openUrl": { "returnType": "void", "properties": { "@call": { "const": "openUrl" },
              "args": { "type": "object", "properties": { "url": { "${'$'}ref": "${types("DynamicString")}" } }, "required": ["url"] } } }
          }
        }
        """
                .trimIndent()
        )

    @Test
    fun testACheckConditionsArgumentsAreNotCheckedAgainstTheDeclaration() {
        // `ready` and `required` are declared with a required `value`; the evaluator fills it from
        // the node, so neither is refused for lacking it (`required` named with its catalog, so
        // the catalog's declaration is the one found).
        for (condition in
            listOf(
                call("ready"),
                JsonObject(
                    call("required") + ("catalogId" to JsonPrimitive(actionValidator.catalogId))
                ),
                // Args that are not an object are read as absent by the evaluator.
                JsonObject(call("required") + ("args" to JsonPrimitive("x"))),
                JsonObject(call("ready") + ("args" to JsonPrimitive("x"))),
            )) {
            assertEquals(
                emptyList(),
                conditionErrors(
                    actionValidator,
                    condition,
                    node("Button", "checks" to check(condition)),
                ),
                "$condition",
            )
        }
    }

    @Test
    fun testAnActionFunctionCallHasItsArgumentsCheckedAndMayReturnVoid() {
        fun messages(component: JsonObject) =
            actionValidator.validateTree(listOf(component), "s", ValidationMode.STRICT).errors.map {
                it.message
            }

        val url = JsonPrimitive("https://example.com")
        val cases =
            mapOf(
                fn("openUrl", "url" to url) to emptyList(),
                fn("openUrl") to listOf("Function 'openUrl' requires the argument 'url'"),
                fn("openUrl", "url" to url, "bogus" to JsonPrimitive(1)) to
                    listOf("Undeclared argument 'bogus' for function 'openUrl'"),
            )
        for ((action, expected) in cases) {
            assertEquals(expected, messages(node("Button", "action" to action)), "$action")
            assertEquals(
                expected,
                messages(node("Button", "modifier" to clickable(action))),
                "$action in a clickable op",
            )
        }
    }

    // ---- #423 part 3 (T20): the agent's function names and argument keys are cut ----

    @Test
    fun testALongFunctionNameOrArgumentKeyIsCutInEveryFunctionCallMessage() {
        val long = "f\n" + "n".repeat(100_000)
        fun component(property: String, type: String) = buildJsonObject {
            put(
                "properties",
                buildJsonObject { put(property, buildJsonObject { put("\$ref", types(type)) }) },
            )
        }
        fun function(returnType: String, vararg extra: Pair<String, JsonElement>) =
            JsonObject(mapOf("returnType" to JsonPrimitive(returnType)) + extra)
        val named =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:fn:long")
                    put(
                        "components",
                        buildJsonObject {
                            put("Label", component("text", "DynamicString"))
                            put("Toggle", component("enabled", "DynamicBoolean"))
                            put("Counter", component("n", "DynamicNumber"))
                        },
                    )
                    put(
                        "functions",
                        buildJsonObject {
                            put(
                                long + "A",
                                function("string", "allowedCallers" to JsonPrimitive("agentOnly")),
                            )
                            put(long + "B", function("string"))
                            put(
                                long + "C",
                                function(
                                    "string",
                                    "properties" to
                                        buildJsonObject {
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put("type", "object")
                                                    put("properties", buildJsonObject {})
                                                },
                                            )
                                        },
                                ),
                            )
                        },
                    )
                }
            )
        fun call(name: String, args: JsonElement? = null) = buildJsonObject {
            put("@call", name)
            if (args != null) put("args", args)
        }
        fun argument(key: String) = buildJsonObject { put(key, 1) }
        val cases: Map<String, Pair<String, JsonObject>> =
            mapOf(
                "unknown" to ("Label.text" to call(long + "X")),
                "args not an object" to ("Label.text" to call(long, JsonPrimitive("x"))),
                "agentOnly" to ("Label.text" to call(long + "A")),
                "return type" to ("Toggle.enabled" to call(long + "B")),
                "formatString key" to
                    ("Label.text" to
                        call(
                            "formatString",
                            argument(long).let { JsonObject(it + ("value" to JsonPrimitive("x"))) },
                        )),
                "@index key" to ("Counter.n" to call("@index", argument(long))),
                "declared function key" to ("Label.text" to call(long + "C", argument(long))),
            )
        for ((name, case) in cases) {
            val (target, value) = case
            val (componentName, property) = target.split(".")
            val found =
                named
                    .validateTree(
                        listOf(
                            JsonObject(
                                mapOf(
                                    "id" to JsonPrimitive("root"),
                                    "component" to JsonPrimitive(componentName),
                                    property to value,
                                )
                            )
                        ),
                        "s",
                        ValidationMode.STRICT,
                        "urn:test:fn:long",
                    )
                    .errors
            assertTrue(found.isNotEmpty(), name)
            for (error in found) {
                assertTrue(
                    error.message.length < 200 && '\n' !in error.message,
                    "$name: ${error.message.length} characters",
                )
            }
        }
    }

    /** #1574: a wrong argument shape names the argument and the function. */
    @Test
    fun testAnArgumentShapeFaultNamesTheArgumentAndTheFunction() {
        val errors =
            validator.validateComponent(
                buildJsonObject {
                    put("id", "t1")
                    put("component", "Toggle")
                    put(
                        "enabled",
                        buildJsonObject {
                            put("@call", "not")
                            put("catalogId", "urn:test:fn:1.0.0")
                            put("args", buildJsonObject { put("value", "maybe") })
                        },
                    )
                },
                "s1",
                0,
                "urn:test:fn:1.0.0",
            )
        val error = errors.single()
        assertTrue(
            error.message.startsWith("Argument 'value' of function 'not': expected DynamicBoolean"),
            error.message,
        )
        assertEquals("/components/0/enabled/args/value", error.path)
    }
}
