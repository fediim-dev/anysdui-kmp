package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.pointerSegment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1413: the `shader` BrushRef through STRICT validation on `background` and `border`. */
class ShaderBrushValidationTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:shader-brush:1.0.0",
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

    private val colors =
        """"colors":[{"type":"color","value":"#FF0000"},{"type":"color","value":"#00FF00"}]"""

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private fun strictErrors(op: JsonObject): List<A2uiError.Validation> {
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Cell")
            put("modifier", buildJsonArray { add(op) })
        }
        return validator
            .validateTree(listOf(node), "s", ValidationMode.STRICT, validator.catalogId)
            .errors
    }

    private fun brushOps(brush: String): List<JsonObject> =
        listOf(
            obj("""{"type":"background","brush":$brush}"""),
            obj("""{"type":"border","width":1,"brush":$brush}"""),
        )

    private fun errorsFor(brush: String): List<A2uiError.Validation> =
        brushOps(brush).flatMap { strictErrors(it) }

    private fun shader(body: String) = """{"type":"shader",$body}"""

    private fun assertRejected(brush: String, field: String) {
        for (op in brushOps(brush)) {
            val errors = strictErrors(op)
            assertTrue(errors.isNotEmpty(), "accepted: $brush")
            assertTrue(errors.any { field in it.path }, "$field not in ${errors.map { it.path }}")
        }
    }

    private fun decodedShader(brush: String): BrushSpec.Shader =
        assertIs<BrushSpec.Shader>(decodeBrushSpec(obj(brush)))

    @Test
    fun everyPresetAtItsRangeEdgesValidatesAndDecodes() {
        for (preset in ShaderPresets.names) {
            val uniforms = ShaderPresets.uniforms(preset)!!
            for (edge in
                listOf({ u: ShaderUniform -> u.range.start }, { u -> u.range.endInclusive })) {
                val values = uniforms.associate { it.name to edge(it) }
                val text = values.entries.joinToString(",") { "\"${it.key}\":${it.value}" }
                for (speed in listOf(0, 10)) {
                    val brush =
                        shader(
                            """"preset":"$preset",$colors,"uniforms":{$text},"speed":$speed,"fallback":{"type":"color","value":"#112233"}"""
                        )
                    assertEquals(emptyList(), errorsFor(brush), brush)
                    val spec = decodedShader(brush)
                    assertEquals(preset, spec.preset)
                    assertEquals(values, spec.uniforms)
                    assertEquals(speed.toFloat(), spec.speed)
                    assertEquals(2, spec.colors.size)
                    assertTrue(spec.fallback != null)
                }
            }
        }
    }

    @Test
    fun twoAndFourColorsValidate() {
        val four =
            """"colors":[{"type":"color","value":"#FF0000"},{"type":"color","value":"#00FF00"},{"type":"color","value":"#0000FF"},{"type":"color","value":"#FFFFFF"}]"""
        assertEquals(emptyList(), errorsFor(shader(""""preset":"aurora",$four""")))
        assertEquals(4, decodedShader(shader(""""preset":"aurora",$four""")).colors.size)
    }

    @Test
    fun rejectedValuesNameTheirField() {
        assertRejected(shader(""""preset":"plasma",$colors"""), "preset")
        assertRejected(shader(colors), "preset")
        assertRejected(
            shader(""""preset":"aurora","colors":[{"type":"color","value":"#FF0000"}]"""),
            "colors",
        )
        assertRejected(
            shader(
                """"preset":"aurora","colors":[{"type":"color","value":"#FF0000"},{"type":"color","value":"#00FF00"},{"type":"color","value":"#0000FF"},{"type":"color","value":"#FFFFFF"},{"type":"color","value":"#000000"}]"""
            ),
            "colors",
        )
        assertRejected(
            shader(""""preset":"radialGlow",$colors,"uniforms":{"amount":0.5}"""),
            "uniforms/amount",
        )
        assertRejected(
            shader(""""preset":"radialGlow",$colors,"uniforms":{"centerX":1.5}"""),
            "uniforms/centerX",
        )
        assertRejected(
            shader(""""preset":"aurora",$colors,"uniforms":{"scale":"x"}"""),
            "uniforms/scale",
        )
        assertRejected(
            shader(""""preset":"diagonalStripes",$colors,"uniforms":{"count":1e39}"""),
            "uniforms/count",
        )
        assertRejected(shader(""""preset":"aurora",$colors,"uniforms":[]"""), "uniforms")
        assertRejected(shader(""""preset":"aurora",$colors,"speed":-1"""), "speed")
        assertRejected(shader(""""preset":"aurora",$colors,"speed":11"""), "speed")
        assertRejected(shader(""""preset":"aurora",$colors,"speed":"fast""""), "speed")
        assertRejected(shader(""""preset":"aurora",$colors,"fallback":"#XYZ""""), "fallback")
        assertRejected(
            shader(""""preset":"aurora",$colors,"source":"half4 main(float2 p){}""""),
            "source",
        )
        assertRejected(shader(""""preset":"aurora",$colors,"sksl":"x""""), "sksl")
    }

    @Test
    fun theUnknownPresetMessageListsTheFiveNames() {
        val errors = errorsFor(shader(""""preset":"plasma",$colors"""))
        for (name in ShaderPresets.names) {
            assertTrue(
                errors.all { name in it.message },
                "$name missing in ${errors.map { it.message }}",
            )
        }
    }

    @Test
    fun liquidGradientIsAPresetAndTheOldMeshGradientPresetIsRejected() {
        assertTrue("liquidGradient" in ShaderPresets.names)
        assertTrue("meshGradient" !in ShaderPresets.names)
        assertEquals(
            emptyList(),
            errorsFor(shader(""""preset":"liquidGradient",$colors,"uniforms":{"scale":2}""")),
        )
        assertEquals(
            "liquidGradient",
            decodedShader(shader(""""preset":"liquidGradient",$colors""")).preset,
        )
        val brush = shader(""""preset":"meshGradient",$colors""")
        assertRejected(brush, "preset")
        for (error in errorsFor(brush)) assertTrue("liquidGradient" in error.message, error.message)
        assertFailsWith<SduiDecodeException> { decodeBrushSpec(obj(brush)) }
    }

    @Test
    fun anUndeclaredKeyAtAnEmptyPathIsAnEscapedPointerSegment() {
        val key = "a/b\n"
        val brush =
            JsonObject(obj(shader(""""preset":"aurora",$colors""")) + (key to JsonPrimitive(1)))
        val errors = validator.validateBrushRef(brush)
        assertEquals(listOf(pointerSegment(echoedId(key)!!)), errors.map { it.path })
    }

    @Test
    fun theUnknownBrushTypeMessageListsMeshGradient() {
        val errors = errorsFor("""{"type":"plasma"}""")
        assertTrue(errors.isNotEmpty())
        assertTrue(errors.any { "meshGradient" in it.message }, "${errors.map { it.message }}")
    }

    @Test
    fun theDecoderClampsAndDropsInsteadOfThrowing() {
        val spec =
            decodedShader(
                shader(
                    """"preset":"radialGlow","colors":[{"type":"color","value":"#111111"},{"type":"color","value":"#222222"},{"type":"color","value":"#333333"},{"type":"color","value":"#444444"},{"type":"color","value":"#555555"},{"type":"color","value":"#666666"}],
                    "uniforms":{"centerX":1.5,"amount":3,"radius":1e39,"centerY":"x"},"speed":20"""
                )
            )
        assertEquals(4, spec.colors.size)
        assertEquals(mapOf("centerX" to 1f, "centerY" to 0.5f, "radius" to 0.6f), spec.uniforms)
        assertEquals(10f, spec.speed)
        assertEquals(null, spec.fallback)
        assertFailsWith<SduiDecodeException> {
            decodeBrushSpec(obj(shader(""""preset":"plasma",$colors""")))
        }
        assertFailsWith<SduiDecodeException> { decodeBrushSpec(obj(shader(colors))) }
        assertFailsWith<SduiDecodeException> {
            decodeBrushSpec(obj(shader(""""preset":"aurora"""")))
        }
    }

    @Test
    fun modifierOpsDecodeAShaderBackgroundAndBorder() {
        for (op in brushOps(shader(""""preset":"aurora",$colors,"speed":1"""))) {
            val decoded = decodeModifierOps(buildJsonArray { add(op) }).getOrThrow().single()
            val brush =
                when (decoded) {
                    is ModifierOp.Background -> decoded.brush
                    is ModifierOp.Border -> decoded.brush
                    else -> null
                }
            assertIs<BrushSpec.Shader>(brush)
        }
    }
}
