package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.pointerSegment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1459: the `meshGradient` BrushRef through STRICT validation on `background` and `border`. */
class MeshGradientValidationTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:mesh-brush:1.0.0",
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

    private fun brushOps(brush: String): List<JsonObject> =
        listOf(
            obj("""{"type":"background","brush":$brush}"""),
            obj("""{"type":"border","width":1,"brush":$brush}"""),
        )

    private fun errorsFor(brush: String): List<A2uiError.Validation> =
        brushOps(brush).flatMap { strictErrors(it) }

    private fun assertRejected(brush: String, field: String) {
        for (op in brushOps(brush)) {
            val errors = strictErrors(op)
            assertTrue(errors.isNotEmpty(), "accepted: $brush")
            assertTrue(errors.any { field in it.path }, "$field not in ${errors.map { it.path }}")
        }
    }

    private fun colors(count: Int): String {
        val items = List(count) { """{"type":"color","value":"#F03C3C"}""" }
        return """"colors":[${items.joinToString(",")}]"""
    }

    /** A mesh brush from its fields; an empty field is left out. */
    private fun mesh(vararg fields: String): String =
        """{"type":"meshGradient",${fields.filter { it.isNotEmpty() }.joinToString(",")}}"""

    /** Positions on an even grid, whose first and last coordinates are 0 and 1. */
    private fun evenPositions(rows: Int, columns: Int): String {
        val items =
            (0..rows).flatMap { row ->
                (0..columns).map { column ->
                    "[${column.toDouble() / columns},${row.toDouble() / rows}]"
                }
            }
        return """"positions":[${items.joinToString(",")}]"""
    }

    private fun decoded(brush: String): BrushSpec.MeshGradient =
        assertIs<BrushSpec.MeshGradient>(decodeBrushSpec(obj(brush)))

    @Test
    fun everyShapeWithAndWithoutPositionsValidatesAndDecodes() {
        for ((rows, columns) in listOf(1 to 1, 4 to 4, 1 to 4, 4 to 1, 2 to 2)) {
            val count = (rows + 1) * (columns + 1)
            for (positions in listOf("", evenPositions(rows, columns))) {
                for (bicubic in listOf("", """"bicubic":true""", """"bicubic":false""")) {
                    val brush =
                        mesh(
                            "\"rows\":$rows",
                            "\"columns\":$columns",
                            colors(count),
                            positions,
                            bicubic,
                        )
                    assertEquals(emptyList(), errorsFor(brush), brush)
                    val spec = decoded(brush)
                    assertEquals(rows, spec.rows)
                    assertEquals(columns, spec.columns)
                    assertEquals(count, spec.colors.size)
                    assertEquals(if (positions.isEmpty()) null else count, spec.positions?.size)
                    assertEquals(bicubic.endsWith("true"), spec.bicubic)
                }
            }
        }
    }

    @Test
    fun theFirstAndLastPositionKeepTheirCoordinates() {
        val spec = decoded(mesh(""""rows":1""", """"columns":1""", colors(4), evenPositions(1, 1)))
        assertEquals(
            listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f),
            spec.positions,
        )
    }

    @Test
    fun theIssuesTwoByTwoExampleValidates() {
        val brush =
            mesh(
                """"rows":2""",
                """"columns":2""",
                colors(9),
                """"positions":[[0,0],[0.5,0],[1,0],[0,0.5],[0.4,0.6],[1,0.5],[0,1],[0.5,1],[1,1]]""",
                """"bicubic":false""",
            )
        assertEquals(emptyList(), errorsFor(brush))
    }

    @Test
    fun rowsAndColumnsThatAreNoWholeNumberFromOneToFourAreRejectedAtTheirField() {
        for (field in listOf("rows", "columns")) {
            val other = if (field == "rows") "columns" else "rows"
            for (bad in listOf("0", "5", "2.5", "\"2\"", "1e39", "true", "null")) {
                assertRejected(mesh("\"$field\":$bad", "\"$other\":1", colors(4)), field)
            }
            assertRejected(mesh("\"$other\":1", colors(4)), field)
        }
    }

    @Test
    fun aRowCountOfFiveGivesARowsErrorAndNoVertexCountError() {
        for (op in brushOps(mesh(""""rows":5""", """"columns":1""", colors(12)))) {
            val paths = strictErrors(op).map { it.path }
            assertTrue(paths.any { "rows" in it }, "$paths")
            assertTrue(paths.none { "colors" in it }, "$paths")
        }
    }

    @Test
    fun colorsThatDoNotMatchTheVertexCountAreRejectedAtColors() {
        val grid = """"rows":1,"columns":1"""
        assertRejected(mesh(grid, colors(3)), "colors")
        assertRejected(mesh(grid, colors(5)), "colors")
        assertRejected(mesh(""""rows":4,"columns":4""", colors(26)), "colors")
        assertRejected(mesh(grid, """"colors":"x""""), "colors")
        assertRejected(mesh(grid), "colors")
        assertRejected(
            mesh(
                grid,
                """"colors":["#XYZ",{"type":"color","value":"#F03C3C"},{"type":"color","value":"#F03C3C"},{"type":"color","value":"#F03C3C"}]""",
            ),
            "colors/0",
        )
        assertRejected(mesh(""""rows":2,"columns":1""", colors(4)), "colors")
    }

    @Test
    fun anOversizedColorsArrayGetsOneErrorAndNoPerItemWalk() {
        for (op in brushOps(mesh(""""rows":1,"columns":1""", colors(2_000)))) {
            assertEquals(1, strictErrors(op).size)
        }
    }

    @Test
    fun positionsThatAreMalformedAreRejectedAtTheirField() {
        val grid = """"rows":1,"columns":1"""
        assertRejected(mesh(grid, colors(4), """"positions":[[0,0],[1,0],[0,1]]"""), "positions")
        assertRejected(mesh(grid, colors(4), """"positions":"x""""), "positions")
        assertRejected(mesh(grid, colors(4), """"positions":null"""), "positions")
        for (item in
            listOf("[0]", "[0,0,0]", "\"x\"", "[1.5,0]", "[-0.1,0]", "[0,\"0.5\"]", "[1e39,0]")) {
            assertRejected(
                mesh(grid, colors(4), """"positions":[$item,[1,0],[0,1],[1,1]]"""),
                "positions/0",
            )
        }
    }

    @Test
    fun aBicubicThatIsNoBooleanIsRejected() {
        val grid = """"rows":1,"columns":1"""
        for (bad in listOf("\"true\"", "1", "null")) {
            assertRejected(mesh(grid, colors(4), "\"bicubic\":$bad"), "bicubic")
        }
    }

    @Test
    fun undeclaredKeysAreRejectedAtTheKey() {
        val grid = """"rows":1,"columns":1"""
        assertRejected(mesh(grid, colors(4), """"source":"half4 main(float2 p){}""""), "source")
        assertRejected(mesh(grid, colors(4), """"controlPoints":[]"""), "controlPoints")
    }

    @Test
    fun anUndeclaredKeyAtAnEmptyPathIsAnEscapedPointerSegment() {
        val key = "a/b\n"
        val brush =
            JsonObject(obj(mesh(""""rows":1,"columns":1""", colors(4))) + (key to JsonPrimitive(1)))
        val errors = validator.validateBrushRef(brush)
        assertEquals(listOf(pointerSegment(echoedId(key)!!)), errors.map { it.path })
    }

    @Test
    fun theDecoderClampsRowsAndColumns() {
        val nine = decoded(mesh(""""rows":9""", """"columns":9""", colors(25)))
        assertEquals(4, nine.rows)
        assertEquals(4, nine.columns)
        val zero = decoded(mesh(""""rows":0""", """"columns":0""", colors(4)))
        assertEquals(1, zero.rows)
        assertEquals(1, zero.columns)
    }

    @Test
    fun theDecoderThrowsForAWrongCountOrAMissingField() {
        val grid = """"rows":1,"columns":1"""
        assertFailsWith<SduiDecodeException> { decodeBrushSpec(obj(mesh(grid, colors(3)))) }
        assertFailsWith<SduiDecodeException> { decodeBrushSpec(obj(mesh(grid))) }
        assertFailsWith<SduiDecodeException> {
            decodeBrushSpec(obj(mesh(grid, colors(4), """"positions":[[0,0]]""")))
        }
        assertFailsWith<SduiDecodeException> {
            decodeBrushSpec(obj(mesh(""""columns":1""", colors(4))))
        }
        assertFailsWith<SduiDecodeException> {
            decodeBrushSpec(obj(mesh(""""rows":"1"""", """"columns":1""", colors(4))))
        }
    }

    @Test
    fun theDecoderClampsCoordinatesAndKeepsMalformedOnesAsNaN() {
        val grid = """"rows":1,"columns":1"""
        val spec =
            decoded(
                mesh(
                    grid,
                    colors(4),
                    """"positions":[[1.5,-1],[0,"0.5"],"x",[0.25,0.75]]""",
                )
            )
        val positions = spec.positions!!
        assertEquals(1f to 0f, positions[0])
        assertEquals(0f, positions[1].first)
        assertTrue(positions[1].second.isNaN())
        assertTrue(positions[2].first.isNaN() && positions[2].second.isNaN())
        assertEquals(0.25f to 0.75f, positions[3])
    }

    @Test
    fun theDecoderReadsABadPositionsOrBicubicAsAbsent() {
        val grid = """"rows":1,"columns":1"""
        val spec = decoded(mesh(grid, colors(4), """"positions":"x"""", """"bicubic":"true""""))
        assertNull(spec.positions)
        assertEquals(false, spec.bicubic)
    }

    @Test
    fun modifierOpsDecodeAMeshBackgroundAndBorder() {
        for (op in brushOps(mesh(""""rows":1,"columns":1""", colors(4)))) {
            val decoded = decodeModifierOps(buildJsonArray { add(op) }).getOrThrow().single()
            val brush =
                when (decoded) {
                    is ModifierOp.Background -> decoded.brush
                    is ModifierOp.Border -> decoded.brush
                    else -> null
                }
            assertIs<BrushSpec.MeshGradient>(brush)
        }
    }
}
