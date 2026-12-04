package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.encodeThemeSpec
import dev.fediim.anysdui.validation.validateThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

class AgenuiImporterTest {

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun importFixture() =
        AgenuiImporter.import(
            Json.parseToJsonElement(
                assertNotNull(javaClass.getResource("/agenui/design-tokens.json")).readText()
            )
        )

    @Test
    fun fixtureImportsToAThemeSpecThatValidates() {
        val result = importFixture()
        assertTrue(result.ok, "errors: ${result.errors}")
        assertTrue(validateThemeSpec(encodeThemeSpec(result.theme), "test", "").isEmpty())
        assertEquals(
            listOf("Color_Text_Body", "Color_White_E6_", "primary_main", "Color_Short"),
            result.theme.colors.keys.toList(),
        )
    }

    @Test
    fun reordersAlphaAndExpandsShortHex() {
        val colors = importFixture().theme.colors
        assertEquals(
            ColorToken(light = "#E6000000", dark = "#E6FFFFFF"),
            colors["Color_Text_Body"],
            "#RRGGBBAA to #AARRGGBB",
        )
        assertEquals(
            ColorToken(light = "#FFAA00", dark = "#8800AAFF"),
            colors["Color_Short"],
            "#RGB and #RGBA expand",
        )
        assertEquals(
            ColorToken(light = "#2273F7"),
            colors["primary_main"],
            "a light-only token keeps dark null",
        )
    }

    @Test
    fun sanitisesNamesSkipsEmptyTokensAndReportsOtherTypes() {
        val result = importFixture()
        assertTrue(
            result.warnings.any { it.startsWith("Color_White(E6): renamed to 'Color_White_E6_'") },
            "${result.warnings}",
        )
        assertTrue(
            result.unmapped.any { it.path == "spacing_md" && it.reason.contains("only colors") }
        )
        assertFalse(
            result.unmapped.any { it.path == "Color_Empty" },
            "empty tokens are skipped silently, as upstream does",
        )
        assertFalse("Color_Empty" in result.theme.colors)
    }

    @Test
    fun collisionAfterSanitisingIsAnErrorAndTheFirstWins() {
        val result =
            AgenuiImporter.import(
                json(
                    """{"designTokens": {"a.b": {"light": "#000000"}, "a_b": {"light": "#FFFFFF"}}}"""
                )
            )
        assertTrue(
            result.errors.any { it.startsWith("a_b:") && it.contains("already taken by 'a.b'") },
            "${result.errors}",
        )
        assertEquals(ColorToken(light = "#000000"), result.theme.colors["a_b"])
    }

    @Test
    fun nonHexAndNonStringValuesAreNotImported() {
        val result =
            AgenuiImporter.import(
                json(
                    """{"designTokens": {
                  "rgb": {"type": "color", "light": "rgb(0, 0, 0)"},
                  "numeric": {"type": "color", "light": 16777215, "dark": "#000000"}
                }}"""
                )
            )
        assertTrue(
            result.unmapped.any { it.path == "rgb" && it.reason.contains("not a hex color") }
        )
        assertEquals(
            ColorToken(dark = "#000000"),
            result.theme.colors["numeric"],
            "a non-string light is ignored",
        )
        assertTrue(result.ok)
    }

    @Test
    fun missingRootIsAnErrorAndMappingRenames() {
        assertFalse(AgenuiImporter.import(json("""{"tokens": {}}""")).ok)

        val mapped =
            AgenuiImporter.import(
                json("""{"designTokens": {"Color_Text_Body": {"light": "#000000"}}}"""),
                json("""{"Color_Text_Body": "colors.onSurface"}"""),
            )
        assertEquals(ColorToken(light = "#000000"), mapped.theme.colors["onSurface"])

        val wrongSection =
            AgenuiImporter.import(
                json("""{"designTokens": {"x": {"light": "#000000"}}}"""),
                json("""{"x": "spacing.x"}"""),
            )
        assertTrue(wrongSection.errors.any { it.contains("must be in colors") })
    }
}
