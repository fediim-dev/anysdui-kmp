package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1069, operator decision of 2026-10-12
 *: STRICT has no
 * upper bound for a `size` or `sizeIn` dimension or a padding side. A large finite value passes as
 * it does on main; the renderer is what keeps a value Compose throws on away from it
 * (`LayoutValueGuardsTest` in `anysdui-runtime`). The numbers are parsed from text at run time, so
 * Kotlin/JS judges what a payload holds.
 */
class LargeLayoutValueStrictTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:size:1.0.0",
              "components": {
                "Cell": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Cell" },
                    "modifier": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps" }
                  },
                  "required": ["component"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun errorsOf(op: String): List<String> {
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Cell")
            put("modifier", buildJsonArray { add(Json.parseToJsonElement(op) as JsonObject) })
        }
        return validator
            .validateTree(listOf(node), "s", ValidationMode.STRICT, validator.catalogId)
            .errors
            .map { it.message }
    }

    private val dimensions =
        listOf(
            "size" to "width",
            "size" to "height",
            "sizeIn" to "minWidth",
            "sizeIn" to "maxWidth",
            "sizeIn" to "minHeight",
            "sizeIn" to "maxHeight",
        ) +
            listOf("all", "horizontal", "vertical", "top", "bottom", "start", "end").map {
                "padding" to it
            }

    @Test
    fun aLargeFiniteDimensionPassesStrict() {
        for ((type, key) in dimensions) {
            for (number in listOf("0", "100", "8000", "8001", "32767", "1e9", "1.5e9", "3.4e38")) {
                assertEquals(
                    emptyList(),
                    errorsOf("""{"type":"$type","$key":$number}"""),
                    "$type.$key $number",
                )
            }
        }
    }

    /**
     * The checks of #1067 are as they were: a number that is no 32-bit float, and a negative
     * padding or `sizeIn`.
     */
    @Test
    fun aValueThatIsNoFloatOrIsNegativeIsStillRefusedOnce() {
        assertEquals(1, errorsOf("""{"type":"size","width":1e39}""").size)
        assertEquals(1, errorsOf("""{"type":"sizeIn","maxWidth":1e39}""").size)
        assertEquals(1, errorsOf("""{"type":"sizeIn","minHeight":-1}""").size)
        assertEquals(1, errorsOf("""{"type":"padding","all":1e39}""").size)
        assertEquals(1, errorsOf("""{"type":"padding","top":-1}""").size)
    }

    /**
     * A negative `size` dimension passes STRICT, as on main: Compose does not throw on it, and no
     * bound was added.
     */
    @Test
    fun aNegativeSizePassesStrict() {
        for (key in listOf("width", "height")) {
            for (number in listOf("-5", "-1e9")) assertEquals(
                emptyList(),
                errorsOf("""{"type":"size","$key":$number}"""),
                "size.$key $number",
            )
        }
    }

    /**
     * Nor does the decoder bound it: a host gets the op as sent, and the renderer bounds what it
     * draws.
     */
    @Test
    fun theDecoderKeepsALargeDimension() {
        val ops =
            decodeModifierOps(
                    Json.parseToJsonElement(
                        """[{"type":"size","width":1e9},{"type":"sizeIn","maxHeight":1e9},{"type":"padding","all":1e9}]"""
                    )
                )
                .getOrThrow()
        assertEquals(
            listOf(
                ModifierOp.Size(width = 1e9f),
                ModifierOp.SizeIn(maxHeight = 1e9f),
                ModifierOp.Padding(all = 1e9f),
            ),
            ops,
        )
    }
}
