package dev.fediim.anysdui.compose.material

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.lightColors
import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.compose.material.anysdui.generated.*
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SurfaceState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Validates Material 2 theme token resolution and dynamic theme switching (issue #214).
 *
 * [Invariant] Synchronous and coroutine-free composition, verified across JVM, JS, and WasmJs.
 */
class ThemeTokensTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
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

    @Test
    fun testColorRoleResolvesFromActiveMaterialTheme() {
        var resolvedPrimary: Color? = null
        var resolvedSurface: Color? = null

        composeOnce {
            MaterialTheme(colors = lightColors()) {
                resolvedPrimary = resolveDsColor("primary")
                resolvedSurface = resolveDsColor("surface")

                assertEquals(MaterialTheme.colors.primary, resolvedPrimary)
                assertEquals(MaterialTheme.colors.surface, resolvedSurface)
            }
        }

        assertNotNull(resolvedPrimary)
        assertNotNull(resolvedSurface)
    }

    @Test
    fun testColorRoleTracksDynamicMaterialThemeSwitch() {
        var lightPrimary: Color? = null
        var darkPrimary: Color? = null

        composeOnce {
            MaterialTheme(colors = lightColors(primary = Color(0xFF6200EE))) {
                lightPrimary = resolveDsColor("primary")
            }
        }

        composeOnce {
            MaterialTheme(colors = darkColors(primary = Color(0xFFBB86FC))) {
                darkPrimary = resolveDsColor("primary")
            }
        }

        assertNotNull(lightPrimary)
        assertNotNull(darkPrimary)
        assertNotEquals(
            lightPrimary,
            darkPrimary,
            "primary color must adapt dynamically across light/dark palettes",
        )
    }

    @Test
    fun testTypographyScaleResolvesFromActiveMaterialTheme() {
        var resolvedH1: TextStyle? = null
        var resolvedBody1: TextStyle? = null

        composeOnce {
            MaterialTheme {
                resolvedH1 = resolveDsTypography("h1")
                resolvedBody1 = resolveDsTypography("body1")

                assertEquals(MaterialTheme.typography.h1, resolvedH1)
                assertEquals(MaterialTheme.typography.body1, resolvedBody1)
            }
        }

        assertNotNull(resolvedH1)
        assertNotNull(resolvedBody1)
    }

    @Test
    fun testIconTokenResolvesRealVectorAsset() {
        var resolvedSearch: ImageVector? = null

        composeOnce {
            resolvedSearch = resolveDsIcon("search")
        }

        assertEquals(Icons.Filled.Search, resolvedSearch)
    }

    @Test
    fun testWireM2ButtonWithPrimaryDecodesAndRenders() {
        val state =
            SurfaceState(
                surfaceId = "surf_btn",
                catalogId = ComposeMaterialRenderer.catalogId,
                allowFallbackToFirstComponentAsRoot = true,
            )
        val btnJson = buildJsonObject {
            put("id", "btn_1")
            put("component", "M2Button")
            put(
                "containerColor",
                buildJsonObject {
                    put("type", "color")
                    put("value", "primary")
                },
            )
        }
        state.apply(
            CreateSurface(
                "surf_btn",
                ComposeMaterialRenderer.catalogId,
                components = listOf(btnJson),
            )
        )

        val node = state.components["btn_1"]
        assertNotNull(node, "btn_1 component node must be present in surface state")
        val colorProp = node["containerColor"] as? JsonObject
        assertNotNull(colorProp, "containerColor property must be decoded as JsonObject")
        val token = (colorProp["value"] as? JsonPrimitive)?.content
        assertEquals("primary", token)

        var lightColor: Color? = null
        var darkColor: Color? = null

        composeOnce {
            MaterialTheme(colors = lightColors()) {
                lightColor = token?.let { resolveDsColor(it) }
                assertEquals(MaterialTheme.colors.primary, lightColor)
            }
        }

        composeOnce {
            MaterialTheme(colors = darkColors()) {
                darkColor = token?.let { resolveDsColor(it) }
                assertEquals(MaterialTheme.colors.primary, darkColor)
            }
        }

        assertNotNull(lightColor)
        assertNotNull(darkColor)
    }

    @Test
    fun testWireM2TextWithH1DecodesAndRenders() {
        val state =
            SurfaceState(
                surfaceId = "surf_text",
                catalogId = ComposeMaterialRenderer.catalogId,
                allowFallbackToFirstComponentAsRoot = true,
            )
        val textJson = buildJsonObject {
            put("id", "text_1")
            put("component", "M2Text")
            put("text", "Heading 1 Text")
            put(
                "style",
                buildJsonObject {
                    put("type", "typography")
                    put("value", "h1")
                },
            )
        }
        state.apply(
            CreateSurface(
                "surf_text",
                ComposeMaterialRenderer.catalogId,
                components = listOf(textJson),
            )
        )

        val node = state.components["text_1"]
        assertNotNull(node, "text_1 component node must be present in surface state")
        val textValue = (node["text"] as? JsonPrimitive)?.content
        assertEquals("Heading 1 Text", textValue)
        val styleProp = node["style"] as? JsonObject
        assertNotNull(styleProp, "style property must be decoded as JsonObject")
        val token = (styleProp["value"] as? JsonPrimitive)?.content
        assertEquals("h1", token)

        composeOnce {
            MaterialTheme {
                val resolvedStyle = token?.let { resolveDsTypography(it) }
                assertEquals(MaterialTheme.typography.h1, resolvedStyle)
            }
        }
    }
}
