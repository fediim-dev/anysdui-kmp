package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** #791: [CatalogValidator.agentThemeSchemaErrors] checks a theme against `$defs.ThemeSpec`. */
class ThemeSchemaValidationTest {

    private val base = "/metadata/extensions/anysdui_theme"
    private val hex = "^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})\$"

    private val themeSpec =
        """
        {"type":"object","additionalProperties":false,"description":"ignored","properties":{
          "schemaVersion":{"type":"string"},
          "mode":{"type":"string","enum":["light","dark","system"]},
          "colors":{"type":"object","additionalProperties":{
            "type":["string","object"],"pattern":"$hex","additionalProperties":false,
            "properties":{"light":{"type":"string","pattern":"$hex"},"dark":{"type":"string","pattern":"$hex"},"ref":{"type":"string"}}}},
          "typography":{"type":"object","additionalProperties":{"type":"object","additionalProperties":false,
            "properties":{"fontWeight":{"type":"integer","minimum":100,"maximum":900}}}},
          "spacing":{"type":"object","additionalProperties":{"type":["number","object"],"minimum":0,
            "properties":{"value":{"type":"number","minimum":0}}}},
          "elevation":{"type":"object","additionalProperties":{"type":["number","object"],"minimum":0}},
          "shapes":{"type":"object","additionalProperties":{"type":["number","object"],"minimum":0}},
          "stateLayers":{"type":"object","properties":{"hovered":{"type":"number","minimum":0,"maximum":1}}}
        }}
        """
            .trimIndent()

    private val catalogJson = """{"catalogId":"urn:test:theme:1","components":{}}"""

    private fun extension(spec: String): JsonObject = buildJsonObject {
        put("\$defs", buildJsonObject { put("ThemeSpec", Json.parseToJsonElement(spec)) })
    }

    private fun validator(spec: String = themeSpec) =
        CatalogValidator.fromJsonString(catalogJson, extension(spec).toString())

    private fun errors(
        theme: String,
        validator: CatalogValidator = validator(),
    ): List<A2uiError.Validation> =
        validator.agentThemeSchemaErrors(Json.parseToJsonElement(theme).jsonObject, "s1", base)

    @Test
    fun v1SatisfyingThemeGivesNoErrors() {
        val theme =
            """{"schemaVersion":"1.0.0","mode":"dark","colors":{"primary":"#6750A4","s":{"light":"#FFFFFF"}},
               "typography":{"body":{"fontWeight":400}},"spacing":{"md":12},"stateLayers":{"hovered":0.1}}"""
        assertEquals(emptyList(), errors(theme))
    }

    @Test
    fun v2UnknownKeysAreIgnored() {
        assertEquals(
            emptyList(),
            errors("""{"extra":1,"colors":{"primary":{"light":"#FFFFFF","foo":1}}}"""),
        )
    }

    @Test
    fun v3EachKeywordRefusesWhereItShould() {
        assertEquals(listOf("$base/mode"), errors("""{"mode":"Dark"}""").map { it.path })
        assertEquals(
            listOf("$base/schemaVersion"),
            errors("""{"schemaVersion":1}""").map { it.path },
        )
        assertEquals(
            listOf("$base/colors/primary/light"),
            errors("""{"colors":{"primary":{"light":"red"}}}""").map { it.path },
        )
        val search =
            validator("""{"type":"object","properties":{"k":{"type":"string","pattern":"ab"}}}""")
        assertEquals(emptyList(), errors("""{"k":"xaby"}""", search))
        assertEquals(listOf("$base/k"), errors("""{"k":"xy"}""", search).map { it.path })
    }

    @Test
    fun v4NumberBoundsAndIntegerType() {
        fun weight(w: String) = errors("""{"typography":{"b":{"fontWeight":$w}}}""")
        val weightPath = "$base/typography/b/fontWeight"
        assertEquals(listOf(weightPath), weight("400.5").map { it.path })
        assertEquals(listOf(weightPath), weight("950").map { it.path })
        assertEquals(emptyList(), weight("400"))
        assertEquals(emptyList(), weight("400.0"))
        // Unquoted tokens that are no JSON number are not numbers on any target (L19).
        assertEquals(listOf(weightPath), weight("NaN").map { it.path })
        assertEquals(listOf(weightPath), weight("400f").map { it.path })
        assertEquals(listOf(weightPath), weight("0x190").map { it.path })
        assertEquals(
            listOf("$base/stateLayers/hovered"),
            errors("""{"stateLayers":{"hovered":-0.1}}""").map { it.path },
        )
        // NaN would pass both bounds, as every comparison with it is false.
        assertEquals(
            listOf("$base/stateLayers/hovered"),
            errors("""{"stateLayers":{"hovered":NaN}}""").map { it.path },
        )
    }

