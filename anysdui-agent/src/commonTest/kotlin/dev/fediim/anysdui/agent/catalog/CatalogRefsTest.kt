package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.DEFS
import dev.fediim.anysdui.agent.REF
import dev.fediim.anysdui.agent.catalogDocument
import dev.fediim.anysdui.agent.componentEntry
import dev.fediim.anysdui.agent.localRef
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class CatalogRefsTest {
    private val plain = buildJsonObject { put("type", "object") }

    // The walk must see what the validator sees, so every case goes through fromJson and toSchema.
    private fun check(document: JsonObject, maxLinks: Int = 64) =
        requireBoundedRefChains(RcCatalog.fromJson(document).toSchema(), maxLinks, 64)

    private fun assertRefused(document: JsonObject, maxLinks: Int = 64) {
        assertFailsWith<A2uiCatalogException> { check(document, maxLinks) }
    }

    private fun chain(links: Int): Map<String, JsonElement> =
        (0 until links).associate {
            "d$it" to if (it == links - 1) plain else localRef("d${it + 1}")
        }

    @Test
    fun refusesASelfReference() =
        assertRefused(catalogDocument(mapOf("Text" to localRef("a")), mapOf("a" to localRef("a"))))

    @Test
    fun refusesATwoStepCycle() =
        assertRefused(
            catalogDocument(
                mapOf("Text" to localRef("a")),
                mapOf("a" to localRef("b"), "b" to localRef("a")),
            )
        )

    @Test
    fun refusesAVeryLongChainWithoutOverflowingTheStack() =
        assertRefused(catalogDocument(mapOf("Text" to localRef("d0")), chain(10_000)))

    @Test
    fun refusesACycleInAComponentsOwnDefinitions() {
        val entry = buildJsonObject {
            put(REF, "#/$DEFS/own")
            putJsonObject(DEFS) { put("own", localRef("own")) }
        }
        assertRefused(catalogDocument(mapOf("Text" to entry)))
    }

    @Test
    fun refusesACycleThroughTheTheme() =
        assertRefused(catalogDocument { put("theme", localRef("theme")) })

    @Test
    fun refusesASelfReferenceWhoseKeyHasASlash() =
        assertRefused(
            catalogDocument(mapOf("Text" to localRef("a/b")), mapOf("a/b" to localRef("a/b")))
        )

    @Test
    fun refusesACycleReachedFromAnAllOfItem() {
        val entry = buildJsonObject { putJsonArray("allOf") { add(localRef("a")) } }
        assertRefused(catalogDocument(mapOf("Text" to entry), mapOf("a" to localRef("a"))))
    }

    @Test
    fun refusesACycleAmongDefinitionsNoComponentUses() =
        assertRefused(catalogDocument(definitions = mapOf("a" to localRef("a"))))

    @Test
    fun acceptsADefinitionSharedByTwoComponents() =
        check(
            catalogDocument(
                mapOf("Text" to localRef("shared"), "Card" to localRef("shared")),
                mapOf("shared" to plain),
            )
        )

    @Test
    fun acceptsAChainOfExactlyTheBoundAndRefusesOneMore() {
        check(catalogDocument(mapOf("Text" to localRef("d0")), chain(3)), maxLinks = 3)
        assertRefused(catalogDocument(mapOf("Text" to localRef("d0")), chain(4)), maxLinks = 3)
    }

    @Test
    fun countsLinksFromAnAllOfItem() {
        fun entry() = buildJsonObject { putJsonArray("allOf") { add(localRef("d0")) } }
        check(catalogDocument(mapOf("Text" to entry()), chain(3)), maxLinks = 3)
        assertRefused(catalogDocument(mapOf("Text" to entry()), chain(4)), maxLinks = 3)
    }

    private fun sharing(components: Int, shared: JsonObject, viaAllOf: Boolean = false) =
        catalogDocument(
            (0 until components).associate {
                "C$it" to
                    if (viaAllOf)
                        buildJsonObject { putJsonArray("allOf") { add(localRef("shared")) } }
                    else localRef("shared")
            },
            mapOf("shared" to shared),
        )

    @Test
    fun refusesComponentsThatRepeatTooManyPropertiesOfASharedDefinition() {
        val shared = buildJsonObject {
            putJsonObject("properties") { repeat(256) { put("p$it", plain) } }
        }
        // Each component costs one link and 256 properties: 255 of them are 65,535 entries, 256 are
        // over.
        check(sharing(255, shared))
        assertRefused(sharing(256, shared))
        assertRefused(sharing(256, shared, viaAllOf = true))
    }

    @Test
    fun refusesComponentsThatRepeatTooManyRequiredNames() {
        val shared = buildJsonObject {
            putJsonArray("required") { repeat(300) { add(JsonPrimitive("p$it")) } }
        }
        check(sharing(200, shared))
        assertRefused(sharing(300, shared))
    }

    @Test
    fun refusesComponentsThatRepeatTooManyEnumValues() {
        val shared = buildJsonObject {
            putJsonObject("properties") {
                putJsonObject("p") {
                    putJsonArray("enum") { repeat(300) { add(JsonPrimitive(it)) } }
                }
            }
        }
        check(sharing(200, shared))
        assertRefused(sharing(300, shared))
    }

    @Test
    fun refusesManyStartsOverALongChainOfEmptyDefinitions() {
        fun entry(starts: Int) = buildJsonObject {
            putJsonArray("allOf") { repeat(starts) { add(localRef("d0")) } }
        }
        // 60 links per start and nothing else to copy.
        check(catalogDocument(mapOf("Text" to entry(1_000)), chain(60)))
        assertRefused(catalogDocument(mapOf("Text" to entry(20_000)), chain(60)))
    }

    /**
     * #934: the walk and the runtime's loader refuse a `$ref` at the same length, local or not. The
     * reference is a definition's own, reached from a component, and both read the same
     * `toSchema()` output.
     */
    @Test
    fun refusesAReferenceOneCharacterLongerThanTheValidatorAccepts() {
        fun schema(reference: String) =
            RcCatalog.fromJson(
                    catalogDocument(
                        mapOf("Text" to localRef("a")),
                        mapOf("a" to buildJsonObject { put(REF, reference) }),
                    )
                )
                .toSchema()
        // A bare string names another document, which a catalog may not reference.
        for (prefix in listOf("#/$DEFS/", "common_types.json#/$DEFS/")) {
            val atTheBound = prefix + "x".repeat(MAX_VALIDATOR_REF_CHARS - prefix.length)
            requireBoundedRefChains(schema(atTheBound), 64, 64)
            CatalogValidator.fromJsonObject(schema(atTheBound))

            val refusal =
                assertFailsWith<A2uiCatalogException> {
                    requireBoundedRefChains(schema(atTheBound + "x"), 64, 64)
                }
            assertTrue(
                refusal.message!!.length < 100,
                "the message repeats nothing of the reference",
            )
            assertFailsWith<IllegalArgumentException> {
                CatalogValidator.fromJsonObject(schema(atTheBound + "x"))
            }
        }
    }

    /**
     * #970: the walk and the runtime's loader refuse a property or `required` name in a definition
     * at the same length; a component's own name is read once and is accepted by both.
     */
    @Test
    fun refusesAPropertyNameOneCharacterLongerThanTheValidatorAccepts() {
        fun schema(name: String, required: Boolean, own: Boolean = false): JsonObject {
            val holder = buildJsonObject {
                if (required) putJsonArray("required") { add(JsonPrimitive(name)) }
                else putJsonObject("properties") { putJsonObject(name) { put("type", "string") } }
            }
            return RcCatalog.fromJson(
                    if (own) catalogDocument(mapOf("Text" to holder))
                    else catalogDocument(mapOf("Text" to localRef("a")), mapOf("a" to holder))
                )
                .toSchema()
        }
        for (required in listOf(false, true)) {
            val atTheBound = "x".repeat(MAX_VALIDATOR_PROPERTY_NAME_CHARS)
            requireBoundedRefChains(schema(atTheBound, required), 64, 64)
            CatalogValidator.fromJsonObject(schema(atTheBound, required))

            val refusal =
                assertFailsWith<A2uiCatalogException> {
                    requireBoundedRefChains(schema(atTheBound + "x", required), 64, 64)
                }
            assertTrue(
                refusal.message!!.length < 100 && "x".repeat(70) !in refusal.message!!,
                "the message repeats nothing of the name",
            )
            assertFailsWith<IllegalArgumentException> {
                CatalogValidator.fromJsonObject(schema(atTheBound + "x", required))
            }

            val own = schema(atTheBound + "x", required, own = true)
            requireBoundedRefChains(own, 64, 64)
            CatalogValidator.fromJsonObject(own)
        }
    }

    /**
     * #862: a `$ref` longer than the validator accepts is refused wherever it sits in the document,
     * followed or not: as a property's own, in a property schema's `items`, in a definition only a
     * property reaches, and in a function's argument schema. The walk and the runtime's loader
     * refuse the same documents.
     */
    @Test
    fun refusesALongReferenceOutsideTheChains() {
        fun withProperty(property: JsonObject, definitions: Map<String, JsonElement> = emptyMap()) =
            catalogDocument(
                mapOf(
                    "Text" to
                        buildJsonObject {
                            put("type", "object")
                            putJsonObject("properties") {
                                putJsonObject("component") { put("const", "Text") }
                                put("p", property)
                            }
                        }
                ),
                definitions,
            )
        fun ref(reference: JsonElement) = buildJsonObject { put(REF, reference) }
        fun documents(reference: JsonElement): Map<String, JsonObject> =
            mapOf(
                "a property's own" to withProperty(ref(reference)),
                "a property schema's items" to
                    withProperty(
                        buildJsonObject {
                            put("type", "array")
                            put("items", ref(reference))
                        }
                    ),
                "a definition only a property reaches" to
                    withProperty(
                        buildJsonObject {
                            put("type", "array")
                            put("items", localRef("only"))
                        },
                        mapOf("only" to ref(reference)),
                    ),
                "a function's argument schema" to
                    catalogDocument {
                        putJsonObject("functions") {
                            putJsonObject("f") {
                                put("returnType", "string")
                                putJsonObject("properties") {
                                    putJsonObject("args") {
                                        putJsonObject("properties") { put("a", ref(reference)) }
                                    }
                                }
                            }
                        }
                    },
            )

        fun assertBounded(reference: (Int) -> JsonElement) {
            for (document in documents(reference(MAX_VALIDATOR_REF_CHARS)).values) {
                val schema = RcCatalog.fromJson(document).toSchema()
                requireBoundedRefChains(schema, 64, 64)
                CatalogValidator.fromJsonObject(schema)
            }
            for ((where, document) in documents(reference(MAX_VALIDATOR_REF_CHARS + 1))) {
                val schema = RcCatalog.fromJson(document).toSchema()
                assertFailsWith<A2uiCatalogException>(where) {
                    requireBoundedRefChains(schema, 64, 64)
                }
                assertFailsWith<IllegalArgumentException>(where) {
                    CatalogValidator.fromJsonObject(schema)
                }
            }
        }
        val local = "#/$DEFS/"
        assertBounded { JsonPrimitive(local + "x".repeat(it - local.length)) }
        // The readers take a `$ref` through `content` whatever its JSON type, so a number or a bare
        // value is bound like a string.
        val lenient = Json { isLenient = true }
        assertBounded { lenient.parseToJsonElement("7".repeat(it)) }
        assertBounded {
            lenient.parseToJsonElement("x".repeat(it)).also { value ->
                assertTrue(value is JsonPrimitive && !value.isString)
            }
        }
    }

    @Test
    fun checkedValidatorMapsAMalformedNestedSchema() {
        val entry = componentEntry("Text") { put("properties", buildJsonObject { put("text", 5) }) }
        val catalog = RcCatalog.fromJson(catalogDocument(mapOf("Text" to entry)))
        val refusal =
            assertFailsWith<A2uiCatalogException> { checkedValidator(catalog, AgentLimits()) }
        assertEquals(null, refusal.cause)
    }

    @Test
    fun checkedValidatorBuildsForAUsableCatalog() {
        assertEquals(
            "test/catalog",
            checkedValidator(RcCatalog.fromJson(catalogDocument()), AgentLimits()).catalogId,
        )
    }

    /**
     * RFC-0008 §10.2 row 9: a reference that is not a local definition is never resolved, and
     * since #1433 a catalog that holds one is refused when it loads.
     */
    @Test
    fun refusesExternalReferencesWhenTheCatalogLoads() {
        fun refused(document: JsonObject) {
            val refusal =
                assertFailsWith<A2uiCatalogException> { InMemoryCatalogProvider(document).load() }
            assertTrue("Unsupported external" in refusal.message.orEmpty(), refusal.message)
        }
        refused(
            catalogDocument(mapOf("Text" to buildJsonObject { put(REF, "file:///etc/passwd") }))
        )
        refused(
            catalogDocument(
                mapOf(
                    "Card" to
                        buildJsonObject {
                            putJsonArray("allOf") {
                                add(
                                    buildJsonObject {
                                        put(REF, "https://example.com/in-all-of.json")
                                    }
                                )
                            }
                        }
                )
            )
        )
        refused(
            catalogDocument(
                definitions =
                    mapOf(
                        "outside" to
                            buildJsonObject { put(REF, "https://example.com/in-definition.json") }
                    )
            )
        )
        refused(
            catalogDocument(
                mapOf(
                    "Row" to
                        componentEntry("Row") {
                            put(
                                "properties",
                                buildJsonObject {
                                    put(
                                        "child",
                                        buildJsonObject { put(REF, "file:///in/property.json") },
                                    )
                                },
                            )
                        }
                )
            )
        )
    }
}
