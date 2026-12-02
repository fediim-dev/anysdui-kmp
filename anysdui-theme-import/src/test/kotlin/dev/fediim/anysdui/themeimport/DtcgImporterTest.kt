package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeThemeSpec
import dev.fediim.anysdui.validation.encodeThemeSpec
import dev.fediim.anysdui.validation.validateThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

class DtcgImporterTest {

    private fun resource(name: String): JsonElement =
        Json.parseToJsonElement(assertNotNull(javaClass.getResource(name)).readText())

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun importFixtures(mapping: JsonElement? = null): ThemeImportResult =
        DtcgImporter.import(
            resource("/dtcg/light.tokens.json"),
            resource("/dtcg/dark.tokens.json"),
            mapping,
        )

    /** Follows `ref`s in [section] of the decoded [theme] to a literal entry, at most 8 hops. */
    private fun <T> resolveRef(section: Map<String, T>, name: String, refOf: (T) -> String?): T {
        var current = assertNotNull(section[name], "token $name")
        repeat(8) {
            val ref = refOf(current) ?: return current
            current = assertNotNull(section[ref], "ref target $ref")
        }
        error("alias chain from $name exceeds 8 hops")
    }

    @Test
    fun lightDarkPairRoundTripsValidatesAndAliasesResolve() {
        val result = importFixtures()
        assertTrue(result.ok, "errors: ${result.errors}")

        val encoded = encodeThemeSpec(result.theme)
        assertTrue(validateThemeSpec(encoded, "test", "").isEmpty())
        val decoded: ThemeSpec = decodeThemeSpec(encoded).getOrThrow()

        // Colour aliases stay refs (same target in both modes) and resolve to the target's light
        // and dark values.
        assertEquals(ColorToken(ref = "color-primary"), decoded.colors["color-accent"])
        assertEquals(ColorToken(ref = "color-brand-blue"), decoded.colors["color-primary"])
        val accent = resolveRef(decoded.colors, "color-accent") { it.ref }
        assertEquals("#2273F7", accent.light)
        assertEquals("#80B3FF", accent.dark)

        // Typography and shape aliases resolve to their targets.
        val paragraph = resolveRef(decoded.typography, "typography-paragraph") { it.ref }
        assertEquals(decoded.typography["typography-body"], paragraph)
        assertEquals("radius-small", decoded.shapes["radius-card"]?.ref)
        assertEquals(4f, resolveRef(decoded.shapes, "radius-card") { it.ref }.all)
    }

    @Test
    fun convertsColorsToThemeHex() {
        val colors = importFixtures().theme.colors
        assertEquals(ColorToken(light = "#E6000000", dark = "#E6FFFFFF"), colors["color-brand-ink"])
        // Light is a literal (srgb, "none" as 0), dark an alias: modes disagree, so both are
        // resolved to values.
        assertEquals(ColorToken(light = "#FFFF00", dark = "#E6FFFFFF"), colors["color-onPrimary"])
    }

    @Test
    fun convertsTypographyUnitsWeightsAndFamilies() {
        val result = importFixtures()
        val body = assertNotNull(result.theme.typography["typography-body"])
        assertEquals(16f, body.fontSize, "1rem = 16")
        assertEquals(700, body.fontWeight, "named weight 'bold'")
        assertEquals(24f, body.lineHeight, "lineHeight is a multiplier of fontSize")
        assertEquals(0.5f, body.letterSpacing)
        assertEquals(
            "font-family-body",
            body.fontFamily,
            "alias to a mapped fontFamily token uses its key",
        )
        assertEquals(
            "sans-serif",
            result.theme.fontFamilies["font-family-body"],
            "first generic in the family list",
        )

        // A named family without a generic fallback is dropped from the typography token, which is
        // kept.
        val display = assertNotNull(result.theme.typography["typography-display"])
        assertNull(display.fontFamily)
        assertEquals(32f, display.fontSize)
        assertEquals(40f, display.lineHeight)
        assertTrue(
            result.warnings.any { it.startsWith("typography.display: fontFamily dropped") },
            "${result.warnings}",
        )
    }

    @Test
    fun routesDimensionsByGroupAndReportsUnmappedKinds() {
        val result = importFixtures()
        assertEquals(4f, result.theme.shapes["radius-small"]?.all)
        assertEquals(16f, result.theme.spacing["space-md"]?.value)
        assertEquals(3f, result.theme.elevation["elevation-raised"]?.value)
        assertEquals(
            16f,
            result.theme.spacing["font-size-body"]?.value,
            "a dimension outside a known group is spacing",
        )

        val unmapped = result.unmapped.associate { it.path to it.reason }
        assertTrue("shadow.card" in unmapped, "shadow is not an elevation")
        assertTrue("opacity.disabled" in unmapped, "number has no ThemeSpec kind")
        assertTrue("font.weight.bold" in unmapped, "fontWeight is used only through typography")
        assertTrue(unmapped["font.family.brand"]!!.contains("no generic fallback"))
        assertTrue(result.ok, "unmapped tokens never fail the import")
    }

