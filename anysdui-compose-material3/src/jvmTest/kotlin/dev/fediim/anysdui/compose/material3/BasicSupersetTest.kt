package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #2015: the Material 3 catalog is a superset of the A2UI basic catalog, so every upstream basic
 * example draws on a Material 3 surface with no foundation registration.
 */
@OptIn(ExperimentalTestApi::class)
class BasicSupersetTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun contract(path: String): File =
        listOf(File("../contract/$path"), File("contract/$path")).first { it.exists() }

    private fun parse(path: String): JsonObject =
        Json.parseToJsonElement(contract(path).readText()).jsonObject

    private val m3Catalog = parse("catalogs/compose-material3-catalog.json")
    private val m3Id = ComposeMaterial3Renderer.catalogId
    private val basicUrl = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

    private val removed =
        listOf(
            "M3Row",
            "M3Column",
            "M3Box",
            "M3Text",
            "M3Divider",
            "M3VerticalDivider",
            "M3Icon",
            "M3Button",
            "M3TextField",
            "M3Checkbox",
            "M3Slider",
            "M3Card",
        )

    private fun validator() =
        CatalogValidator.fromJsonString(
            contract("catalogs/compose-material3-catalog.json").readText()
        )

    private fun controller() =
        SduiTestController(listOf(CatalogRegistration(ComposeMaterial3Renderer, validator())))

    /** The `createSurface` payload of every example: two instruction blocks plus the fixture. */
    private fun examples(): List<JsonObject> {
        val instructions = parse("a2ui/basic_catalog.json")["instructions"]!!.jsonPrimitive.content
        val blocks =
            Regex("```json\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
                .findAll(instructions)
                .map { it.groupValues[1] }
                .toList()
        assertEquals(2, blocks.size, "the pinned basic catalog has two json examples")
        val messages =
            blocks.flatMap { Json.parseToJsonElement(it).jsonArray.map(JsonElement::jsonObject) } +
                parse("fixtures/basic-all-components.json")
        return messages.map { it["createSurface"]!!.jsonObject }
    }

    private fun components(create: JsonObject): List<JsonObject> =
        create["components"]!!.jsonArray.map { it.jsonObject }

    private fun dataModel(create: JsonObject): JsonObject? = create["dataModel"] as? JsonObject

    private fun refs(element: JsonElement): List<String> =
        when (element) {
            is JsonObject ->
                element.flatMap { (k, v) ->
                    if (k == "\$ref") listOf(v.jsonPrimitive.content) else refs(v)
                }
            is JsonArray -> element.flatMap(::refs)
            else -> emptyList()
        }

    @Test
    fun theCatalogDeclaresAllBasicAndFoundationComponentsAndNoneOfTheRemoved() {
        val keys = m3Catalog["components"]!!.jsonObject.keys
        val basic = parse("a2ui/basic_catalog.json")["components"]!!.jsonObject.keys
        val foundation =
            parse("catalogs/compose-foundation-catalog.json")["components"]!!.jsonObject.keys
        assertEquals(18, basic.size)
        assertEquals(23, foundation.size)
        assertEquals(emptySet(), basic - keys)
        assertEquals(emptySet(), foundation - keys)
        assertEquals(emptySet(), removed.toSet() intersect keys)
    }

    @Test
    fun includedSchemasRefTheMaterial3TypesFileNeverFoundations() {
        val included = m3Catalog["components"]!!.jsonObject.filterKeys { !it.startsWith("M3") }
        val all = refs(JsonObject(included))
        assertTrue(all.any { it.startsWith("anysdui_types.compose-material3.json") })
        assertEquals(emptyList(), all.filter { it.contains("compose-foundation") })
    }

    @Test
    fun everyBasicExampleValidatesStrictAndDrawsOnAMaterial3OnlyController() = runComposeUiTest {
        for (create in examples()) {
            val validator = validator()
            val strict =
                validator.validateTree(components(create), "main", ValidationMode.STRICT, m3Id)
            assertTrue(strict.isValid, "STRICT: ${strict.errors}")

            val controller = controller()
            controller.createSurface(components(create), dataModel(create), catalogId = m3Id)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val messages = controller.errors.map { it.message }
            assertFalse(
                messages.any { "Unknown component" in it || "Catalog not found" in it },
                "$messages",
            )
            onAllNodesWithText("Unknown component", substring = true).assertCountEquals(0)
            controller.close()
        }
    }

    @Test
    fun aRemovedM3NameIsAnUnknownComponent() = runComposeUiTest {
        val create = examples().first()
        val renamed =
            components(create).map {
                if (it["component"] == JsonPrimitive("TextField")) {
                    JsonObject(it + ("component" to JsonPrimitive("M3Text")))
                } else it
            }
        val strict = validator().validateTree(renamed, "main", ValidationMode.STRICT, m3Id)
        assertFalse(strict.isValid)
        assertTrue(strict.errors.all { "Unknown component" in it.message }, "${strict.errors}")
        assertTrue(strict.errors.any { "M3Text" in it.message }, "${strict.errors}")
    }

    @Test
    fun aBasicUrlDocumentOnAMaterial3OnlyControllerIsRefused() = runComposeUiTest {
        val create = examples().first()
        val controller = controller()
        controller.createSurface(components(create), dataModel(create), catalogId = basicUrl)
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(listOf("Catalog not found: $basicUrl"), controller.errors.map { it.message })
        onAllNodesWithText("Unknown component", substring = true).assertCountEquals(0)
        controller.close()
    }
}
