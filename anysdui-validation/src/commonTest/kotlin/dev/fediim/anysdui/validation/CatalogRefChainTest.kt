package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #824: a catalog's local `$ref`s through `$defs` that form a cycle or a chain too long to follow.
 */
class CatalogRefChainTest {

    private fun catalog(defs: Map<String, JsonObject>, first: String, component: String = "Box") =
        buildJsonObject {
            put("catalogId", "urn:test:refs")
            put("\$defs", JsonObject(defs))
            put("components", buildJsonObject { put(component, refTo(first)) })
        }

    private fun refTo(key: String) = buildJsonObject { put("\$ref", "#/\$defs/$key") }

    /** `d0 -> d1 -> … -> d<links - 1>`; the last one is a plain schema, or a `$ref` to [last]. */
    private fun chainOfDefs(links: Int, last: String? = null): Map<String, JsonObject> =
        (0 until links).associate {
            "d$it" to
                when {
                    it < links - 1 -> refTo("d${it + 1}")
                    last != null -> refTo(last)
                    else -> buildJsonObject { put("type", "object") }
                }
        }

    private fun refusal(catalog: JsonObject): String =
        assertFailsWith<IllegalArgumentException> { CatalogValidator.fromJsonObject(catalog) }
            .message!!

    @Test
    fun testADefinitionThatRefersToItselfIsRefused() {
        val message = refusal(catalog(mapOf("A" to refTo("A")), "A"))
        assertTrue("'A' refers to itself" in message && "'Box'" in message, message)
    }

    @Test
    fun testATwoStepCycleOfDefinitionsIsRefused() {
        val message = refusal(catalog(mapOf("A" to refTo("B"), "B" to refTo("A")), "A"))
        assertTrue("refers to itself" in message, message)
    }

    @Test
    fun testAChainOfTenThousandDefinitionsIsRefused() {
        val message = refusal(catalog(chainOfDefs(10_000), "d0"))
        assertTrue("more than $MAX_JSON_DEPTH" in message, message)
    }

    @Test
    fun testAChainAtTheLimitLoadsAndOneLinkMoreIsRefused() {
        assertTrue(
            "Box" in
                CatalogValidator.fromJsonObject(catalog(chainOfDefs(MAX_JSON_DEPTH), "d0"))
                    .components
        )
        refusal(catalog(chainOfDefs(MAX_JSON_DEPTH + 1), "d0"))
    }

    /** A `$ref` to a key `$defs` does not hold is not followed, so it is not a link. */
    @Test
    fun testADanglingRefAtTheEndOfAChainAtTheLimitLoads() {
        assertTrue(
            "Box" in
                CatalogValidator.fromJsonObject(
                        catalog(chainOfDefs(MAX_JSON_DEPTH, last = "missing"), "d0")
                    )
                    .components
        )
    }

    @Test
    fun testBothRefusalsCutTheNamesTheyRepeat() {
        // As long as a `$ref` to it may be: a longer name is refused for its length before
        // either check.
        val long = "N\n" + "x".repeat(1_000)
        val cycle = refusal(catalog(mapOf(long to refTo(long)), long, component = long))
        assertTrue(
            "refers to itself" in cycle && cycle.length < 300 && "\n" !in cycle,
            "${cycle.length} characters",
        )
        val chain =
            refusal(
                catalog(
                    chainOfDefs(MAX_JSON_DEPTH, last = long) +
                        (long to buildJsonObject { put("type", "object") }),
                    "d0",
                    component = long,
                )
            )
        assertTrue(
            "more than $MAX_JSON_DEPTH" in chain && chain.length < 300 && "\n" !in chain,
            "${chain.length} characters",
        )
    }

    @Test
    fun testADefinitionReachedTwiceWithoutACycleLoads() {
        val shared = buildJsonObject {
            put(
                "properties",
                buildJsonObject { put("label", buildJsonObject { put("type", "string") }) },
            )
        }
        val catalog = buildJsonObject {
            put("catalogId", "urn:test:refs")
            put(
                "\$defs",
                buildJsonObject {
                    put("Shared", shared)
                    put("Via", refTo("Shared"))
                },
            )
            put(
                "components",
                buildJsonObject {
                    put(
                        "Box",
                        buildJsonObject {
                            put(
                                "allOf",
                                buildJsonArray {
                                    add(refTo("Shared"))
                                    add(refTo("Via"))
                                },
                            )
                        },
                    )
                },
            )
        }
        assertEquals(
            setOf("label"),
            CatalogValidator.fromJsonObject(catalog).components.getValue("Box").properties.keys,
        )
    }

