package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.MAX_THEME_SPEC_ERRORS
import dev.fediim.anysdui.validation.validation.collectThemeSpecErrors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The theme model's decoder and merge, without a renderer. */
class ThemeSpecLogicTest {

    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun `test decodeThemeSpec decodes valid token dictionaries`() {
        val payload =
            """
            {
              "schemaVersion": "1.0.0",
              "mode": "dark",
              "colors": {
                "primary": { "light": "#6750A4", "dark": "#D0BCFF" },
                "surface": "#FFFFFF",
                "accent": { "ref": "primary" }
              },
              "typography": {
                "title": { "fontFamily": "brandSans", "fontSize": 24.0, "fontWeight": 700, "lineHeight": 32.0, "letterSpacing": 0.5 },
                "subtitle": { "ref": "title" }
              },
              "fontFamilies": {
                "brandSans": "SansSerif"
              },
              "shapes": {
                "small": { "all": 8.0 },
                "medium": 12.0,
                "card": { "topStart": 16.0, "topEnd": 16.0, "bottomStart": 0.0, "bottomEnd": 0.0 },
                "buttonShape": { "ref": "small" }
              },
              "spacing": {
                "sm": 8.0,
                "md": { "value": 16.0 },
                "contentPadding": { "ref": "sm" }
              },
              "elevation": {
                "low": 2.0,
                "cardElevation": { "ref": "low" }
              },
              "stateLayers": {
                "hovered": 0.08,
                "focused": 0.10,
                "pressed": 0.12,
                "dragged": 0.16,
                "disabledContent": 0.38,
                "disabledContainer": 0.12
              },
              "components": {
                "DsButton": {
                  "variants": { "ghost": {} }
                }
              }
            }
            """
                .trimIndent()

        val parsed = json.parseToJsonElement(payload)
        val result = decodeThemeSpec(parsed)
        assertTrue(result.isSuccess, "decodeThemeSpec should succeed: ${result.exceptionOrNull()}")
        val theme = result.getOrThrow()

        assertEquals("1.0.0", theme.schemaVersion)
        assertEquals(ThemeMode.DARK, theme.mode)
        assertEquals(3, theme.colors.size)
        assertEquals(2, theme.typography.size)
        assertEquals(1, theme.fontFamilies.size)
        assertEquals(4, theme.shapes.size)
        assertEquals(3, theme.spacing.size)
        assertEquals(2, theme.elevation.size)
        assertEquals(0.12f, theme.stateLayers.pressed)
        assertEquals(1, theme.components.size)
    }

    private class OverrideEntry(override val key: String, override val value: JsonElement) :
        Map.Entry<String, JsonElement>

    /**
     * #862: 50,000 component overrides, each named with 10,000 characters and holding an unknown
     * field, cost bounded errors: every error echoes a name cut to 64 characters, 100 are kept and
     * the rest are counted. Pins the item as it stands (no code change). The names are made as the
     * validator reads them, so 500 MB of them are never held at once.
     */
    @Test
    fun testManyFaultyComponentOverridesCostBoundedErrors() {
        val overrides = 50_000
        val faulty: JsonElement = buildJsonObject { put("bogus", 1) }
        val names =
            object : AbstractSet<Map.Entry<String, JsonElement>>() {
                override val size = overrides

                override fun iterator(): Iterator<Map.Entry<String, JsonElement>> =
                    (0 until overrides)
                        .asSequence()
                        .map { OverrideEntry("c$it".padEnd(10_000, 'x'), faulty) }
                        .iterator()
            }
        val components =
            JsonObject(
                object : AbstractMap<String, JsonElement>() {
                    override val size = overrides
                    override val entries: Set<Map.Entry<String, JsonElement>> = names
                }
            )

        val errors = validateThemeSpec(buildJsonObject { put("components", components) }, "s1")

        assertEquals(101, errors.size)
        assertTrue(errors.all { it.path.orEmpty().length <= 200 }, "a path is over 200 characters")
        assertTrue(errors.all { it.message.length <= 300 }, "a message is over 300 characters")
    }

    @Test
    fun `test decodeThemeSpec fails on non-object payload`() {
        val result = decodeThemeSpec(JsonPrimitive("invalid"))
        assertTrue(result.isFailure)
    }

