package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.material3.anysdui.generated.*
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
 * Validates Material 3 theme token resolution and dynamic theme switching (issue #214).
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
        var resolvedPrimaryContainer: Color? = null
        var resolvedSurface: Color? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                resolvedPrimary = resolveDsColor("primary")
                resolvedPrimaryContainer = resolveDsColor("primaryContainer")
                resolvedSurface = resolveDsColor("surface")

                assertEquals(MaterialTheme.colorScheme.primary, resolvedPrimary)
                assertEquals(MaterialTheme.colorScheme.primaryContainer, resolvedPrimaryContainer)
                assertEquals(MaterialTheme.colorScheme.surface, resolvedSurface)
            }
        }

        assertNotNull(resolvedPrimary)
        assertNotNull(resolvedPrimaryContainer)
        assertNotNull(resolvedSurface)
    }

    @Test
    fun testColorRoleTracksDynamicMaterialThemeSwitch() {
        var lightContainerColor: Color? = null
        var darkContainerColor: Color? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                lightContainerColor = resolveDsColor("primaryContainer")
            }
        }

        composeOnce {
            MaterialTheme(colorScheme = darkColorScheme()) {
                darkContainerColor = resolveDsColor("primaryContainer")
            }
        }

        assertNotNull(lightContainerColor)
        assertNotNull(darkContainerColor)
        // In standard M3, light primaryContainer and dark primaryContainer are distinct tones
        assertNotEquals(
            lightContainerColor,
            darkContainerColor,
            "primaryContainer must adapt dynamically when switching between light and dark schemes",
        )
    }

    @Test
    fun testTypographyScaleResolvesFromActiveMaterialTheme() {
        var resolvedTitleLarge: TextStyle? = null
        var resolvedBodyMedium: TextStyle? = null

        composeOnce {
            MaterialTheme {
                resolvedTitleLarge = resolveDsTypography("titleLarge")
                resolvedBodyMedium = resolveDsTypography("bodyMedium")

                assertEquals(MaterialTheme.typography.titleLarge, resolvedTitleLarge)
                assertEquals(MaterialTheme.typography.bodyMedium, resolvedBodyMedium)
            }
        }

        assertNotNull(resolvedTitleLarge)
        assertNotNull(resolvedBodyMedium)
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
    fun testM3CardWithPrimaryContainerRendersInThemeColorAndTracksTheme() {
        var lightCardContainer: Color? = null
        var darkCardContainer: Color? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                val color = resolveDsColor("primaryContainer")
                val cardColors = m3CardColors(color, Color.Unspecified)
                lightCardContainer = cardColors.containerColor
                assertEquals(MaterialTheme.colorScheme.primaryContainer, lightCardContainer)
            }
        }

        composeOnce {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val color = resolveDsColor("primaryContainer")
                val cardColors = m3CardColors(color, Color.Unspecified)
                darkCardContainer = cardColors.containerColor
                assertEquals(MaterialTheme.colorScheme.primaryContainer, darkCardContainer)
            }
        }

        assertNotNull(lightCardContainer)
        assertNotNull(darkCardContainer)
        assertNotEquals(lightCardContainer, darkCardContainer)
    }

    @Test
    fun testWireM3CardWithPrimaryContainerDecodesAndRenders() {
        val state =
            SurfaceState(
                surfaceId = "surf_card",
                catalogId = ComposeMaterial3Renderer.catalogId,
                allowFallbackToFirstComponentAsRoot = true,
            )
        val cardJson = buildJsonObject {
            put("id", "card_1")
            put("component", "M3Card")
            put(
                "containerColor",
                buildJsonObject {
                    put("type", "color")
                    put("value", "primaryContainer")
                },
            )
        }
        state.apply(
            CreateSurface(
                "surf_card",
                ComposeMaterial3Renderer.catalogId,
                components = listOf(cardJson),
            )
        )

        val node = state.components["card_1"]
        assertNotNull(node, "card_1 component node must be present in surface state")
        val colorProp = node["containerColor"] as? JsonObject
        assertNotNull(colorProp, "containerColor property must be decoded as JsonObject")
        val token = (colorProp["value"] as? JsonPrimitive)?.content
        assertEquals("primaryContainer", token)

        var lightColor: Color? = null
        var darkColor: Color? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                lightColor = token?.let { resolveDsColor(it) }
                assertEquals(MaterialTheme.colorScheme.primaryContainer, lightColor)
                val cardColors = m3CardColors(lightColor ?: Color.Unspecified, Color.Unspecified)
                assertEquals(MaterialTheme.colorScheme.primaryContainer, cardColors.containerColor)
            }
        }

        composeOnce {
            MaterialTheme(colorScheme = darkColorScheme()) {
                darkColor = token?.let { resolveDsColor(it) }
                assertEquals(MaterialTheme.colorScheme.primaryContainer, darkColor)
                val cardColors = m3CardColors(darkColor ?: Color.Unspecified, Color.Unspecified)
                assertEquals(MaterialTheme.colorScheme.primaryContainer, cardColors.containerColor)
            }
        }

        assertNotNull(lightColor)
        assertNotNull(darkColor)
        assertNotEquals(
            lightColor,
            darkColor,
            "Wire-decoded primaryContainer must adapt between light and dark themes",
        )
    }

    @Test
    fun testWireM3TextWithTitleLargeDecodesAndRenders() {
        val state =
            SurfaceState(
                surfaceId = "surf_text",
                catalogId = ComposeMaterial3Renderer.catalogId,
                allowFallbackToFirstComponentAsRoot = true,
            )
        val textJson = buildJsonObject {
            put("id", "text_1")
            put("component", "M3Text")
            put("text", "Title Scale Text")
            put(
                "style",
                buildJsonObject {
                    put("type", "typography")
                    put("value", "titleLarge")
                },
            )
        }
        state.apply(
            CreateSurface(
                "surf_text",
                ComposeMaterial3Renderer.catalogId,
                components = listOf(textJson),
            )
        )

        val node = state.components["text_1"]
        assertNotNull(node, "text_1 component node must be present in surface state")
        val textValue = (node["text"] as? JsonPrimitive)?.content
        assertEquals("Title Scale Text", textValue)
        val styleProp = node["style"] as? JsonObject
        assertNotNull(styleProp, "style property must be decoded as JsonObject")
        val token = (styleProp["value"] as? JsonPrimitive)?.content
        assertEquals("titleLarge", token)

        composeOnce {
            MaterialTheme {
                val resolvedStyle = token?.let { resolveDsTypography(it) }
                assertEquals(MaterialTheme.typography.titleLarge, resolvedStyle)
            }
        }
    }

    @Test
    fun testShapeScaleResolvesFromActiveMaterialTheme() {
        var resolvedExtraSmall: Shape? = null
        var resolvedSmall: Shape? = null
        var resolvedMedium: Shape? = null
        var resolvedLarge: Shape? = null
        var resolvedExtraLarge: Shape? = null

        composeOnce {
            MaterialTheme {
                resolvedExtraSmall = resolveDsShape("extraSmall")
                resolvedSmall = resolveDsShape("small")
                resolvedMedium = resolveDsShape("medium")
                resolvedLarge = resolveDsShape("large")
                resolvedExtraLarge = resolveDsShape("extraLarge")

                assertEquals(MaterialTheme.shapes.extraSmall, resolvedExtraSmall)
                assertEquals(MaterialTheme.shapes.small, resolvedSmall)
                assertEquals(MaterialTheme.shapes.medium, resolvedMedium)
                assertEquals(MaterialTheme.shapes.large, resolvedLarge)
                assertEquals(MaterialTheme.shapes.extraLarge, resolvedExtraLarge)
            }
        }

        assertNotNull(resolvedExtraSmall)
        assertNotNull(resolvedSmall)
        assertNotNull(resolvedMedium)
        assertNotNull(resolvedLarge)
        assertNotNull(resolvedExtraLarge)
    }

    @Test
    fun testShapeScaleTracksDynamicMaterialThemeSwitch() {
        var defaultMedium: Shape? = null
        var customMedium: Shape? = null

        val customShapes = Shapes(medium = RoundedCornerShape(24.dp))

        composeOnce {
            MaterialTheme {
                defaultMedium = resolveDsShape("medium")
                assertEquals(MaterialTheme.shapes.medium, defaultMedium)
            }
        }

        composeOnce {
            MaterialTheme(shapes = customShapes) {
                customMedium = resolveDsShape("medium")
                assertEquals(customShapes.medium, customMedium)
            }
        }

        assertNotNull(defaultMedium)
        assertNotNull(customMedium)
        assertNotEquals(
            defaultMedium,
            customMedium,
            "Shape token resolution must track dynamic MaterialTheme shape overrides",
        )
    }

    @Test
    fun testDisabledContainerTokensResolveFromActiveMaterialTheme() {
        var buttonDisabled: Color? = null
        var cardDisabled: Color? = null
        var textFieldDisabled: Color? = null
        var disabledContent: Color? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                buttonDisabled = resolveDsColor("buttonDisabledContainer")
                cardDisabled = resolveDsColor("cardDisabledContainer")
                textFieldDisabled = resolveDsColor("textFieldDisabledContainer")
                disabledContent = resolveDsColor("disabledContent")

                assertEquals(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    buttonDisabled,
                )
                assertEquals(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                    cardDisabled,
                )
                assertEquals(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f),
                    textFieldDisabled,
                )
                assertEquals(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    disabledContent,
                )
            }
        }

        assertNotNull(buttonDisabled)
        assertNotNull(cardDisabled)
        assertNotNull(textFieldDisabled)
        assertNotNull(disabledContent)
    }

    @Test
    fun testDisabledCardRendersDisabledContainerColor() {
        var enabledColors: CardColors? = null
        var disabledColors: CardColors? = null
        var defaultColors: CardColors? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                defaultColors = CardDefaults.cardColors()
                enabledColors = m3CardColors(Color.Unspecified, Color.Unspecified, enabled = true)
                disabledColors = m3CardColors(Color.Unspecified, Color.Unspecified, enabled = false)

                val def = defaultColors!!
                val en = enabledColors!!
                val dis = disabledColors!!

                assertEquals(def.containerColor, en.containerColor)
                assertEquals(def.disabledContainerColor, dis.containerColor)
                assertEquals(def.disabledContentColor, dis.contentColor)
            }
        }

        val en = assertNotNull(enabledColors)
        val dis = assertNotNull(disabledColors)
        assertNotEquals(en.containerColor, dis.containerColor)
    }

    @Test
    fun testDisabledCardWithExplicitDisabledContainerToken() {
        var disabledColors: CardColors? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                val customDisabledColor = Color.Magenta
                val colors =
                    m3CardColors(
                        containerColor = Color.Unspecified,
                        contentColor = Color.Unspecified,
                        disabledContainerColor = customDisabledColor,
                        enabled = false,
                    )
                disabledColors = colors
                assertEquals(customDisabledColor, colors.containerColor)
            }
        }

        assertNotNull(disabledColors)
    }

    @Test
    fun testWireM3CardWithDisabledContainerDecodesAndRenders() {
        val state =
            SurfaceState(
                surfaceId = "surf_disabled_card",
                catalogId = ComposeMaterial3Renderer.catalogId,
                allowFallbackToFirstComponentAsRoot = true,
            )
        val cardJson = buildJsonObject {
            put("id", "card_disabled_1")
            put("component", "M3Card")
            put("enabled", false)
            put(
                "disabledContainerColor",
                buildJsonObject {
                    put("type", "color")
                    put("value", "cardDisabledContainer")
                },
            )
        }
        state.apply(
            CreateSurface(
                "surf_disabled_card",
                ComposeMaterial3Renderer.catalogId,
                components = listOf(cardJson),
            )
        )

        val node = state.components["card_disabled_1"]
        assertNotNull(node, "card_disabled_1 component node must be present in surface state")
        val colorProp = node["disabledContainerColor"] as? JsonObject
        assertNotNull(colorProp, "disabledContainerColor property must be decoded as JsonObject")
        val token = (colorProp["value"] as? JsonPrimitive)?.content
        assertEquals("cardDisabledContainer", token)

        var resolvedColor: Color? = null
        var cardColors: CardColors? = null

        composeOnce {
            MaterialTheme(colorScheme = lightColorScheme()) {
                resolvedColor = token?.let { resolveDsColor(it) }
                assertEquals(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                    resolvedColor,
                )
                val colors =
                    m3CardColors(
                        containerColor = Color.Unspecified,
                        contentColor = Color.Unspecified,
                        disabledContainerColor = resolvedColor ?: Color.Unspecified,
                        enabled = false,
                    )
                cardColors = colors
                assertEquals(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                    colors.containerColor,
                )
            }
        }

        assertNotNull(resolvedColor)
        assertNotNull(cardColors)
    }

    @Test
    fun testRendererResolveShapeDelegatesToDsShape() {
        var shape: Shape? = null
        composeOnce {
            MaterialTheme {
                shape = ComposeMaterial3Renderer.resolveShape("medium")
                assertEquals(MaterialTheme.shapes.medium, shape)
            }
        }
        assertNotNull(shape)
    }
}
