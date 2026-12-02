package dev.fediim.anysdui.compose.xr

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.compose.xr.anysdui.generated.ComposeXrRenderer
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.XrOffsetDp
import dev.fediim.anysdui.validation.XrPanelSpec
import dev.fediim.anysdui.validation.XrPassthroughPolicy
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Unit and Compose UI fallback tests for `anysdui-compose-xr` (`urn:anysdui:compose-xr:1.0.0`,
 * RFC-0013 §5–§7).
 */
@OptIn(ExperimentalTestApi::class)
class XrCatalogAndFallbackTest {

    private fun repoFile(relative: String): File =
        listOf(File(relative), File("../$relative")).first { it.exists() }

    private val generatedDir: File
        get() = repoFile("anysdui-compose-xr/build/generated/ksp/metadata/commonMain/resources")

    private val catalogJsonText: String
        get() = File(generatedDir, "catalog.json").readText()

    private val typesJsonText: String
        get() = File(generatedDir, "anysdui_types.compose-xr.json").readText()

    private val validator: CatalogValidator
        get() = CatalogValidator.fromJsonString(catalogJsonText, typesJsonText)

    @Test
    fun passthroughOpacityRequestMapsPolicyToOpacityOrNoRequest() {
        assertEquals(1f, passthroughOpacityRequest(XrPassthroughPolicy.PREFERRED))
        assertEquals(0f, passthroughOpacityRequest(XrPassthroughPolicy.DISABLED))
        assertNull(passthroughOpacityRequest(XrPassthroughPolicy.INHERIT))
    }

    private fun surfaceWithPanel(panel: JsonObject?): SurfaceState {
        val state = SurfaceState(surfaceId = "xr-surface", catalogId = ComposeXrRenderer.catalogId)
        state.apply(
            CreateSurface(
                surfaceId = "xr-surface",
                catalogId = ComposeXrRenderer.catalogId,
                metadata =
                    panel?.let {
                        A2uiMetadata(
                            extensions = JsonObject(mapOf(CreateSurface.ANYSDUI_XR_PANEL to it))
                        )
                    },
            )
        )
        return state
    }

    @Test
    fun ignoreAgentPassthroughResolvesToInheritAndKeepsOtherPanelSettings() {
        val agentValues =
            listOf(
                "preferred" to XrPassthroughPolicy.PREFERRED,
                "disabled" to XrPassthroughPolicy.DISABLED,
            )
        for ((wireValue, policy) in agentValues) {
            val state =
                surfaceWithPanel(
                    buildJsonObject {
                        put("widthDp", 1440)
                        put("heightDp", 900)
                        putJsonObject("offsetDp") {
                            put("x", 12f)
                            put("y", -8f)
                            put("z", 40f)
                        }
                        put("movable", false)
                        put("resizable", true)
                        put("passthrough", wireValue)
                    }
                )
            val agentSpec =
                XrPanelSpec(
                    widthDp = 1440,
                    heightDp = 900,
                    offsetDp = XrOffsetDp(x = 12f, y = -8f, z = 40f),
                    movable = false,
                    resizable = true,
                    passthrough = policy,
                )

            assertEquals(agentSpec, resolveXrPanelSpec(state))
            assertEquals(agentSpec, resolveXrPanelSpec(state, ignoreAgentPassthrough = false))

            val ignored = resolveXrPanelSpec(state, ignoreAgentPassthrough = true)
            assertEquals(agentSpec.copy(passthrough = XrPassthroughPolicy.INHERIT), ignored)
            assertNull(passthroughOpacityRequest(ignored.passthrough))
        }
    }

    @Test
    fun ignoreAgentPassthroughChangesNothingWithoutAnAgentRequest() {
        val cases =
            listOf(
                buildJsonObject {
                    put("widthDp", 1440)
                    put("passthrough", "inherit")
                } to XrPanelSpec(widthDp = 1440),
                null to XrPanelSpec(),
                buildJsonObject { put("passthrough", "always") } to XrPanelSpec(),
            )
        for ((panel, expected) in cases) {
            val state = surfaceWithPanel(panel)
            assertEquals(expected, resolveXrPanelSpec(state, ignoreAgentPassthrough = false))
            assertEquals(expected, resolveXrPanelSpec(state, ignoreAgentPassthrough = true))
        }
    }

