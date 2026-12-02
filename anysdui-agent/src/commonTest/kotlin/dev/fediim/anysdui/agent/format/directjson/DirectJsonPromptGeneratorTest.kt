package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.REF
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A catalog built without a provider, so no reference check has run over it. */
internal fun promptCatalog(
    components: Map<String, JsonObject>,
    definitions: Map<String, JsonElement> = emptyMap(),
    functions: Map<String, JsonObject> = emptyMap(),
    instructions: String? = null,
    catalogId: String = "test/catalog",
): RcCatalog =
    RcCatalog(
        catalogId,
        "1.0",
        components,
        functions,
        JsonObject(emptyMap()),
        JsonObject(definitions),
        instructions,
    )

internal fun entry(
    properties: Map<String, JsonElement> = emptyMap(),
    more: JsonObjectBuilder.() -> Unit = {},
): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", JsonObject(properties))
    more()
}

internal fun refTo(target: String): JsonObject = buildJsonObject { put(REF, target) }

internal fun described(text: String, type: String = "string"): JsonObject = buildJsonObject {
    put("type", type)
    put("description", text)
}

internal fun String.occurrences(marker: String): Int = split(marker).size - 1

class DirectJsonPromptGeneratorTest {
    private val thing = promptCatalog(mapOf("Thing" to entry()))

    private fun assertInOrder(snippet: String, vararg markers: String) {
        var from = 0
        for (marker in markers) {
            val at = snippet.indexOf(marker, from)
            assertTrue(at >= 0, "$marker is missing or out of order in $snippet")
            from = at + marker.length
        }
    }

    @Test
    fun partsComeInTheOrderGiven() {
        val one =
            promptCatalog(
                mapOf("One" to entry(mapOf("p" to refTo("#/\$defs/Shared")))),
                definitions = mapOf("Shared" to described("SHARED")),
                instructions = "INSTR-ONE",
                catalogId = "a/one",
            )
        val two = promptCatalog(mapOf("Two" to entry()), catalogId = "b/two")
        val snippet =
            DirectJsonPromptGenerator(
                    listOf(one, two),
                    examples =
                        listOf(listOf(DeleteSurface("first")), listOf(DeleteSurface("second"))),
                )
                .generate()
        assertInOrder(
            snippet,
            "</a2ui-json>",
            "<a2ui_schema>",
            "Catalog a/one (protocol 1.0)",
            "INSTR-ONE",
            "One: ",
            "Catalog b/two",
            "Two: ",
            "Types:",
            "- \"Shared\": ",
            "</a2ui_schema>",
            "Examples:",
            "first",
            "second",
        )
        assertEquals(2, snippet.substringAfter("Examples:").occurrences("<a2ui-json>\n["))
    }

    @Test
    fun aComponentIsDescribedAsTheServerDescribesIt() {
        val catalog =
            promptCatalog(
                mapOf(
                    "Thing" to
                        entry(
                            mapOf(
                                "label" to
                                    buildJsonObject {
                                        put("type", "string")
                                        put("default", "x")
                                        put("description", "The\n  label")
                                    },
                                "kind" to
                                    buildJsonObject {
                                        putJsonArray("enum") {
                                            add(JsonPrimitive("a"))
                                            add(JsonPrimitive("b"))
                                        }
                                        putJsonObject("x-enumDescriptions") { put("a", "first") }
                                    },
                                "children" to
                                    buildJsonObject {
                                        put(REF, "common_types.json#/\$defs/ChildList")
                                        put("description", "Kids.")
                                        put("x-scope", "RowScope")
                                    },
                            )
                        ) {
                            put("description", "A  thing\n here")
                            putJsonArray("required") {
                                listOf("component", "id", "label").forEach {
                                    add(JsonPrimitive(it))
                                }
                            }
                            putJsonObject("x-example") { put("component", "Thing") }
                        }
                )
            )
        val snippet = DirectJsonPromptGenerator(listOf(catalog)).generate()
        assertInOrder(
            snippet,
            "Thing: A thing here\n",
            "Required: label\n",
            "Properties:\n",
            "- label (string, default \"x\"): The label\n",
            "- kind (enum): \n    - a: first\n    - b\n",
            "- children (ChildList): Kids. Slot: list of child component ids, laid out in RowScope.\n",
            "Example: {\"component\":\"Thing\"}\n",
        )
    }

