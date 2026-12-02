package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1414: the custom-source `shader` BrushRef through STRICT, LENIENT and the decoder. */
class CustomShaderBrushValidationTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:custom-shader-brush:1.0.0",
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

    private val red = """{"type":"color","value":"#FF0000"}"""
    private val blue = """{"type":"color","value":"#0000FF"}"""

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private fun validate(ops: List<JsonObject>, mode: ValidationMode) =
        validator.validateTree(
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Cell")
                    put("modifier", buildJsonArray { ops.forEach { add(it) } })
                }
            ),
            "s",
            mode,
            validator.catalogId,
        )

    private fun strictErrors(op: JsonObject): List<A2uiError.Validation> =
        validate(listOf(op), ValidationMode.STRICT).errors

    private fun brushOps(brush: String): List<JsonObject> =
        listOf(
            obj("""{"type":"background","brush":$brush}"""),
            obj("""{"type":"border","width":1,"brush":$brush}"""),
        )

    private fun custom(
        source: String = "half4 main(float2 p) { return half4(1); }",
        uniforms: String? = null,
        fallback: String? = red,
        extra: String = "",
    ): String = buildString {
        append("""{"type":"shader","source":"$source"""")
        if (uniforms != null) append(""","uniforms":$uniforms""")
        if (fallback != null) append(""","fallback":$fallback""")
        append(extra)
        append("}")
    }

    private fun assertAccepted(brush: String) {
        for (op in brushOps(brush)) assertEquals(emptyList(), strictErrors(op).map { it.message })
    }

    private fun assertRejectedAt(brush: String, path: String) {
        for (op in brushOps(brush)) {
            val paths = strictErrors(op).map { it.path }
            assertTrue(paths.any { path in it }, "$path not in $paths for $brush")
        }
    }

    private fun uniforms(count: Int) = (1..count).joinToString(",", "{", "}") { "\"u$it\":$it" }

    @Test
    fun sourceAtTheCapPassesAndOneOverIsRejected() {
        assertAccepted(custom(source = "a".repeat(MAX_SHADER_SOURCE_LENGTH)))
        assertRejectedAt(custom(source = "a".repeat(MAX_SHADER_SOURCE_LENGTH + 1)), "/source")
    }

    @Test
    fun uniformsAtTheCapPassAndOneOverIsRejected() {
        assertAccepted(custom(uniforms = uniforms(MAX_SHADER_UNIFORMS)))
        assertRejectedAt(custom(uniforms = uniforms(MAX_SHADER_UNIFORMS + 1)), "/uniforms")
    }

    @Test
    fun nonFiniteStringAndBooleanUniformsAreRejected() {
        for (bad in listOf("1e39", "\"1\"", "true")) {
            assertRejectedAt(custom(uniforms = """{"u":$bad}"""), "/uniforms/u")
        }
    }

    @Test
    fun missingFallbackIsRejected() {
        assertRejectedAt(custom(fallback = null), "/fallback")
    }

    @Test
    fun presetBesideSourceIsRejectedAtSource() {
        assertRejectedAt(custom(extra = ""","preset":"aurora""""), "/source")
    }

    @Test
    fun emptySourceAndArrayUniformsAreRejected() {
        assertRejectedAt(custom(source = ""), "/source")
        assertRejectedAt(custom(uniforms = "[]"), "/uniforms")
    }

    @Test
    fun badUniformNamesAreRejected() {
        for (name in listOf("1x", "a-b", "n".repeat(65))) {
            val shown = name.take(20)
            assertRejectedAt(custom(uniforms = """{"$name":1}"""), "/uniforms/$shown")
        }
    }

    @Test
    fun fallbackOutsideColorRefAndGradientsIsRejected() {
        val shader = """{"type":"shader","preset":"aurora","colors":[$red,$blue]}"""
        val mesh = """{"type":"meshGradient"}"""
        val solid = """{"type":"solid","color":$red}"""
        for (fallback in listOf(shader, mesh, solid, "\"#XYZ\"")) {
            assertRejectedAt(custom(fallback = fallback), "/fallback")
        }
    }

    @Test
    fun colorsOrSpeedBesideSourceAreRejected() {
        assertRejectedAt(custom(extra = ""","colors":[$red,$blue]"""), "/colors")
        assertRejectedAt(custom(extra = ""","speed":1"""), "/speed")
    }

    @Test
    fun colorRefAndGradientFallbacksAndColorUniformsAreAccepted() {
        val stops = "[$red,$blue]"
        for (type in listOf("linearGradient", "radialGradient", "sweepGradient")) {
            assertAccepted(custom(fallback = """{"type":"$type","colors":$stops}"""))
        }
        assertAccepted(custom(uniforms = """{"tint":$blue,"k":0.5}""", fallback = blue))
    }

    @Test
    fun aBidiNameIsEchoedThroughEchoedId() {
        val name = "a\u202Eb"
        val errors = strictErrors(brushOps(custom(uniforms = """{"$name":1}""")).first())
        assertTrue(errors.isNotEmpty())
        for (error in errors) {
            assertFalse('\u202E' in error.message || '\u202E' in error.path, error.message)
        }
    }

    @Test
    fun decoderRoundTripsSourceUniformsAndFallback() {
        val spec =
            decodeBrushSpec(obj(custom(uniforms = """{"k":0.5,"tint":$blue}""", fallback = red)))
        val shader = assertIs<BrushSpec.CustomShader>(spec)
        assertEquals("half4 main(float2 p) { return half4(1); }", shader.source)
        assertEquals(mapOf("k" to 0.5f), shader.floatUniforms)
        assertEquals(setOf("tint"), shader.colorUniforms.keys)
        assertIs<BrushSpec.Solid>(shader.fallback)
        val gradient =
            decodeBrushSpec(
                obj(custom(fallback = """{"type":"sweepGradient","colors":[$red,$blue]}"""))
            )
        assertIs<BrushSpec.SweepGradient>(assertIs<BrushSpec.CustomShader>(gradient).fallback)
    }

    @Test
    fun decoderThrowsForAMissingOrOtherFallback() {
        for (fallback in listOf(null, """{"type":"meshGradient"}""", "\"#FF0000\"")) {
            assertFailsWith<SduiDecodeException> {
                decodeBrushSpec(obj(custom(fallback = fallback)))
            }
        }
    }

    @Test
    fun decoderKeepsOverCapSourceAndUniforms() {
        val shader =
            assertIs<BrushSpec.CustomShader>(
                decodeBrushSpec(obj(custom(source = "a".repeat(9000), uniforms = uniforms(40))))
            )
        assertEquals(9000, shader.source.length)
        assertEquals(40, shader.floatUniforms.size)
    }

    @Test
    fun decoderDropsNonFiniteFloatsAndMalformedColorUniforms() {
        val shader =
            assertIs<BrushSpec.CustomShader>(
                decodeBrushSpec(
                    obj(
                        custom(
                            uniforms = """{"big":1e39,"ok":2,"bad":{"type":"color"},"tint":$blue}"""
                        )
                    )
                )
            )
        assertEquals(mapOf("ok" to 2f), shader.floatUniforms)
        assertEquals(setOf("tint"), shader.colorUniforms.keys)
    }

    @Test
    fun lenientDropsOnlyTheOverCapOp() {
        val over = obj("""{"type":"background","brush":${custom(source = "a".repeat(8193))}}""")
        val good = obj("""{"type":"background","brush":${custom()}}""")
        val result = validate(listOf(over, good), ValidationMode.LENIENT)
        assertTrue(result.errors.isNotEmpty())
        val ops = result.validComponents.single()["modifier"] as JsonArray
        assertEquals(listOf(good), ops.toList())
    }

    @Test
    fun lenientDropsTwoBadOpsInOneComponent() {
        val bad1 = obj("""{"type":"background","brush":${custom(fallback = null)}}""")
        val bad2 = obj("""{"type":"background","brush":${custom(uniforms = uniforms(33))}}""")
        val result = validate(listOf(bad1, bad2), ValidationMode.LENIENT)
        assertTrue(result.errors.size >= 2)
        val ops = result.validComponents.single()["modifier"] as? JsonArray
        assertTrue(ops == null || ops.isEmpty(), "ops left: $ops")
    }
}