    @Test
    fun xrSpatialSurfaceDrawsWithIgnoreAgentPassthroughOn2dJvm() = runComposeUiTest {
        val controller =
            SduiTestController(listOf(CatalogRegistration(ComposeXrRenderer, validator)))
        controller.stubById("child-node") { BasicText("Ignored Passthrough Child") }
        controller.host.apply(
            CreateSurface(
                surfaceId = controller.surfaceId,
                catalogId = ComposeXrRenderer.catalogId,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "XrOrbiter")
                            put("edge", "top")
                            put("fallback2d", "inline")
                            put("child", "child-node")
                        },
                        buildJsonObject {
                            put("id", "child-node")
                            put("component", "XrOrbiter")
                            put("fallback2d", "omit")
                            put("child", "root")
                        },
                    ),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                putJsonObject(CreateSurface.ANYSDUI_XR_PANEL) {
                                    put("passthrough", "disabled")
                                }
                            }
                    ),
            )
        )
        val state = checkNotNull(controller.host.getSurface(controller.surfaceId))

        setContent {
            XrSpatialSurface(
                state = state,
                renderer = checkNotNull(controller.host.registeredRenderer),
                ignoreAgentPassthrough = true,
            )
        }
        waitForIdle()
        onNodeWithText("Ignored Passthrough Child").assertExists()
        controller.close()
    }

    @Test
    fun generatedCatalogSchemaHasExpectedIdAndXrOrbiterDefinition() {
        val emitted = Json.parseToJsonElement(catalogJsonText).jsonObject
        assertEquals(
            "urn:anysdui:compose-xr:1.0.0",
            emitted.getValue("catalogId").jsonPrimitive.content,
        )
        val components = emitted.getValue("components").jsonObject
        assertEquals(setOf("XrOrbiter"), components.keys)
        assertTrue(File(generatedDir, "anysdui_types.compose-xr.json").isFile)
    }

    @Test
    fun validatorAcceptsValidXrOrbiterAndRejectsInvalidPropertiesInStrictMode() {
        val validNode = buildJsonObject {
            put("id", "root")
            put("component", "XrOrbiter")
            put("edge", "top")
            put("offsetDp", 24)
            put("alignment", "center")
            put("fallback2d", "inline")
            put("child", "toolbar")
        }
        val validResult =
            validator.validateTree(
                components = listOf(validNode),
                surfaceId = "s1",
                mode = ValidationMode.STRICT,
                defaultCatalogId = ComposeXrRenderer.catalogId,
            )
        assertTrue(validResult.isValid, "Expected valid XrOrbiter: ${validResult.errors}")
        assertEquals(emptyList(), validResult.errors)

        val invalidEdge = buildJsonObject {
            put("id", "root")
            put("component", "XrOrbiter")
            put("edge", "diagonal")
            put("child", "toolbar")
        }
        assertFalse(
            validator
                .validateTree(
                    listOf(invalidEdge),
                    "s1",
                    ValidationMode.STRICT,
                    ComposeXrRenderer.catalogId,
                )
                .isValid
        )

        val invalidAlignment = buildJsonObject {
            put("id", "root")
            put("component", "XrOrbiter")
            put("alignment", "middle")
            put("child", "toolbar")
        }
        assertFalse(
            validator
                .validateTree(
                    listOf(invalidAlignment),
                    "s1",
                    ValidationMode.STRICT,
                    ComposeXrRenderer.catalogId,
                )
                .isValid
        )

        val invalidFallback = buildJsonObject {
            put("id", "root")
            put("component", "XrOrbiter")
            put("fallback2d", "hide")
            put("child", "toolbar")
        }
        assertFalse(
            validator
                .validateTree(
                    listOf(invalidFallback),
                    "s1",
                    ValidationMode.STRICT,
                    ComposeXrRenderer.catalogId,
                )
                .isValid
        )

        val missingChild = buildJsonObject {
            put("id", "root")
            put("component", "XrOrbiter")
        }
        assertFalse(
            validator
                .validateTree(
                    listOf(missingChild),
                    "s1",
                    ValidationMode.STRICT,
                    ComposeXrRenderer.catalogId,
                )
                .isValid
        )

        val unknownProp = buildJsonObject {
            put("id", "root")
            put("component", "XrOrbiter")
            put("child", "toolbar")
            put("unknownField", true)
        }
        assertFalse(
            validator
                .validateTree(
                    listOf(unknownProp),
                    "s1",
                    ValidationMode.STRICT,
                    ComposeXrRenderer.catalogId,
                )
                .isValid
        )
    }

    @Test
    fun xrOrbiterInlineFallbackRendersChildAcrossAllEdgesAndAlignmentsOn2dJvm() = runComposeUiTest {
        val controller =
            SduiTestController(listOf(CatalogRegistration(ComposeXrRenderer, validator)))
        controller.stubById("child-node") { BasicText("Spatial Toolbar") }

        val edges = listOf("top", "bottom", "start", "end")
        val alignments = listOf("start", "center", "end")

        controller.createSurface(
            components =
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "XrOrbiter")
                        put("edge", "top")
                        put("offsetDp", 16)
                        put("alignment", "center")
                        put("fallback2d", "inline")
                        put("child", "child-node")
                    },
                    buildJsonObject {
                        put("id", "child-node")
                        put("component", "XrOrbiter")
                        put("fallback2d", "omit")
                        put("child", "root")
                    },
                )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        onNodeWithText("Spatial Toolbar").assertExists()
        assertEquals(emptyList(), controller.errors)

        for (edge in edges) {
            for (alignment in alignments) {
                controller.updateComponents(
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "XrOrbiter")
                            put("edge", edge)
                            put("offsetDp", 20)
                            put("alignment", alignment)
                            put("fallback2d", "inline")
                            put("child", "child-node")
                        },
                        buildJsonObject {
                            put("id", "child-node")
                            put("component", "XrOrbiter")
                            put("fallback2d", "omit")
                            put("child", "root")
                        },
                    )
                )
                waitForIdle()
                onNodeWithText("Spatial Toolbar").assertExists()
                assertEquals(emptyList(), controller.errors)
            }
        }
        controller.close()
    }

    @Test
    fun xrOrbiterOmitFallbackSuppressesChildOn2dJvm() = runComposeUiTest {
        val controller =
            SduiTestController(listOf(CatalogRegistration(ComposeXrRenderer, validator)))
        controller.stubById("omitted-child") { BasicText("Omitted Toolbar") }
        controller.createSurface(
            components =
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "XrOrbiter")
                        put("edge", "bottom")
                        put("offsetDp", 12)
                        put("alignment", "end")
                        put("fallback2d", "omit")
                        put("child", "omitted-child")
                    },
                    buildJsonObject {
                        put("id", "omitted-child")
                        put("component", "XrOrbiter")
                        put("fallback2d", "omit")
                        put("child", "root")
                    },
                )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        onNodeWithText("Omitted Toolbar").assertDoesNotExist()
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    @Test
    fun curvatureRadiusKeyFailsValidationAndSurfaceStillRendersWithDefaultPanelOn2dJvm() =
        runComposeUiTest {
            val controller =
                SduiTestController(listOf(CatalogRegistration(ComposeXrRenderer, validator)))
            controller.stubById("child-node") { BasicText("Curved Panel Child") }
            controller.host.apply(
                CreateSurface(
                    surfaceId = controller.surfaceId,
                    catalogId = ComposeXrRenderer.catalogId,
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "XrOrbiter")
                                put("edge", "top")
                                put("fallback2d", "inline")
                                put("child", "child-node")
                            },
                            buildJsonObject {
                                put("id", "child-node")
                                put("component", "XrOrbiter")
                                put("fallback2d", "omit")
                                put("child", "root")
                            },
                        ),
                    metadata =
                        A2uiMetadata(
                            extensions =
                                buildJsonObject {
                                    putJsonObject(CreateSurface.ANYSDUI_XR_PANEL) {
                                        put("widthDp", 1440)
                                        put("curvatureRadiusM", 1.5)
                                    }
                                }
                        ),
                )
            )
            val state = checkNotNull(controller.host.getSurface(controller.surfaceId))

            val error = controller.errors.single() as A2uiError.Validation
            assertEquals("/metadata/extensions/anysdui_xr_panel/curvatureRadiusM", error.path)
            assertNull(state.extensions[CreateSurface.ANYSDUI_XR_PANEL])
            assertEquals(XrPanelSpec(), resolveXrPanelSpec(state))

            setContent {
                XrSpatialSurface(state, checkNotNull(controller.host.registeredRenderer))
            }
            waitForIdle()
            onNodeWithText("Curved Panel Child").assertExists()
            controller.close()
        }

    @Test
    fun xrSpatialSurfaceDecodesXrPanelSpecAndDelegatesToSduiSurfaceOn2dJvm() = runComposeUiTest {
        val state =
            SurfaceState(
                surfaceId = "xr-surface",
                catalogId = ComposeXrRenderer.catalogId,
            )
        assertEquals(XrPanelSpec(), resolveXrPanelSpec(state))

        val panelJson: JsonObject = buildJsonObject {
            put("widthDp", 1440)
            put("heightDp", 900)
            putJsonObject("offsetDp") {
                put("x", 12f)
                put("y", -8f)
                put("z", 40f)
            }
            put("movable", false)
            put("resizable", true)
            put("passthrough", "preferred")
        }
        state.apply(
            CreateSurface(
                surfaceId = "xr-surface",
                catalogId = ComposeXrRenderer.catalogId,
                metadata =
                    A2uiMetadata(
                        extensions = JsonObject(mapOf(CreateSurface.ANYSDUI_XR_PANEL to panelJson))
                    ),
            )
        )
        assertEquals(
            XrPanelSpec(
                widthDp = 1440,
                heightDp = 900,
                offsetDp = XrOffsetDp(x = 12f, y = -8f, z = 40f),
                movable = false,
                resizable = true,
                passthrough = XrPassthroughPolicy.PREFERRED,
            ),
            resolveXrPanelSpec(state),
        )

        state.apply(
            UpdateComponents(
                surfaceId = "xr-surface",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", JsonPrimitive("root"))
                            put("component", JsonPrimitive("XrOrbiter"))
                            put("edge", JsonPrimitive("top"))
                            put("fallback2d", JsonPrimitive("omit"))
                            put("child", JsonPrimitive("root"))
                        }
                    ),
            )
        )

        setContent { XrSpatialSurface(state = state, renderer = ComposeXrRenderer) }
        waitForIdle()
        assertNull(state.extensions["unknown"])
    }
}