    @Test
    fun everyAllOfPartContributesItsPropertiesAndRequiredNames() {
        val catalog =
            promptCatalog(
                mapOf(
                    "Thing" to
                        entry(mapOf("own" to described("o"))) {
                            put(
                                "allOf",
                                buildJsonArray {
                                    add(
                                        entry(mapOf("inline" to described("i"))) {
                                            putJsonArray("required") {
                                                add(JsonPrimitive("inline"))
                                            }
                                        }
                                    )
                                    add(refTo("#/\$defs/Mixin"))
                                    add(refTo("#/\$defs/Alias"))
                                },
                            )
                        }
                ),
                definitions =
                    mapOf(
                        "Mixin" to
                            entry(mapOf("mixed" to described("m"))) {
                                putJsonArray("required") { add(JsonPrimitive("mixed")) }
                            },
                        "Alias" to refTo("#/\$defs/Aliased"),
                        "Aliased" to entry(mapOf("aliased" to described("a"))),
                    ),
            )
        val snippet = DirectJsonPromptGenerator(listOf(catalog)).generate()
        assertInOrder(
            snippet,
            "Required: inline, mixed\n",
            "- own (",
            "- inline (",
            "- mixed (",
            "- aliased (",
        )
        assertFalse("Types:" in snippet, snippet)
    }

    @Test
    fun aNestedPropertyAlsoGetsItsSchema() {
        val items = buildJsonObject {
            put("type", "array")
            put("description", "D")
            putJsonObject("items") {
                put("type", "object")
                putJsonObject("properties") { putJsonObject("title") { put("type", "string") } }
            }
        }
        val snippet =
            DirectJsonPromptGenerator(
                    listOf(promptCatalog(mapOf("Thing" to entry(mapOf("items" to items)))))
                )
                .generate()
        assertInOrder(
            snippet,
            "- items (array): D\n",
            "    schema: {\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\"}}}}\n",
        )
    }

    @Test
    fun aFunctionIsOneLineWithItsOptionalArgumentsMarked() {
        val add = buildJsonObject {
            put("description", "Adds.")
            put("returnType", "number")
            putJsonObject("properties") {
                putJsonObject("@call") { put("const", "add") }
                putJsonObject("args") {
                    putJsonObject("properties") {
                        putJsonObject("a") { put("type", "number") }
                        putJsonObject("b") { put("type", "number") }
                    }
                    putJsonArray("required") { add(JsonPrimitive("a")) }
                }
            }
        }
        val snippet =
            DirectJsonPromptGenerator(
                    listOf(
                        promptCatalog(mapOf("Thing" to entry()), functions = mapOf("add" to add))
                    )
                )
                .generate()
        assertTrue(
            "Functions:\n- add(a: number, b?: number) -> number: Adds.\n" in snippet,
            snippet,
        )
    }

    @Test
    fun onlyAllowedMessagesAreNamed() {
        val snippet =
            DirectJsonPromptGenerator(
                    listOf(thing),
                    allowedMessages = listOf("deleteSurface", "createSurface"),
                )
                .generate()
        assertInOrder(snippet, "- createSurface ", "- deleteSurface ")
        assertFalse("updateComponents" in snippet)
        assertFalse("updateDataModel" in snippet)

        val all = DirectJsonPromptGenerator(listOf(thing)).generate()
        assertInOrder(
            all,
            "- createSurface ",
            "- updateComponents ",
            "- updateDataModel ",
            "- deleteSurface ",
        )
    }

