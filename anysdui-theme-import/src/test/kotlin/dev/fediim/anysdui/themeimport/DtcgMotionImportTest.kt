package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEasingToken
import dev.fediim.anysdui.validation.MotionTransition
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

class DtcgMotionImportTest {

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun import(light: String, dark: String? = null, mapping: String? = null) =
        DtcgImporter.import(json(light), dark?.let(::json), mapping?.let(::json))

    /** A one-token document: `{"d": {"x": {"$type": [type], "$value": [value]}}}`. */
    private fun single(type: String, value: String): String =
        """{"d": {"x": {"${'$'}type": "$type", "${'$'}value": $value}}}"""

    private fun durationOf(value: String): ThemeImportResult = import(single("duration", value))

    private fun easingOf(value: String): ThemeImportResult = import(single("cubicBezier", value))

    private fun ThemeImportResult.unmappedPaths() = unmapped.map { it.path }

    @Test
    fun durationUnits() {
        assertEquals(
            200,
            durationOf("""{"value": 200, "unit": "ms"}""")
                .theme
                .motion
                ?.durations
                ?.get("d-x")
                ?.millis,
        )
        assertEquals(
            250,
            durationOf("""{"value": 0.25, "unit": "s"}""")
                .theme
                .motion
                ?.durations
                ?.get("d-x")
                ?.millis,
        )
    }

    @Test
    fun legacyDurationStringWarns() {
        val result = durationOf("\"150ms\"")
        assertEquals(150, result.theme.motion?.durations?.get("d-x")?.millis)
        assertTrue(result.warnings.any { "legacy" in it }, "warnings: ${result.warnings}")
    }

    @Test
    fun badDurationsAreUnmapped() {
        for (bad in
            listOf("""{"value": 1, "unit": "min"}""", """{"value": "200", "unit": "ms"}""")) {
            val result = durationOf(bad)
            assertEquals(listOf("d.x"), result.unmappedPaths(), bad)
            assertNull(result.theme.motion, bad)
        }
    }

    @Test
    fun fractionalMillisRoundWithWarning() {
        val result = durationOf("""{"value": 100.4, "unit": "ms"}""")
        assertEquals(100, result.theme.motion?.durations?.get("d-x")?.millis)
        assertTrue(result.warnings.any { "rounded" in it }, "warnings: ${result.warnings}")
    }

    @Test
    fun secondsConvertWithoutFloatingPointNoise() {
        val result = durationOf("""{"value": 0.123, "unit": "s"}""")
        assertEquals(123, result.theme.motion?.durations?.get("d-x")?.millis)
        assertTrue(result.warnings.isEmpty(), "warnings: ${result.warnings}")
    }

    @Test
    fun cubicBezierKeptWithinBounds() {
        assertEquals(
            listOf(0.2f, 0f, 0f, 1f),
            easingOf("[0.2, 0, 0, 1]").theme.motion?.easings?.get("d-x")?.cubic,
        )
        val overshoot = easingOf("[0.3, 1.2, 0.7, -0.3]")
        assertEquals(
            listOf(0.3f, 1.2f, 0.7f, -0.3f),
            overshoot.theme.motion?.easings?.get("d-x")?.cubic,
        )
        assertTrue(overshoot.warnings.isEmpty(), "warnings: ${overshoot.warnings}")
    }

    @Test
    fun badCubicBeziersAreUnmapped() {
        for (bad in listOf("[0.2, 0, 1]", """[0.2, "0", 0, 1]""")) {
            val result = easingOf(bad)
            assertEquals(listOf("d.x"), result.unmappedPaths(), bad)
            assertNull(result.theme.motion, bad)
        }
    }

    private fun transition(fields: String, type: String = "transition") =
        """{"${'$'}type": "$type", "${'$'}value": {$fields}}"""

    private val literalFields =
        """"duration": {"value": 200, "unit": "ms"}, "delay": {"value": 0, "unit": "ms"}, "timingFunction": [0.5, 0, 1, 1]"""

    @Test
    fun defaultTransitionSynthesizesItsTokens() {
        val result =
            import("""{"motion": {"transition": {"default": ${transition(literalFields)}}}}""")
        assertTrue(result.ok, "errors: ${result.errors}")
        val motion = assertNotNull(result.theme.motion)
        assertEquals(
            MotionTransition("default-duration", "default-easing"),
            motion.defaultTransition,
        )
        assertEquals(MotionDurationToken(millis = 200), motion.durations["default-duration"])
        assertEquals(
            MotionEasingToken(cubic = listOf(0.5f, 0f, 1f, 1f)),
            motion.easings["default-easing"],
        )
        assertTrue(result.warnings.none { "delay" in it }, "warnings: ${result.warnings}")
    }