    @Test
    fun v5NoSchemaMeansNoErrors() {
        val themes = listOf("""{"mode":"Dark"}""", """{"schemaVersion":1}""")
        val without = CatalogValidator.fromJsonString(catalogJson)
        val noThemeSpec =
            CatalogValidator.fromJsonString(catalogJson, """{"${'$'}defs":{"Other":{}}}""")
        val noDefs = CatalogValidator.fromJsonString(catalogJson, "{}")
        for (theme in themes) for (v in listOf(without, noThemeSpec, noDefs)) {
            assertEquals(emptyList(), errors(theme, v))
        }
    }

    @Test
    fun v6MessagesNameTheKeywordNotTheValue() {
        val refusedValue = "REFUSED-VALUE-12345"
        val all =
            errors(
                """{"mode":"$refusedValue","colors":{"a":"$refusedValue","b":{"light":"$refusedValue"}},"schemaVersion":7}"""
            )
        assertTrue(all.size >= 4)
        for (e in all) {
            assertFalse(refusedValue in e.message, e.message)
            assertFalse(refusedValue in e.path, e.path)
        }
    }

    @Test
    fun v7UnsupportedOrMalformedSchemaFailsTheLoad() {
        val bad =
            listOf(
                """{"type":"object","properties":{"a":{"${'$'}ref":"#/x"}}}""",
                """{"type":"object","oneOf":[{"type":"string"}]}""",
                """{"type":"colour"}""",
                """{"type":[]}""",
                """{"type":"object","properties":[]}""",
                """{"enum":"x"}""",
                """{"minimum":"0"}""",
                """{"maximum":true}""",
                """{"pattern":"("}""",
                """{"pattern":1}""",
                """{"additionalProperties":"no"}""",
            )
        for (spec in bad) {
            val ext = extension(spec)
            assertFailsWith<IllegalArgumentException>(spec) {
                CatalogValidator.fromJsonObject(
                    Json.parseToJsonElement(catalogJson).jsonObject,
                    ext,
                )
            }
            assertFailsWith<IllegalArgumentException>(spec) {
                CatalogValidator.fromJsonString(catalogJson, ext.toString())
            }
        }
        for (ext in listOf("""{"${'$'}defs":[]}""", """{"${'$'}defs":{"ThemeSpec":"x"}}""")) {
            assertFailsWith<IllegalArgumentException>(ext) {
                CatalogValidator.fromJsonString(catalogJson, ext)
            }
            assertFailsWith<IllegalArgumentException>(ext) {
                CatalogValidator.fromJsonObject(
                    Json.parseToJsonElement(catalogJson).jsonObject,
                    Json.parseToJsonElement(ext).jsonObject,
                )
            }
        }
        val deep = "{\"a\":".repeat(MAX_JSON_DEPTH + 1) + "1" + "}".repeat(MAX_JSON_DEPTH + 1)
        assertFailsWith<IllegalArgumentException> {
            CatalogValidator.fromJsonString(catalogJson, deep)
        }
        assertFailsWith<IllegalArgumentException> {
            CatalogValidator.fromJsonObject(
                Json.parseToJsonElement(catalogJson).jsonObject,
                Json.parseToJsonElement(deep).jsonObject,
            )
        }
    }

    @Test
    fun v8ErrorsAreCappedWithASummary() {
        val tokens = (1..150).joinToString(",") { """"t$it":{"fontWeight":950}""" }
        val result = errors("""{"typography":{$tokens}}""")
        assertEquals(101, result.size)
        assertEquals(base, result.last().path)
        assertTrue("150" in result.last().message)
    }

    @Test
    fun v9LongTokenNamesAreCutInThePath() {
        val key = "a".repeat(30) + "\u202e" + "b".repeat(170)
        val result = errors("""{"colors":{"$key":5}}""")
        assertEquals(1, result.size)
        assertEquals("$base/colors/${echoedId(key)}", result.single().path)
        assertFalse(key in result.single().path)
    }

    @Test
    fun v10PlainTokenFormsAreAcceptedAndBadOnesRefused() {
        assertEquals(
            emptyList(),
            errors(
                """{"colors":{"primary":"#6750A4"},"spacing":{"md":12},"elevation":{"level1":1},"shapes":{"small":8}}"""
            ),
        )
        assertEquals(
            listOf("$base/colors/primary"),
            errors("""{"colors":{"primary":"red"}}""").map { it.path },
        )
        assertEquals(
            listOf("$base/spacing/md"),
            errors("""{"spacing":{"md":-1}}""").map { it.path },
        )
        assertEquals(
            listOf("$base/shapes/small"),
            errors("""{"shapes":{"small":true}}""").map { it.path },
        )
    }
}