    /** A map that counts the entries read from it by iteration. */
    private class CountingMap(private val content: Map<String, JsonElement>) :
        Map<String, JsonElement> by content {
        var steps = 0
        override val entries: Set<Map.Entry<String, JsonElement>>
            get() =
                object : AbstractSet<Map.Entry<String, JsonElement>>() {
                    override val size: Int
                        get() = content.size

                    override fun iterator(): Iterator<Map.Entry<String, JsonElement>> {
                        val inner = content.entries.iterator()
                        return object : Iterator<Map.Entry<String, JsonElement>> {
                            override fun hasNext() = inner.hasNext()

                            override fun next(): Map.Entry<String, JsonElement> {
                                steps++
                                return inner.next()
                            }
                        }
                    }
                }
    }

    private fun properties(count: Int): Map<String, JsonElement> =
        (0 until count).associate { "p$it" to buildJsonObject { put("type", "string") } }

    /**
     * One component whose `allOf` refers [references] times to one definition; [shared] is that
     * definition's `properties`.
     */
    private fun sharedDefinitionCatalog(
        references: Int,
        shared: Map<String, JsonElement>,
        component: String = "Box",
    ) = buildJsonObject {
        put("catalogId", "urn:test:refs")
        put(
            "\$defs",
            buildJsonObject {
                put("Shared", buildJsonObject { put("properties", JsonObject(shared)) })
            },
        )
        put(
            "components",
            buildJsonObject {
                put(
                    component,
                    buildJsonObject {
                        put("allOf", buildJsonArray { repeat(references) { add(refTo("Shared")) } })
                    },
                )
            },
        )
    }

    /**
     * #865: a definition is read again for each `allOf` item that refers to it; the load stops at
     * the entry bound.
     */
    @Test
    fun testManyReferencesToOneDefinitionStopAtTheEntryBound() {
        val shared = CountingMap(properties(1_000))
        val outcome = runCatching {
            CatalogValidator.fromJsonObject(
                sharedDefinitionCatalog(references = 1_000, shared = shared)
            )
        }

        assertTrue(
            shared.steps <= CatalogValidator.MAX_CATALOG_LOAD_ENTRIES,
            "${shared.steps} properties read of a 2,000-entry document",
        )
        val message = assertIs<IllegalArgumentException>(outcome.exceptionOrNull()).message!!
        assertTrue(
            "more than ${CatalogValidator.MAX_CATALOG_LOAD_ENTRIES} entries" in message &&
                "'Box'" in message,
            message,
        )
    }

    /**
     * One link and the definition's properties: exactly the bound loads, one property more is
     * refused.
     */
    @Test
    fun testACatalogAtTheEntryBoundLoadsAndOneEntryMoreIsRefused() {
        val atTheBound = properties(CatalogValidator.MAX_CATALOG_LOAD_ENTRIES - 1)
        assertEquals(
            atTheBound.size,
            CatalogValidator.fromJsonObject(sharedDefinitionCatalog(1, atTheBound))
                .components
                .getValue("Box")
                .properties
                .size,
        )
        refusal(
            sharedDefinitionCatalog(
                1,
                atTheBound + ("extra" to buildJsonObject { put("type", "string") }),
            )
        )
    }

