package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.runtime.conformance.ConformanceSuite
import dev.fediim.anysdui.runtime.conformance.JsonCompare
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * MIG-05c, re-pinned in #1205: the typed basic catalog serializes to upstream's v1.0
 * validation-schema golden.
 */
class TypedBasicCatalogTest {

    private val expectedName = "validation_schema/test_v10_basic_validation_schema.json"

    private val expected: JsonObject =
        Json.parseToJsonElement(
                File(ConformanceSuite.suiteDir, "test_data/$expectedName").readText()
            )
            .jsonObject

    private fun build(components: List<ComponentDecl>, functions: List<FunctionDecl>): JsonObject =
        catalogSchema(BASIC_CATALOG_ID, components, functions)

    private fun matches(document: JsonObject): Boolean = JsonCompare.equal(document, expected)

    /** Path of the first place [actual] and [expected] differ, for the failure message only. */
    private fun firstDifference(
        actual: JsonElement?,
        expected: JsonElement?,
        path: String,
    ): String? =
        when {
            actual is JsonObject && expected is JsonObject ->
                (actual.keys + expected.keys).firstNotNullOfOrNull { key ->
                    if (key !in actual || key !in expected)
                        "$path/$key (only in ${if (key in actual) "actual" else "expected"})"
                    else firstDifference(actual[key], expected[key], "$path/$key")
                }
            actual is JsonArray && expected is JsonArray ->
                if (actual.size != expected.size)
                    "$path (size ${actual.size}, expected ${expected.size})"
                else
                    actual.indices.firstNotNullOfOrNull {
                        firstDifference(actual[it], expected[it], "$path/$it")
                    }
            else ->
                if (JsonCompare.equal(actual, expected)) null
                else "$path: $actual, expected $expected"
        }

    @Test
    fun serializesToUpstreamsValidationSchemaGolden() {
        val actual = TypedBasicCatalog.catalogSchema()
        assertTrue(matches(actual), "first difference at ${firstDifference(actual, expected, "$")}")
    }

    @Test
    fun everyComponentPropertyFunctionAndArgumentIsNeeded() {
        assertEquals(18, BASIC_COMPONENTS.size)
        assertEquals(14, BASIC_FUNCTIONS.size)
        assertTrue(matches(build(BASIC_COMPONENTS, BASIC_FUNCTIONS)))
        for (component in BASIC_COMPONENTS) {
            assertFalse(
                matches(build(BASIC_COMPONENTS - component, BASIC_FUNCTIONS)),
                component.name,
            )
            for (property in component.properties) {
                val without = BASIC_COMPONENTS.map {
                    if (it === component) ComponentDecl(it.name, it.properties - property) else it
                }
                assertFalse(
                    matches(build(without, BASIC_FUNCTIONS)),
                    "${component.name}.${property.name}",
                )
            }
        }
        for (function in BASIC_FUNCTIONS) {
            assertFalse(matches(build(BASIC_COMPONENTS, BASIC_FUNCTIONS - function)), function.name)
            for (argument in function.args) {
                val without = BASIC_FUNCTIONS.map {
                    if (it === function) FunctionDecl(it.name, it.args - argument) else it
                }
                assertFalse(
                    matches(build(BASIC_COMPONENTS, without)),
                    "${function.name}.${argument.name}",
                )
            }
        }
    }

    @Test
    fun definitionsAreTheClosureOfWhatIsReferenced() {
        val all = build(BASIC_COMPONENTS, BASIC_FUNCTIONS).getValue("\$defs").jsonObject
        val withoutPicker =
            build(BASIC_COMPONENTS.filter { it.name != "ChoicePicker" }, BASIC_FUNCTIONS)
                .getValue("\$defs")
                .jsonObject
        assertTrue("DynamicStringList" in all)
        assertFalse("DynamicStringList" in withoutPicker)
    }

    /**
     * Every file under a `*Main` source set of the runtime and of `anysdui-validation`, resources
     * included.
     */
    private val mainFiles: List<File> =
        listOf("anysdui-runtime/src", "anysdui-validation/src")
            .flatMap {
                File(ConformanceSuite.repoRoot, it)
                    .listFiles { file -> file.isDirectory && file.name.endsWith("Main") }!!
                    .toList()
            }
            .flatMap { dir -> dir.walk().filter { it.isFile } }

    private fun catalogFile(name: String): String =
        mainFiles.single { it.name == name && it.parentFile.name == "catalog" }.readText()

    @Test
    fun noMainSourceLoadsOrEmbedsTheExpectedDocument() {
        assertTrue(mainFiles.size >= 20, "scanned ${mainFiles.size} files")
        assertEquals(
            emptyList(),
            mainFiles
                .filter { "test_v10_basic_validation_schema" in it.readText() }
                .map { it.name },
        )
        val declarations =
            listOf("BasicCatalogTypes.kt", "BasicCatalogComponents.kt", "BasicCatalogFunctions.kt")
        for (name in declarations) {
            for (builder in listOf("buildJsonObject", "JsonObject(", "buildJsonArray")) {
                assertFalse(builder in catalogFile(name), "$name uses $builder")
            }
        }
        for (name in declarations + listOf("CatalogSchemaModel.kt", "TypedBasicCatalog.kt")) {
            for (parser in listOf("parseToJsonElement", "decodeFromString")) {
                assertFalse(parser in catalogFile(name), "$name uses $parser")
            }
        }
    }
}
