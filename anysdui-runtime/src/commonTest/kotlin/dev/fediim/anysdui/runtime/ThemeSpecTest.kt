package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.DimenToken
import dev.fediim.anysdui.validation.ElevationToken
import dev.fediim.anysdui.validation.ShapeToken
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.TypographyToken
import dev.fediim.anysdui.validation.validateThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ThemeSpecTest {

    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun `test resolveColor in light and dark mode with fallback`() {
        val theme =
            ThemeSpec(
                colors =
                    mapOf(
                        "primary" to ColorToken(light = "#FF6750A4", dark = "#FFD0BCFF"),
                        "onlyLight" to ColorToken(light = "#FF112233"),
                        "onlyDark" to ColorToken(dark = "#FF445566"),
                    )
            )

        // Light mode
        val primaryLight = theme.resolveColor("primary", isDark = false)
        assertNotNull(primaryLight)
        assertEquals(Color(0xFF6750A4), primaryLight)

        // Dark mode
        val primaryDark = theme.resolveColor("primary", isDark = true)
        assertNotNull(primaryDark)
        assertEquals(Color(0xFFD0BCFF), primaryDark)

        // Fallback dark -> light when dark is null
        val fallbackToLight = theme.resolveColor("onlyLight", isDark = true)
        assertNotNull(fallbackToLight)
        assertEquals(Color(0xFF112233), fallbackToLight)

        // Fallback light -> dark when light is null
        val fallbackToDark = theme.resolveColor("onlyDark", isDark = false)
        assertNotNull(fallbackToDark)
        assertEquals(Color(0xFF445566), fallbackToDark)

        // Missing token returns null
        assertNull(theme.resolveColor("nonExistent", isDark = false))
    }

    @Test
    fun `test token aliasing resolves across multiple hops up to 8`() {
        // Build an 8-hop alias chain: t0 -> t1 -> ... -> t6 -> base (7 hops)
        val colors = mutableMapOf<String, ColorToken>()
        colors["base"] = ColorToken(light = "#FFAABBCC")
        for (i in 0 until 7) {
            val from = "t$i"
            val to = if (i == 6) "base" else "t${i + 1}"
            colors[from] = ColorToken(ref = to)
        }
        val theme = ThemeSpec(colors = colors)

        val resolved = theme.resolveColor("t0", isDark = false)
        assertNotNull(resolved, "t0 should resolve via 7 hops to base")
        assertEquals(Color(0xFFAABBCC), resolved)
    }

    @Test
    fun `test token aliasing rejects cycles without throwing`() {
        val theme =
            ThemeSpec(
                colors =
                    mapOf(
                        "a" to ColorToken(ref = "b"),
                        "b" to ColorToken(ref = "c"),
                        "c" to ColorToken(ref = "a"),
                    )
            )

        assertNull(theme.resolveColor("a", isDark = false))
        assertNull(theme.resolveColor("b", isDark = false))
    }

    @Test
    fun `test resolveShape tokens`() {
        val theme =
            ThemeSpec(
                shapes =
                    mapOf(
                        "sm" to ShapeToken(all = 4f),
                        "card" to
                            ShapeToken(
                                topStart = 8f,
                                topEnd = 8f,
                                bottomStart = 0f,
                                bottomEnd = 0f,
                            ),
                        "alias" to ShapeToken(ref = "sm"),
                    )
            )

        assertNotNull(theme.resolveShape("sm"))
        assertNotNull(theme.resolveShape("card"))
        assertNotNull(theme.resolveShape("alias"))
        assertNull(theme.resolveShape("missing"))
    }

    @Test
    fun `test resolveDimen and resolveElevation tokens`() {
        val theme =
            ThemeSpec(
                spacing =
                    mapOf(
                        "sm" to DimenToken(value = 8f),
                        "alias" to DimenToken(ref = "sm"),
                    ),
                elevation =
                    mapOf(
                        "card" to ElevationToken(value = 4f),
                        "aliasElev" to ElevationToken(ref = "card"),
                    ),
            )

        assertEquals(8.dp, theme.resolveDimen("sm"))
        assertEquals(8.dp, theme.resolveDimen("alias"))
        assertNull(theme.resolveDimen("missing"))

        assertEquals(4.dp, theme.resolveElevation("card"))
        assertEquals(4.dp, theme.resolveElevation("aliasElev"))
        assertNull(theme.resolveElevation("missing"))
    }

    @Test
    fun `test resolveTypography with fontFamilies mapping`() {
        val theme =
            ThemeSpec(
                fontFamilies = mapOf("brandSans" to "SansSerif"),
                typography =
                    mapOf(
                        "h1" to
                            TypographyToken(
                                fontFamily = "brandSans",
                                fontSize = 28f,
                                fontWeight = 700,
                            ),
                        "h1Alias" to TypographyToken(ref = "h1"),
                    ),
            )

        val h1 = theme.resolveTypography("h1")
        assertNotNull(h1)
        assertEquals(28f, h1.fontSize.value)

        val h1Alias = theme.resolveTypography("h1Alias")
        assertNotNull(h1Alias)
        assertEquals(28f, h1Alias.fontSize.value)
    }

    @Test
    fun `test mergeWith under ThemePolicy MERGE`() {
        val hostTheme =
            ThemeSpec(
                colors =
                    mapOf(
                        "primary" to ColorToken(light = "#FF0000FF"),
                        "surface" to ColorToken(light = "#FFFFFFFF"),
                    ),
                spacing =
                    mapOf(
                        "sm" to DimenToken(value = 4f),
                        "md" to DimenToken(value = 8f),
                    ),
            )

        val agentTheme =
            ThemeSpec(
                colors =
                    mapOf(
                        "primary" to ColorToken(light = "#FF123456"),
                        "accent" to ColorToken(light = "#FFAA0000"),
                    ),
                spacing = mapOf("sm" to DimenToken(value = 6f)),
            )

        val merged = hostTheme.mergeWith(agentTheme)

        // Agent overrides host primary
        assertEquals(Color(0xFF123456), merged.resolveColor("primary", isDark = false))
        // Host surface is preserved
        assertEquals(Color(0xFFFFFFFF), merged.resolveColor("surface", isDark = false))
        // Agent accent is added
        assertEquals(Color(0xFFAA0000), merged.resolveColor("accent", isDark = false))
        // Agent overrides sm spacing
        assertEquals(6.dp, merged.resolveDimen("sm"))
        // Host md spacing is preserved
        assertEquals(8.dp, merged.resolveDimen("md"))
    }
}