    @Test
    fun `test mergeWith keeps the host stateLayers when the agent theme leaves them out`() {
        val hostTheme = ThemeSpec(stateLayers = StateLayers(hovered = 0.2f, pressed = 0.3f))

        for (agentJson in listOf("{}", """{"colors": {"primary": {"light": "#FF123456"}}}""")) {
            val agentTheme = decodeThemeSpec(Json.parseToJsonElement(agentJson)).getOrThrow()
            assertEquals(
                hostTheme.stateLayers,
                hostTheme.mergeWith(agentTheme).stateLayers,
                agentJson,
            )
        }

        // Supplied layers replace the host's whole: a field the agent left out is the default, not
        // the host's.
        val supplied =
            decodeThemeSpec(Json.parseToJsonElement("""{"stateLayers": {"hovered": 0.5}}"""))
                .getOrThrow()
        assertEquals(StateLayers(hovered = 0.5f), hostTheme.mergeWith(supplied).stateLayers)

        // Layers written out at their default values are read as left out.
        val defaults =
            decodeThemeSpec(Json.parseToJsonElement("""{"stateLayers": {"hovered": 0.08}}"""))
                .getOrThrow()
        assertEquals(hostTheme.stateLayers, hostTheme.mergeWith(defaults).stateLayers)
    }

    @Test
    fun `test mergeWith takes the agent schemaVersion and appends component modifiers`() {
        val hostOp = Json.parseToJsonElement("""{"op": "padding", "all": 4}""")
        val agentOp = Json.parseToJsonElement("""{"op": "padding", "all": 8}""")
        val hostTheme =
            ThemeSpec(
                schemaVersion = "2.0.0",
                components =
                    mapOf(
                        "Button" to
                            ComponentOverrideSpec(
                                defaults = ComponentStyleSpec(modifier = listOf(hostOp))
                            )
                    ),
            )
        val agentTheme =
            ThemeSpec(
                components =
                    mapOf(
                        "Button" to
                            ComponentOverrideSpec(
                                defaults = ComponentStyleSpec(modifier = listOf(agentOp))
                            )
                    )
            )

        val merged = hostTheme.mergeWith(agentTheme)

        assertEquals("1.0.0", merged.schemaVersion)
        assertEquals(
            listOf(hostOp, agentOp),
            merged.components.getValue("Button").defaults?.modifier,
        )
    }
}

/**
 * #427: what `validateThemeSpec` returns for a hostile theme is bounded in count and in echoed
 * text.
 */
class ThemeSpecErrorBoundsLogicTest {

    private fun refTo(name: String) = buildJsonObject { put("ref", name) }

    private fun textOf(errors: List<A2uiError.Validation>): Int = errors.sumOf {
        it.message.length + (it.path?.length ?: 0)
    }

    @Test
    fun aCycleIsReportedOnceHoweverManyTokensReachIt() {
        val theme = buildJsonObject {
            put(
                "spacing",
                buildJsonObject {
                    put("b", refTo("a"))
                    put("a", refTo("b"))
                    repeat(50) { put("t$it", refTo("b")) }
                    put("p", refTo("q"))
                    put("q", refTo("p"))
                },
            )
        }

        val cycles = validateThemeSpec(theme, "s1").filter { "Circular alias" in it.message }

        assertEquals(2, cycles.size, cycles.map { it.message }.toString())
    }