    @Test
    fun differingNonColorDarkValueIsDroppedWithWarning() {
        val result = importFixtures()
        assertEquals(16f, result.theme.spacing["space-md"]?.value, "the light value wins")
        assertTrue(
            result.warnings.any { it.startsWith("space.md: dark value differs") },
            "${result.warnings}",
        )
    }

    @Test
    fun mappingFileOverridesNamesAndKeepsRefs() {
        val result = importFixtures(resource("/dtcg/mapping.json"))
        assertTrue(result.ok, "errors: ${result.errors}")
        assertEquals(ColorToken(ref = "brandBlue"), result.theme.colors["primary"])
        assertEquals(ColorToken(ref = "primary"), result.theme.colors["color-accent"])
        assertEquals(
            ColorToken(light = "#2273F7", dark = "#80B3FF"),
            result.theme.colors["brandBlue"],
        )
        assertEquals(16f, result.theme.spacing["md"]?.value)
    }

    @Test
    fun mappingToAnIncompatibleSectionIsAnError() {
        val result =
            DtcgImporter.import(
                json(
                    """{"c": {"${'$'}type": "color", "${'$'}value": {"colorSpace": "srgb", "components": [0, 0, 0]}}}"""
                ),
                mapping = json("""{"c": "spacing.c", "nothing.here": "colors.x"}"""),
            )
        assertTrue(
            result.errors.any { it.contains("incompatible with \$type 'color'") },
            "${result.errors}",
        )
        assertTrue(
            result.warnings.any { it.contains("'nothing.here' matches no token") },
            "${result.warnings}",
        )
    }

    @Test
    fun missingDarkDocumentStillKeepsColorRefs() {
        val result = DtcgImporter.import(resource("/dtcg/light.tokens.json"))
        assertTrue(result.ok, "errors: ${result.errors}")
        assertEquals(ColorToken(ref = "color-brand-blue"), result.theme.colors["color-primary"])
        assertEquals(ColorToken(light = "#2273F7"), result.theme.colors["color-brand-blue"])
    }

    @Test
    fun typeComesFromTheAliasTargetBeforeTheGroup() {
        val result =
            DtcgImporter.import(
                json(
                    """
                {
                  "base": {"${'$'}type": "color", "red": {"${'$'}value": {"colorSpace": "srgb", "components": [1, 0, 0]}}},
                  "misc": {"${'$'}type": "dimension", "danger": {"${'$'}value": "{base.red}"}}
                }
                """
                )
            )
        assertEquals(ColorToken(ref = "base-red"), result.theme.colors["misc-danger"])
        assertTrue(result.theme.spacing.isEmpty())
    }

    @Test
    fun aliasCycleIsAnErrorOnEveryMember() {
        val result =
            DtcgImporter.import(
                json(
                    """
                {"c": {"${'$'}type": "color",
                  "a": {"${'$'}value": "{c.b}"},
                  "b": {"${'$'}value": "{c.a}"},
                  "missing": {"${'$'}value": "{c.nowhere}"}}}
                """
                )
            )
        assertTrue(result.errors.contains("light: c.a: alias cycle"), "${result.errors}")
        assertTrue(result.errors.contains("light: c.b: alias cycle"), "${result.errors}")
        assertTrue(
            result.errors.any { it.contains("c.missing: alias target 'c.nowhere' does not exist") }
        )
        assertTrue(result.theme.colors.isEmpty())
    }

    @Test
    fun legacyStringsConvertWithWarningsAndUnsupportedFormsAreReported() {
        val result =
            DtcgImporter.import(
                json(
                    """
                {
                  "legacy": {"${'$'}type": "color", "red": {"${'$'}value": "#FF000080"}, "short": {"${'$'}value": "#0F0"}},
                  "gap": {"${'$'}type": "dimension", "${'$'}value": "8px"},
                  "wide": {"${'$'}type": "color", "p3": {"${'$'}value": {"colorSpace": "oklch", "components": [0.7, 0.1, 30]}}},
                  "ext": {"${'$'}extends": "{legacy}"}
                }
                """
                )
            )
        assertEquals(
            ColorToken(light = "#80FF0000"),
            result.theme.colors["legacy-red"],
            "#RRGGBBAA reordered alpha-first",
        )
        assertEquals(ColorToken(light = "#00FF00"), result.theme.colors["legacy-short"])
        assertEquals(8f, result.theme.spacing["gap"]?.value)
        assertTrue(
            result.warnings.count { it.contains("legacy string") } >= 3,
            "${result.warnings}",
        )
        assertTrue(result.unmapped.any { it.path == "wide.p3" && it.reason.contains("oklch") })
        assertTrue(
            result.errors.any { it.contains("\$extends is not supported") },
            "${result.errors}",
        )
    }