    /**
     * Only what is read out of `$defs` is counted. Not counted: the built-in `ComponentCommon`
     * schema behind an external `$ref`, a dangling local `$ref`, an `allOf` item's own properties,
     * and a component's own `properties` beside its `allOf` (read since #1208, once, like an item's
     * own). So a catalog exactly at the bound still loads with all four.
     */
    @Test
    fun testOnlyWhatIsReadOutOfDefsIsCounted() {
        val atTheBound = properties(CatalogValidator.MAX_CATALOG_LOAD_ENTRIES - 1)
        val catalog = buildJsonObject {
            put("catalogId", "urn:test:refs")
            put(
                "\$defs",
                buildJsonObject {
                    put("Shared", buildJsonObject { put("properties", JsonObject(atTheBound)) })
                },
            )
            put(
                "components",
                buildJsonObject {
                    put(
                        "Box",
                        buildJsonObject {
                            put(
                                "allOf",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put(
                                                "\$ref",
                                                "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ComponentCommon",
                                            )
                                        }
                                    )
                                    add(refTo("ComponentCommon"))
                                    add(refTo("missing"))
                                    add(
                                        buildJsonObject {
                                            put(
                                                "properties",
                                                buildJsonObject {
                                                    put(
                                                        "inline",
                                                        buildJsonObject { put("type", "string") },
                                                    )
                                                },
                                            )
                                        }
                                    )
                                    add(refTo("Shared"))
                                },
                            )
                            put(
                                "properties",
                                buildJsonObject {
                                    put("unread", buildJsonObject { put("type", "string") })
                                },
                            )
                        },
                    )
                },
            )
        }

        val box = CatalogValidator.fromJsonObject(catalog).components.getValue("Box")

        assertEquals(
            atTheBound.keys + setOf("id", "@accessibility", "inline", "unread"),
            box.properties.keys,
        )
        assertTrue("id" in box.required)
    }

    /**
     * A definition's `required` names and `enum` values count; the count runs across components;
     * the refusal cuts the component's name.
     */
    @Test
    fun testRequiredNamesAndEnumValuesOfDefinitionsCountAcrossComponentsAndTheNameIsCut() {
        val half = CatalogValidator.MAX_CATALOG_LOAD_ENTRIES / 2
        fun definition(values: Int, required: Int) = buildJsonObject {
            put(
                "properties",
                buildJsonObject {
                    put(
                        "tone",
                        buildJsonObject {
                            put("enum", buildJsonArray { repeat(values) { add("v$it") } })
                        },
                    )
                },
            )
            put("required", buildJsonArray { repeat(required) { add("r$it") } })
        }
        fun catalog(last: JsonObject, lastName: String = "B") = buildJsonObject {
            put("catalogId", "urn:test:refs")
            // A reads one link, one property, half - 2 enum values and half required names: exactly
            // the bound.
            put(
                "\$defs",
                buildJsonObject {
                    put("Wide", definition(half - 2, half))
                    put("Small", definition(0, 0))
                },
            )
            put(
                "components",
                buildJsonObject {
                    put("A", refTo("Wide"))
                    put(lastName, last)
                },
            )
        }
        // B holds the same shape itself: read once, not counted.
        assertEquals(
            setOf("A", "B"),
            CatalogValidator.fromJsonObject(catalog(definition(half, half))).components.keys,
        )

        val long = "N\n" + "x".repeat(100_000)
        val message = refusal(catalog(refTo("Small"), lastName = long))
        assertTrue(
            "more than ${CatalogValidator.MAX_CATALOG_LOAD_ENTRIES} entries" in message &&
                message.length < 400 &&
                "\n" !in message,
            "${message.length} characters",
        )
    }

    // --- #934: a definition's own `$ref` string is scanned again on every re-read, so its length
    // is bounded ---

    /**
     * One component whose `allOf` refers [references] times to a definition that is only a `$ref`
     * to [target].
     */
    private fun sharedRefCatalog(target: String, references: Int = 1, component: String = "Box") =
        buildJsonObject {
            put("catalogId", "urn:test:refs")
            put(
                "\$defs",
                buildJsonObject { put("Shared", buildJsonObject { put("\$ref", target) }) },
            )
            put(
                "components",
                buildJsonObject {
                    put(
                        component,
                        buildJsonObject {
                            put(
                                "allOf",
                                buildJsonArray { repeat(references) { add(refTo("Shared")) } },
                            )
                        },
                    )
                },
            )
        }

    @Test
    fun testALongRefStringOfASharedDefinitionIsRefusedWithAShortMessage() {
        val megabyte = "x".repeat(1_000_000)
        for (target in listOf(megabyte, "#/\$defs/$megabyte")) {
            val message = refusal(sharedRefCatalog(target, references = 2_000))
            assertTrue(
                "\$ref longer than ${CatalogValidator.MAX_REF_CHARS} characters" in message &&
                    "'Box'" in message,
                message.take(300),
            )
            assertTrue(message.length < 300, "the message repeats ${message.length} characters")
        }
        val named = refusal(sharedRefCatalog("N\n$megabyte", component = "N\n$megabyte"))
        assertTrue(
            named.length < 300 && "\n" !in named,
            "a long component name and a line break in both: ${named.length} characters",
        )
    }

    @Test
    fun testARefStringAtTheLengthBoundLoadsAndOneCharacterMoreIsRefused() {
        val local = "#/\$defs/"
        // A bare string names another document, which a catalog may not reference.
        for (prefix in listOf(local, "common_types.json#/\$defs/")) {
            val atTheBound = prefix + "x".repeat(CatalogValidator.MAX_REF_CHARS - prefix.length)
            assertTrue(
                "Box" in CatalogValidator.fromJsonObject(sharedRefCatalog(atTheBound)).components,
                "a ${atTheBound.length}-character \$ref",
            )
            refusal(sharedRefCatalog(atTheBound + "x"))
        }
        // A component's own `$ref`, read once, is held to the same length.
        val own = buildJsonObject {
            put("catalogId", "urn:test:refs")
            put(
                "components",
                buildJsonObject {
                    put(
                        "Box",
                        buildJsonObject {
                            put("\$ref", "x".repeat(CatalogValidator.MAX_REF_CHARS + 1))
                        },
                    )
                },
            )
        }
        refusal(own)
    }

    private fun ref(reference: JsonElement) = buildJsonObject { put("\$ref", reference) }

    private fun withProperty(property: JsonObject, defs: Map<String, JsonObject> = emptyMap()) =
        buildJsonObject {
            put("catalogId", "urn:test:refs")
            put("\$defs", JsonObject(defs))
            put(
                "components",
                buildJsonObject {
                    put(
                        "Box",
                        buildJsonObject {
                            put("properties", buildJsonObject { put("p", property) })
                        },
                    )
                },
            )
        }

    private fun documents(reference: JsonElement): Map<String, JsonObject> =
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
                        put("items", refTo("only"))
                    },
                    mapOf("only" to ref(reference)),
                ),
            "a function's argument schema" to
                buildJsonObject {
                    put("catalogId", "urn:test:refs")
                    put("components", buildJsonObject { put("Box", buildJsonObject {}) })
                    put(
                        "functions",
                        buildJsonObject {
                            put(
                                "f",
                                buildJsonObject {
                                    put("returnType", "string")
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put(
                                                        "properties",
                                                        buildJsonObject {
                                                            put("a", ref(reference))
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
        )

    private val lenient = Json { isLenient = true }

    /**
     * #862: a `$ref` longer than the bound is refused wherever the document holds it, followed or
     * not: as a property's own, in a property schema's `items`, in a `$defs` entry only a property
     * reaches, and in a function's argument schema.
     */
    @Test
    fun testALongRefAnywhereInTheDocumentIsRefused() {
        val local = "#/\$defs/"
        val atTheBound = local + "x".repeat(CatalogValidator.MAX_REF_CHARS - local.length)
        for ((where, document) in documents(JsonPrimitive(atTheBound))) {
            assertTrue(
                "Box" in CatalogValidator.fromJsonObject(document).components,
                "$where: a ${atTheBound.length}-character \$ref loads",
            )
        }
        for ((where, document) in documents(JsonPrimitive(atTheBound + "x"))) {
            val message = refusal(document)
            assertTrue(
                "\$ref longer than ${CatalogValidator.MAX_REF_CHARS} characters" in message,
                "$where: $message",
            )
            assertTrue(message.length < 300, "$where: the message is ${message.length} characters")
        }
    }

    /**
     * A `$ref` the readers take through `content` is bound whatever its JSON type: a number of
     * 1,025 digits, or a bare (unquoted) value that a lenient parser reads as a non-string
     * primitive, is refused like a string, and one at the bound loads.
     */
    @Test
    fun testALongRefThatIsNotAStringIsRefused() {
        val bound = CatalogValidator.MAX_REF_CHARS
        for (kind in listOf("digits" to "7", "bare" to "x")) {
            fun literal(length: Int): JsonElement =
                lenient.parseToJsonElement(kind.second.repeat(length)).also {
                    assertTrue(it is JsonPrimitive && !it.isString, "${kind.first} is no string")
                }
            for ((where, document) in documents(literal(bound))) {
                assertTrue(
                    "Box" in CatalogValidator.fromJsonObject(document).components,
                    "${kind.first}, $where: loads at $bound characters",
                )
            }
            for ((where, document) in documents(literal(bound + 1))) {
                val message = refusal(document)
                assertTrue(
                    "\$ref longer than $bound characters" in message && message.length < 300,
                    "${kind.first}, $where: $message",
                )
            }
        }
    }

    /**
     * A map that reports [reported] entries and holds none: no document is this large, the count
     * must still not wrap.
     */
    private class Oversized(private val reported: Int) : Map<String, JsonElement> by emptyMap() {
        override val size: Int
            get() = reported
    }

    @Test
    fun testTheEntryCountDoesNotWrapAround() {
        // One link is counted first, so adding Int.MAX_VALUE entries to it wraps a plain Int sum to
        // a negative number.
        val message =
            refusal(sharedDefinitionCatalog(references = 1, shared = Oversized(Int.MAX_VALUE)))
        assertTrue(
            "more than ${CatalogValidator.MAX_CATALOG_LOAD_ENTRIES} entries" in message,
            message,
        )
    }

    /** A definition holding one [name], as a property or as a `required` entry. */
    private fun definitionHolding(required: Boolean, name: String): JsonObject =
        if (required) buildJsonObject { put("required", buildJsonArray { add(name) }) }
        else
            buildJsonObject {
                put(
                    "properties",
                    buildJsonObject { put(name, buildJsonObject { put("type", "string") }) },
                )
            }

    private fun allOfCatalog(defs: Map<String, JsonObject>, items: List<JsonObject>) =
        buildJsonObject {
            put("catalogId", "urn:test:refs")
            put("\$defs", JsonObject(defs))
            put(
                "components",
                buildJsonObject {
                    put("Box", buildJsonObject { put("allOf", JsonArray(items)) })
                },
            )
        }

    private val kinds = listOf("property" to false, "required" to true)

    /**
     * #970: two definitions holding equal but separate long names, read alternately by 32,768
     * `allOf` items, are refused on the first read, not after hashing and comparing them each time.
     */
    @Test
    fun testLongNamesInTwoAlternatingDefinitionsAreRefusedAtOnce() {
        for ((kind, required) in kinds) {
            val defs =
                mapOf(
                    "A" to definitionHolding(required, "n".repeat(1_000_000)),
                    "B" to definitionHolding(required, "n".repeat(1_000_000)),
                )
            val items = List(32_768) { refTo(if (it % 2 == 0) "A" else "B") }
            val message = refusal(allOfCatalog(defs, items))
            assertTrue(
                "$kind name" in message && "'Box'" in message && message.length < 300,
                "$kind: ${message.length} characters",
            )
        }
    }

    @Test
    fun testANameOfTheBoundLoadsAndOneCharacterMoreIsRefusedInADefinition() {
        for ((kind, required) in kinds) {
            val atTheBound = "n".repeat(256)
            val box =
                CatalogValidator.fromJsonObject(
                        allOfCatalog(
                            mapOf("A" to definitionHolding(required, atTheBound)),
                            listOf(refTo("A")),
                        )
                    )
                    .components
                    .getValue("Box")
            assertTrue(atTheBound in (if (required) box.required else box.properties.keys), kind)

            refusal(
                allOfCatalog(
                    mapOf("A" to definitionHolding(required, atTheBound + "n")),
                    listOf(refTo("A")),
                )
            )

            val long = "N\n" + "x".repeat(1_000)
            val message =
                refusal(
                    allOfCatalog(
                        mapOf("A" to definitionHolding(required, long)),
                        listOf(refTo("A")),
                    )
                )
            assertTrue(
                message.length < 300 && "\n" !in message && echoedId(long)!! in message,
                "$kind: ${message.length} characters",
            )
        }
    }

    /** #970: only names read out of `$defs` are bounded; the others are read once. */
    @Test
    fun testLongNamesLoadWhereTheyAreReadOnce() {
        val long = "n".repeat(100_000)
        for ((kind, required) in kinds) {
            val own = definitionHolding(required, long)
            val byComponent = buildJsonObject {
                put("catalogId", "urn:test:refs")
                put("components", buildJsonObject { put("Box", own) })
            }
            CatalogValidator.fromJsonObject(byComponent)
            CatalogValidator.fromJsonObject(allOfCatalog(emptyMap(), listOf(own)))

            // Only a property's `$ref` reaches the definition, which the loader does not follow.
            val viaProperty =
                allOfCatalog(
                    mapOf("Row" to own),
                    listOf(
                        buildJsonObject {
                            put(
                                "properties",
                                buildJsonObject {
                                    put("rows", buildJsonObject { put("\$ref", "#/\$defs/Row") })
                                },
                            )
                        }
                    ),
                )
            CatalogValidator.fromJsonObject(viaProperty)
        }
    }

    /** The built-in `ComponentCommon` read behind a definition is still not counted. */
    @Test
    fun testAComponentCommonRefInADefinitionAddsNothingToTheLoadCount() {
        val wrap = buildJsonObject {
            put("\$ref", "#/\$defs/ComponentCommon")
            put(
                "properties",
                JsonObject(properties(CatalogValidator.MAX_CATALOG_LOAD_ENTRIES - 1)),
            )
        }
        CatalogValidator.fromJsonObject(allOfCatalog(mapOf("Wrap" to wrap), listOf(refTo("Wrap"))))
    }
}
