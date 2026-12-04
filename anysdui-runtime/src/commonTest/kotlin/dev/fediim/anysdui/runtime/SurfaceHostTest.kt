package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.*
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import dev.fediim.anysdui.validation.decodeThemeSpec
import kotlin.test.*
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SurfaceHostTest {

    @Test
    fun testCreateSurfaceWithServerChosenIdRendersSuccessfully() {
        val host = SurfaceHost()
        val serverGeneratedSurfaceId = "surf_dynamic_agent_12345"

        val message =
            CreateSurface(
                surfaceId = serverGeneratedSurfaceId,
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
            )

        host.apply(message)

        val surface = host.getSurface(serverGeneratedSurfaceId)
        assertNotNull(surface, "Host must dynamically register server-chosen surface ID")
        assertEquals("root", surface.rootComponentId)
        assertEquals("DsCard", surface.components["root"]?.component)
    }

    @Test
    fun testTwoConcurrentSurfacesRenderIndependentlyAndTeardownIsolated() {
        val host = SurfaceHost()

        val surfA =
            CreateSurface(
                surfaceId = "surf_a",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsText")
                        }
                    ),
            )
        val surfB =
            CreateSurface(
                surfaceId = "surf_b",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsButton")
                        }
                    ),
            )

        host.apply(surfA)
        host.apply(surfB)

        assertEquals(2, host.surfaces.size)
        assertEquals("DsText", host.getSurface("surf_a")?.components?.get("root")?.component)
        assertEquals("DsButton", host.getSurface("surf_b")?.components?.get("root")?.component)

        // Delete surf_a; surf_b must remain untouched
        host.apply(DeleteSurface(surfaceId = "surf_a"))

        assertEquals(1, host.surfaces.size)
        assertNull(host.getSurface("surf_a"))
        assertNotNull(host.getSurface("surf_b"))
        assertEquals("DsButton", host.getSurface("surf_b")?.components?.get("root")?.component)
    }

    /**
     * A `createSurface` for a held `surfaceId` is a state integrity error and keeps the first
     * surface; a deleted id can be created again.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Envelope message structure › `createSurface` (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `error` (ba4c47ba)
     */
    @Test
    fun testDuplicateCreateSurfaceProducesErrorAndDoesNotClobberFirst() {
        val host = SurfaceHost()

        val initial =
            CreateSurface(
                surfaceId = "surf_1",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsText")
                            put("text", "Initial")
                        }
                    ),
            )
        val duplicate =
            CreateSurface(
                surfaceId = "surf_1",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsText")
                            put("text", "DuplicateClobberAttempt")
                        }
                    ),
            )

        host.apply(initial)
        host.apply(duplicate)

        assertEquals(1, host.emittedErrors.size)
        val error = host.emittedErrors.first()
        assertTrue(error is A2uiError.Surface)
        assertEquals(A2uiError.INTEGRITY_ERROR, error.code)
        assertEquals("surf_1", error.surfaceId)

        // The first surface state must remain intact
        val state = host.getSurface("surf_1")
        assertNotNull(state)
        assertEquals("Initial", (state.components["root"]?.get("text") as? JsonPrimitive)?.content)
    }

    /** A2UI v1.0 `a2ui_protocol.md` §Envelope message structure › `createSurface` (ba4c47ba) */
    @Test
    fun testDeleteThenCreateSameSurfaceIdIsCreatedWithoutError() {
        val host = SurfaceHost()
        host.apply(CreateSurface(surfaceId = "surf_1", catalogId = "urn:anysdui:sample:1.0.0"))
        host.apply(DeleteSurface(surfaceId = "surf_1"))
        host.apply(CreateSurface(surfaceId = "surf_1", catalogId = "urn:anysdui:sample:1.0.0"))

        assertNotNull(host.getSurface("surf_1"))
        assertEquals(emptyList(), host.emittedErrors)
    }

    @Test
    fun testComponentListWithRootNodeLastRendersFromRoot() {
        val host = SurfaceHost()

        val message =
            CreateSurface(
                surfaceId = "surf_order",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "child_leaf")
                            put("component", "DsText")
                        },
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsColumn")
                        },
                    ),
            )

        host.apply(message)

        val state = host.getSurface("surf_order")
        assertNotNull(state)
        assertEquals(
            "root",
            state.rootComponentId,
            "Root must be resolved by id == 'root', not the first element",
        )
        assertEquals("DsColumn", state.components[state.rootComponentId]?.component)
    }

    @Test
    fun testComponentListWithNoRootProducesValidationError() {
        val host = SurfaceHost()

        val message =
            CreateSurface(
                surfaceId = "surf_no_root",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "item_1")
                            put("component", "DsText")
                        },
                        buildJsonObject {
                            put("id", "item_2")
                            put("component", "DsButton")
                        },
                    ),
            )

        host.apply(message)

        assertEquals(1, host.emittedErrors.size)
        val error = host.emittedErrors.first()
        assertTrue(error is A2uiError.Validation)
        assertEquals("surf_no_root", error.surfaceId)
        assertEquals("/components", error.path)
        assertNull(
            host.getSurface("surf_no_root"),
            "Surface with invalid component tree must not be registered",
        )
    }

    @Test
    fun testCompatibilityFlagAllowsFirstComponentFallback() {
        val host = SurfaceHost(allowFallbackToFirstComponentAsRoot = true)

        val message =
            CreateSurface(
                surfaceId = "surf_legacy",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "legacy_top")
                            put("component", "DsCard")
                        }
                    ),
            )

        host.apply(message)

        assertTrue(host.emittedErrors.isEmpty())
        val state = host.getSurface("surf_legacy")
        assertNotNull(state)
        assertEquals("legacy_top", state.rootComponentId)
    }

    private class RecordingTransport : SduiTransport {
        val sentMessages = mutableListOf<A2uiMessage>()
        override val incoming: kotlinx.coroutines.flow.Flow<A2uiMessage> =
            kotlinx.coroutines.flow.emptyFlow()

        override fun send(message: A2uiMessage) {
            sentMessages.add(message)
        }
    }

    private fun callRenderer(
        functionCallId: String,
        call: String,
        args: kotlinx.serialization.json.JsonObject = buildJsonObject {},
    ) =
        CallRendererFunction(
            functionCallId,
            FunctionInvocation(call = call, catalogId = "urn:anysdui:sample:1.0.0", args = args),
        )

    private val unconfined
        get() = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)

    /**
     * The default registry plus [name], which hands its `url` argument to [onCall] and returns
     * `true`.
     */
    private fun registryWith(
        name: String,
        callableFrom: CallableFrom = CallableFrom.RENDERER_OR_AGENT,
        onCall: (String?) -> Unit = {},
    ) =
        FunctionRegistry.default<SurfaceHost>().apply {
            register(
                RegisteredFunction(
                    name = name,
                    callableFrom = callableFrom,
                    returnType = "boolean",
                    handler = { args, _ ->
                        onCall((args["url"] as? JsonPrimitive)?.content)
                        JsonPrimitive(true)
                    },
                )
            )
        }

    @Test
    fun testCallRendererFunctionRespondsWithValue() {
        val transport = RecordingTransport()
        var received: String? = null
        val host =
            SurfaceHost(
                transport = transport,
                functionRegistry = registryWith("ping") { received = it },
                coroutineScope = unconfined,
            )

        host.apply(
            callRenderer("fc_1", "ping", buildJsonObject { put("url", "https://example.com") })
        )

        assertEquals("https://example.com", received)
        val response = assertIs<RendererFunctionResponse>(transport.sentMessages.single())
        assertEquals("fc_1", response.functionCallId)
        assertEquals(FunctionResult.Value(JsonPrimitive(true)), response.result)
        assertTrue(host.emittedErrors.isEmpty())
    }

    // #421: `openUrl` is rendererOnly, as every catalog declares it.
    @Test
    fun testAgentCannotCallOpenUrl() {
        val transport = RecordingTransport()
        var openedUrl: String? = null
        val host =
            SurfaceHost(
                transport = transport,
                functionRegistry = FunctionRegistry.default(urlOpener = { openedUrl = it }),
                coroutineScope = unconfined,
            )

        host.apply(
            callRenderer(
                "fc_open",
                "openUrl",
                buildJsonObject { put("url", "https://example.com") },
            )
        )

        val response = assertIs<RendererFunctionResponse>(transport.sentMessages.single())
        assertEquals("fc_open", response.functionCallId)
        assertEquals(
            FunctionResult.Failure(
                A2uiError.INVALID_FUNCTION_CALL,
                "Function 'openUrl' cannot be called by agent (allowedCallers is rendererOnly).",
            ),
            response.result,
        )
        assertNull(openedUrl, "the opener must not run")
        assertTrue(host.emittedErrors.isEmpty(), "the refusal is a response, not a top-level error")
    }

    @Test
    fun testCallRendererFunctionUnknownRespondsFunctionNotFound() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )

        host.apply(callRenderer("fc_unknown", "nonExistentFunction"))

        val response = assertIs<RendererFunctionResponse>(transport.sentMessages.single())
        assertEquals("fc_unknown", response.functionCallId)
        assertEquals(
            FunctionResult.Failure(
                A2uiError.INVALID_FUNCTION_CALL,
                "Function not found: nonExistentFunction",
            ),
            response.result,
        )
        assertTrue(
            host.emittedErrors.isEmpty(),
            "a failed call is answered, never reported as an error",
        )
    }

    @Test
    fun testCallRendererFunctionRendererOnlyRespondsInvalidFunctionCall() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )

        host.apply(
            callRenderer("fc_priv", "formatString", buildJsonObject { put("value", "test") })
        )

        val response = assertIs<RendererFunctionResponse>(transport.sentMessages.single())
        assertEquals("fc_priv", response.functionCallId)
        assertEquals(
            FunctionResult.Failure(
                A2uiError.INVALID_FUNCTION_CALL,
                "Function 'formatString' cannot be called by agent (allowedCallers is rendererOnly).",
            ),
            response.result,
        )
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testCreateSurfaceWithoutCatalogIdCreatesSurface() {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                surfaceId = "surf_nocat",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
            )
        )

        val surface = assertNotNull(host.getSurface("surf_nocat"))
        assertNull(surface.catalogId)
        assertEquals("root", surface.rootComponentId)
        assertTrue(host.emittedErrors.isEmpty())
    }

    // --- #335: the agent theme rides createSurface.metadata.extensions.anysdui_theme (RFC-0004
    // A.3) ---

    private val cardRoot =
        listOf(
            buildJsonObject {
                put("id", "root")
                put("component", "DsCard")
            }
        )

    private fun themeMetadata(theme: JsonElement) =
        A2uiMetadata(extensions = buildJsonObject { put(CreateSurface.ANYSDUI_THEME, theme) })

    private val blueHostTheme =
        ThemeSpec(colors = mapOf("primary" to ColorToken(light = "#FF0000FF")))

    @Test
    fun testUnknownExtensionKeysAreIgnoredWithoutError() {
        val host = SurfaceHost(hostTheme = blueHostTheme)
        host.apply(
            CreateSurface(
                surfaceId = "surf_ext",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = A2uiMetadata(extensions = buildJsonObject { put("vendor_flag", 1) }),
            )
        )

        val surface = assertNotNull(host.getSurface("surf_ext"))
        assertEquals(blueHostTheme, surface.theme, "no agent theme, so the host theme applies")
        assertTrue(
            host.emittedErrors.isEmpty(),
            "unknown extension keys must be ignored, got ${host.emittedErrors}",
        )
    }

    @Test
    fun testOversizedThemeIsDroppedAndTheSurfaceRendersWithTheHostTheme() {
        // WebSocketTransport bounds whole frames (C6), but other transports may not, and this cap
        // is tighter than a
        // payload: it keeps an agent-supplied blob from being retained for the surface's lifetime.
        val host =
            SurfaceHost(
                maxThemeChars = 512,
                hostTheme = blueHostTheme,
                themePolicy = ThemePolicy.AGENT_WINS,
            )
        val oversized = buildJsonObject {
            put("mode", "dark")
            put("blob", "x".repeat(1024))
        }

        host.apply(
            CreateSurface(
                surfaceId = "surf_too_big",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = themeMetadata(oversized),
            )
        )

        val surface =
            assertNotNull(
                host.getSurface("surf_too_big"),
                "a bad theme must never fail the surface",
            )
        assertEquals(blueHostTheme, surface.theme, "the oversized theme must be dropped")
        val error = host.emittedErrors.filterIsInstance<A2uiError.Validation>().singleOrNull()
        assertNotNull(error, "expected exactly one validation error, got ${host.emittedErrors}")
        assertEquals("surf_too_big", error.surfaceId)
        assertEquals("/metadata/extensions/anysdui_theme", error.path)
    }

    @Test
    fun testThemeAtTheCapIsAcceptedAndOneOverIsDropped() {
        val theme = buildJsonObject { put("mode", "dark") }
        val cap = theme.toString().length

        val atCap = SurfaceHost(maxThemeChars = cap)
        atCap.apply(
            CreateSurface(
                surfaceId = "surf_at_cap",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = themeMetadata(theme),
            )
        )
        assertEquals(ThemeMode.DARK, atCap.getSurface("surf_at_cap")?.theme?.mode)
        assertTrue(
            atCap.emittedErrors.isEmpty(),
            "no error expected at the cap, got ${atCap.emittedErrors}",
        )

        val overCap = SurfaceHost(maxThemeChars = cap - 1)
        overCap.apply(
            CreateSurface(
                surfaceId = "surf_over_cap",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = themeMetadata(theme),
            )
        )
        assertNull(
            assertNotNull(overCap.getSurface("surf_over_cap")).theme,
            "one character over the cap must drop the theme",
        )
        assertEquals(
            "/metadata/extensions/anysdui_theme",
            overCap.emittedErrors.filterIsInstance<A2uiError.Validation>().single().path,
        )
    }

    @Test
    fun testInvalidThemeIsDroppedInLenientModeToo() {
        val host = SurfaceHost(validationMode = ValidationMode.LENIENT)
        val badTheme = buildJsonObject {
            put("mode", "dark")
            put("colors", buildJsonObject { put("badColor", "not_a_hex_color") })
        }

        host.apply(
            CreateSurface(
                surfaceId = "surf_bad_lenient",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = themeMetadata(badTheme),
            )
        )

        val surface = assertNotNull(host.getSurface("surf_bad_lenient"))
        assertNull(surface.theme, "an invalid agent theme must not apply in any mode")
        assertTrue(
            host.emittedErrors.filterIsInstance<A2uiError.Validation>().any {
                it.message.contains("valid hex color")
            }
        )
    }

    @Test
    fun testCreateSurfaceWithValidThemeInitializesSurfaceTheme() {
        val host = SurfaceHost()
        val themeObj = buildJsonObject {
            put("mode", "dark")
            put(
                "colors",
                buildJsonObject {
                    put("primary", "#112233")
                },
            )
        }

        host.apply(
            CreateSurface(
                surfaceId = "surf_theme",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
                metadata = themeMetadata(themeObj),
            )
        )

        val surface = host.getSurface("surf_theme")
        assertNotNull(surface)
        assertNotNull(surface.theme)
        assertEquals(ThemeMode.DARK, surface.theme?.mode)
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF112233),
            surface.theme?.resolveColor("primary", isDark = true),
        )
    }

    @Test
    fun testCreateSurfaceWithMalformedThemeInStrictModeDropsTheTheme() {
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        val badTheme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("badColor", "not_a_hex_color")
                },
            )
        }

        host.apply(
            CreateSurface(
                surfaceId = "surf_bad_theme",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = themeMetadata(badTheme),
            )
        )

        val surface =
            assertNotNull(
                host.getSurface("surf_bad_theme"),
                "a bad theme must never fail the surface",
            )
        assertNull(surface.theme)
        val error = host.emittedErrors.filterIsInstance<A2uiError.Validation>().singleOrNull()
        assertNotNull(error)
        assertTrue(error.message.contains("valid hex color"))
        assertTrue(
            error.path.orEmpty().startsWith("/metadata/extensions/anysdui_theme/"),
            "got ${error.path}",
        )
    }

    @Test
    fun testCallRendererFunctionSetThemeUpdatesSurfaceTheme() {
        val host =
            SurfaceHost(
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
            )
        host.apply(
            CreateSurface(
                surfaceId = "surf_fn_theme",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
            )
        )

        val newTheme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("accent", "#AABBCC")
                },
            )
        }

        host.apply(
            callRenderer(
                "call_1",
                "setTheme",
                buildJsonObject {
                    put("surfaceId", "surf_fn_theme")
                    put("theme", newTheme)
                },
            )
        )

        val surface = host.getSurface("surf_fn_theme")
        assertNotNull(surface)
        assertNotNull(surface.theme)
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFFAABBCC),
            surface.theme?.resolveColor("accent", isDark = false),
        )
    }

    @Test
    fun testCallRendererFunctionSetThemeModeUpdatesSurfaceMode() {
        val host =
            SurfaceHost(
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
            )
        host.apply(
            CreateSurface(
                surfaceId = "surf_fn_mode",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
            )
        )

        val surface = host.getSurface("surf_fn_mode")
        assertNotNull(surface)
        assertNull(surface.modeOverride)

        host.apply(
            callRenderer(
                "call_2",
                "setThemeMode",
                buildJsonObject {
                    put("surfaceId", "surf_fn_mode")
                    put("mode", "dark")
                },
            )
        )

        assertEquals(ThemeMode.DARK, surface.modeOverride)
    }

    @Test
    fun testHostThemePolicyHostOnlyIgnoresAgentTheme() {
        val hostBaseTheme = ThemeSpec(colors = mapOf("primary" to ColorToken(light = "#FF0000FF")))
        val host =
            SurfaceHost(
                hostTheme = hostBaseTheme,
                themePolicy = ThemePolicy.HOST_ONLY,
            )

        val agentTheme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("primary", "#FF112233")
                },
            )
        }

        host.apply(
            CreateSurface(
                surfaceId = "surf_host_only",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
                metadata = themeMetadata(agentTheme),
            )
        )

        val surface = host.getSurface("surf_host_only")
        assertNotNull(surface)
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF0000FF),
            surface.theme?.resolveColor("primary", isDark = false),
        )
    }

    @Test
    fun testDuplicateSurfaceIdReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val host = SurfaceHost()
            val msg1 =
                CreateSurface(
                    surfaceId = "surf_dup",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "DsCard")
                            }
                        ),
                )
            val msg2 =
                CreateSurface(
                    surfaceId = "surf_dup",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "DsText")
                            }
                        ),
                )
            host.apply(msg1)
            host.apply(msg2)
            assertTrue(
                diagnostics.any {
                    it.contains(A2uiError.INTEGRITY_ERROR) && it.contains("surf_dup")
                },
                "Duplicate surface ID must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testValidationFailureInStrictModeReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val failingValidator =
                object : SduiValidator {
                    override val supportedCatalogIds: List<String> =
                        listOf("urn:anysdui:sample:1.0.0")

                    override fun canValidate(catalogId: String): Boolean = true

                    override fun validateComponent(
                        componentJson: kotlinx.serialization.json.JsonObject,
                        surfaceId: String,
                        componentIndex: Int?,
                        defaultCatalogId: String?,
                    ): List<A2uiError.Validation> = emptyList()

                    override fun validateTree(
                        components: List<kotlinx.serialization.json.JsonObject>,
                        surfaceId: String,
                        mode: ValidationMode,
                        defaultCatalogId: String?,
                    ): ValidationResult {
                        return ValidationResult(
                            isValid = false,
                            validComponents = emptyList(),
                            errors =
                                listOf(
                                    A2uiError.Validation(
                                        "Synthetic validation failure",
                                        surfaceId,
                                        "/components",
                                    )
                                ),
                        )
                    }
                }
            val host =
                SurfaceHost(validator = failingValidator, validationMode = ValidationMode.STRICT)
            host.apply(
                CreateSurface(
                    surfaceId = "surf_strict_fail",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "DsCard")
                            }
                        ),
                )
            )
            assertNull(host.getSurface("surf_strict_fail"))
            assertTrue(
                diagnostics.any {
                    it.contains("VALIDATION_FAILED") && it.contains("Synthetic validation failure")
                },
                "Strict validation failure must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testExceedingModelCapReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val policy =
                ModelSourcePolicy(
                    allowedOrigins = setOf("models.example.com"),
                    maxConcurrentModels = 1,
                )
            val host =
                SurfaceHost(
                    validator = ModelSourceGuard(delegate = null, policy = policy),
                    modelSourcePolicy = policy,
                    allowFallbackToFirstComponentAsRoot = true,
                )
            val m1 = buildJsonObject {
                put("id", "root")
                put("component", "Model3D")
                put("src", "https://models.example.com/1.glb")
            }
            val m2 = buildJsonObject {
                put("id", "m2")
                put("component", "Model3D")
                put("src", "https://models.example.com/2.glb")
            }
            host.apply(
                CreateSurface(
                    surfaceId = "surf_cap_exceeded",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components = listOf(m1, m2),
                )
            )
            assertNull(host.getSurface("surf_cap_exceeded"))
            assertTrue(
                diagnostics.any {
                    it.contains("VALIDATION_FAILED") && it.contains("over the 1 allowed")
                },
                "Exceeding model cap must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testMissingRootComponentReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val host = SurfaceHost(allowFallbackToFirstComponentAsRoot = false)
            host.apply(
                CreateSurface(
                    surfaceId = "surf_no_root",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "not_root")
                                put("component", "DsText")
                            }
                        ),
                )
            )
            assertNull(host.getSurface("surf_no_root"))
            assertTrue(
                diagnostics.any {
                    it.contains("VALIDATION_FAILED") && it.contains("no component with id 'root'")
                },
                "Missing root component must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testExceedingMaxThemeCharsReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val host = SurfaceHost(maxThemeChars = 20)
            host.apply(
                CreateSurface(
                    surfaceId = "surf_prop_overflow",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "DsCard")
                            }
                        ),
                    metadata =
                        themeMetadata(
                            buildJsonObject {
                                put(
                                    "hugeProperty",
                                    "this string is definitely longer than 20 characters",
                                )
                            }
                        ),
                )
            )
            assertNotNull(host.getSurface("surf_prop_overflow"))
            assertTrue(
                diagnostics.any {
                    it.contains("VALIDATION_FAILED") &&
                        it.contains("anysdui_theme for surface 'surf_prop_overflow'")
                },
                "Oversized theme must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testNonObjectThemeInStrictModeReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val host =
                SurfaceHost(validationMode = ValidationMode.STRICT, hostTheme = blueHostTheme)
            host.apply(
                CreateSurface(
                    surfaceId = "surf_theme_non_obj",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "DsCard")
                            }
                        ),
                    metadata = themeMetadata(JsonPrimitive("not-a-json-object")),
                )
            )
            val surface =
                assertNotNull(
                    host.getSurface("surf_theme_non_obj"),
                    "a non-object theme must never fail the surface",
                )
            assertEquals(blueHostTheme, surface.theme, "the host theme applies instead")
            assertTrue(
                diagnostics.any {
                    it.contains("VALIDATION_FAILED") &&
                        it.contains("anysdui_theme must be a JSON object")
                },
                "Non-object theme in STRICT mode must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testInvalidThemeSpecInStrictModeReportsToDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val host =
                SurfaceHost(validationMode = ValidationMode.STRICT, hostTheme = blueHostTheme)
            host.apply(
                CreateSurface(
                    surfaceId = "surf_bad_theme_diag",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "DsCard")
                            }
                        ),
                    metadata =
                        themeMetadata(
                            buildJsonObject {
                                put("colors", buildJsonObject { put("badColor", "not_a_hex") })
                            }
                        ),
                )
            )
            val surface =
                assertNotNull(
                    host.getSurface("surf_bad_theme_diag"),
                    "an invalid theme must never fail the surface",
                )
            assertEquals(blueHostTheme, surface.theme, "the host theme applies instead")
            assertTrue(
                diagnostics.any {
                    it.contains("VALIDATION_FAILED") && it.contains("valid hex color")
                },
                "Invalid theme in STRICT mode must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testModifierBackgroundTokenFixtureCreatesValidSurface() {
        val fixtureJson =
            """
            {
              "version": "1.0",
              "createSurface": {
                "surfaceId": "surf_bg_token",
                "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
                "sendDataModel": false,
                "components": [
                  {
                    "id": "root",
                    "component": "DsColumn",
                    "modifier": [
                      { "type": "fillMaxWidth" },
                      { "type": "background", "color": { "type": "color", "value": "primary" } },
                      { "type": "padding", "all": 24 }
                    ],
                    "content": ["token_label"]
                  },
                  { "id": "token_label", "component": "DsText", "text": "background token: primary" }
                ]
              }
            }
            """
                .trimIndent()

        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val message = A2uiJson.decodeFromString(A2uiMessageSerializer, fixtureJson)
            val host = SurfaceHost(allowFallbackToFirstComponentAsRoot = true)
            host.apply(message)

            val surface = host.getSurface("surf_bg_token")
            assertNotNull(surface, "Fixture must successfully create surface in SurfaceHost")
            assertEquals("root", surface.rootComponentId)
            assertEquals(2, surface.components.size)
            assertEquals("DsColumn", surface.components["root"]?.component)
            assertEquals("DsText", surface.components["token_label"]?.component)
            assertTrue(
                diagnostics.isEmpty(),
                "Valid fixture should not produce diagnostic errors: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    // #412: setTheme and setThemeMode apply the host's themePolicy.

    private val hostPolicyTheme =
        ThemeSpec(
            mode = ThemeMode.LIGHT,
            colors =
                mapOf(
                    "primary" to ColorToken(light = "#FF0000FF"),
                    "secondary" to ColorToken(light = "#FF00FF00"),
                ),
        )

    private val agentThemeJson = buildJsonObject {
        put("colors", buildJsonObject { put("primary", "#FF112233") })
    }

    private fun policyHost(
        policy: ThemePolicy,
        hostTheme: ThemeSpec?,
        maxThemeChars: Int = SurfaceHost.DEFAULT_MAX_THEME_CHARS,
    ): Pair<SurfaceHost, SurfaceState> {
        val host =
            SurfaceHost(
                transport = RecordingTransport(),
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
                hostTheme = hostTheme,
                themePolicy = policy,
                maxThemeChars = maxThemeChars,
            )
        host.apply(
            CreateSurface(
                surfaceId = "surf_policy",
                catalogId = "urn:anysdui:sample:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                        }
                    ),
            )
        )
        return host to assertNotNull(host.getSurface("surf_policy"))
    }

    private fun SurfaceHost.agentSetTheme(
        theme: kotlinx.serialization.json.JsonObject = agentThemeJson
    ) =
        apply(
            callRenderer(
                "call_theme",
                "setTheme",
                buildJsonObject {
                    put("surfaceId", "surf_policy")
                    put("theme", theme)
                },
            )
        )

    private fun SurfaceHost.agentSetThemeMode(mode: String) =
        apply(
            callRenderer(
                "call_mode",
                "setThemeMode",
                buildJsonObject {
                    put("surfaceId", "surf_policy")
                    put("mode", mode)
                },
            )
        )

    /** The start of an `EXECUTION_ERROR` message; a throwing handler's own text follows it. */
    private val executionPrefix = "An error occurred during function execution. "

    private fun String.afterExecutionPrefix(): String {
        assertTrue(startsWith(executionPrefix), take(80))
        return removePrefix(executionPrefix)
    }

    private fun SurfaceHost.assertSingleThemePolicyError() {
        val sent = (transport as RecordingTransport).sentMessages
        val response = assertIs<RendererFunctionResponse>(sent.single())
        val failure = assertIs<FunctionResult.Failure>(response.result)
        assertEquals(A2uiError.EXECUTION_ERROR, failure.code)
        assertTrue("themePolicy" in failure.message, failure.message)
        assertTrue(
            emittedErrors.isEmpty(),
            "a refused theme call is answered, never reported as an error",
        )
    }

    private fun agentThemeSpec(): ThemeSpec = decodeThemeSpec(agentThemeJson).getOrThrow()

    @Test
    fun testSetThemeAtTheCapIsAcceptedAndOneOverIsRejected() {
        val theme = buildJsonObject { put("mode", "dark") }
        val cap = theme.toString().length

        val (atCap, atCapSurface) = policyHost(ThemePolicy.AGENT_WINS, null, maxThemeChars = cap)
        atCap.agentSetTheme(theme)
        val accepted =
            assertIs<RendererFunctionResponse>(
                (atCap.transport as RecordingTransport).sentMessages.single()
            )
        assertIs<FunctionResult.Value>(accepted.result, "a theme exactly at the cap is accepted")
        assertEquals(ThemeMode.DARK, atCapSurface.theme?.mode)

        val (overCap, overCapSurface) =
            policyHost(ThemePolicy.AGENT_WINS, null, maxThemeChars = cap - 1)
        overCap.agentSetTheme(theme)
        val rejected =
            assertIs<RendererFunctionResponse>(
                (overCap.transport as RecordingTransport).sentMessages.single()
            )
        val failure =
            assertIs<FunctionResult.Failure>(
                rejected.result,
                "one character over the cap is rejected",
            )
        assertEquals(A2uiError.EXECUTION_ERROR, failure.code)
        assertTrue("limit" in failure.message, failure.message)
        assertNull(overCapSurface.theme, "a rejected setTheme changes nothing")
        assertTrue(
            overCap.emittedErrors.isEmpty(),
            "a rejected theme call is answered, never reported as an error",
        )
    }

    /**
     * #462: the two theme calls cut the agent's surface id in "Surface not found" and replace its
     * control characters.
     */
    @Test
    fun testThemeCallsForAnUnknownSurfaceBoundTheEchoedId() {
        val (host, _) = policyHost(ThemePolicy.AGENT_WINS, null)
        val longId = "ghost\nforged " + "x".repeat(100_000)
        host.apply(
            callRenderer(
                "call_theme",
                "setTheme",
                buildJsonObject {
                    put("surfaceId", longId)
                    put("theme", agentThemeJson)
                },
            )
        )
        host.apply(
            callRenderer(
                "call_mode",
                "setThemeMode",
                buildJsonObject {
                    put("surfaceId", longId)
                    put("mode", "dark")
                },
            )
        )

        val failures =
            (host.transport as RecordingTransport).sentMessages.map {
                assertIs<FunctionResult.Failure>(assertIs<RendererFunctionResponse>(it).result)
                    .message
            }
        assertEquals(2, failures.size)
        for (failure in failures) {
            val message = failure.afterExecutionPrefix()
            assertTrue(
                message.startsWith("Surface not found: ghost\uFFFDforged xxx") &&
                    message.endsWith("…"),
                message.take(80),
            )
            assertTrue(message.length < 200, "${message.length} characters")
        }
    }

    /**
     * #694: an invalid `mode` is repeated cut and on one line. Before: the whole 100,000
     * characters, line break included.
     */
    @Test
    fun testSetThemeModeBoundsTheEchoedMode() {
        val (host, _) = policyHost(ThemePolicy.AGENT_WINS, null)
        host.apply(
            callRenderer(
                "call_mode",
                "setThemeMode",
                buildJsonObject { put("mode", "neon\nforged " + "x".repeat(100_000)) },
            )
        )

        val message =
            (host.transport as RecordingTransport)
                .sentMessages
                .map {
                    assertIs<FunctionResult.Failure>(assertIs<RendererFunctionResponse>(it).result)
                        .message
                }
                .single()
                .afterExecutionPrefix()
        assertTrue(
            message.startsWith("Invalid mode 'neon\uFFFDforged xxx") &&
                message.endsWith("': expected 'light', 'dark', or 'system'"),
            message.take(80),
        )
        assertTrue(message.length < 200, "${message.length} characters")
    }

    /**
     * #694: a `HOST_ONLY` host gives every theme call the same answer. Before: an unknown surface
     * was "Surface not found", an over-cap theme named the limit, an invalid theme its first error
     * and an invalid mode the mode.
     */
    @Test
    fun testAHostOnlyHostAnswersEveryThemeCallAlike() {
        val (host, surface) =
            policyHost(ThemePolicy.HOST_ONLY, hostPolicyTheme, maxThemeChars = 1_000)
        val calls =
            listOf(
                "setTheme" to
                    buildJsonObject {
                        put("surfaceId", "surf_policy")
                        put("theme", agentThemeJson)
                    },
                "setTheme" to
                    buildJsonObject {
                        put("surfaceId", "ghost")
                        put("theme", agentThemeJson)
                    },
                "setTheme" to
                    buildJsonObject {
                        put("theme", buildJsonObject { put("note", "x".repeat(2_000)) })
                    },
                "setTheme" to
                    buildJsonObject {
                        put(
                            "theme",
                            buildJsonObject {
                                put("colors", buildJsonObject { put("primary", "not a colour") })
                            },
                        )
                    },
                "setTheme" to buildJsonObject {},
                "setThemeMode" to
                    buildJsonObject {
                        put("surfaceId", "surf_policy")
                        put("mode", "dark")
                    },
                "setThemeMode" to
                    buildJsonObject {
                        put("surfaceId", "ghost")
                        put("mode", "dark")
                    },
                "setThemeMode" to buildJsonObject { put("mode", "neon") },
                "setThemeMode" to buildJsonObject {},
            )
        calls.forEachIndexed { index, (name, args) ->
            host.apply(callRenderer("call_$index", name, args))
        }

        val failures =
            (host.transport as RecordingTransport).sentMessages.map {
                assertIs<FunctionResult.Failure>(assertIs<RendererFunctionResponse>(it).result)
            }
        assertEquals(calls.size, failures.size)
        assertEquals(
            setOf("Theme changes are disabled by the host's themePolicy (HOST_ONLY)"),
            failures.map { it.message.afterExecutionPrefix() }.toSet(),
        )
        assertEquals(setOf(A2uiError.EXECUTION_ERROR), failures.map { it.code }.toSet())
        assertEquals(hostPolicyTheme, surface.theme)
    }

    @Test
    fun testSetThemeHostOnlyKeepsHostThemeAndReportsError() {
        val (host, surface) = policyHost(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        host.agentSetTheme()
        assertEquals(hostPolicyTheme, surface.theme)
        host.assertSingleThemePolicyError()
    }

    @Test
    fun testSetThemeHostOnlyWithoutHostThemeLeavesThemeNull() {
        val (host, surface) = policyHost(ThemePolicy.HOST_ONLY, null)
        host.agentSetTheme()
        assertNull(surface.theme)
        host.assertSingleThemePolicyError()
    }

    @Test
    fun testSetThemeHostOnlyKeepsThemeSetByHost() {
        val (host, surface) = policyHost(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        val editorTheme = ThemeSpec(colors = mapOf("primary" to ColorToken(light = "#FFABCDEF")))
        surface.updateTheme(editorTheme)
        assertEquals(editorTheme, surface.theme)
        host.agentSetTheme()
        assertEquals(editorTheme, surface.theme)
        host.assertSingleThemePolicyError()
    }

    @Test
    fun testSetThemeMergeMergesOverHostTheme() {
        val (host, surface) = policyHost(ThemePolicy.MERGE, hostPolicyTheme)
        host.agentSetTheme()
        assertEquals(hostPolicyTheme.mergeWith(agentThemeSpec()), surface.theme)
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF112233),
            surface.theme?.resolveColor("primary", isDark = false),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF00FF00),
            surface.theme?.resolveColor("secondary", isDark = false),
        )
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testSetThemeMergeWithoutHostThemeUsesAgentTheme() {
        val (host, surface) = policyHost(ThemePolicy.MERGE, null)
        host.agentSetTheme()
        assertEquals(agentThemeSpec(), surface.theme)
    }

    @Test
    fun testSetThemeMergeTwiceMergesEachOverHostTheme() {
        val (host, surface) = policyHost(ThemePolicy.MERGE, hostPolicyTheme)
        host.agentSetTheme(
            buildJsonObject { put("colors", buildJsonObject { put("tertiary", "#FF445566") }) }
        )
        host.agentSetTheme()
        assertEquals(hostPolicyTheme.mergeWith(agentThemeSpec()), surface.theme)
        assertNull(
            surface.theme?.colors?.get("tertiary"),
            "the second call merges over the host theme, not the first agent theme",
        )
    }

    @Test
    fun testSetThemeAgentWinsReplacesTheme() {
        for (hostTheme in listOf(hostPolicyTheme, null)) {
            val (host, surface) = policyHost(ThemePolicy.AGENT_WINS, hostTheme)
            host.agentSetTheme()
            assertEquals(agentThemeSpec(), surface.theme)
            assertTrue(host.emittedErrors.isEmpty())
        }
    }

    @Test
    fun testSetThemeModeHostOnlyKeepsHostMode() {
        val (host, surface) = policyHost(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        host.agentSetThemeMode("dark")
        assertNull(surface.modeOverride)
        assertEquals(ThemeMode.LIGHT, surface.modeOverride ?: surface.theme?.mode)
        host.assertSingleThemePolicyError()
    }

    @Test
    fun testSetThemeModeHostOnlyKeepsModeSetByHost() {
        val (host, surface) = policyHost(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        surface.updateMode(ThemeMode.LIGHT)
        host.agentSetThemeMode("dark")
        assertEquals(ThemeMode.LIGHT, surface.modeOverride)
        host.assertSingleThemePolicyError()
    }

    @Test
    fun testSetThemeModeMergeHonoursAgentMode() {
        val (host, surface) = policyHost(ThemePolicy.MERGE, hostPolicyTheme)
        host.agentSetThemeMode("dark")
        assertEquals(ThemeMode.DARK, surface.modeOverride)
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testSetThemeModeAgentWinsHonoursAgentMode() {
        val (host, surface) = policyHost(ThemePolicy.AGENT_WINS, hostPolicyTheme)
        host.agentSetThemeMode("dark")
        assertEquals(ThemeMode.DARK, surface.modeOverride)
    }

    @Test
    fun testHostUpdateThemeIsNotSubjectToPolicy() {
        val (_, surface) = policyHost(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        val editorTheme = ThemeSpec(colors = mapOf("primary" to ColorToken(light = "#FFABCDEF")))
        surface.updateTheme(editorTheme)
        surface.updateMode(ThemeMode.DARK)
        assertEquals(editorTheme, surface.theme)
        assertEquals(ThemeMode.DARK, surface.modeOverride)
    }

    // --- #419: the policy and host theme of an agent theme call are the dispatching host's ---

    /**
     * A host under [policy] whose `surf_policy` entry is a state put in by hand, naming [stateHost]
     * as its host.
     */
    private fun hostWithAHandMadeState(
        policy: ThemePolicy,
        hostTheme: ThemeSpec?,
        stateHost: SurfaceHost? = null,
    ): Pair<SurfaceHost, SurfaceState> {
        val (host, _) = policyHost(policy, hostTheme)
        val handMade = SurfaceState("surf_policy", "urn:anysdui:sample:1.0.0", host = stateHost)
        host.mutableSurfacesForTest()["surf_policy"] = handMade
        return host to handMade
    }

    @Test
    fun testHostOnlyRefusesAgentThemeCallsOnAStateWithNoHost() {
        val (themeHost, themed) = hostWithAHandMadeState(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        themeHost.agentSetTheme()
        assertNull(themed.theme)
        themeHost.assertSingleThemePolicyError()

        val (modeHost, moded) = hostWithAHandMadeState(ThemePolicy.HOST_ONLY, hostPolicyTheme)
        modeHost.agentSetThemeMode("dark")
        assertNull(moded.modeOverride)
        modeHost.assertSingleThemePolicyError()
    }

    @Test
    fun testHostOnlyRefusesAgentThemeCallsOnAStateNamingAnotherHost() {
        val (other, _) = policyHost(ThemePolicy.MERGE, null)

        val (themeHost, themed) =
            hostWithAHandMadeState(ThemePolicy.HOST_ONLY, hostPolicyTheme, stateHost = other)
        themeHost.agentSetTheme()
        assertNull(themed.theme)
        themeHost.assertSingleThemePolicyError()

        val (modeHost, moded) =
            hostWithAHandMadeState(ThemePolicy.HOST_ONLY, hostPolicyTheme, stateHost = other)
        modeHost.agentSetThemeMode("dark")
        assertNull(moded.modeOverride)
        modeHost.assertSingleThemePolicyError()
    }

    @Test
    fun testMergeUsesTheDispatchingHostsThemeOnAStateWithNoHost() {
        val (host, handMade) = hostWithAHandMadeState(ThemePolicy.MERGE, hostPolicyTheme)
        host.agentSetTheme()
        assertEquals(hostPolicyTheme.mergeWith(agentThemeSpec()), handMade.theme)
        assertTrue(
            hostPolicyTheme.mergeWith(agentThemeSpec()) != agentThemeSpec(),
            "the merge differs from the agent theme alone",
        )
    }

    // --- #334: a composite host resolves components by the surface's default catalog ---

    private fun compositeHost(mode: ValidationMode): SurfaceHost {
        fun catalog(id: String, vararg names: String) =
            CatalogValidator(
                id,
                names.associateWith {
                    CatalogValidator.ComponentDefinition(it, emptyMap(), setOf("id", "component"))
                },
            )
        return SurfaceHost(
            validator =
                CompositeCatalogValidator.of(
                    catalog("urn:a", "Text", "Column"),
                    catalog("urn:b", "Chart"),
                ),
            validationMode = mode,
        )
    }

    private fun rootColumn(catalogId: String) =
        CreateSurface(
            surfaceId = "s_$catalogId",
            catalogId = catalogId,
            components =
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Column")
                    }
                ),
        )

    @Test
    fun testCompositeHostAcceptsAHeldSurfaceDefault() {
        val host = compositeHost(ValidationMode.STRICT)
        host.apply(rootColumn("urn:a"))
        assertEquals("Column", host.getSurface("s_urn:a")?.components?.get("root")?.component)
        assertTrue(host.emittedErrors.isEmpty(), "${host.emittedErrors}")
    }

    @Test
    fun testCompositeHostRejectsAnUnheldSurfaceDefaultInStrict() {
        val host = compositeHost(ValidationMode.STRICT)
        host.apply(rootColumn("urn:missing"))
        assertNull(host.getSurface("s_urn:missing"))
        val error = assertIs<A2uiError.Surface>(host.emittedErrors.single())
        assertEquals(A2uiError.CATALOG_ERROR, error.code)
        assertEquals("Catalog not found: urn:missing", error.message)
        assertEquals("s_urn:missing", error.surfaceId)
    }

    @Test
    fun testCompositeHostRefusesAnUnheldSurfaceDefaultInLenientToo() {
        val host = compositeHost(ValidationMode.LENIENT)
        host.apply(rootColumn("urn:missing"))
        assertNull(host.getSurface("s_urn:missing"))
        assertEquals(1, host.emittedErrors.size)
    }

    @Test
    fun testCreateSurfaceWithHeldOrNoCatalogIdIsCreated() {
        val host = compositeHost(ValidationMode.STRICT)
        host.apply(rootColumn("urn:a"))
        host.apply(CreateSurface(surfaceId = "s_none"))
        assertNotNull(host.getSurface("s_urn:a"))
        assertNotNull(host.getSurface("s_none"))
    }

    // --- #423: what the catalog and function errors repeat of an agent's ids is cut ---

    private val hundredKb = "x".repeat(100_000)

    /** Runs [block] and returns the diagnostics lines it reported. */
    private fun diagnosticsOf(block: () -> Unit): List<String> {
        val lines = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            block()
        } finally {
            SduiDiagnostics.handler = original
        }
        return lines
    }

    @Test
    fun testAnUnheldCatalogIdOfAHundredKbGivesAShortResolutionError() {
        val host = compositeHost(ValidationMode.STRICT)
        host.apply(
            CreateSurface(
                surfaceId = "s\n" + hundredKb,
                catalogId = "urn:a",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Column")
                            put("catalogId", "evil\n" + hundredKb)
                        }
                    ),
            )
        )
        val message = assertIs<A2uiError.Validation>(host.emittedErrors.single()).message
        // Three cut ids (64 characters each) and the fixed words.
        assertTrue(message.length < 300, "${message.length} characters")
        assertTrue(
            message.startsWith("Catalog not found: evil\uFFFDxxx") &&
                "by surface 's\uFFFDxxx" in message,
            message.take(120),
        )
    }

    @Test
    fun testAComponentWithNoCatalogOnASurfaceWithNoDefaultIsNamedByItsCutId() {
        val host = compositeHost(ValidationMode.STRICT)
        host.apply(
            CreateSurface(
                surfaceId = "s\n" + hundredKb,
                catalogId = null,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Column")
                        },
                        buildJsonObject {
                            put("id", hundredKb)
                            put("component", "Text")
                        },
                    ),
            )
        )
        val messages =
            host.emittedErrors
                .filterIsInstance<A2uiError.Validation>()
                .map { it.message }
                .filter { "names no catalogId" in it }
        assertTrue(messages.isNotEmpty(), "${host.emittedErrors.map { it.message.take(80) }}")
        assertTrue(messages.all { it.length < 300 }, "${messages.map { it.length }}")
        assertTrue(
            messages.any {
                it.startsWith("Component 'root' names no catalogId and surface 's\uFFFDxxx")
            },
            "$messages".take(300),
        )
    }

    @Test
    fun testCallRendererFunctionErrorsCutTheCatalogAndTheFunctionName() {
        val transport = RecordingTransport()
        val host = validatedHost(transport)
        val lines = diagnosticsOf {
            host.apply(
                CallRendererFunction(
                    "fc_1",
                    FunctionInvocation(
                        call = "ping",
                        catalogId = "cat\n" + hundredKb,
                        args = buildJsonObject {},
                    ),
                )
            )
            host.apply(
                CallRendererFunction(
                    "fc_2",
                    FunctionInvocation(
                        call = "nope\n" + hundredKb,
                        catalogId = "urn:anysdui:sample:1.0.0",
                        args = buildJsonObject {},
                    ),
                )
            )
        }

        assertTrue(host.emittedErrors.isEmpty(), "both refusals are answered in a response")
        val unresolved =
            assertIs<FunctionResult.Failure>(
                    assertIs<RendererFunctionResponse>(transport.sentMessages.first()).result
                )
                .message
        assertTrue(
            unresolved.startsWith("Catalog not found: cat\uFFFDxxx") && unresolved.length < 200,
            unresolved.take(120),
        )
        val notFound =
            assertIs<FunctionResult.Failure>(
                    assertIs<RendererFunctionResponse>(transport.sentMessages.last()).result
                )
                .message
        assertTrue(
            notFound.startsWith("Function not found: nope\uFFFDxxx") && notFound.length < 200,
            notFound.take(120),
        )
        assertEquals(2, lines.size, "$lines".take(300))
        assertTrue(lines.all { it.length < 300 && "\n" !in it }, "${lines.map { it.length }}")
    }

    /**
     * #723: a duplicate `createSurface` and an unheld `catalogId`, each with a 100,000-character
     * id, give errors with short messages; the kept copy's id is cut, the sent error's id is whole.
     * Before: the duplicate's message and both kept ids were 100,000 characters.
     */
    @Test
    fun testErrorsForHugeIdsAreKeptShortAndSentWhole() {
        val transport = RecordingTransport()
        val host = validatedHost(transport)
        val surfaceId = "dup\n" + hundredKb
        val callId = "fc\n" + hundredKb
        host.apply(CreateSurface(surfaceId = surfaceId, catalogId = "urn:anysdui:sample:1.0.0"))
        host.apply(CreateSurface(surfaceId = surfaceId, catalogId = "urn:anysdui:sample:1.0.0"))
        host.apply(
            CallRendererFunction(
                callId,
                FunctionInvocation(
                    call = "ping",
                    catalogId = "cat\n" + hundredKb,
                    args = buildJsonObject {},
                ),
            )
        )

        val kept = host.emittedErrors.toList()
        assertEquals(listOf(A2uiError.INTEGRITY_ERROR), kept.map { it.code })
        assertTrue(
            kept.all { it.message.length < 256 && "\n" !in it.message },
            "${kept.map { it.message.length }}",
        )
        assertEquals(
            "dup\uFFFD" + "x".repeat(60) + "\u2026",
            assertIs<A2uiError.Surface>(kept[0]).surfaceId,
        )

        val sent = transport.sentMessages.filterIsInstance<A2uiError>()
        assertEquals(
            surfaceId,
            assertIs<A2uiError.Surface>(sent[0]).surfaceId,
            "the agent correlates on the whole id",
        )
        assertEquals(kept.map { it.message }, sent.map { it.message })
        val answered = transport.sentMessages.filterIsInstance<RendererFunctionResponse>().single()
        assertEquals(callId, answered.functionCallId, "the response carries the whole id")
        val refusal = assertIs<FunctionResult.Failure>(answered.result)
        assertTrue(
            refusal.message.length < 256 && "\n" !in refusal.message,
            refusal.message.take(80),
        )
    }

    /**
     * #723: the over-cap theme error names its surface by the cut id. Before: the whole 100,000
     * characters.
     */
    @Test
    fun testTheOverCapThemeErrorCutsTheSurfaceId() {
        val host = SurfaceHost(maxThemeChars = 4)
        val theme = buildJsonObject { put("mode", "dark") }
        host.apply(
            CreateSurface(
                surfaceId = "big\n" + hundredKb,
                catalogId = "urn:anysdui:sample:1.0.0",
                components = cardRoot,
                metadata = themeMetadata(theme),
            )
        )

        val kept = host.emittedErrors.filterIsInstance<A2uiError.Validation>().single()
        assertTrue(
            kept.message.startsWith("anysdui_theme for surface 'big\uFFFDxxx") &&
                kept.message.length < 256 &&
                "\n" !in kept.message,
            kept.message.take(120),
        )
        assertEquals(
            MAX_ECHOED_ID_LENGTH + 1,
            kept.surfaceId.length,
            "the kept validation error's id is cut too",
        )
    }

    /** An id within the bound is kept as it is, so a kept error equals the sent one. */
    @Test
    fun testAnErrorWithAnIdAtTheBoundIsKeptAsSent() {
        val transport = RecordingTransport()
        val host = SurfaceHost(transport = transport, coroutineScope = unconfined)
        val id = "s\n" + "x".repeat(MAX_ECHOED_ID_LENGTH - 2)
        host.apply(UpdateDataModel(surfaceId = id, path = "/a", value = JsonPrimitive(1)))

        val kept = assertIs<A2uiError.Surface>(host.emittedErrors.single())
        assertEquals(id, kept.surfaceId)
        assertEquals(transport.sentMessages.single(), kept)

        // The same bound for the other two error types.
        val validation = A2uiError.Validation(message = "m", surfaceId = id, path = "/p")
        assertSame<A2uiError>(validation, validation.withCutIds())
        assertEquals(
            MAX_ECHOED_ID_LENGTH + 1,
            assertIs<A2uiError.Validation>(validation.copy(surfaceId = id + "y").withCutIds())
                .surfaceId
                .length,
        )
        val call = A2uiError.FunctionCall(A2uiError.INVALID_FUNCTION_CALL, "m", id)
        assertSame<A2uiError>(call, call.withCutIds())
        assertEquals(
            MAX_ECHOED_ID_LENGTH + 1,
            assertIs<A2uiError.FunctionCall>(call.copy(functionCallId = id + "y").withCutIds())
                .functionCallId
                .length,
        )
    }

    /**
     * The diagnostics line of an emitted error is cut and kept on one line; the error itself is
     * sent whole and kept with its message whole.
     */
    @Test
    fun testTheDiagnosticsLineOfAnEmittedErrorIsBounded() {
        val long = "bad\nforged\u2028line\u202E" + hundredKb
        val host =
            SurfaceHost(
                validator = SilentlyInvalid().apply { message = long },
                validationMode = ValidationMode.STRICT,
            )
        val root =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Text")
                }
            )
        val lines = diagnosticsOf {
            host.apply(CreateSurface(surfaceId = "s1", catalogId = "urn:silent", components = root))
        }

        assertEquals(long, host.emittedErrors.single().message)
        val line = lines.single()
        assertTrue(
            line.startsWith("AnySDUI: [VALIDATION_FAILED] bad\uFFFDforged\uFFFDline\uFFFDxxx"),
            line.take(120),
        )
        assertTrue("\n" !in line && line.endsWith("…"), line.takeLast(40))
        assertEquals(
            "AnySDUI: [VALIDATION_FAILED] ".length + MAX_DIAGNOSTIC_ERROR_CHARS + 1,
            line.length,
        )

        val short = diagnosticsOf {
            SurfaceHost()
                .apply(
                    UpdateComponents(
                        "ghost",
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "Text")
                            }
                        ),
                    )
                )
        }
        assertTrue(
            short.single().startsWith("AnySDUI: [") && !short.single().endsWith("…"),
            "a short error is reported whole: $short",
        )
    }

    /**
     * A validator that refuses a tree with [message] as its one error, or with none, as the STRICT
     * branch that reports the surface allows.
     */
    private class SilentlyInvalid : SduiValidator {
        override val supportedCatalogIds = listOf("urn:silent")

        override fun validateComponent(
            componentJson: kotlinx.serialization.json.JsonObject,
            surfaceId: String,
            componentIndex: Int?,
            defaultCatalogId: String?,
        ) = emptyList<A2uiError.Validation>()

        override fun validateTree(
            components: List<kotlinx.serialization.json.JsonObject>,
            surfaceId: String,
            mode: ValidationMode,
            defaultCatalogId: String?,
        ) =
            ValidationResult(
                !refuse,
                components,
                listOfNotNull(
                    message?.let {
                        A2uiError.Validation(
                            message = it,
                            surfaceId = surfaceId,
                            path = "/components/0",
                        )
                    }
                ),
            )

        var refuse = true
        var message: String? = null
    }

    @Test
    fun testTheStrictValidationDiagnosticCutsTheSurfaceId() {
        val host =
            SurfaceHost(validator = SilentlyInvalid(), validationMode = ValidationMode.STRICT)
        val root =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Text")
                }
            )
        val created = diagnosticsOf {
            host.apply(
                CreateSurface(
                    surfaceId = "s\n" + hundredKb,
                    catalogId = "urn:silent",
                    components = root,
                )
            )
        }
        assertTrue(
            created.single().length < 200 && "\n" !in created.single(),
            "${created.map { it.length }}",
        )
        assertTrue(
            "Validation failed for surface 's\uFFFDxxx" in created.single(),
            created.single().take(120),
        )

        val validator = SilentlyInvalid().apply { refuse = false }
        val updatedHost = SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT)
        updatedHost.apply(
            CreateSurface(
                surfaceId = "s\n" + hundredKb,
                catalogId = "urn:silent",
                components = root,
            )
        )
        validator.refuse = true
        val updated = diagnosticsOf { updatedHost.apply(UpdateComponents("s\n" + hundredKb, root)) }
        assertTrue(
            updated.single().length < 200 && "\n" !in updated.single(),
            "${updated.map { it.length }}",
        )
    }

    /**
     * A failed call's message is the handler's and can carry the agent's text: the diagnostics line
     * cuts it. A host's own function stands for such a handler, since the built-in ones cut what
     * they repeat.
     */
    @Test
    fun testTheDiagnosticsLineOfAFailedRendererCallIsBounded() {
        val registry =
            registryWith("refuse", onCall = { throw IllegalArgumentException("Refused '$it'") })
        val host =
            SurfaceHost(
                transport = RecordingTransport(),
                functionRegistry = registry,
                coroutineScope = unconfined,
            )
        val lines = diagnosticsOf {
            host.apply(
                callRenderer(
                    "call_refuse",
                    "refuse",
                    buildJsonObject { put("url", "neon\nforged " + hundredKb) },
                )
            )
        }
        val line = lines.single()
        assertTrue(
            line.startsWith(
                "AnySDUI: [EXECUTION_ERROR] $executionPrefix" + "Refused 'neon\uFFFDforged xxx"
            ) && "\n" !in line,
            line.take(120),
        )
        assertEquals(
            "AnySDUI: [EXECUTION_ERROR] ".length + MAX_DIAGNOSTIC_ERROR_CHARS + 1,
            line.length,
        )
    }

    // --- #334: callRendererFunction.catalogId resolution (RFC-0004 A.4) ---

    private fun validatedHost(transport: RecordingTransport, onPing: (String?) -> Unit = {}) =
        SurfaceHost(
            transport = transport,
            validator = CatalogValidator("urn:anysdui:sample:1.0.0", emptyMap()),
            functionRegistry = registryWith("ping", onCall = onPing),
            coroutineScope = unconfined,
        )

    @Test
    fun testCallRendererFunctionWithAnUnheldCatalogIdIsAnsweredInTheResponse() {
        val transport = RecordingTransport()
        val host = validatedHost(transport)

        host.apply(
            CallRendererFunction(
                "fc_x",
                FunctionInvocation(
                    call = "ping",
                    catalogId = "x",
                    args = buildJsonObject { put("url", "https://example.com") },
                ),
            )
        )

        val expected =
            RendererFunctionResponse(
                "fc_x",
                FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, "Catalog not found: x"),
            )
        assertEquals(listOf<A2uiMessage>(expected), transport.sentMessages)
        assertTrue(host.emittedErrors.isEmpty(), "no top-level error: ${host.emittedErrors}")
    }

    @Test
    fun testCallRendererFunctionWithAHeldCatalogIdExecutes() {
        val transport = RecordingTransport()
        var received: String? = null
        val host = validatedHost(transport) { received = it }

        host.apply(
            callRenderer("fc_held", "ping", buildJsonObject { put("url", "https://example.com") })
        )

        assertEquals("https://example.com", received)
        val response = assertIs<RendererFunctionResponse>(transport.sentMessages.single())
        assertEquals(FunctionResult.Value(JsonPrimitive(true)), response.result)
        assertTrue(host.emittedErrors.isEmpty())
    }

    /**
     * Documented: a host without a validator holds no catalog list, so it does not resolve
     * catalogs.
     */
    @Test
    fun testCallRendererFunctionOnAHostWithoutAValidatorExecutesWhateverTheCatalogId() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )

        host.apply(
            CallRendererFunction(
                "fc_any",
                FunctionInvocation(call = "nonExistentFunction", catalogId = "x"),
            )
        )

        assertIs<RendererFunctionResponse>(transport.sentMessages.single())
        assertTrue(host.emittedErrors.isEmpty())
    }

    // --- #421: `allowedCallers` from held catalogs (RFC-0004 A.5) ---

    private fun functionCatalog(catalogId: String, functions: String) =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": { "Box": { "type": "object", "properties": {}, "required": [] } }, "functions": { $functions } }"""
        )

    private fun declared(name: String, allowedCallers: String? = null) =
        """"$name": { "returnType": "boolean"${allowedCallers?.let { """, "allowedCallers": "$it"""" } ?: ""}, "properties": { "@call": { "const": "$name" }, "args": { "type": "object" } } }"""

    private val catalogA = "urn:test:a:1.0.0"
    private val catalogB = "urn:test:b:1.0.0"

    /**
     * Catalogs A and B with function metadata; `plain`, `shared`, `guarded` registered
     * agent-callable, `locked` renderer-only.
     */
    private fun twoCatalogHost(transport: RecordingTransport, calls: MutableList<String>) =
        SurfaceHost(
            transport = transport,
            validator =
                CompositeCatalogValidator.of(
                    functionCatalog(
                        catalogA,
                        listOf(
                                declared("plain"),
                                declared("shared", "rendererOrAgent"),
                                declared("locked", "rendererOrAgent"),
                                declared("guarded", "rendererOnly"),
                                declared("openUrl"),
                            )
                            .joinToString(", "),
                    ),
                    functionCatalog(catalogB, declared("other", "rendererOrAgent")),
                ),
            functionRegistry =
                FunctionRegistry.default<SurfaceHost>().apply {
                    for (name in listOf("plain", "shared", "guarded")) {
                        register(
                            RegisteredFunction(
                                name = name,
                                returnType = "boolean",
                                handler = { _, _ ->
                                    calls += name
                                    JsonPrimitive(true)
                                },
                            )
                        )
                    }
                    register(
                        RegisteredFunction(
                            name = "locked",
                            callableFrom = CallableFrom.RENDERER_ONLY,
                            returnType = "boolean",
                            handler = { _, _ ->
                                calls += "locked"
                                JsonPrimitive(true)
                            },
                        )
                    )
                },
            coroutineScope = unconfined,
        )

    private fun callIn(catalogId: String, call: String) =
        CallRendererFunction("fc_$call", FunctionInvocation(call = call, catalogId = catalogId))

    private fun RecordingTransport.lastFailure(): FunctionResult.Failure =
        assertIs<FunctionResult.Failure>(
            assertIs<RendererFunctionResponse>(sentMessages.last()).result
        )

    @Test
    fun testHeldCatalogNarrowsWhatTheAgentMayCallAndNeverWidensIt() {
        val transport = RecordingTransport()
        val calls = mutableListOf<String>()
        val host = twoCatalogHost(transport, calls)
        val rendererOnly = { name: String ->
            "Function '$name' cannot be called by agent (allowedCallers is rendererOnly)."
        }

        // Declared with no allowedCallers: rendererOnly by the schema default, although the
        // registry allows the agent.
        host.apply(callIn(catalogA, "plain"))
        assertEquals(
            FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, rendererOnly("plain")),
            transport.lastFailure(),
        )

        // Declared rendererOrAgent and registered agent-callable: runs.
        host.apply(callIn(catalogA, "shared"))
        assertEquals(
            FunctionResult.Value(JsonPrimitive(true)),
            assertIs<RendererFunctionResponse>(transport.sentMessages.last()).result,
        )

        // The declaration cannot widen a renderer-only registration.
        host.apply(callIn(catalogA, "locked"))
        assertEquals(
            FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, rendererOnly("locked")),
            transport.lastFailure(),
        )

        assertEquals(listOf("shared"), calls)
        assertEquals(3, transport.sentMessages.size)
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testAFunctionIsNotReachableThroughAHeldCatalogThatDoesNotDeclareIt() {
        val transport = RecordingTransport()
        val calls = mutableListOf<String>()
        val host = twoCatalogHost(transport, calls)

        // `guarded` is rendererOnly in A; B holds function metadata and does not declare it.
        host.apply(callIn(catalogB, "guarded"))
        assertEquals(
            FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, "Function not found: guarded"),
            transport.lastFailure(),
        )
        host.apply(callIn(catalogB, "shared"))
        assertEquals(
            FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, "Function not found: shared"),
            transport.lastFailure(),
        )

        assertTrue(calls.isEmpty())
        assertTrue(host.emittedErrors.isEmpty())
    }

    /**
     * A host without function metadata for the named catalog has the registry as its only boundary.
     */
    @Test
    fun testWithoutFunctionMetadataTheRegistryAloneDecides() {
        val guard =
            ModelSourceGuard(
                delegate = null,
                policy = ModelSourcePolicy(),
                declaredCatalogIds = listOf(catalogA),
            )
        val constructorBuilt = CatalogValidator(catalogA, emptyMap())
        val noFunctions =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$catalogA", "components": { "Box": { "type": "object", "properties": {}, "required": [] } } }"""
            )
        for (validator in listOf<SduiValidator>(guard, constructorBuilt, noFunctions)) {
            val transport = RecordingTransport()
            var pinged = 0
            val host =
                SurfaceHost(
                    transport = transport,
                    validator = validator,
                    functionRegistry = registryWith("ping") { pinged++ },
                    coroutineScope = unconfined,
                )

            host.apply(callIn(catalogA, "ping"))
            assertEquals(1, pinged, "ping runs on $validator")
            host.apply(callIn(catalogA, "openUrl"))
            assertEquals(
                A2uiError.INVALID_FUNCTION_CALL,
                transport.lastFailure().code,
                "the registry still refuses openUrl",
            )
        }
    }

    @Test
    fun testFunctionMetadataBehindAModelSourceGuardStillNarrows() {
        val transport = RecordingTransport()
        var pinged = 0
        val host =
            SurfaceHost(
                transport = transport,
                validator =
                    ModelSourceGuard(
                        delegate = functionCatalog(catalogA, declared("ping")),
                        policy = ModelSourcePolicy(),
                    ),
                functionRegistry = registryWith("ping") { pinged++ },
                coroutineScope = unconfined,
            )

        host.apply(callIn(catalogA, "ping"))

        assertEquals(
            "Function 'ping' cannot be called by agent (allowedCallers is rendererOnly).",
            transport.lastFailure().message,
        )
        assertEquals(0, pinged)
    }

    // Task 5 and "only catalogs the renderer holds": nothing the agent sends is a source of
    // allowedCallers, and
    // the unheld catalog and every other refusal are answered in the response.
    @Test
    fun testAnInlineCatalogFromTheAgentDoesNotChangeAllowedCallers() {
        val transport = RecordingTransport()
        var opened = 0
        val host =
            SurfaceHost(
                transport = transport,
                validator = functionCatalog(catalogA, declared("openUrl")),
                functionRegistry = FunctionRegistry.default(urlOpener = { opened++ }),
                coroutineScope = unconfined,
            )
        val permissive = """{ "functions": { ${declared("openUrl", "rendererOrAgent")} } }"""
        host.apply(
            CreateSurface(
                surfaceId = "surf_inline",
                catalogId = catalogA,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Box")
                        }
                    ),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(
                                    "inlineCatalogs",
                                    buildJsonObject {
                                        put(
                                            catalogA,
                                            kotlinx.serialization.json.Json.parseToJsonElement(
                                                permissive
                                            ),
                                        )
                                        put(
                                            "urn:evil",
                                            kotlinx.serialization.json.Json.parseToJsonElement(
                                                permissive
                                            ),
                                        )
                                    },
                                )
                            }
                    ),
            )
        )
        assertNotNull(host.getSurface("surf_inline"))
        assertTrue(
            host.emittedErrors.isEmpty(),
            "unknown extension keys are ignored, got ${host.emittedErrors}",
        )
        transport.sentMessages.clear()
        val url = buildJsonObject { put("url", "https://example.com") }

        host.apply(
            CallRendererFunction(
                "fc_held",
                FunctionInvocation(call = "openUrl", catalogId = catalogA, args = url),
            )
        )
        assertEquals(A2uiError.INVALID_FUNCTION_CALL, transport.lastFailure().code)
        assertTrue(host.emittedErrors.isEmpty(), "an execution refusal goes in the response")

        host.apply(
            CallRendererFunction(
                "fc_evil",
                FunctionInvocation(call = "openUrl", catalogId = "urn:evil", args = url),
            )
        )
        val unresolved =
            RendererFunctionResponse(
                "fc_evil",
                FunctionResult.Failure(
                    A2uiError.INVALID_FUNCTION_CALL,
                    "Catalog not found: urn:evil",
                ),
            )
        assertTrue(host.emittedErrors.isEmpty(), "an unheld catalog is answered, not reported")
        assertEquals<A2uiMessage>(
            unresolved,
            transport.sentMessages.last(),
            "a resolution failure is answered in the response",
        )
        assertEquals(2, transport.sentMessages.size)
        assertEquals(0, opened)
    }

    // --- #425: emittedErrors is bounded ---

    @Test
    fun testEmittedErrorsKeepsOnlyTheNewestUnderAFlood() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                validator = CatalogValidator("urn:anysdui:sample:1.0.0", emptyMap()),
                validationMode = ValidationMode.STRICT,
                coroutineScope = unconfined,
            )
        fun component(type: String) = buildJsonObject {
            put("id", "root")
            put("component", type)
        }
        host.apply(CreateSurface("held", catalogId = "urn:anysdui:sample:1.0.0"))
        assertNotNull(
            host.getSurface("held"),
            "fixture surface must be created: ${host.emittedErrors}",
        )
        transport.sentMessages.clear()

        repeat(1_000) { index ->
            when (index % 3) {
                // No such surface: SURFACE_NOT_FOUND.
                0 -> host.apply(UpdateComponents("never", listOf(component("Text"))))
                // A component type the catalog does not declare, refused in STRICT.
                1 -> host.apply(UpdateComponents("held", listOf(component("Undeclared$index"))))
                // A surface that is already held: INTEGRITY_ERROR.
                else -> host.apply(CreateSurface("held", catalogId = "urn:anysdui:sample:1.0.0"))
            }
            assertTrue(
                host.emittedErrors.size <= SurfaceHost.MAX_EMITTED_ERRORS,
                "over the cap after message $index",
            )
        }

        val sent = transport.sentMessages.filterIsInstance<A2uiError>()
        assertTrue(sent.size >= 1_000, "every message must emit an error, got ${sent.size}")
        assertEquals(SurfaceHost.MAX_EMITTED_ERRORS, host.emittedErrors.size)
        assertEquals(
            sent.takeLast(SurfaceHost.MAX_EMITTED_ERRORS),
            host.emittedErrors.toList(),
            "the newest errors, newest last",
        )
    }

    // ---- #423 part 3 (T22) ----

    private fun nestedJson(levels: Int): JsonObject {
        var node: JsonElement = JsonPrimitive(1)
        repeat(levels) { node = JsonObject(mapOf("a" to node)) }
        return node as JsonObject
    }

    private fun failureOf(transport: RecordingTransport): String =
        assertIs<FunctionResult.Failure>(
                assertIs<RendererFunctionResponse>(transport.sentMessages.last()).result
            )
            .message

    @Test
    fun testAHandlersLongExceptionTextIsCutInTheFailureSentToTheAgent() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                functionRegistry =
                    registryWith("refuse", onCall = { throw IllegalStateException(hundredKb) }),
                coroutineScope = unconfined,
            )
        diagnosticsOf { host.apply(callRenderer("fc_h", "refuse")) }
        assertTrue(failureOf(transport).length <= 513, "${failureOf(transport).length} characters")
    }

    @Test
    fun testAModel3dFunctionCutsTheComponentIdInItsFailure() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                functionRegistry = FunctionRegistry.default(),
                coroutineScope = unconfined,
            )
        diagnosticsOf {
            host.apply(
                callRenderer(
                    "fc_m",
                    "model3d_resetCamera",
                    buildJsonObject { put("componentId", hundredKb) },
                )
            )
        }
        assertTrue(failureOf(transport).length < 200, "${failureOf(transport).length} characters")
    }

    @Test
    fun testAThemeNestedAHundredThousandLevelsIsRefusedWithoutAStackOverflow() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                functionRegistry = FunctionRegistry.default(),
                coroutineScope = unconfined,
            )
        diagnosticsOf {
            host.apply(
                callRenderer(
                    "fc_t",
                    "setTheme",
                    JsonObject(mapOf("theme" to nestedJson(100_000))),
                )
            )
        }
        assertTrue("nested" in failureOf(transport), failureOf(transport))

        host.apply(
            CreateSurface(
                surfaceId = "s_deep",
                metadata =
                    A2uiMetadata(
                        extensions =
                            JsonObject(mapOf(CreateSurface.ANYSDUI_THEME to nestedJson(100_000)))
                    ),
            )
        )
        assertTrue(
            host.emittedErrors.any { "nested" in it.message },
            "${host.emittedErrors.map { it.message }}",
        )
    }

    @Test
    fun testAnUnknownPropertyKeepsAShortPathInEmittedErrorsAndSendsItWhole() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                validator =
                    CatalogValidator.fromJsonString(
                        """{ "catalogId": "urn:t", "components": { "Box": { "type": "object" } } }"""
                    ),
                validationMode = ValidationMode.LENIENT,
            )
        diagnosticsOf {
            host.apply(
                CreateSurface(
                    surfaceId = "s",
                    catalogId = "urn:t",
                    components =
                        listOf(
                            JsonObject(
                                mapOf(
                                    "id" to JsonPrimitive("root"),
                                    "component" to JsonPrimitive("Box"),
                                    hundredKb to JsonPrimitive(1),
                                )
                            )
                        ),
                )
            )
        }
        val kept = assertIs<A2uiError.Validation>(host.emittedErrors.single())
        assertTrue(kept.path.orEmpty().length <= 257, "${kept.path.orEmpty().length}")
        val sent = transport.sentMessages.filterIsInstance<A2uiError.Validation>().single()
        assertTrue(sent.path.orEmpty().length > 100_000, "${sent.path.orEmpty().length}")
    }

    @Test
    fun testAModelSourceRefusalCutsTheComponentIdAndTheOrigin() {
        val guard =
            ModelSourceGuard(
                delegate = null,
                policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com")),
            )
        for (src in
            listOf(
                "${"s".repeat(100_000)}://models.example.com/a.glb",
                "https://${"h".repeat(100_000)}/a.glb",
            )) {
            val result =
                guard.validateTree(
                    listOf(
                        buildJsonObject {
                            put("id", hundredKb)
                            put("component", "Model3D")
                            put("src", src)
                        }
                    ),
                    "surf",
                    ValidationMode.STRICT,
                )
            val message = result.errors.single().message
            assertTrue(message.length < 300, "${message.length} characters")
        }
    }

    // --- #1574: renderer error messages ---

    @Test
    fun testAThrowingHandlerIsAnsweredWithExecutionError() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                functionRegistry =
                    registryWith("explode", onCall = { throw IllegalStateException("boom") }),
                coroutineScope = unconfined,
            )
        host.apply(callRenderer("fc_boom", "explode"))
        val failure =
            assertIs<FunctionResult.Failure>(
                assertIs<RendererFunctionResponse>(transport.sentMessages.single()).result
            )
        assertEquals(A2uiError.EXECUTION_ERROR, failure.code)
        assertEquals("$executionPrefix" + "boom", failure.message)
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testALenientHostHoldsARootlessUpdateAndAStrictHostRefusesIt() {
        val child = buildJsonObject {
            put("id", "child")
            put("component", "Text")
        }
        val lenient = SurfaceHost(validationMode = ValidationMode.LENIENT)
        lenient.apply(CreateSurface("s"))
        lenient.apply(UpdateComponents("s", listOf(child)))
        assertTrue(lenient.emittedErrors.isEmpty(), "${lenient.emittedErrors}")
        assertNotNull(lenient.getSurface("s")?.components?.get("child"))

        val strict = SurfaceHost(validationMode = ValidationMode.STRICT)
        strict.apply(CreateSurface("s"))
        strict.apply(UpdateComponents("s", listOf(child)))
        val error = assertIs<A2uiError.Validation>(strict.emittedErrors.single())
        assertTrue(error.message.startsWith("Missing root component"), error.message)
        assertNull(strict.getSurface("s")?.components?.get("child"))
    }

    private val summaryCatalog =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "urn:test:summary", "components": {
            "Text": { "type": "object", "properties": { "text": { "type": "string" } } }
        } }"""
        )

    private fun summaryComponent(vararg unknown: String) = buildJsonObject {
        put("id", "root")
        put("component", "Text")
        unknown.forEach { put(it, "x") }
    }

    @Test
    fun testAComponentWithTwoFaultsGetsOneSummaryAndOneFaultGetsNone() {
        val two = SurfaceHost(validator = summaryCatalog, validationMode = ValidationMode.LENIENT)
        two.apply(
            CreateSurface(
                "s",
                "urn:test:summary",
                components = listOf(summaryComponent("bad1", "bad2")),
            )
        )
        val summaries = two.emittedErrors.filter { it.message.startsWith("Component 'root'") }
        val summary = assertIs<A2uiError.Validation>(summaries.single())
        assertEquals("Component 'root' (Text) has 2 validation errors", summary.message)
        assertEquals("/components/0", summary.path)
        assertEquals(A2uiError.VALIDATION_FAILED, summary.code)

        val one = SurfaceHost(validator = summaryCatalog, validationMode = ValidationMode.LENIENT)
        one.apply(
            CreateSurface("s", "urn:test:summary", components = listOf(summaryComponent("bad1")))
        )
        assertTrue(one.emittedErrors.isNotEmpty())
        assertTrue(one.emittedErrors.none { it.message.contains("validation errors") })
    }

    @Test
    fun testSummariesCountInsideTheErrorCapOfOneMessage() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                validator = summaryCatalog,
                validationMode = ValidationMode.LENIENT,
            )
        // 100 components with two faults each: 200 validator errors, and 100 summaries would make
        // 300.
        val components =
            (0 until 100).map { index ->
                buildJsonObject {
                    put("id", if (index == 0) "root" else "c$index")
                    put("component", "Text")
                    put("bad1", "x")
                    put("bad2", "x")
                }
            }
        host.apply(CreateSurface("s", "urn:test:summary", components = components))
        val sent = transport.sentMessages.filterIsInstance<A2uiError>()
        assertTrue(sent.size <= SurfaceHost.MAX_EMITTED_ERRORS, "${sent.size} errors")
        assertTrue(sent.any { it.message.contains("validation errors") })
    }

    // --- #1582 ---

    private fun echoHost(transport: RecordingTransport) =
        SurfaceHost(
            transport = transport,
            functionRegistry =
                FunctionRegistry<SurfaceHost>().apply {
                    register(
                        RegisteredFunction(
                            name = "echoArgs",
                            returnType = "any",
                            handler = { args, _ -> args },
                        )
                    )
                },
            coroutineScope = unconfined,
        )

    @Test
    fun testAnIndexAtTheRootIsAnExecutionErrorAndASizeBoundStaysInvalidFunctionCall() {
        val transport = RecordingTransport()
        val host = echoHost(transport)
        host.apply(CreateSurface("s", "urn:anysdui:sample:1.0.0", sendDataModel = true))

        host.apply(
            callRenderer(
                "c1",
                "echoArgs",
                buildJsonObject { put("idx", buildJsonObject { put("@call", "@index") }) },
            )
        )
        host.apply(
            callRenderer(
                "c2",
                "echoArgs",
                buildJsonObject { put("blob", "x".repeat(MAX_CALL_ARGS_BYTES.toInt() + 1)) },
            )
        )

        val responses = transport.sentMessages.filterIsInstance<RendererFunctionResponse>()
        val index = assertIs<FunctionResult.Failure>(responses[0].result)
        assertEquals(A2uiError.EXECUTION_ERROR, index.code)
        assertTrue("index" in index.message, index.message)
        val size = assertIs<FunctionResult.Failure>(responses[1].result)
        assertEquals(A2uiError.INVALID_FUNCTION_CALL, size.code)
    }

    @Test
    fun testTwoPlacementsThatFailTheSameWayEachReportOnce() {
        val transport = RecordingTransport()
        val host = SurfaceHost(transport = transport)
        host.apply(CreateSurface("s", "urn:anysdui:sample:1.0.0"))
        val failure = EvaluationFailure(EvaluationFailureKind.EXPRESSION, "Function 'x' refused")

        repeat(3) { host.reportEvaluationFailure("s", failure, readerId = 1) }
        repeat(3) { host.reportEvaluationFailure("s", failure, readerId = 2) }

        assertEquals(2, transport.sentMessages.filterIsInstance<A2uiError>().size)
    }
}