    @Test
    fun anAllowListThatIsEmptyOrNamesAnotherMessageIsRefused() {
        assertFailsWith<IllegalArgumentException> {
            DirectJsonPromptGenerator(listOf(thing), allowedMessages = emptyList())
        }
        val refusal =
            assertFailsWith<IllegalArgumentException> {
                DirectJsonPromptGenerator(
                    listOf(thing),
                    allowedMessages = listOf("createSurface", "call\nFunction"),
                )
            }
        assertTrue("callFunction" in refusal.message.orEmpty(), refusal.message)
    }

    @Test
    fun noCatalogIsRefused() {
        assertFailsWith<A2uiCatalogException> { DirectJsonPromptGenerator(emptyList()) }
    }

    @Test
    fun twoCallsReturnTheSameSnippet() {
        val generator =
            DirectJsonPromptGenerator(
                listOf(
                    promptCatalog(
                        mapOf("Thing" to entry(mapOf("p" to refTo("#/\$defs/Shared")))),
                        mapOf("Shared" to described("S")),
                    )
                ),
                examples = listOf(listOf(DeleteSurface("s"))),
            )
        assertEquals(generator.generate(), generator.generate())
    }

    @Test
    fun anExampleTheEncoderRefusesIsRefusedWithoutACause() {
        val generator =
            DirectJsonPromptGenerator(
                listOf(thing),
                examples = listOf(listOf(UpdateDataModel("s", "/", JsonPrimitive(Double.NaN)))),
            )
        val refusal = assertFailsWith<IllegalArgumentException> { generator.generate() }
        assertEquals(null, refusal.cause)
    }

    @Test
    fun aRefToAnotherDocumentKeepsItsExternalMark() {
        val snippet =
            DirectJsonPromptGenerator(
                    listOf(
                        promptCatalog(
                            mapOf(
                                "Thing" to entry(mapOf("p" to refTo("other.json#/\$defs/Unknown")))
                            )
                        )
                    )
                )
                .generate()
        assertTrue("- p (Unknown (external type)): " in snippet, snippet)
    }

    @Test
    fun aCommonTypesRefResolvesByDefault() {
        val catalog =
            promptCatalog(
                mapOf(
                    "Thing" to entry(mapOf("p" to refTo("common_types.json#/\$defs/ComponentId")))
                )
            )
        val snippet = DirectJsonPromptGenerator(listOf(catalog)).generate()
        assertTrue("- p (ComponentId): " in snippet, snippet)
        assertTrue("\n- \"ComponentId\": " in snippet, snippet)
    }

    @Test
    fun emptyMapOmitsTheDefaultAndAPassedMapReplacesIt() {
        val catalog =
            promptCatalog(
                mapOf(
                    "Thing" to entry(mapOf("p" to refTo("common_types.json#/\$defs/DynamicString")))
                )
            )
        assertTrue(
            "DynamicString (external type)" in
                DirectJsonPromptGenerator(listOf(catalog), referencedDocuments = emptyMap())
                    .generate()
        )
        val other = JsonObject(mapOf("\$defs" to JsonObject(mapOf("X" to described("x")))))
        val replaced =
            DirectJsonPromptGenerator(
                    listOf(catalog),
                    referencedDocuments = mapOf("x.json" to other),
                )
                .generate()
        assertTrue("DynamicString (external type)" in replaced, replaced)
    }

    @Test
    fun aTypeNameWithAQuoteOrBackslashIsEscapedInItsHeading() {
        val catalog =
            promptCatalog(
                mapOf("Thing" to entry(mapOf("p" to refTo("#/\$defs/a\"b\\c")))),
                definitions = mapOf("a\"b\\c" to described("odd")),
            )
        val snippet = DirectJsonPromptGenerator(listOf(catalog)).generate()
        assertTrue("\n- \"a\\\"b\\\\c\": " in snippet, snippet)
    }
}