    @Test
    fun overLongNamesAreUnmappedAndCollisionsNameBothSources() {
        val long = "a".repeat(70)
        val result =
            DtcgImporter.import(
                json(
                    """
                {"color": {"${'$'}type": "color",
                  "$long": {"${'$'}value": "#000000"},
                  "brand-primary": {"${'$'}value": "#111111"},
                  "brand": {"primary": {"${'$'}value": "#222222"}}}}
                """
                )
            )
        assertTrue(
            result.unmapped.any { it.path == "color.$long" && it.reason.contains("--mapping") }
        )
        assertTrue(
            result.errors.any {
                it.startsWith("color.brand.primary:") &&
                    it.contains("already taken by 'color.brand-primary'")
            },
            "${result.errors}",
        )
        assertEquals(
            ColorToken(light = "#111111"),
            result.theme.colors["color-brand-primary"],
            "the first claimant wins",
        )
    }

    @Test
    fun hexWithAlphaBecomesAlphaFirst() {
        val result =
            DtcgImporter.import(
                json(
                    """{"c": {"${'$'}type": "color", "${'$'}value": {"colorSpace": "srgb", "components": [0.07, 0.13, 0.2], "alpha": 0.5, "hex": "#112233"}}}"""
                )
            )
        assertEquals(ColorToken(light = "#80112233"), result.theme.colors["c"])
    }

    @Test
    fun mappingMovesADimensionToAnotherSection() {
        val result = importFixtures(json("""{"space.md": "shapes.md"}"""))
        assertTrue(result.ok, "errors: ${result.errors}")
        assertEquals(16f, result.theme.shapes["md"]?.all)
        assertNull(result.theme.spacing["md"])
        assertNull(result.theme.spacing["space-md"])
    }

    @Test
    fun wholeTokenJsonPointerRefIsAnAlias() {
        val result =
            DtcgImporter.import(
                json(
                    """
                {"color": {"${'$'}type": "color",
                  "a/b": {"${'$'}value": "#112233"},
                  "ref": {"${'$'}ref": "#/color/a~1b/${'$'}value"},
                  "part": {"${'$'}ref": "#/color/a~1b/${'$'}value/components/0"}}}
                """
                )
            )
        assertEquals(ColorToken(ref = "color-a_b"), result.theme.colors["color-ref"])
        assertTrue(result.unmapped.any { it.path == "light: color.part" }, "${result.unmapped}")
    }

    @Test
    fun valuesBeyondFloatRangeAreNeverEmitted() {
        val result =
            DtcgImporter.import(
                json(
                    """
                {
                  "space": {"${'$'}type": "dimension", "huge": {"${'$'}value": {"value": 1e39, "unit": "px"}}},
                  "type": {"${'$'}type": "typography", "big": {"${'$'}value": {
                    "fontFamily": "serif", "fontSize": {"value": 3e38, "unit": "px"}, "fontWeight": 400,
                    "letterSpacing": {"value": 0, "unit": "px"}, "lineHeight": 10}}}
                }
                """
                )
            )
        assertTrue(
            result.unmapped.any { it.path == "space.huge" && it.reason.contains("out of range") },
            "${result.unmapped}",
        )
        val big = assertNotNull(result.theme.typography["type-big"])
        assertNull(big.lineHeight)
        assertTrue(
            result.warnings.any { it.contains("lineHeight dropped: out of range") },
            "${result.warnings}",
        )
        assertTrue(result.ok, "errors: ${result.errors}")
    }

    @Test
    fun tokenThatAlsoHasChildrenIsAnError() {
        val result =
            DtcgImporter.import(
                json(
                    """{"c": {"${'$'}type": "color", "${'$'}value": "#000000", "child": {"${'$'}value": "#FFFFFF"}}}"""
                )
            )
        assertTrue(
            result.errors.any {
                it.contains("light: c: a token must not also contain child tokens")
            },
            "${result.errors}",
        )
    }
}