    @Test
    fun noErrorEchoesMoreThanTheCapOfANameOrValue() {
        val long = "Q".repeat(500)
        val theme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("hex", "#$long")
                    put(
                        "pair",
                        buildJsonObject {
                            put("light", long)
                            put("dark", long)
                        },
                    )
                    put(long, "#000000")
                    put("alias", refTo(long))
                },
            )
            put(
                "fontFamilies",
                buildJsonObject {
                    put("url", "https://$long")
                    put("other", long)
                    put("f$long", "serif")
                },
            )
            put("typography", buildJsonObject { put("t$long", JsonPrimitive(1)) })
            put("shapes", buildJsonObject { put("s$long", JsonPrimitive(-1)) })
            put("spacing", buildJsonObject { put("p$long", JsonPrimitive(-1)) })
            put("elevation", buildJsonObject { put("e$long", JsonPrimitive(-1)) })
            put("stateLayers", buildJsonObject { put("hovered", long) })
            put(
                "components",
                buildJsonObject {
                    put("c$long", JsonPrimitive(1))
                    put(
                        "Button",
                        buildJsonObject {
                            put("k$long", JsonPrimitive(1))
                            put(
                                "defaults",
                                buildJsonObject {
                                    put("d$long", JsonPrimitive(1))
                                    put("modifier", long)
                                },
                            )
                            put(
                                "variants",
                                buildJsonObject {
                                    put(
                                        "v$long",
                                        buildJsonObject { put("x$long", JsonPrimitive(1)) },
                                    )
                                },
                            )
                            put(
                                "states",
                                buildJsonObject {
                                    put(
                                        "z$long",
                                        buildJsonObject { put("y$long", JsonPrimitive(1)) },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }

        val errors = validateThemeSpec(theme, "s1")

        // One past the cap: 64 characters and the ellipsis may hold 64 of the marker, never 65.
        val tooLong = "Q".repeat(MAX_ECHOED_ID_LENGTH + 1)
        assertTrue(errors.size >= 20, "every section reports: ${errors.size}")
        errors.forEach { error ->
            assertTrue(tooLong !in error.message, error.message.take(200))
            assertTrue(tooLong !in error.path.orEmpty(), error.path.orEmpty().take(200))
        }
        assertTrue(errors.any { "Q".repeat(MAX_ECHOED_ID_LENGTH) + "…" in it.message })
    }

    /**
     * #741: a token or component name is one RFC 6901 segment of the path; a name over the echo
     * bound is cut first and escaped after, so the cut never splits an escape.
     */
    @Test
    fun aThemeNameWithASlashOrATildeIsEscapedInItsPath() {
        val slashes = "/".repeat(100)
        val theme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("a/b", JsonPrimitive("#FF000000"))
                    put(slashes, JsonPrimitive("#FF000000"))
                },
            )
            put("components", buildJsonObject { put("x~y", buildJsonObject {}) })
        }

        val paths = validateThemeSpec(theme, "s1").mapNotNull { it.path }

        assertTrue(paths.any { it.endsWith("/colors/a~1b") }, "$paths")
        assertTrue(paths.any { it.endsWith("/components/x~0y") }, "$paths")
        val cut = "~1".repeat(MAX_ECHOED_ID_LENGTH) + "…"
        assertTrue(paths.any { it.endsWith("/colors/$cut") }, "$paths")
        assertTrue(paths.all { ComponentIntegrity.isJsonPointer(it) }, "$paths")
    }

    /** #757: the validators' list stops growing at the cap; the rest is counted, not kept. */
    @Test
    fun fiveThousandInvalidTokensInOneSectionAddNoErrorPastTheCap() {
        val theme = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    repeat(5_000) { put("bad name $it", JsonPrimitive("#FF000000")) }
                },
            )
        }

        val collected = collectThemeSpecErrors(theme, "s1", "/theme")

        assertEquals(MAX_THEME_SPEC_ERRORS, collected.size, "errors held while validating")
        assertEquals(5_001, collected.total, "5,000 names and the section's entry-limit error")
        val returned = validateThemeSpec(theme, "s1")
        assertEquals(MAX_THEME_SPEC_ERRORS + 1, returned.size)
        assertTrue(
            "ThemeSpec has 5001 validation errors" in returned.last().message,
            returned.last().message,
        )
    }

    /**
     * #757: a cut that would end between the two halves of a surrogate pair drops the first half
     * too.
     */
    @Test
    fun anIdCutAtAHighSurrogateLeavesNoLoneSurrogate() {
        val pair = "\uD83D\uDE00"
        val split = echoedId("a".repeat(MAX_ECHOED_ID_LENGTH - 1) + pair + "tail")!!
        assertEquals("a".repeat(MAX_ECHOED_ID_LENGTH - 1) + "…", split)
        assertTrue(split.none { it.isSurrogate() }, "no lone surrogate")

        val whole = echoedId("a".repeat(MAX_ECHOED_ID_LENGTH - 2) + pair + "tail")
        assertEquals(
            "a".repeat(MAX_ECHOED_ID_LENGTH - 2) + pair + "…",
            whole,
            "a pair that fits is kept",
        )
    }

    /**
     * #757: a nested value where an opacity belongs is named by its kind, and a primitive by its
     * content.
     */
    @Test
    fun aStateLayerThatIsNoNumberIsNamedByItsKindNotItsText() {
        val theme = buildJsonObject {
            put(
                "stateLayers",
                buildJsonObject {
                    put("hovered", buildJsonObject { put("secret", "x".repeat(10_000)) })
                    put("focused", buildJsonArray { add(JsonPrimitive("y".repeat(10_000))) })
                    put("pressed", JsonPrimitive("high"))
                },
            )
        }

        val messages = validateThemeSpec(theme, "s1").map { it.message }

        assertEquals(
            listOf("an object", "an array", "high").map {
                "opacity must be a number between 0.0 and 1.0, found: $it"
            },
            messages.map { it.substringAfter(" ") },
        )
    }

    @Test
    fun aFullListOfTheLongestErrorsStaysUnderTheTextBound() {
        // A long error: an unknown style key under a variant, every name at the 64-character limit.
        // Not the longest:
        // an over-long name is echoed as 64 characters and `…`.
        val name = "n".repeat(64)
        val theme = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put(
                        name,
                        buildJsonObject {
                            put(
                                "variants",
                                buildJsonObject {
                                    put(
                                        name,
                                        buildJsonObject {
                                            repeat(150) {
                                                put(
                                                    "k".repeat(61) + it.toString().padStart(3, '0'),
                                                    JsonPrimitive(1),
                                                )
                                            }
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }

        val errors = validateThemeSpec(theme, "s1")

        assertEquals(MAX_THEME_SPEC_ERRORS + 1, errors.size)
        assertTrue(textOf(errors) < 65_536, "error text is ${textOf(errors)} characters")
    }

    @Test
    fun theErrorsOfOneThemeAreCappedWithACountOfTheRest() {
        val theme = buildJsonObject {
            put("colors", buildJsonObject { repeat(150) { put("c$it", "nope") } })
        }

        val errors = validateThemeSpec(theme, "s1", basePath = "/theme")

        assertEquals(101, errors.size)
        assertTrue(errors.take(100).all { "valid hex color" in it.message })
        assertEquals("/theme", errors.last().path)
        assertTrue(
            "150 validation errors" in errors.last().message &&
                "50 are omitted" in errors.last().message,
            errors.last().message,
        )
    }

    @Test
    fun `test modifierOrder round-trips and an unknown value decodes to null`() {
        for (order in ModifierOrder.entries) {
            val spec = ComponentStyleSpec(modifierOrder = order)
            val encoded = encodeComponentStyleSpec(spec)
            assertEquals(JsonPrimitive(order.wireName), encoded["modifierOrder"])
            assertEquals(order, decodeComponentStyleSpec(encoded).modifierOrder)
        }
        for (bad in listOf<JsonElement>(JsonPrimitive("sideways"), JsonPrimitive(5))) {
            val decoded = decodeComponentStyleSpec(buildJsonObject { put("modifierOrder", bad) })
            assertEquals(null, decoded.modifierOrder)
            assertTrue("modifierOrder" !in encodeComponentStyleSpec(decoded))
        }
    }

    @Test
    fun `test mergeWith takes the agent modifierOrder and keeps the host one when the agent has none`() {
        fun themeOf(order: ModifierOrder?) =
            ThemeSpec(
                components =
                    mapOf(
                        "Btn" to
                            ComponentOverrideSpec(
                                defaults = ComponentStyleSpec(modifierOrder = order)
                            )
                    )
            )
        fun merged(host: ModifierOrder?, agent: ModifierOrder?) =
            themeOf(host).mergeWith(themeOf(agent)).components["Btn"]!!.defaults!!.modifierOrder

        assertEquals(
            ModifierOrder.PREPEND,
            merged(ModifierOrder.OUTER_BEFORE_PADDING, ModifierOrder.PREPEND),
        )
        assertEquals(
            ModifierOrder.OUTER_BEFORE_PADDING,
            merged(ModifierOrder.OUTER_BEFORE_PADDING, null),
        )
    }
}