    @Test
    fun mappedTransitionNamesAliasedTokens() {
        val light =
            """
            {"motion": {
              "duration": {"short": {"${'$'}type": "duration", "${'$'}value": {"value": 100, "unit": "ms"}}},
              "easing": {"standard": {"${'$'}type": "cubicBezier", "${'$'}value": [0.2, 0, 0, 1]}},
              "transition": {
                "button": ${transition(""""duration": "{motion.duration.short}", "timingFunction": "{motion.easing.standard}"""")},
                "hover": ${transition(literalFields)}
              }
            }}
            """
        val result =
            import(light, mapping = """{"motion.transition.button": "transitions.DsButton"}""")
        assertTrue(result.ok, "errors: ${result.errors}")
        val motion = assertNotNull(result.theme.motion)
        assertEquals(
            MotionTransition("motion-duration-short", "motion-easing-standard"),
            motion.components["DsButton"]?.transition,
        )
        assertEquals(setOf("motion-duration-short"), motion.durations.keys)
        val hover = result.unmapped.single { it.path == "motion.transition.hover" }
        assertTrue("--mapping" in hover.reason, hover.reason)
        // The button transition has no delay: absent counts as 0, with no warning (L5).
        assertTrue(result.warnings.none { "delay" in it }, result.warnings.toString())
    }

    @Test
    fun delayOverZeroWarns() {
        val fields =
            literalFields.replace(""""delay": {"value": 0,""", """"delay": {"value": 50,""")
        val result = import("""{"motion": {"transition": {"default": ${transition(fields)}}}}""")
        assertTrue(result.warnings.any { "delay" in it && "motion.transition.default" in it })
        assertNotNull(result.theme.motion?.defaultTransition)
    }

    @Test
    fun negativeDelayWarnsWithItsRawValue() {
        val fields =
            literalFields.replace(""""delay": {"value": 0,""", """"delay": {"value": -50,""")
        val result = import("""{"motion": {"transition": {"default": ${transition(fields)}}}}""")
        assertTrue(result.warnings.any { "delay" in it && "-50" in it }, result.warnings.toString())
    }

    @Test
    fun aHugeExponentIsClampedWithoutExpandingIt() {
        val result = durationOf("""{"value": 1e999999999, "unit": "ms"}""")
        assertTrue(result.ok, "errors: ${result.errors}")
        assertEquals(1000, result.theme.motion?.durations?.values?.single()?.millis)
    }

    @Test
    fun aTinyExponentRoundsToZeroWithoutExpandingIt() {
        val result = durationOf("""{"value": 1e-999999999, "unit": "ms"}""")
        assertTrue(result.ok, "errors: ${result.errors}")
        assertEquals(0, result.theme.motion?.durations?.values?.single()?.millis)
    }

    @Test
    fun missingTimingFunctionIsUnmapped() {
        val result =
            import(
                """{"motion": {"transition": {"default": ${transition(""""duration": {"value": 200, "unit": "ms"}""")}}}}"""
            )
        assertEquals(listOf("motion.transition.default"), result.unmappedPaths())
        assertNull(result.theme.motion)
    }

    @Test
    fun sameTransitionInDarkRegistersOnceWithoutCollision() {
        val doc = """{"motion": {"transition": {"default": ${transition(literalFields)}}}}"""
        val result = import(doc, dark = doc)
        assertTrue(result.ok, "errors: ${result.errors}")
        val motion = assertNotNull(result.theme.motion)
        assertEquals(setOf("default-duration"), motion.durations.keys)
        assertEquals(setOf("default-easing"), motion.easings.keys)
        assertTrue(result.warnings.none { "differs" in it }, "warnings: ${result.warnings}")
    }

    @Test
    fun aliasesBecomeRefs() {
        val light =
            """
            {"m": {
              "short": {"${'$'}type": "duration", "${'$'}value": {"value": 100, "unit": "ms"}},
              "quick": {"${'$'}type": "duration", "${'$'}value": "{m.short}"},
              "std": {"${'$'}type": "cubicBezier", "${'$'}value": [0.2, 0, 0, 1]},
              "curve": {"${'$'}type": "cubicBezier", "${'$'}value": "{m.std}"}
            }}
            """
        val motion = assertNotNull(import(light).theme.motion)
        assertEquals(MotionDurationToken(ref = "m-short"), motion.durations["m-quick"])
        assertEquals(MotionEasingToken(ref = "m-std"), motion.easings["m-curve"])
    }