/**
 * #427: what `validateThemeSpec` returns for a hostile theme is bounded in count and in echoed
 * text.
 */
class ThemeSpecErrorBoundsTest {

    private fun refTo(name: String) = buildJsonObject { put("ref", name) }

    private fun textOf(errors: List<A2uiError.Validation>): Int = errors.sumOf {
        it.message.length + (it.path?.length ?: 0)
    }

    @Test
    fun aLongNameOnACycleReachedFromManyTokensGivesBoundedErrorText() {
        val long = "N".repeat(20_000)
        val theme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("x", refTo(long))
                    put("y", refTo(long))
                    put(long, refTo("x"))
                    // 300 tokens whose chain is token → y → long → x → long.
                    repeat(300) { put(it.toString(36).padStart(2, '0'), refTo("y")) }
                },
            )
        }
        assertTrue(
            theme.toString().length <= SurfaceHost.DEFAULT_MAX_THEME_CHARS,
            "the theme is within the size cap",
        )

        val errors = validateThemeSpec(theme, "s1")

        assertTrue(errors.isNotEmpty())
        assertTrue(textOf(errors) < 65_536, "error text is ${textOf(errors)} characters")
        // The token with the invalid name is in no chain, so there is no cycle left to report.
        assertTrue(
            errors.none { "Circular alias" in it.message },
            errors.map { it.message.take(80) }.toString(),
        )
        assertTrue(errors.any { "Invalid token name" in it.message })
    }
}
