package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.XrPassthroughPolicy
import dev.fediim.anysdui.validation.decodeXrPanelSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SurfaceExtensionsRetentionTest {

    private fun rootTextComponent(): List<JsonObject> =
        listOf(
            buildJsonObject {
                put("id", "root")
                put("component", "DsText")
                put("text", "Hello XR")
            }
        )

    @Test
    fun retainsValidXrPanelAndCustomExtensionsWhileExcludingThemeKey() {
        val host = SurfaceHost()
        val xrPanelJson = buildJsonObject {
            put("widthDp", 1440)
            put("heightDp", 900)
            put("movable", true)
            put("passthrough", "preferred")
        }
        val vendorExtJson = buildJsonObject { put("featureFlag", "spatial_v1") }
        val themeJson = buildJsonObject { put("mode", "dark") }

        host.apply(
            CreateSurface(
                surfaceId = "surf_xr",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(CreateSurface.ANYSDUI_THEME, themeJson)
                                put(CreateSurface.ANYSDUI_XR_PANEL, xrPanelJson)
                                put("vendor_ext", vendorExtJson)
                            }
                    ),
            )
        )

        assertEquals(emptyList(), host.emittedErrors)
        val state = assertNotNull(host.getSurface("surf_xr"))
        assertNotNull(state.theme)
        assertEquals(ThemeMode.DARK, state.theme?.mode)
        assertEquals(setOf(CreateSurface.ANYSDUI_XR_PANEL, "vendor_ext"), state.extensions.keys)
        assertEquals(vendorExtJson, state.extensions["vendor_ext"])

        val decodedSpec =
            decodeXrPanelSpec(state.extensions.getValue(CreateSurface.ANYSDUI_XR_PANEL))
                .getOrThrow()
        assertEquals(1440, decodedSpec.widthDp)
        assertEquals(900, decodedSpec.heightDp)
        assertEquals(XrPassthroughPolicy.PREFERRED, decodedSpec.passthrough)
    }

    @Test
    fun malformedThemeDoesNotDropValidSiblingExtensions() {
        val host = SurfaceHost()
        val invalidTheme = buildJsonObject {
            put(
                "colors",
                buildJsonObject { put("primary", buildJsonObject { put("light", "#GGGGGG") }) },
            )
        }
        val xrPanelJson = buildJsonObject {
            put("widthDp", 1024)
            put("heightDp", 768)
        }

        host.apply(
            CreateSurface(
                surfaceId = "surf_isolated_theme",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(CreateSurface.ANYSDUI_THEME, invalidTheme)
                                put(CreateSurface.ANYSDUI_XR_PANEL, xrPanelJson)
                            }
                    ),
            )
        )

        val state = assertNotNull(host.getSurface("surf_isolated_theme"))
        assertNull(state.theme, "Malformed theme outside /motion must be dropped")
        assertTrue(
            host.emittedErrors.any {
                it is A2uiError.Validation &&
                    it.path.startsWith("/metadata/extensions/anysdui_theme")
            },
            "Expected theme validation error to be emitted",
        )
        assertEquals(
            xrPanelJson,
            state.extensions[CreateSurface.ANYSDUI_XR_PANEL],
            "Valid anysdui_xr_panel sibling must survive a failing anysdui_theme",
        )
    }

    @Test
    fun malformedXrPanelIsDroppedWithValidationErrorWhileThemeAndSiblingsSurvive() {
        val host = SurfaceHost()
        val validTheme = buildJsonObject { put("mode", "dark") }
        val invalidXrPanel = buildJsonObject { put("widthDp", 50) }
        val vendorExt = buildJsonObject { put("ok", true) }

        host.apply(
            CreateSurface(
                surfaceId = "surf_isolated_xr",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(CreateSurface.ANYSDUI_THEME, validTheme)
                                put(CreateSurface.ANYSDUI_XR_PANEL, invalidXrPanel)
                                put("vendor_ext", vendorExt)
                            }
                    ),
            )
        )

        val state = assertNotNull(host.getSurface("surf_isolated_xr"))
        assertNotNull(state.theme, "Valid theme must survive a failing anysdui_xr_panel")
        assertEquals(ThemeMode.DARK, state.theme?.mode)
        assertEquals(setOf("vendor_ext"), state.extensions.keys)
        assertEquals(1, host.emittedErrors.size)
        val err = host.emittedErrors.single() as A2uiError.Validation
        assertEquals("/metadata/extensions/anysdui_xr_panel/widthDp", err.path)
    }

    @Test
    fun curvatureRadiusKeyDropsThePanelButKeepsTheSurfaceAndSiblings() {
        for (curvature in listOf<JsonElement>(JsonPrimitive(1.8), JsonNull)) {
            val host = SurfaceHost()
            val validTheme = buildJsonObject { put("mode", "dark") }
            val xrPanel = buildJsonObject {
                put("widthDp", 1440)
                put("curvatureRadiusM", curvature)
            }
            val vendorExt = buildJsonObject { put("ok", true) }

            host.apply(
                CreateSurface(
                    surfaceId = "surf_curvature",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components = rootTextComponent(),
                    metadata =
                        A2uiMetadata(
                            extensions =
                                buildJsonObject {
                                    put(CreateSurface.ANYSDUI_THEME, validTheme)
                                    put(CreateSurface.ANYSDUI_XR_PANEL, xrPanel)
                                    put("vendor_ext", vendorExt)
                                }
                        ),
                )
            )

            val state = assertNotNull(host.getSurface("surf_curvature"))
            assertEquals("root", state.rootComponentId)
            assertNotNull(state.components["root"])
            val err = host.emittedErrors.single() as A2uiError.Validation
            assertEquals("/metadata/extensions/anysdui_xr_panel/curvatureRadiusM", err.path)
            assertNull(state.extensions[CreateSurface.ANYSDUI_XR_PANEL])
            assertEquals(setOf("vendor_ext"), state.extensions.keys)
            assertEquals(ThemeMode.DARK, state.theme?.mode)
        }
    }

    @Test
    fun enforcesNonObjectSizeDepthAndCountBoundsOnSurfaceExtensions() {
        val host = SurfaceHost()
        val oversizedObj = buildJsonObject { put("blob", "a".repeat(MAX_SURFACE_EXTENSION_CHARS)) }
        var deepObj = buildJsonObject { put("leaf", 1) }
        repeat(MAX_JSON_DEPTH + 2) { deepObj = buildJsonObject { put("n", deepObj) } }
        val validObj = buildJsonObject { put("kept", true) }

        host.apply(
            CreateSurface(
                surfaceId = "surf_bounds",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(CreateSurface.ANYSDUI_XR_PANEL, JsonPrimitive("not_an_object"))
                                put("prim_vendor_flag", JsonPrimitive(1))
                                put("arr_vendor_flag", JsonArray(emptyList()))
                                put("oversized_ext", oversizedObj)
                                put("deep_ext", deepObj)
                                put("valid_ext", validObj)
                            }
                    ),
            )
        )

        val state = assertNotNull(host.getSurface("surf_bounds"))
        assertEquals(mapOf("valid_ext" to validObj), state.extensions)
        val errorPaths =
            host.emittedErrors.filterIsInstance<A2uiError.Validation>().map { it.path }.toSet()
        assertEquals(
            setOf(
                "/metadata/extensions/anysdui_xr_panel",
                "/metadata/extensions/oversized_ext",
                "/metadata/extensions/deep_ext",
            ),
            errorPaths,
        )

        val hostMany = SurfaceHost()
        val twentyExtensions = buildJsonObject {
            for (i in 1..20) {
                put("ext_$i", buildJsonObject { put("index", i) })
            }
        }
        hostMany.apply(
            CreateSurface(
                surfaceId = "surf_many",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata = A2uiMetadata(extensions = twentyExtensions),
            )
        )
        val stateMany = assertNotNull(hostMany.getSurface("surf_many"))
        assertEquals(MAX_SURFACE_EXTENSIONS, stateMany.extensions.size)
        assertEquals(1, hostMany.emittedErrors.size)
        val capErr = hostMany.emittedErrors.single() as A2uiError.Validation
        assertEquals("/metadata/extensions", capErr.path)
    }

    @Test
    fun standaloneSurfaceStateClearsExtensionsOnRecreateAndDeleteAndReportsDiagnostics() {
        val diagnostics = mutableListOf<String>()
        val previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val state =
                SurfaceState(
                    surfaceId = "surf_standalone",
                    catalogId = "urn:anysdui:sample:1.0.0",
                )
            val validXr = buildJsonObject { put("widthDp", 960) }

            state.apply(
                CreateSurface(
                    surfaceId = "surf_standalone",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components = rootTextComponent(),
                    metadata =
                        A2uiMetadata(
                            extensions =
                                buildJsonObject {
                                    put(CreateSurface.ANYSDUI_XR_PANEL, validXr)
                                    put(
                                        "oversized_standalone",
                                        buildJsonObject {
                                            put("blob", "a".repeat(MAX_SURFACE_EXTENSION_CHARS))
                                        },
                                    )
                                }
                        ),
                )
            )

            assertEquals(mapOf(CreateSurface.ANYSDUI_XR_PANEL to validXr), state.extensions)
            assertTrue(
                diagnostics.any {
                    it.contains("[VALIDATION_FAILED]") && it.contains("surf_standalone")
                },
                "Standalone SurfaceState must report a diagnostic when an extension is rejected",
            )

            // Re-creating the surface without extensions clears the previous map
            state.apply(
                CreateSurface(
                    surfaceId = "surf_standalone",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components = rootTextComponent(),
                )
            )
            assertEquals(emptyMap(), state.extensions)

            // Populate again and verify DeleteSurface clears extensions
            state.apply(
                CreateSurface(
                    surfaceId = "surf_standalone",
                    catalogId = "urn:anysdui:sample:1.0.0",
                    components = rootTextComponent(),
                    metadata =
                        A2uiMetadata(
                            extensions =
                                buildJsonObject { put(CreateSurface.ANYSDUI_XR_PANEL, validXr) }
                        ),
                )
            )
            assertEquals(1, state.extensions.size)
            state.apply(DeleteSurface(surfaceId = "surf_standalone"))
            assertEquals(emptyMap(), state.extensions)
        } finally {
            SduiDiagnostics.handler = previousHandler
        }
    }

    /** #1579: `metadata` keeps what `extensions` drops, and the cap counts every entry. */
    @Test
    fun metadataKeepsNonObjectEntriesAndTheCapCountsThem() {
        val host = SurfaceHost()
        val arr = JsonArray(listOf(JsonPrimitive(1)))
        val validObj = buildJsonObject { put("kept", true) }
        host.apply(
            CreateSurface(
                surfaceId = "surf_meta",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(CreateSurface.ANYSDUI_XR_PANEL, JsonPrimitive("not_an_object"))
                                put("prim_vendor_flag", JsonPrimitive(1))
                                put("arr_vendor_flag", arr)
                                put(
                                    "oversized_ext",
                                    buildJsonObject {
                                        put("blob", "a".repeat(MAX_SURFACE_EXTENSION_CHARS))
                                    },
                                )
                                put("valid_ext", validObj)
                            }
                    ),
            )
        )
        val state = assertNotNull(host.getSurface("surf_meta"))
        assertEquals<Map<String, JsonElement>?>(
            mapOf(
                "prim_vendor_flag" to JsonPrimitive(1),
                "arr_vendor_flag" to arr,
                "valid_ext" to validObj,
            ),
            state.metadata?.extensions,
        )
        assertEquals(mapOf("valid_ext" to validObj), state.extensions)

        val mixed = SurfaceHost()
        mixed.apply(
            CreateSurface(
                surfaceId = "surf_mixed",
                catalogId = "urn:anysdui:sample:1.0.0",
                components = rootTextComponent(),
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                for (i in 1..17) {
                                    if (i % 2 == 0) put("ext_$i", JsonPrimitive(i))
                                    else put("ext_$i", buildJsonObject { put("index", i) })
                                }
                            }
                    ),
            )
        )
        val mixedState = assertNotNull(mixed.getSurface("surf_mixed"))
        assertEquals(MAX_SURFACE_EXTENSIONS, mixedState.metadata?.extensions?.size)
        val error = mixed.emittedErrors.single() as A2uiError.Validation
        assertEquals("/metadata/extensions", error.path)
    }
}