    @Test
    fun transitionAliasingAnotherTransitionIsInlined() {
        val light =
            """
            {"a": {"default": ${transition(literalFields)}},
             "b": {"base": {"${'$'}type": "transition", "${'$'}value": "{a.default}"}}}
            """
        val result = import(light, mapping = """{"b.base": "transitions.DsX"}""")
        assertTrue(result.ok, "errors: ${result.errors}")
        val motion = assertNotNull(result.theme.motion)
        assertEquals(
            MotionTransition("DsX-duration", "DsX-easing"),
            motion.components["DsX"]?.transition,
        )
        assertEquals(200, motion.durations["DsX-duration"]?.millis)
        assertEquals(
            MotionTransition("default-duration", "default-easing"),
            motion.defaultTransition,
        )
    }

    @Test
    fun transitionFieldAliasingABadDurationIsUnmapped() {
        val light =
            """
            {"d": {"bad": {"${'$'}type": "duration", "${'$'}value": {"value": 5, "unit": "min"}}},
             "t": {"default": ${transition(""""duration": "{d.bad}", "timingFunction": [0.5, 0, 1, 1]""")}}}
            """
        val result = import(light)
        assertEquals(setOf("d.bad", "t.default"), result.unmappedPaths().toSet())
        assertNull(result.theme.motion)
    }

    @Test
    fun outOfBoundsValuesAreClampedWithAWarning() {
        val light =
            """
            {"m": {
              "long": {"${'$'}type": "duration", "${'$'}value": {"value": 1500, "unit": "ms"}},
              "neg": {"${'$'}type": "duration", "${'$'}value": {"value": -10, "unit": "ms"}},
              "wild": {"${'$'}type": "cubicBezier", "${'$'}value": [1.2, 2.0, -0.1, 1]}
            }}
            """
        val result = import(light)
        assertTrue(result.ok, "errors: ${result.errors}")
        val motion = assertNotNull(result.theme.motion)
        assertEquals(1000, motion.durations["m-long"]?.millis)
        assertEquals(0, motion.durations["m-neg"]?.millis)
        assertEquals(listOf(1f, 1.5f, 0f, 1f), motion.easings["m-wild"]?.cubic)
        for ((path, raw) in listOf("m.long" to "1500", "m.neg" to "-10", "m.wild" to "1.2")) {
            assertTrue(
                result.warnings.any { path in it && raw in it && "clamped" in it },
                "$path: ${result.warnings}",
            )
        }
    }

    @Test
    fun outOfBoundsLiteralInATransitionIsClampedAndNamesThePath() {
        val fields = literalFields.replace("200", "1500")
        val result = import("""{"motion": {"transition": {"default": ${transition(fields)}}}}""")
        assertTrue(result.ok, "errors: ${result.errors}")
        assertEquals(1000, result.theme.motion?.durations?.get("default-duration")?.millis)
        assertTrue(
            result.warnings.any { "motion.transition.default" in it && "clamped" in it },
            "warnings: ${result.warnings}",
        )
    }

    @Test
    fun importedMotionValidatesAndRoundTrips() {
        val light =
            """
            {"m": {
              "short": {"${'$'}type": "duration", "${'$'}value": {"value": 100, "unit": "ms"}},
              "quick": {"${'$'}type": "duration", "${'$'}value": "{m.short}"},
              "std": {"${'$'}type": "cubicBezier", "${'$'}value": [0.2, 0, 0, 1]},
              "curve": {"${'$'}type": "cubicBezier", "${'$'}value": "{m.std}"},
              "default": ${transition(""""duration": "{m.quick}", "timingFunction": [0.5, 0, 1, 1]""")}
            }}
            """
        val result = import(light)
        assertTrue(result.ok, "errors: ${result.errors}")
        val encoded = encodeThemeSpec(result.theme)
        assertTrue(validateThemeSpec(encoded, "test", "").isEmpty())
        assertEquals(result.theme.motion, decodeThemeSpec(encoded).getOrThrow().motion)
        // A field aliasing a deferred alias names that token, not a synthesized literal.
        assertEquals("m-quick", result.theme.motion?.defaultTransition?.duration)
    }

    @Test
    fun fixturesWithoutMotionTokensHaveNoMotion() {
        val light =
            Json.parseToJsonElement(
                assertNotNull(javaClass.getResource("/dtcg/light.tokens.json")).readText()
            )
        assertNull(DtcgImporter.import(light).theme.motion)
    }

    @Test
    fun durationMappedToSpacingIsIncompatible() {
        val result =
            import(
                single("duration", """{"value": 1, "unit": "ms"}"""),
                mapping = """{"d.x": "spacing.x"}""",
            )
        assertTrue(result.errors.any { "incompatible" in it }, "errors: ${result.errors}")
    }

    @Test
    fun mappingRenamesAnEasing() {
        val result =
            import(
                single("cubicBezier", "[0.2, 0, 0, 1]"),
                mapping = """{"d.x": "easings.standard"}""",
            )
        assertEquals(setOf("standard"), result.theme.motion?.easings?.keys)
    }
}
