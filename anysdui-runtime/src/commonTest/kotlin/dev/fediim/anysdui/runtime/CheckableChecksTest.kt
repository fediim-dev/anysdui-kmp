package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsModifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.SduiState
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CheckResult
import dev.fediim.anysdui.validation.CheckSeverity
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class CheckableChecksTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}
    }

    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    private val testRenderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> =
                setOf("TextField", "Button", "Container")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    @Test
    fun testRequiredCheckPassesAndFails() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "name_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("value", buildJsonObject { put("@path", "/form/name") })
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "required")
                                            },
                                        )
                                        put("message", "Name is required")
                                    }
                                )
                            },
                        )
                    },
            )

        // 1. Initial state: /form/name not set in data model -> check fails
        assertTrue(scope.isNodeError(node), "Missing value should trigger isNodeError")
        assertEquals(listOf("Name is required"), scope.evaluateChecks(node))
        assertEquals("Name is required", scope.nodeErrorMessage(node))
        assertTrue(SduiState.ERROR in scope.evaluateModelStates(node))

        // 2. Empty string -> check fails
        state.dataModel["/form/name"] = kotlinx.serialization.json.JsonPrimitive("")
        assertTrue(scope.isNodeError(node), "Empty string should trigger isNodeError")
        assertEquals("Name is required", scope.nodeErrorMessage(node))

        // 3. Blank string -> check fails
        state.dataModel["/form/name"] = kotlinx.serialization.json.JsonPrimitive("   ")
        assertTrue(scope.isNodeError(node), "Blank string should trigger isNodeError")

        // 4. Valid non-empty string -> check passes, error cleared
        state.dataModel["/form/name"] = kotlinx.serialization.json.JsonPrimitive("Alice")
        assertFalse(scope.isNodeError(node), "Valid value should clear error")
        assertTrue(scope.evaluateChecks(node).isEmpty())
        assertNull(scope.nodeErrorMessage(node))
        assertFalse(SduiState.ERROR in scope.evaluateModelStates(node))
    }

    @Test
    fun testRegexCheckValidation() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "code_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "regex")
                                                put(
                                                    "args",
                                                    buildJsonObject {
                                                        put(
                                                            "value",
                                                            buildJsonObject {
                                                                put("@path", "/form/code")
                                                            },
                                                        )
                                                        put("pattern", "^[A-Z0-9]+$")
                                                    },
                                                )
                                            },
                                        )
                                        put(
                                            "message",
                                            "Only uppercase alphanumeric characters allowed",
                                        )
                                    }
                                )
                            },
                        )
                    },
            )

        // Invalid: lowercase letters
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("abc")
        assertTrue(scope.isNodeError(node))
        assertEquals("Only uppercase alphanumeric characters allowed", scope.nodeErrorMessage(node))

        // Invalid: special characters
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("CODE-123")
        assertTrue(scope.isNodeError(node))

        // Valid: uppercase alphanumeric
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("CODE123")
        assertFalse(scope.isNodeError(node))
        assertNull(scope.nodeErrorMessage(node))
    }

    @Test
    fun testLengthCheckValidation() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "pin_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "length")
                                                put(
                                                    "args",
                                                    buildJsonObject {
                                                        put(
                                                            "value",
                                                            buildJsonObject {
                                                                put("@path", "/form/pin")
                                                            },
                                                        )
                                                        put("min", 3)
                                                        put("max", 6)
                                                    },
                                                )
                                            },
                                        )
                                        put("message", "PIN must be between 3 and 6 characters")
                                    }
                                )
                            },
                        )
                    },
            )

        // Too short (2 chars)
        state.dataModel["/form/pin"] = kotlinx.serialization.json.JsonPrimitive("12")
        assertTrue(scope.isNodeError(node))
        assertEquals("PIN must be between 3 and 6 characters", scope.nodeErrorMessage(node))

        // Too long (7 chars)
        state.dataModel["/form/pin"] = kotlinx.serialization.json.JsonPrimitive("1234567")
        assertTrue(scope.isNodeError(node))

        // Valid: 4 chars
        state.dataModel["/form/pin"] = kotlinx.serialization.json.JsonPrimitive("1234")
        assertFalse(scope.isNodeError(node))

        // Valid: exactly min (3 chars)
        state.dataModel["/form/pin"] = kotlinx.serialization.json.JsonPrimitive("123")
        assertFalse(scope.isNodeError(node))

        // Valid: exactly max (6 chars)
        state.dataModel["/form/pin"] = kotlinx.serialization.json.JsonPrimitive("123456")
        assertFalse(scope.isNodeError(node))
    }

    @Test
    fun testNumericCheckValidation() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "age_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "numeric")
                                                put(
                                                    "args",
                                                    buildJsonObject {
                                                        put(
                                                            "value",
                                                            buildJsonObject {
                                                                put("@path", "/form/age")
                                                            },
                                                        )
                                                        put("min", 18.0)
                                                        put("max", 65.0)
                                                    },
                                                )
                                            },
                                        )
                                        put("message", "Age must be between 18 and 65")
                                    }
                                )
                            },
                        )
                    },
            )

        // Below min (15)
        state.dataModel["/form/age"] = kotlinx.serialization.json.JsonPrimitive(15.0)
        assertTrue(scope.isNodeError(node))
        assertEquals("Age must be between 18 and 65", scope.nodeErrorMessage(node))

        // Above max (70)
        state.dataModel["/form/age"] = kotlinx.serialization.json.JsonPrimitive(70.0)
        assertTrue(scope.isNodeError(node))

        // Valid (30)
        state.dataModel["/form/age"] = kotlinx.serialization.json.JsonPrimitive(30.0)
        assertFalse(scope.isNodeError(node))

        // Non-finite numbers (NaN / Infinity) must fail
        state.dataModel["/form/age"] = kotlinx.serialization.json.JsonPrimitive("NaN")
        assertTrue(scope.isNodeError(node), "NaN must fail numeric validation")

        state.dataModel["/form/age"] = kotlinx.serialization.json.JsonPrimitive("Infinity")
        assertTrue(scope.isNodeError(node), "Infinity must fail numeric validation")
    }

    @Test
    fun testEmailCheckValidation() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "email_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "email")
                                                put(
                                                    "args",
                                                    buildJsonObject {
                                                        put(
                                                            "value",
                                                            buildJsonObject {
                                                                put("@path", "/form/email")
                                                            },
                                                        )
                                                    },
                                                )
                                            },
                                        )
                                        put("message", "Invalid email address")
                                    }
                                )
                            },
                        )
                    },
            )

        // Invalid formats
        val invalidEmails =
            listOf("plainaddress", "#@%^%#$@#$@#.com", "@example.com", "user@example")
        for (invalid in invalidEmails) {
            state.dataModel["/form/email"] = kotlinx.serialization.json.JsonPrimitive(invalid)
            assertTrue(scope.isNodeError(node), "Expected '$invalid' to fail email check")
            // L5: for a `@call` check, the rule's message wins over the function's.
            assertEquals("Invalid email address", scope.nodeErrorMessage(node))
            assertEquals("INVALID_EMAIL", scope.checkResults(node).single().code)
        }

        // Valid email
        state.dataModel["/form/email"] =
            kotlinx.serialization.json.JsonPrimitive("user@example.com")
        assertFalse(scope.isNodeError(node), "Valid email should pass check")
        assertNull(scope.nodeErrorMessage(node))
    }

    @Test
    fun testDirectPathDynamicBooleanCheck() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "terms_checkbox",
                component = "Button",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@path", "/form/agreed")
                                            },
                                        )
                                        put("message", "You must agree to terms")
                                    }
                                )
                            },
                        )
                    },
            )

        // Path absent -> check fails
        assertTrue(scope.isNodeError(node))
        assertEquals("You must agree to terms", scope.nodeErrorMessage(node))

        // Path is false -> check fails
        state.dataModel["/form/agreed"] = kotlinx.serialization.json.JsonPrimitive(false)
        assertTrue(scope.isNodeError(node))

        // Path is true -> check passes
        state.dataModel["/form/agreed"] = kotlinx.serialization.json.JsonPrimitive(true)
        assertFalse(scope.isNodeError(node))
        assertNull(scope.nodeErrorMessage(node))
    }

    @Test
    fun testDefaultValueResolutionWhenArgsValueOmitted() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        // Case A: node declares "value"
        val nodeWithValue =
            ComponentNode(
                id = "query_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("value", buildJsonObject { put("@path", "/search/query") })
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "required")
                                            },
                                        )
                                        put("message", "Search query is required")
                                    }
                                )
                            },
                        )
                    },
            )

        state.dataModel["/search/query"] = kotlinx.serialization.json.JsonPrimitive("")
        assertTrue(scope.isNodeError(nodeWithValue))
        assertEquals("Search query is required", scope.nodeErrorMessage(nodeWithValue))

        state.dataModel["/search/query"] = kotlinx.serialization.json.JsonPrimitive("Kotlin SDUI")
        assertFalse(scope.isNodeError(nodeWithValue))

        // Case B: node declares "text"
        val nodeWithText =
            ComponentNode(
                id = "text_component",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("text", buildJsonObject { put("@path", "/content/body") })
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "required")
                                            },
                                        )
                                        put("message", "Body text required")
                                    }
                                )
                            },
                        )
                    },
            )

        assertTrue(scope.isNodeError(nodeWithText))
        state.dataModel["/content/body"] = kotlinx.serialization.json.JsonPrimitive("Some content")
        assertFalse(scope.isNodeError(nodeWithText))
    }

    @Test
    fun testErrorStateTransitionAndThemeStyling() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "TextField" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject { put("textColor", "normalColor") },
                                        modifier =
                                            listOf(
                                                buildJsonObject {
                                                    put("type", "padding")
                                                    put("all", 4.0)
                                                }
                                            ),
                                    ),
                                states =
                                    mapOf(
                                        "error" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject { put("borderColor", "red") },
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "border")
                                                            put("width", 2.0)
                                                            put(
                                                                "color",
                                                                buildJsonObject {
                                                                    put("type", "color")
                                                                    put("value", "#FFFF0000")
                                                                },
                                                            )
                                                        }
                                                    ),
                                            )
                                    ),
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "field_1",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("value", buildJsonObject { put("@path", "/field/value") })
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject { put("@call", "required") },
                                        )
                                        put("message", "Field cannot be empty")
                                    }
                                )
                            },
                        )
                    },
            )

        // 1. Initial failing check -> transitions to SduiState.ERROR
        val activeStates = scope.evaluateModelStates(node)
        assertTrue(SduiState.ERROR in activeStates, "Failing checks must activate SduiState.ERROR")

        val effectiveNode = scope.resolveEffectiveNode(node, activeStates)
        assertIs<EffectiveComponentNode>(effectiveNode)
        assertEquals("red", scope.string(effectiveNode, "borderColor"))
        assertEquals("Field cannot be empty", scope.string(effectiveNode, "errorMessage"))

        // Verify error border modifier is injected
        val effectiveModifiers =
            effectiveNode.props["modifier"] as? kotlinx.serialization.json.JsonArray
        assertNotNull(effectiveModifiers)
        assertTrue(
            effectiveModifiers.any {
                (it as? kotlinx.serialization.json.JsonObject)
                    ?.get("type")
                    ?.toString()
                    ?.contains("border") == true
            }
        )

        // 2. Data model update satisfying check -> SduiState.ERROR cleared, error styling removed
        state.dataModel["/field/value"] = kotlinx.serialization.json.JsonPrimitive("Valid content")
        val clearedStates = scope.evaluateModelStates(node)
        assertFalse(SduiState.ERROR in clearedStates, "Satisfied checks must clear SduiState.ERROR")

        val clearedEffective = scope.resolveEffectiveNode(node, clearedStates)
        assertNull(scope.string(clearedEffective, "borderColor"))
        assertNull(scope.string(clearedEffective, "errorMessage"))
    }

    @Test
    fun testSemanticsErrorMessageEmission() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "email_field",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("value", kotlinx.serialization.json.JsonPrimitive("invalid-email"))
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("condition", buildJsonObject { put("@call", "email") })
                                        put("message", "Please enter a valid email")
                                    }
                                )
                            },
                        )
                    },
            )

        var renderedModifier: Modifier = Modifier
        composeOnce {
            renderedModifier = scope.modifier(node, emptyList())
        }

        var semanticsError: String? = null
        renderedModifier.foldIn(Unit) { _, element ->
            if (element is SemanticsModifier) {
                val err = element.semanticsConfiguration.getOrNull(SemanticsProperties.Error)
                if (err != null) semanticsError = err
            }
        }

        assertEquals(
            "Please enter a valid email",
            semanticsError,
            "Modifier must attach accessibility error semantics",
        )
    }

    @Test
    fun testRenderErrorMessageComponent() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val errorNode =
            ComponentNode(
                id = "error_field",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            kotlinx.serialization.json.JsonPrimitive(false),
                                        )
                                        put("message", "Failing validation check")
                                    }
                                )
                            },
                        )
                    },
            )

        val validNode =
            ComponentNode(
                id = "valid_field",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            kotlinx.serialization.json.JsonPrimitive(true),
                                        )
                                        put("message", "Should not show")
                                    }
                                )
                            },
                        )
                    },
            )

        // For valid node with no error, RenderErrorMessage is a clean early-return no-op
        composeOnce {
            scope.RenderErrorMessage(validNode)
        }

        // Test error message resolution priority and fallbacks
        assertEquals("Failing validation check", scope.nodeErrorMessage(errorNode))
        assertNull(scope.nodeErrorMessage(validNode))

        // Fallback 1: explicit errorMessage property
        val explicitMsgNode =
            ComponentNode(
                id = "msg_node",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("errorMessage", "Custom error message")
                    },
            )
        assertEquals("Custom error message", scope.nodeErrorMessage(explicitMsgNode))

        // Fallback 2: error property as string
        val stringErrorNode =
            ComponentNode(
                id = "str_err_node",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("error", "Error string")
                    },
            )
        assertEquals("Error string", scope.nodeErrorMessage(stringErrorNode))

        // Fallback 3: boolean error flag defaults to "Invalid value" without leaking string "true"
        val boolErrorNode =
            ComponentNode(
                id = "bool_err_node",
                component = "TextField",
                props =
                    buildJsonObject {
                        put("error", true)
                    },
            )
        assertEquals("Invalid value", scope.nodeErrorMessage(boolErrorNode))
    }

    // --- HRD-02 #329: agent-supplied regex bounded against ReDoS ---

    private val checkableValidator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:catalog:1.0.0",
              "components": {
                "TextField": { "type": "object", "properties": {}, "required": [] }
              }
            }
            """
                .trimIndent()
        )

    private fun textFieldWithRegexCheck(pattern: String) = buildJsonObject {
        put("id", "code_input")
        put("component", "TextField")
        put(
            "@checks",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put(
                            "condition",
                            buildJsonObject {
                                put("@call", "regex")
                                put(
                                    "args",
                                    buildJsonObject {
                                        put("value", buildJsonObject { put("@path", "/form/code") })
                                        put("pattern", pattern)
                                    },
                                )
                            },
                        )
                        put("message", "Invalid code")
                    }
                )
            },
        )
    }

    private fun regexCheckNode(pattern: String) =
        ComponentNode(
            id = "code_input",
            component = "TextField",
            props =
                buildJsonObject {
                    put("@checks", textFieldWithRegexCheck(pattern)["@checks"]!!)
                },
        )

    // Test specification item 4: benign patterns still validate in STRICT and evaluate correctly.
    @Test
    fun testBenignRegexPatternsStillPass() {
        for (pattern in listOf("^[0-9]{5}$", "^[A-Z][a-z]+$")) {
            val result =
                checkableValidator.validateTree(
                    listOf(textFieldWithRegexCheck(pattern)),
                    surfaceId = "surf_1",
                    mode = ValidationMode.STRICT,
                )
            assertTrue(result.isValid, "Expected '$pattern' to validate, got: ${result.errors}")
        }

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val zip = regexCheckNode("^[0-9]{5}$")
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("12345")
        assertFalse(scope.isNodeError(zip))
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("1234a")
        assertTrue(scope.isNodeError(zip))

        val name = regexCheckNode("^[A-Z][a-z]+$")
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("Alice")
        assertFalse(scope.isNodeError(name))
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("alice")
        assertTrue(scope.isNodeError(name))
    }

    // --- #1575: one value cap of 4,096 code points for every pattern; the email cap ---

    @Test
    fun testRegexValueLimitIsFourThousandNinetySixCodePoints() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val contains = regexCheckNode("[a-z]+")
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("a".repeat(4096))
        assertFalse(scope.isNodeError(contains), "a value at the cap is tested")
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("a".repeat(4097))
        assertTrue(scope.isNodeError(contains), "a value over the cap fails closed")

        // The cap counts code points, not UTF-16 units.
        val anyRun = regexCheckNode("^.+$")
        state.dataModel["/form/code"] =
            kotlinx.serialization.json.JsonPrimitive("\uD83D\uDE00".repeat(4096))
        assertFalse(scope.isNodeError(anyRun), "4,096 astral code points are tested")
        state.dataModel["/form/code"] =
            kotlinx.serialization.json.JsonPrimitive("\uD83D\uDE00".repeat(4097))
        assertTrue(scope.isNodeError(anyRun))
    }

    @Test
    fun testEmailCheckFailsClosedOnLongValues() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)
        val node =
            ComponentNode(
                id = "email_input",
                component = "TextField",
                props =
                    buildJsonObject {
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "condition",
                                            buildJsonObject {
                                                put("@call", "email")
                                                put(
                                                    "args",
                                                    buildJsonObject {
                                                        put(
                                                            "value",
                                                            buildJsonObject {
                                                                put("@path", "/form/email")
                                                            },
                                                        )
                                                    },
                                                )
                                            },
                                        )
                                        put("message", "Invalid email address")
                                    }
                                )
                            },
                        )
                    },
            )
        fun isError(value: String): Boolean {
            state.dataModel["/form/email"] = kotlinx.serialization.json.JsonPrimitive(value)
            return scope.isNodeError(node)
        }
        assertEquals(1024, ChecksEvaluator.MAX_EMAIL_INPUT_LENGTH)
        assertFalse(isError("a@b.co"))
        assertFalse(isError("a@b.co".padEnd(1024)), "padding up to the cap is trimmed and accepted")
        assertFalse(isError("a".repeat(1019) + "@b.co"), "1,024 characters")
        assertTrue(isError("a".repeat(1020) + "@b.co"), "1,025 characters")
        assertTrue(
            isError("a@b.co".padEnd(1025)),
            "the cap reads the raw length, so padding cannot pass it",
        )
        assertTrue(isError("a".repeat(4092) + "@b.co"), "4,097 characters")
        assertTrue(isError("a@b.co".padEnd(4097)))
    }

    // Test specification item 5: 100 evaluations of the same pattern compile it once.
    @Test
    fun testRegexPatternCompiledOnceAcrossHundredEvaluations() {
        ChecksEvaluator.resetPatternCacheForTests()
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)
        state.dataModel["/form/code"] = kotlinx.serialization.json.JsonPrimitive("12345")

        val node = regexCheckNode("^[0-9]{5}$")
        repeat(100) { assertFalse(scope.isNodeError(node)) }
        assertEquals(1, ChecksEvaluator.compileCount)
    }

    private val lightError = androidx.compose.ui.graphics.Color(0xFF0000AA)
    private val darkError = androidx.compose.ui.graphics.Color(0xFF00AA00)

    private fun errorColorFor(
        themeMode: ThemeMode,
        modeOverride: ThemeMode? = null,
    ): androidx.compose.ui.graphics.Color? {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(
            ThemeSpec(
                mode = themeMode,
                colors = mapOf("error" to ColorToken(light = "#FF0000AA", dark = "#FF00AA00")),
            )
        )
        modeOverride?.let(state::updateMode)
        val scope = RenderScope(state, testRenderer)
        var color: androidx.compose.ui.graphics.Color? = null
        composeOnce { color = scope.errorMessageColor() }
        return color
    }

    /**
     * #439: with no override the theme's own mode decides. Both modes are asserted, so a light or
     * dark host OS fails the old override-only rule.
     */
    @Test
    fun testErrorMessageColorFollowsThemeModeWithoutOverride() {
        assertEquals(darkError, errorColorFor(ThemeMode.DARK))
        assertEquals(lightError, errorColorFor(ThemeMode.LIGHT))
    }

    @Test
    fun testModeOverrideStillWinsOverThemeMode() {
        assertEquals(lightError, errorColorFor(ThemeMode.DARK, modeOverride = ThemeMode.LIGHT))
        assertEquals(darkError, errorColorFor(ThemeMode.LIGHT, modeOverride = ThemeMode.DARK))
    }

    // --- MIG-07: checks return a ValidationResult ---

    private fun checkedNode(vararg rules: kotlinx.serialization.json.JsonObject) =
        ComponentNode(
            id = "field",
            component = "TextField",
            props =
                buildJsonObject {
                    put("value", "not-an-email")
                    put("@checks", buildJsonArray { rules.forEach { add(it) } })
                },
        )

    private fun boundRule(path: String) = buildJsonObject {
        putJsonObject("condition") { put("@path", path) }
    }

    private fun scopeWith(
        vararg data: Pair<String, kotlinx.serialization.json.JsonElement>
    ): RenderScope {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        data.forEach { (path, value) -> state.dataModel[path] = value }
        return RenderScope(state, testRenderer)
    }

    @Test
    fun testEmailFailureCarriesItsCodeAndMessage() {
        val node =
            checkedNode(buildJsonObject { putJsonObject("condition") { put("@call", "email") } })
        assertEquals(
            listOf(
                CheckResult(
                    false,
                    "Please enter a valid email address (e.g. user@example.com).",
                    "INVALID_EMAIL",
                    CheckSeverity.ERROR,
                )
            ),
            scopeWith().checkResults(node),
        )
    }

    @Test
    fun testARuleWithoutMessageOnABareFunctionSaysInvalidValue() {
        val node =
            checkedNode(buildJsonObject { putJsonObject("condition") { put("@call", "numeric") } })
        assertEquals(listOf(CheckResult(false, "Invalid value")), scopeWith().checkResults(node))
    }

    @Test
    fun testAWarningResultIsReportedButIsNotAnError() {
        val scope =
            scopeWith(
                "/r" to
                    buildJsonObject {
                        put("valid", false)
                        put("code", "WEAK")
                        put("message", "Weak password")
                        put("severity", "warning")
                    }
            )
        val node = checkedNode(boundRule("/r"))

        assertEquals(
            listOf(CheckResult(false, "Weak password", "WEAK", CheckSeverity.WARNING)),
            scope.checkResults(node),
        )
        assertFalse(scope.isNodeError(node))
        assertNull(scope.nodeErrorMessage(node))

        var rendered: Modifier = Modifier
        composeOnce { rendered = scope.modifier(node, emptyList()) }
        var semanticsError: String? = null
        rendered.foldIn(Unit) { _, element ->
            if (element is SemanticsModifier)
                element.semanticsConfiguration.getOrNull(SemanticsProperties.Error)?.let {
                    semanticsError = it
                }
        }
        assertNull(semanticsError, "a warning attaches no Error semantics")
    }

    @Test
    fun testAnErrorAfterAWarningStillSetsTheErrorState() {
        val scope =
            scopeWith(
                "/r" to
                    buildJsonObject {
                        put("valid", false)
                        put("severity", "warning")
                        put("message", "Careful")
                    }
            )
        val node =
            checkedNode(
                boundRule("/r"),
                buildJsonObject {
                    put("condition", kotlinx.serialization.json.JsonPrimitive(false))
                    put("message", "Wrong")
                },
            )
        assertTrue(scope.isNodeError(node))
        assertEquals("Wrong", scope.nodeErrorMessage(node))
        assertEquals(2, scope.checkResults(node).size)
    }

    @Test
    fun testAPathResultsOwnMessageBeatsTheRulesMessage() {
        val scope =
            scopeWith(
                "/r" to
                    buildJsonObject {
                        put("valid", false)
                        put("message", "From the data")
                    }
            )
        val node =
            checkedNode(
                buildJsonObject {
                    put("condition", buildJsonObject { put("@path", "/r") })
                    put("message", "From the rule")
                }
            )
        assertEquals("From the data", scope.checkResults(node).single().message)
    }

    @Test
    fun testAStrayTopLevelCallBesideAPathConditionLeavesThePathResultsMessage() {
        val scope =
            scopeWith(
                "/r" to
                    buildJsonObject {
                        put("valid", false)
                        put("message", "From the data")
                    }
            )
        val node =
            checkedNode(
                buildJsonObject {
                    put("condition", buildJsonObject { put("@path", "/r") })
                    put("@call", "email")
                    put("message", "From the rule")
                }
            )
        assertEquals("From the data", scope.checkResults(node).single().message)
    }

    @Test
    fun testAResultObjectFailsClosedWithoutABooleanValid() {
        val scope =
            scopeWith(
                "/stringValid" to buildJsonObject { put("valid", "yes") },
                "/noValid" to buildJsonObject { put("code", "X") },
                "/odd" to
                    buildJsonObject {
                        put("valid", false)
                        put("severity", "fatal")
                    },
                "/ok" to buildJsonObject { put("valid", true) },
            )
        assertEquals(
            listOf(CheckResult(false, "Invalid value")),
            scope.checkResults(checkedNode(boundRule("/stringValid"))),
        )
        assertEquals(
            listOf(CheckResult(false, "Invalid value")),
            scope.checkResults(checkedNode(boundRule("/noValid"))),
        )
        assertEquals(
            CheckSeverity.ERROR,
            scope.checkResults(checkedNode(boundRule("/odd"))).single().severity,
            "an unknown severity is an error",
        )
        assertEquals(emptyList(), scope.checkResults(checkedNode(boundRule("/ok"))))
    }

    /**
     * #387: a check is evaluated on every pass; its diagnostic is reported once per distinct
     * message.
     */
    @Test
    fun aRepeatedCheckDiagnosticIsReportedOnce() {
        val diagnostics = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val scope =
                RenderScope(
                    SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0"),
                    testRenderer,
                )
            fun nodeWithCall(id: String, call: kotlinx.serialization.json.JsonElement) =
                ComponentNode(
                    id = id,
                    component = "TextField",
                    props =
                        buildJsonObject {
                            put(
                                "@checks",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("condition", buildJsonObject { put("@call", call) })
                                        }
                                    )
                                },
                            )
                        },
                )
            val unknown =
                nodeWithCall(
                    "unknown_check",
                    kotlinx.serialization.json.JsonPrimitive("noSuchCheck"),
                )
            repeat(2) { scope.evaluateChecks(unknown) }
            assertEquals(1, diagnostics.count { "noSuchCheck" in it }, diagnostics.toString())

            val unnamed = nodeWithCall("unnamed_check", kotlinx.serialization.json.JsonPrimitive(7))
            repeat(2) { scope.evaluateChecks(unnamed) }
            assertEquals(1, diagnostics.count { "not a string" in it }, diagnostics.toString())
        } finally {
            SduiDiagnostics.handler = previous
        }
    }

    // --- #527: malformed check rules fail; ingress and evaluation agree ---

    private fun passes(
        rule: kotlinx.serialization.json.JsonObject,
        vararg data: Pair<String, kotlinx.serialization.json.JsonElement>,
    ) = scopeWith(*data).checkResults(checkedNode(rule)).isEmpty()

    /** What LENIENT puts in place of a component it refuses. */
    private fun placeholderFor(id: String) = buildJsonObject {
        put("id", id)
        put("component", "TextField")
        put("text", "[Error: Invalid component $id]")
    }

    private fun parsed(json: String) =
        kotlinx.serialization.json.Json.parseToJsonElement(json)
            as kotlinx.serialization.json.JsonObject

    private fun strictErrors(rule: kotlinx.serialization.json.JsonObject) =
        checkableValidator
            .validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "tf")
                        put("component", "TextField")
                        put("@checks", buildJsonArray { add(rule) })
                    }
                ),
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
            )
            .errors

    @Test
    fun testANullConditionFails() {
        assertFalse(passes(parsed("""{"condition": null}""")))
        assertTrue(strictErrors(parsed("""{"condition": null}""")).isNotEmpty())
    }

    @Test
    fun testTheValidShorthandPassesOnlyOnBooleanTrue() {
        assertTrue(passes(parsed("""{"valid": true}""")))
        assertTrue(
            passes(
                parsed("""{"valid": {"@path": "/ok"}}"""),
                "/ok" to kotlinx.serialization.json.JsonPrimitive(true),
            )
        )
        // A bound object is a ValidationResult, as a bound condition's is.
        assertTrue(
            passes(parsed("""{"valid": {"@path": "/r"}}"""), "/r" to parsed("""{"valid": true}"""))
        )
        assertFalse(
            passes(parsed("""{"valid": {"@path": "/r"}}"""), "/r" to parsed("""{"valid": false}"""))
        )
        for (value in
            listOf(
                "false",
                "[true]",
                "[]",
                "\"no\"",
                "\"true\"",
                "0",
                "1",
                "{}",
                "null",
                """{"@path": "/missing"}""",
            )) {
            assertFalse(passes(parsed("""{"valid": $value}""")), "valid: $value")
        }
        // Ingress accepts neither shorthand form in a Checkable.
        assertTrue(strictErrors(parsed("""{"valid": true}""")).isNotEmpty())
        assertTrue(strictErrors(parsed("""{"@call": "required"}""")).isNotEmpty())
    }

    @Test
    fun testARuleLevelCatalogIdDoesNotChangeABuiltInCheck() {
        assertFalse(passes(parsed("""{"@call": "email", "catalogId": "urn:test:unheld"}""")))
        assertTrue(passes(parsed("""{"@call": "required", "catalogId": "urn:test:unheld"}""")))
    }

    /**
     * The shorthand rule's own `catalogId` is honoured: a check routed to the agent is sent with
     * it, as a condition's is.
     */
    @Test
    fun testAShorthandRulesOwnCatalogIdIsSentWithARoutedCheck() {
        val main = "urn:test:catalog:1.0.0"
        val other = "urn:test:other:1.0.0"
        fun catalog(id: String) =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$id", "components": { "TextField": { "type": "object", "properties": {}, "required": [] } },
                 "functions": { "isOpen": { "returnType": "boolean", "properties": { "@call": { "const": "isOpen" }, "args": { "type": "object" } } } } }"""
            )
        val sent = mutableListOf<dev.fediim.anysdui.protocol.A2uiMessage>()
        val coroutineScope =
            kotlinx.coroutines.CoroutineScope(
                Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob()
            )
        val host =
            SurfaceHost(
                transport =
                    object : SduiTransport {
                        override val incoming =
                            kotlinx.coroutines.flow.emptyFlow<
                                dev.fediim.anysdui.protocol.A2uiMessage
                            >()

                        override fun send(message: dev.fediim.anysdui.protocol.A2uiMessage) {
                            sent.add(message)
                        }
                    },
                validator = CompositeCatalogValidator.of(catalog(main), catalog(other)),
                coroutineScope = coroutineScope,
            )
        try {
            host.apply(dev.fediim.anysdui.protocol.CreateSurface("s", main))
            val scope = RenderScope(assertNotNull(host.surfaces["s"]), testRenderer)

            scope.checkResults(
                checkedNode(parsed("""{"@call": "isOpen", "catalogId": "$other"}"""))
            )

            assertEquals(
                listOf(other),
                sent.filterIsInstance<dev.fediim.anysdui.protocol.CallAgentFunction>().map {
                    it.callFunction.catalogId
                },
            )
        } finally {
            coroutineScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        }
    }

    @Test
    fun testAConditionWithAPathAndACallIsRejectedAtIngressAndReadAsThePath() {
        val both = parsed("""{"condition": {"@path": "/ok", "@call": "email"}}""")
        val errors = strictErrors(both)
        assertEquals(
            listOf("/components/0/@checks/0/condition"),
            errors.map { it.path },
            "Got $errors",
        )
        // LENIENT does not keep the component with the rule in it.
        val lenient =
            checkableValidator.validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "tf")
                        put("component", "TextField")
                        put("@checks", buildJsonArray { add(both) })
                    }
                ),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertFalse(
            lenient.validComponents.any { "@checks" in it },
            "Got ${lenient.validComponents}",
        )
        // Where checks are not validated, the object is a literal: neither the path is
        // read nor the call run, so whatever `/ok` holds, the condition is not a true boolean.
        assertFalse(passes(both, "/ok" to kotlinx.serialization.json.JsonPrimitive(true)))
        assertFalse(passes(both, "/ok" to kotlinx.serialization.json.JsonPrimitive(false)))
    }

    /**
     * `required` reads a non-empty array, and any object, as present (a multi-select value; D20 of
     * the upstream conformance suite: an empty object is present).
     */
    @Test
    fun testRequiredReadsAnArrayWithItemsAndAnyObjectAsPresent() {
        fun required(value: String) =
            parsed("""{"condition": {"@call": "required", "args": {"value": $value}}}""")
        assertTrue(passes(required("[1]")))
        assertTrue(passes(required("""{"a": 1}""")))
        assertFalse(passes(required("[]")))
        assertTrue(passes(required("{}")))
        assertFalse(passes(required("""{"@path": "/missing"}""")))
    }

    @Test
    fun testABoundThatIsPresentButYieldsNoNumberFailsTheCheck() {
        fun rule(call: String, args: String) =
            parsed("""{"condition": {"@call": "$call", "args": {"value": "12345", $args}}}""")
        assertTrue(passes(rule("length", """"min": 1, "max": 10""")))
        assertTrue(passes(rule("numeric", """"min": 1""")))
        // A number written as a string is a bound, as before; a whole decimal is one too now; a
        // fraction is no length.
        assertTrue(passes(rule("length", """"min": "3", "max": 10.0""")))
        assertFalse(passes(rule("length", """"min": "6"""")))
        assertFalse(passes(rule("length", """"min": 2.5""")))
        assertTrue(passes(rule("numeric", """"min": "3", "max": 12345.5""")))
        // A literal null is an absent bound.
        assertTrue(passes(rule("length", """"min": null, "max": null""")))
        assertTrue(passes(rule("numeric", """"min": null, "max": null""")))
        // A path to a stored null yields no number either.
        assertFalse(
            scopeWith("/n" to kotlinx.serialization.json.JsonNull)
                .checkResults(checkedNode(rule("length", """"min": {"@path": "/n"}""")))
                .isEmpty()
        )
        for (bound in
            listOf("[1]", "{}", "\"x\"", "true", "1e999", "\"NaN\"", """{"@path": "/missing"}""")) {
            assertFalse(passes(rule("length", """"min": $bound""")), "length min: $bound")
            assertFalse(passes(rule("length", """"max": $bound""")), "length max: $bound")
            assertFalse(passes(rule("numeric", """"min": $bound""")), "numeric min: $bound")
            assertFalse(passes(rule("numeric", """"max": $bound""")), "numeric max: $bound")
        }
    }

    // #751: literal conditions and bounds are read one way.

    @Test
    fun testALiteralConditionPassesOnlyAsTheBooleanTrue() {
        assertTrue(passes(parsed("""{"condition": true}""")))
        assertTrue(strictErrors(parsed("""{"condition": true}""")).isEmpty())
        assertFalse(passes(parsed("""{"condition": false}""")))
        assertTrue(strictErrors(parsed("""{"condition": false}""")).isEmpty())
        // The last two are bare words that are not JSON, which the default
        // `Json.parseToJsonElement` accepts too, and `booleanOrNull` would read as booleans.
        for (literal in
            listOf("0", "1", "\"no\"", "\"x\"", "\"true\"", "\"false\"", "\"\"", "TRUE", "False")) {
            val rule = parsed("""{"condition": $literal}""")
            assertFalse(passes(rule), "evaluation: $literal")
            assertTrue(
                strictErrors(rule).any { it.path == "/components/0/@checks/0/condition" },
                "ingress: $literal",
            )
        }
        // A value read through a path keeps its truthiness.
        val bound = parsed("""{"condition": {"@path": "/v"}}""")
        assertTrue(passes(bound, "/v" to kotlinx.serialization.json.JsonPrimitive("yes")))
        assertTrue(passes(bound, "/v" to kotlinx.serialization.json.JsonPrimitive(1)))
        assertFalse(passes(bound, "/v" to kotlinx.serialization.json.JsonPrimitive("false")))
        assertFalse(
            passes(bound, "/v" to kotlinx.serialization.json.JsonPrimitive("FALSE")),
            "in any letter case",
        )
        assertTrue(passes(bound, "/v" to kotlinx.serialization.json.JsonPrimitive(" false ")))
        assertTrue(strictErrors(bound).isEmpty())
        // LENIENT replaces a component whose rule has a text condition with the placeholder.
        val lenient =
            checkableValidator.validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "tf")
                        put("component", "TextField")
                        put("@checks", buildJsonArray { add(parsed("""{"condition": "true"}""")) })
                    }
                ),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertEquals(
            listOf(placeholderFor("tf")),
            lenient.validComponents,
            "the placeholder, not the component",
        )
    }

    @Test
    fun testATextBoundIsReadByOneDecimalGrammar() {
        fun rule(call: String, args: String) =
            parsed("""{"condition": {"@call": "$call", "args": {"value": "12345", $args}}}""")
        for (good in
            listOf(
                "3",
                "\"3\"",
                "\"3.0\"",
                "\"-1\"",
                "\"0.5e1\"",
                "\"1E0\"",
                "\"1e+0\"",
                "\"50e-1\"",
            )) {
            for (call in listOf("length", "numeric")) {
                assertTrue(passes(rule(call, """"min": $good""")), "evaluation, $call min: $good")
                assertTrue(
                    strictErrors(rule(call, """"min": $good""")).isEmpty(),
                    "ingress, $call min: $good",
                )
            }
        }
        // Each of these is a number to at least one platform's parser.
        for (bad in
            listOf(
                "3d",
                " 3 ",
                "0x10",
                "+3",
                "3.",
                ".5",
                "03",
                "1_0",
                "\u0663",
                "Infinity",
                "1e",
                "",
            )) {
            for (call in listOf("length", "numeric")) {
                for (key in listOf("min", "max")) {
                    val text = rule(call, """"$key": "$bad"""")
                    assertFalse(passes(text), "evaluation, $call $key: '$bad'")
                    assertTrue(
                        strictErrors(text).any {
                            it.path == "/components/0/@checks/0/condition/args/$key"
                        },
                        "ingress, $call $key: '$bad'",
                    )
                }
            }
        }
        // A number that is not finite is no bound, and a fraction is no length: refused at ingress
        // as at evaluation.
        assertTrue(strictErrors(rule("numeric", """"max": 1e999""")).isNotEmpty())
        assertTrue(strictErrors(rule("length", """"min": 2.5""")).isNotEmpty())
        assertTrue(strictErrors(rule("numeric", """"min": 2.5""")).isEmpty())
        // Unquoted tokens that are no JSON number are no bound either.
        for (bare in listOf("3d", "0x10", "+3", "03")) {
            for (call in listOf("length", "numeric")) {
                for (key in listOf("min", "max")) {
                    val text = rule(call, """"$key": $bare""")
                    assertFalse(passes(text), "evaluation, $call $key: $bare")
                    assertTrue(
                        strictErrors(text).any {
                            it.path == "/components/0/@checks/0/condition/args/$key"
                        },
                        "ingress, $call $key: $bare",
                    )
                }
            }
        }
        // `-0` is a number, quoted or not; a trailing line feed is not part of one.
        for (zero in listOf("-0", "\"-0\"")) {
            assertTrue(strictErrors(rule("numeric", """"min": $zero""")).isEmpty(), zero)
            assertTrue(strictErrors(rule("length", """"max": $zero""")).isEmpty(), zero)
            assertTrue(
                passes(
                    parsed(
                        """{"condition": {"@call": "numeric", "args": {"value": "0", "min": $zero}}}"""
                    )
                ),
                "numeric 0 >= $zero",
            )
            assertFalse(passes(rule("length", """"max": $zero""")), "length 5 > $zero")
        }
        assertTrue(strictErrors(rule("numeric", """"min": "3\n"""")).isNotEmpty())
        assertFalse(passes(rule("numeric", """"min": "3\n"""")))
        // LENIENT does not keep the component with such a rule in it.
        val lenient =
            checkableValidator.validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "tf")
                        put("component", "TextField")
                        put("@checks", buildJsonArray { add(rule("length", """"min": "3d"""")) })
                    }
                ),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertEquals(
            listOf(placeholderFor("tf")),
            lenient.validComponents,
            "the placeholder, not the component",
        )
        // A number built in code keeps its platform's spelling of the exponent (`1.0E21`, `1e+21`):
        // both are read.
        assertTrue(
            passes(
                rule("numeric", """"max": {"@path": "/big"}"""),
                "/big" to kotlinx.serialization.json.JsonPrimitive(1e21),
            )
        )
        assertTrue(
            passes(
                rule("numeric", """"min": {"@path": "/small"}"""),
                "/small" to kotlinx.serialization.json.JsonPrimitive(1e-5),
            )
        )
        // Not text, not a number: refused at ingress too. A binding is judged at evaluation.
        assertTrue(strictErrors(rule("length", """"min": true""")).isNotEmpty())
        assertTrue(strictErrors(rule("numeric", """"max": [1]""")).isNotEmpty())
        assertTrue(
            strictErrors(rule("length", """"min": {"@path": "/n"}, "max": null""")).isEmpty()
        )
        // The same text through a path fails the check as well.
        assertFalse(
            passes(
                rule("numeric", """"min": {"@path": "/n"}"""),
                "/n" to kotlinx.serialization.json.JsonPrimitive("3d"),
            )
        )
        assertTrue(
            passes(
                rule("numeric", """"min": {"@path": "/n"}"""),
                "/n" to kotlinx.serialization.json.JsonPrimitive("3"),
            )
        )
    }

    // --- #1207: DynamicBoolean / CheckRule coercion ---

    private fun exprCall(name: String, vararg args: Pair<String, JsonElement>) = buildJsonObject {
        put("@call", name)
        put("args", JsonObject(args.toMap()))
    }

    private fun pathOf(path: String) = buildJsonObject { put("@path", path) }

    private fun required(path: String) = exprCall("required", "value" to pathOf(path))

    private fun operands(name: String, vararg values: JsonElement) =
        exprCall(name, "values" to JsonArray(values.toList()))

    private fun conditionRule(condition: JsonElement) = buildJsonObject {
        put("condition", condition)
        put("message", "M")
    }

    /**
     * A boolean combinator is a valid `CheckRule.condition`: it passes on `true` and fails on
     * `false` with the enclosing rule's message, and the failing node reads as an error.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation &
     *   Check Rules › `DynamicBoolean` and `CheckRule` Coercion, rules 1 and 2 (ba4c47ba)
     */
    @Test
    fun testACombinatorAsAConditionPassesOrFailsWithTheRulesMessage() {
        val condition =
            operands("and", required("/a"), operands("or", required("/b"), required("/c")))
        val rule = conditionRule(condition)

        assertEquals(
            emptyList(),
            scopeWith("/a" to JsonPrimitive("x"), "/b" to JsonPrimitive("y"))
                .checkResults(checkedNode(rule)),
        )
        val blank =
            scopeWith(
                "/a" to JsonPrimitive(""),
                "/b" to JsonPrimitive("y"),
                "/c" to JsonPrimitive("z"),
            )
        assertEquals(listOf(CheckResult(false, "M")), blank.checkResults(checkedNode(rule)))
        assertTrue(blank.isNodeError(checkedNode(rule)))

        val not = conditionRule(exprCall("not", "value" to JsonPrimitive(true)))
        assertEquals(listOf(CheckResult(false, "M")), scopeWith().checkResults(checkedNode(not)))

        // Under a combinator an object is read by the DynamicBoolean table: one without a boolean
        // `valid` is false there, as the same object is as the condition itself.
        val nested = conditionRule(operands("and", pathOf("/o"), JsonPrimitive(true)))
        val withObject = scopeWith("/o" to buildJsonObject { put("valid", "no") })
        assertEquals(listOf(CheckResult(false, "M")), withObject.checkResults(checkedNode(nested)))
        assertEquals(
            listOf(CheckResult(false, "M")),
            withObject.checkResults(checkedNode(conditionRule(pathOf("/o")))),
        )
    }

    /**
     * A function that is not a check function is evaluated as a dynamic value, so a string result
     * is no pass.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation &
     *   Check Rules › `DynamicBoolean` and `CheckRule` Coercion, rule 2 (ba4c47ba)
     */
    @Test
    fun testANonBooleanFunctionAsAConditionStillFails() {
        val format = conditionRule(exprCall("formatString", "value" to JsonPrimitive("true")))
        assertEquals(
            listOf(CheckResult(false, "M")),
            scopeWith().checkResults(checkedNode(format)),
        )
    }

    /**
     * A DynamicBoolean property that resolves to a ValidationResult reads its `valid`; an object
     * without a boolean `valid` still reads as no value.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation &
     *   Check Rules › `DynamicBoolean` and `CheckRule` Coercion, rule 1 (ba4c47ba)
     */
    @Test
    fun testABooleanPropertyReadsAValidationResultsValid() {
        fun node(path: String) =
            ComponentNode(
                id = "n",
                component = "Button",
                props = buildJsonObject { put("enabled", pathOf(path)) },
            )
        val scope =
            scopeWith(
                "/no" to buildJsonObject { put("valid", false) },
                "/yes" to buildJsonObject { put("valid", true) },
                "/odd" to buildJsonObject { put("valid", "false") },
            )

        assertEquals(false, scope.boolean(node("/no"), "enabled"))
        assertEquals(true, scope.boolean(node("/yes"), "enabled"))
        assertFalse(scope.isNodeEnabled(node("/no")))
        assertTrue(scope.isNodeEnabled(node("/yes")))
        assertEquals(false, scope.boolean(node("/odd"), "enabled"))
        assertFalse(scope.isNodeEnabled(node("/odd")), "no boolean valid: a written value is false")
    }

    /**
     * A written DynamicBoolean reads by rule 3 and one that resolves to nothing reads false; only
     * an unwritten property keeps its default.
     *
     * - A2UI v1.0 `a2ui_protocol.md` rule 3 (07aa6a72f9)
     */
    @Test
    fun testAWrittenBooleanPropertyReadsByTheCoercionTable() {
        fun node(value: JsonElement?) =
            ComponentNode(
                id = "n",
                component = "Button",
                props = buildJsonObject { if (value != null) put("enabled", value) },
            )
        val scope =
            scopeWith(
                "/t" to JsonPrimitive("True"),
                "/hello" to JsonPrimitive("hello"),
                "/zero" to JsonPrimitive(0),
                "/five" to JsonPrimitive(5),
            )

        assertTrue(scope.isNodeEnabled(node(pathOf("/t"))))
        assertFalse(scope.isNodeEnabled(node(pathOf("/hello"))))
        assertFalse(scope.isNodeEnabled(node(pathOf("/zero"))))
        assertTrue(scope.isNodeEnabled(node(pathOf("/five"))))
        assertFalse(scope.isNodeEnabled(node(pathOf("/missing"))))
        assertNull(scope.boolean(node(null), "enabled"))
        assertTrue(scope.isNodeEnabled(node(null)))
    }

    @Test
    fun testACallThatIsRefusedOrNamesAnUnheldCatalogReadsFalse() {
        val sent = mutableListOf<A2uiMessage>()
        val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val host = routedHost(sent, mutableListOf(), coroutineScope)
            val scope = RenderScope(assertNotNull(host.surfaces["s"]), testRenderer)
            fun node(call: JsonElement) =
                ComponentNode("n", "Button", buildJsonObject { put("enabled", call) })

            assertFalse(scope.isNodeEnabled(node(exprCall("setThemeMode"))))
            assertFalse(
                scope.isNodeEnabled(
                    node(
                        buildJsonObject {
                            put("@call", "routedFn")
                            put("catalogId", "urn:test:unheld:1.0.0")
                        }
                    )
                )
            )
        } finally {
            coroutineScope.cancel()
        }
    }

    @Test
    fun testThemeStatesReadASlidersNumberAsNotCheckedAndACheckBoxStringAsChecked() {
        val scope = scopeWith("/s" to JsonPrimitive("True"))

        assertFalse(
            SduiState.CHECKED in
                scope.evaluateModelStates(
                    ComponentNode("a", "Slider", buildJsonObject { put("value", 50) })
                )
        )
        assertTrue(
            SduiState.CHECKED in
                scope.evaluateModelStates(
                    ComponentNode("b", "CheckBox", buildJsonObject { put("value", pathOf("/s")) })
                )
        )
    }

    /**
     * #1582 (blueprint "Checks"): a rule that waits for the agent does not fail, so its Button is
     * enabled (`evaluateChecks(node).isEmpty()`, the predicate the Button reads); a rule whose call
     * failed or was refused fails with its message.
     */
    @Test
    fun testAPendingCheckPassesAndAFailedOrRefusedOneFailsWithItsMessage() {
        val sent = mutableListOf<A2uiMessage>()
        val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val host = routedHost(sent, mutableListOf(), coroutineScope)
            val scope = RenderScope(assertNotNull(host.surfaces["s"]), testRenderer)
            val node = checkedNode(conditionRule(exprCall("routedFn", "value" to pathOf("/a"))))

            assertTrue(scope.evaluateChecks(node).isEmpty(), "pending: the rule does not fail")
            val call = sent.filterIsInstance<CallAgentFunction>().single()
            host.apply(
                AgentFunctionResponse(call.functionCallId, FunctionResult.Failure("E", "down"))
            )
            assertEquals(listOf("M"), scope.evaluateChecks(node), "failed: the rule fails")

            val refused = checkedNode(conditionRule(exprCall("@nowhere")))
            assertEquals(listOf("M"), scope.evaluateChecks(refused), "refused: the rule fails")
        } finally {
            coroutineScope.cancel()
        }
    }

    private val routedCatalog =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "urn:test:catalog:1.0.0", "components": { "TextField": { "type": "object", "properties": {}, "required": [] } },
             "functions": { "routedFn": { "returnType": "boolean", "properties": { "@call": { "const": "routedFn" }, "args": { "type": "object" } } } } }"""
        )

    /**
     * A host over a recording transport whose `urlOpener` records what it is asked to open; the
     * surface `s` holds `/a`.
     */
    private fun routedHost(
        sent: MutableList<A2uiMessage>,
        opened: MutableList<String>,
        coroutineScope: CoroutineScope,
    ): SurfaceHost {
        val host =
            SurfaceHost(
                transport =
                    object : SduiTransport {
                        override val incoming: Flow<A2uiMessage> = emptyFlow()

                        override fun send(message: A2uiMessage) {
                            sent.add(message)
                        }
                    },
                validator = routedCatalog,
                functionRegistry =
                    FunctionRegistry.default<SurfaceHost>(urlOpener = { opened += it }).apply {
                        register(
                            RegisteredFunction(
                                "recordCall",
                                handler = { _, _ ->
                                    opened += "recordCall"
                                    JsonPrimitive(true)
                                },
                            )
                        )
                    },
                coroutineScope = coroutineScope,
            )
        host.apply(CreateSurface("s", "urn:test:catalog:1.0.0"))
        host.apply(UpdateDataModel("s", "/a", JsonPrimitive("x")))
        return host
    }

    /**
     * An agent-routed function inside a combinator lets the check pass while it is pending, is sent
     * once, and passes once answered; an `openUrl` condition fails and opens nothing, and a
     * registry function named as a condition fails without running its handler.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation &
     *   Check Rules › `DynamicBoolean` and `CheckRule` Coercion, rules 1 and 2 (ba4c47ba)
     */
    @Test
    fun testARoutedFunctionInACombinatorIsSentOnceAndPassesOnceAnswered() {
        val sent = mutableListOf<A2uiMessage>()
        val opened = mutableListOf<String>()
        val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val host = routedHost(sent, opened, coroutineScope)
            val scope = RenderScope(assertNotNull(host.surfaces["s"]), testRenderer)
            val node =
                checkedNode(
                    conditionRule(
                        operands(
                            "and",
                            exprCall("routedFn", "value" to pathOf("/a")),
                            JsonPrimitive(true),
                        )
                    )
                )

            repeat(2) { assertEquals(emptyList(), scope.checkResults(node), "pending passes") }
            val calls = sent.filterIsInstance<CallAgentFunction>()
            assertEquals(1, calls.size, "Got $sent")

            host.apply(
                AgentFunctionResponse(
                    calls.single().functionCallId,
                    FunctionResult.Value(JsonPrimitive(true)),
                )
            )
            assertEquals(emptyList(), scope.checkResults(node))
            assertEquals(1, sent.filterIsInstance<CallAgentFunction>().size)

            val openUrl =
                checkedNode(
                    conditionRule(
                        exprCall("openUrl", "url" to JsonPrimitive("https://example.com"))
                    )
                )
            assertEquals(listOf(CheckResult(false, "M")), scope.checkResults(openUrl))
            assertTrue(opened.isEmpty(), "Got $opened")

            // A registry function is neither evaluated nor routed: its handler never runs.
            val registered = checkedNode(conditionRule(exprCall("recordCall")))
            assertEquals(listOf(CheckResult(false, "M")), scope.checkResults(registered))
            assertTrue(opened.isEmpty(), "Got $opened")
            assertEquals(1, sent.filterIsInstance<CallAgentFunction>().size)
        } finally {
            coroutineScope.cancel()
        }
    }

    // --- #766: check rules read one way ---

    @Test
    fun testAResultIsTrueOnlyAsTheJsonLiteral() {
        for (bare in listOf("TRUE", "True")) {
            assertFalse(passes(parsed("""{"valid": $bare}""")), bare)
        }
        assertTrue(passes(parsed("""{"valid": true}""")))
        assertTrue(strictErrors(parsed("""{"valid": true}""")).isNotEmpty())
        val bound = parsed("""{"condition": {"@path": "/r"}}""")
        assertFalse(passes(bound, "/r" to parsed("""{"valid": TRUE}""")))
        val warning = parsed("""{"valid": FALSE, "severity": "warning"}""")
        val failed = scopeWith("/r" to warning).checkResults(checkedNode(bound))
        assertEquals(
            listOf(CheckResult(false, "Invalid value")),
            failed,
        )
        assertTrue(passes(bound, "/r" to parsed("""{"valid": true}""")))
        assertTrue(strictErrors(bound).isEmpty())

        // A routed answer.
        fun routedPasses(answer: JsonElement): Boolean {
            val sent = mutableListOf<A2uiMessage>()
            val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            try {
                val host = routedHost(sent, mutableListOf(), coroutineScope)
                val scope = RenderScope(assertNotNull(host.surfaces["s"]), testRenderer)
                val node = checkedNode(conditionRule(exprCall("routedFn", "value" to pathOf("/a"))))
                scope.checkResults(node)
                val call = sent.filterIsInstance<CallAgentFunction>().single()
                host.apply(AgentFunctionResponse(call.functionCallId, FunctionResult.Value(answer)))
                return scope.checkResults(node).isEmpty()
            } finally {
                coroutineScope.cancel()
            }
        }
        assertFalse(routedPasses(kotlinx.serialization.json.Json.parseToJsonElement("TRUE")))
        assertFalse(routedPasses(parsed("""{"valid": TRUE}""")))
        assertTrue(routedPasses(JsonPrimitive(true)))
    }

    @Test
    fun testABoundLongerThanTheCapIsNoNumber() {
        val digits64 = "1" + "0".repeat(63)
        val digits65 = digits64 + "0"
        fun rule(call: String, max: String) =
            parsed("""{"condition": {"@call": "$call", "args": {"value": "5", "max": $max}}}""")
        for (call in listOf("numeric", "length")) {
            for (max in listOf(digits64, "\"$digits64\"")) {
                assertTrue(strictErrors(rule(call, max)).isEmpty(), "ingress $call $max")
                assertTrue(passes(rule(call, max)), "evaluation $call $max")
            }
            for (max in listOf(digits65, "\"$digits65\"")) {
                val errors = strictErrors(rule(call, max))
                val error = errors.single {
                    it.path == "/components/0/@checks/0/condition/args/max"
                }
                // 65 characters cut to 64 is exactly digits64, then the ellipsis.
                assertTrue("$digits64\u2026" in error.message, error.message)
                assertFalse(digits65 in error.message, error.message)
                assertFalse(passes(rule(call, max)), "evaluation $call $max")
            }
        }
        val huge =
            parsed(
                """{"condition": {"@call": "numeric", "args": {"value": "5", "max": {"@path": "/n"}}}}"""
            )
        assertFalse(passes(huge, "/n" to JsonPrimitive("1" + "0".repeat(99_999))))
        assertTrue(passes(huge, "/n" to JsonPrimitive(digits64)))

        fun expression(max: String): Boolean? {
            val node =
                ComponentNode(
                    id = "n",
                    component = "Button",
                    props =
                        buildJsonObject {
                            put(
                                "enabled",
                                exprCall(
                                    "numeric",
                                    "value" to JsonPrimitive("5"),
                                    "max" to JsonPrimitive(max),
                                ),
                            )
                        },
                )
            return scopeWith().boolean(node, "enabled")
        }
        assertEquals(false, expression(digits65))
        assertEquals(true, expression(digits64))
    }

    @Test
    fun testARefusedConditionIsEchoedCut() {
        fun message(condition: String): String =
            strictErrors(parsed("""{"condition": $condition}"""))
                .single { it.path == "/components/0/@checks/0/condition" }
                .message
        val long = message("\"" + "x".repeat(1000) + "\"")
        assertTrue("\"" + "x".repeat(64) + "\u2026\"" in long, long)
        assertFalse("x".repeat(65) in long, long)
        val controls = message("\"a\\nb\"")
        assertTrue("\uFFFD" in controls && "\n" !in controls, controls)
        assertTrue("TRUE" in message("TRUE"))
        assertTrue("an array" in message("[1]"))
        assertTrue("an object" in message("""{"x": 1}"""))
    }

    @Test
    fun testTheNumericValueIsReadAsABoundIs() {
        fun rule(value: String) =
            parsed("""{"condition": {"@call": "numeric", "args": {"value": $value}}}""")
        val digits64 = "1" + "0".repeat(63)
        for (bad in
            listOf(
                "\"3d\"",
                "\"0x10\"",
                "\"+3\"",
                "\"03\"",
                "\"3\\n\"",
                "3d",
                "0x10",
                "1" + digits64,
            )) {
            assertFalse(passes(rule(bad)), "evaluation: $bad")
            assertTrue(strictErrors(rule(bad)).isEmpty(), "ingress: $bad")
        }
        for (good in listOf("\"-0\"", "-0", "\"5\"", digits64)) {
            assertTrue(passes(rule(good)), "evaluation: $good")
            assertTrue(strictErrors(rule(good)).isEmpty(), "ingress: $good")
        }
    }

    @Test
    fun testOnlyAStringPathOrCallIsPresentAtIngress() {
        val condition = "/components/0/@checks/0/condition"
        for (c in listOf("""{"@call": 5}""", """{"@path": 5}""", """{"@path": true}""")) {
            val rule = parsed("""{"condition": $c}""")
            val errors = strictErrors(rule).filter { it.path == condition }
            assertTrue(errors.any { "Expected DynamicBoolean" in it.message }, c)
            assertFalse(passes(rule), c)
        }
        for (c in
            listOf(
                """{"@path": 5, "@call": "required"}""",
                """{"@path": "/x", "@call": 5}""",
            )) {
            assertTrue(
                strictErrors(parsed("""{"condition": $c}""")).any {
                    it.path == condition && "not both" in it.message
                },
                c,
            )
        }
        val errors = strictErrors(parsed("""{"condition": {"@call": 5, "args": {"min": "3d"}}}"""))
        assertTrue(errors.none { "/args/" in (it.path ?: "") }, errors.toString())
    }

    @Test
    fun testAnObjectBoundIsABindingOrACall() {
        for (call in listOf("length", "numeric")) {
            for (key in listOf("min", "max")) {
                fun rule(bound: String) =
                    parsed(
                        """{"condition": {"@call": "$call", "args": {"value": "5", "$key": $bound}}}"""
                    )
                for (bad in listOf("{}", """{"x": 1}""", """{"@path": 5}""")) {
                    assertTrue(
                        strictErrors(rule(bad)).any {
                            it.path == "/components/0/@checks/0/condition/args/$key"
                        },
                        "ingress $call $key $bad",
                    )
                    assertFalse(passes(rule(bad)), "evaluation $call $key $bad")
                }
                for (good in listOf("""{"@path": "/n"}""", """{"@call": "routedFn"}""")) {
                    assertTrue(
                        strictErrors(rule(good)).none { "Expected a number" in it.message },
                        "ingress $call $key $good: ${strictErrors(rule(good))}",
                    )
                }
            }
        }
        val lenient =
            checkableValidator.validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "tf")
                        put("component", "TextField")
                        put(
                            "@checks",
                            buildJsonArray {
                                add(
                                    parsed(
                                        """{"condition": {"@call": "length", "args": {"min": {}}}}"""
                                    )
                                )
                            },
                        )
                    }
                ),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertEquals(listOf(placeholderFor("tf")), lenient.validComponents)
    }
}
