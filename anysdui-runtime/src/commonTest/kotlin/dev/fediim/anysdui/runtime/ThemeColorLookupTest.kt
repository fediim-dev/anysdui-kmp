package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #1163: [resolveThemeColorOrNull] and the mode a surface resolves colours in. The theme's colour
 * comes first for a colour token; a `#hex` never goes to the theme.
 */
class ThemeColorLookupTest {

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

    private val emptyIcon: ImageVector =
        ImageVector.Builder(
                name = "empty",
                defaultWidth = Dp(0f),
                defaultHeight = Dp(0f),
                viewportWidth = 0f,
                viewportHeight = 0f,
            )
            .build()

    /** A renderer that resolves its own tokens and records what its root component reads. */
    private class RecordingCatalog(private val tokens: Map<String, Color> = emptyMap()) :
        CatalogRenderer, ResourceResolver {
        override val catalogId = "urn:test:theme-colour"
        override val supportedComponentNames = setOf("Probe")
        val requested = mutableListOf<String>()
        val primaryAtRender = mutableListOf<Color?>()

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            primaryAtRender.add(resolveThemeColorOrNull("primary"))
        }

        @Composable
        override fun resolveColor(token: String): Color {
            requested.add(token)
            return tokens[token] ?: Color.Unspecified
        }

        @Composable override fun resolveTypography(token: String): TextStyle = TextStyle.Default

        @Composable
        override fun resolveIcon(token: String): ImageVector =
            ImageVector.Builder("e", Dp(0f), Dp(0f), 0f, 0f).build()
    }

    private val red = Color(0xFFFF0000)
    private val blue = Color(0xFF0000FF)

    private fun primaryTheme(mode: ThemeMode = ThemeMode.SYSTEM) =
        ThemeSpec(
            mode = mode,
            colors = mapOf("primary" to ColorToken(light = "#FFFF0000", dark = "#FF0000FF")),
        )

    private fun lookup(token: String, theme: ThemeSpec?, mode: ThemeMode): Color? {
        var result: Color? = null
        composeOnce {
            CompositionLocalProvider(LocalThemeSpec provides theme, LocalThemeMode provides mode) {
                result = resolveThemeColorOrNull(token)
            }
        }
        return result
    }

    @Test
    fun testNoThemeGivesNullWithoutReadingTheMode() {
        // SYSTEM would read the platform setting, which a headless composition cannot.
        assertNull(lookup("primary", theme = null, mode = ThemeMode.SYSTEM))
    }

    @Test
    fun testThemeColourFollowsTheMode() {
        assertEquals(red, lookup("primary", primaryTheme(), ThemeMode.LIGHT))
        assertEquals(blue, lookup("primary", primaryTheme(), ThemeMode.DARK))
    }

    @Test
    fun testAnAbsentTokenGivesNull() {
        assertNull(lookup("secondary", primaryTheme(), ThemeMode.LIGHT))
    }

    @Test
    fun testAHexLiteralIsNeverTakenFromTheTheme() {
        val theme = ThemeSpec(colors = mapOf("#FF00FF00" to ColorToken(light = "#FFFF0000")))
        assertNull(lookup("#FF00FF00", theme, ThemeMode.LIGHT))
    }

    private fun backgroundOpRequests(theme: ThemeSpec?): List<String> {
        val catalog = RecordingCatalog(mapOf("primary" to Color.Green))
        val state = SurfaceState("surf_bg", catalog.catalogId)
        state.apply(
            CreateSurface(
                "surf_bg",
                catalog.catalogId,
                components =
                    listOf(
                        Json.parseToJsonElement(
                            """
                            { "id": "root", "component": "Probe",
                              "modifier": [ { "type": "background", "color": { "type": "color", "value": "primary" } } ] }
                            """
                                .trimIndent()
                        ) as JsonObject
                    ),
            )
        )
        val scope = RenderScope(state, catalog, resolverFor(catalog))
        composeOnce {
            CompositionLocalProvider(
                LocalThemeSpec provides theme,
                LocalThemeMode provides ThemeMode.LIGHT,
            ) {
                scope.modifier(state.components["root"]!!, "modifier")
            }
        }
        return catalog.requested
    }

    @Test
    fun testBackgroundOpTakesTheThemeBeforeTheResolver() {
        assertEquals(emptyList(), backgroundOpRequests(primaryTheme()))
        assertEquals(listOf("primary"), backgroundOpRequests(theme = null))
    }

    /** The colour `Render` reads for `primary` in a surface of [themeMode] under [outer]. */
    private fun colourInSurface(
        themeMode: ThemeMode,
        outer: ThemeMode?,
        override: ThemeMode? = null,
    ): Color? {
        val catalog = RecordingCatalog()
        val state = SurfaceState("surf_mode", catalog.catalogId)
        state.apply(
            CreateSurface(
                "surf_mode",
                catalog.catalogId,
                components =
                    listOf(
                        Json.parseToJsonElement("""{ "id": "root", "component": "Probe" }""")
                            as JsonObject
                    ),
            )
        )
        state.updateTheme(primaryTheme(themeMode))
        override?.let(state::updateMode)
        composeOnce {
            if (outer == null) {
                SduiSurface(state = state, renderer = catalog)
            } else {
                CompositionLocalProvider(LocalThemeMode provides outer) {
                    SduiSurface(state = state, renderer = catalog)
                }
            }
        }
        return catalog.primaryAtRender.last()
    }

    @Test
    fun testASystemModeSurfaceTakesTheHostsMode() {
        assertEquals(blue, colourInSurface(ThemeMode.SYSTEM, outer = ThemeMode.DARK))
        assertEquals(red, colourInSurface(ThemeMode.SYSTEM, outer = ThemeMode.LIGHT))
    }

    @Test
    fun testAnExplicitSurfaceModeBeatsTheHostsMode() {
        assertEquals(red, colourInSurface(ThemeMode.LIGHT, outer = ThemeMode.DARK))
        assertEquals(
            red,
            colourInSurface(ThemeMode.SYSTEM, outer = ThemeMode.DARK, override = ThemeMode.LIGHT),
        )
    }

    @Test
    fun testCheckMessageColourFollowsTheHostsModeForASystemTheme() {
        val state = SurfaceState("surf_msg", "urn:test:theme-colour")
        state.updateTheme(
            ThemeSpec(
                mode = ThemeMode.SYSTEM,
                colors = mapOf("error" to ColorToken(light = "#FFFF0000", dark = "#FF0000FF")),
            )
        )
        val scope = RenderScope(state, RecordingCatalog())
        var color: Color? = null
        composeOnce {
            CompositionLocalProvider(LocalThemeMode provides ThemeMode.DARK) {
                color = scope.errorMessageColor()
            }
        }
        assertEquals(blue, color)
    }

    @Test
    fun testWarningMessageColourFollowsTheHostsModeForASystemTheme() {
        val state = SurfaceState("surf_warn", "urn:test:theme-colour")
        state.updateTheme(
            ThemeSpec(
                mode = ThemeMode.SYSTEM,
                colors = mapOf("warning" to ColorToken(light = "#FFFF0000", dark = "#FF0000FF")),
            )
        )
        val scope = RenderScope(state, RecordingCatalog())
        var color: Color? = null
        composeOnce {
            CompositionLocalProvider(LocalThemeMode provides ThemeMode.DARK) {
                color = scope.warningMessageColor()
            }
        }
        assertEquals(blue, color)
    }
}
