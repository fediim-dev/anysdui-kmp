package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1366: the `graphicsLayer` modifier op through STRICT validation and the decoder, and a
 * `linearGradient` that carries only an `angleDegrees`.
 */
class GraphicsLayerValidationTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:graphics-layer:1.0.0",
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

    private fun decoded(op: JsonObject): ModifierOp =
        decodeModifierOps(buildJsonArray { add(op) }).getOrThrow().single()

    private fun layer(op: JsonObject): ModifierOp.GraphicsLayer =
        assertIs<ModifierOp.GraphicsLayer>(decoded(op))

    private val allFields =
        """
        {"type":"graphicsLayer","scaleX":2,"scaleY":3,"rotationX":10,"rotationY":20,"rotationZ":30,
         "translationX":4,"translationY":5,"alpha":0.5,"shadowElevation":6,
         "ambientShadowColor":{"type":"color","value":"#112233"},
         "spotShadowColor":{"type":"color","value":"#445566"},
         "cameraDistance":12,"transformOriginX":0.25,"transformOriginY":0.75,
         "shape":{"type":"circle"},"clip":true,"compositingStrategy":"offscreen"}
        """
            .trimIndent()

    @Test
    fun allSeventeenFieldsPassStrictAndDecode() {
        val op = obj(allFields)
        assertEquals(emptyList(), strictErrors(op).map { it.message })
        val d = layer(op)
        assertEquals(2f, d.scaleX)
        assertEquals(3f, d.scaleY)
        assertEquals(10f, d.rotationX)
        assertEquals(20f, d.rotationY)
        assertEquals(30f, d.rotationZ)
        assertEquals(4f, d.translationX)
        assertEquals(5f, d.translationY)
        assertEquals(0.5f, d.alpha)
        assertEquals(ElevationSpec.Literal(6f), d.shadowElevation)
        assertEquals(ColorSpec.Literal(0xFF112233.toInt()), d.ambientShadowColor)
        assertEquals(ColorSpec.Literal(0xFF445566.toInt()), d.spotShadowColor)
        assertEquals(12f, d.cameraDistance)
        assertEquals(0.25f, d.transformOriginX)
        assertEquals(0.75f, d.transformOriginY)
        assertEquals(ShapeSpec.Circle, d.shape)
        assertEquals(true, d.clip)
        assertEquals("offscreen", d.compositingStrategy)
    }

    @Test
    fun anOpWithNoFieldPassesAndDecodesToTheDefaults() {
        val op = obj("""{"type":"graphicsLayer"}""")
        assertEquals(emptyList(), strictErrors(op).map { it.message })
        assertEquals(ModifierOp.GraphicsLayer(), decoded(op))
    }

    private fun assertRejected(field: String, json: String) {
        val errors = strictErrors(obj(json))
        assertTrue(errors.isNotEmpty(), "$field: $json passed")
        assertTrue(
            errors.any { field in it.message || field in it.path },
            "$field: not named in ${errors.map { it.message to it.path }}",
        )
    }

    @Test
    fun strictRejectsAFieldOutsideItsDomainAndNamesIt() {
        val cases =
            listOf(
                "alpha" to """{"type":"graphicsLayer","alpha":-0.1}""",
                "alpha" to """{"type":"graphicsLayer","alpha":1.5}""",
                "scaleX" to """{"type":"graphicsLayer","scaleX":"x"}""",
                "scaleX" to """{"type":"graphicsLayer","scaleX":true}""",
                "rotationZ" to """{"type":"graphicsLayer","rotationZ":1e39}""",
                "translationX" to """{"type":"graphicsLayer","translationX":"abc"}""",
                "shadowElevation" to """{"type":"graphicsLayer","shadowElevation":-1}""",
                "cameraDistance" to """{"type":"graphicsLayer","cameraDistance":0}""",
                "cameraDistance" to """{"type":"graphicsLayer","cameraDistance":-3}""",
                "compositingStrategy" to
                    """{"type":"graphicsLayer","compositingStrategy":"fast"}""",
                "clip" to """{"type":"graphicsLayer","clip":"yes"}""",
                "shape" to """{"type":"graphicsLayer","shape":{"type":"hexagon"}}""",
                "ambientShadowColor" to """{"type":"graphicsLayer","ambientShadowColor":"#XYZ"}""",
                "rotation" to """{"type":"graphicsLayer","rotation":10}""",
            )
        for ((field, json) in cases) assertRejected(field, json)
    }

    @Test
    fun strictNamesAReferenceFieldInTheErrorPath() {
        val refs =
            listOf(
                "shadowElevation" to """{"type":"graphicsLayer","shadowElevation":-1}""",
                "shape" to """{"type":"graphicsLayer","shape":{"type":"hexagon"}}""",
                "ambientShadowColor" to """{"type":"graphicsLayer","ambientShadowColor":"#XYZ"}""",
                "spotShadowColor" to """{"type":"graphicsLayer","spotShadowColor":"#XYZ"}""",
            )
        for ((field, json) in refs) {
            val errors = strictErrors(obj(json))
            assertTrue(errors.isNotEmpty(), "$field passed")
            assertTrue(errors.all { "/$field" in it.path }, "$field: ${errors.map { it.path }}")
        }
    }

    @Test
    fun strictAcceptsTheEdgesOfEachRange() {
        for (json in
            listOf(
                """{"type":"graphicsLayer","alpha":0}""",
                """{"type":"graphicsLayer","alpha":1}""",
                """{"type":"graphicsLayer","cameraDistance":0.001}""",
                """{"type":"graphicsLayer","compositingStrategy":"auto"}""",
                """{"type":"graphicsLayer","compositingStrategy":"offscreen"}""",
                """{"type":"graphicsLayer","compositingStrategy":"modulateAlpha"}""",
            )) {
            assertEquals(emptyList(), strictErrors(obj(json)).map { it.message }, json)
        }
        assertEquals(
            0.001f,
            layer(obj("""{"type":"graphicsLayer","cameraDistance":0.001}""")).cameraDistance,
        )
    }

    @Test
    fun theDecoderRepairsWhatStrictRejects() {
        assertEquals(0f, layer(obj("""{"type":"graphicsLayer","rotationZ":1e39}""")).rotationZ)
        assertEquals(
            8f,
            layer(obj("""{"type":"graphicsLayer","cameraDistance":-3}""")).cameraDistance,
        )
        assertEquals(
            "auto",
            layer(obj("""{"type":"graphicsLayer","compositingStrategy":"fast"}"""))
                .compositingStrategy,
        )
        assertEquals(false, layer(obj("""{"type":"graphicsLayer","clip":"yes"}""")).clip)
    }

    @Test
    fun aLinearGradientWithOnlyAnAnglePassesStrictAndDecodesTheAngle() {
        val op =
            obj(
                """{"type":"background","brush":{"type":"linearGradient","colors":[{"type":"color","value":"#FF0000"},{"type":"color","value":"#0000FF"}],"angleDegrees":90}}"""
            )
        assertEquals(emptyList(), strictErrors(op).map { it.message })
        val brush = assertIs<ModifierOp.Background>(decoded(op)).brush
        assertEquals(90f, assertIs<BrushSpec.LinearGradient>(brush).angleDegrees)
    }
}
