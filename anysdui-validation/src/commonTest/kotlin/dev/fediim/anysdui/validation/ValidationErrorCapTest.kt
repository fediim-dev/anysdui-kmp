package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.CappedErrors
import dev.fediim.anysdui.validation.validation.MAX_COMPONENT_ERRORS
import dev.fediim.anysdui.validation.validation.MAX_TREE_ERRORS
import dev.fediim.anysdui.validation.validation.addError
import dev.fediim.anysdui.validation.validation.addedCount
import dev.fediim.anysdui.validation.validation.notListedBy
import dev.fediim.anysdui.validation.validation.treeOverflowError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #862: validation keeps a bounded number of errors per component and per message, and LENIENT
 * stays safe past the bound.
 */
class ValidationErrorCapTest {

    private fun catalogJson(requiredCount: Int = 0) = buildJsonObject {
        put("catalogId", "urn:test:cap")
        put(
            "components",
            buildJsonObject {
                put(
                    "Text",
                    buildJsonObject {
                        put(
                            "properties",
                            buildJsonObject {
                                put("text", buildJsonObject { put("type", "string") })
                                put("note", buildJsonObject {})
                            },
                        )
                    },
                )
                put(
                    "Field",
                    buildJsonObject {
                        put(
                            "allOf",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "\$ref",
                                            "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/Checkable",
                                        )
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put(
                                            "properties",
                                            buildJsonObject {
                                                put(
                                                    "text",
                                                    buildJsonObject { put("type", "string") },
                                                )
                                            },
                                        )
                                    }
                                )
                            },
                        )
                    },
                )
                put(
                    "Strict",
                    buildJsonObject {
                        put(
                            "properties",
                            buildJsonObject {
                                repeat(requiredCount) {
                                    put("r$it", buildJsonObject { put("type", "string") })
                                }
                            },
                        )
                        put("required", buildJsonArray { repeat(requiredCount) { add("r$it") } })
                    },
                )
            },
        )
        put(
            "functions",
            buildJsonObject {
                put(
                    "secret",
                    buildJsonObject {
                        put("returnType", "string")
                        put("allowedCallers", "agentOnly")
                    },
                )
            },
        )
    }

    private val catalog = CatalogValidator.fromJsonObject(catalogJson())
    private val composite = CompositeCatalogValidator(listOf(catalog))

    private fun text(id: String, unknown: Int) =
        JsonObject(
            mapOf<String, JsonElement>(
                "id" to JsonPrimitive(id),
                "component" to JsonPrimitive("Text"),
                "text" to JsonPrimitive("hi"),
            ) + (0 until unknown).associate { "u$it" to JsonPrimitive(it) }
        )

    @Test
    fun testAComponentAtTheBoundListsEveryErrorAndIsRecoveredByDroppingItsProperties() {
        val node = text("root", MAX_COMPONENT_ERRORS)
        val strict = catalog.validateTree(listOf(node), "s", ValidationMode.STRICT)
        assertEquals(MAX_COMPONENT_ERRORS, strict.errors.size)
        assertTrue(strict.errors.none { "more than" in it.message })
        val lenient = catalog.validateTree(listOf(node), "s", ValidationMode.LENIENT)
        assertEquals(
            setOf("id", "component", "text"),
            lenient.validComponents.single().keys,
            "every unknown property is dropped",
        )
    }

    @Test
    fun testAComponentOverTheBoundListsTheBoundAndCountsTheRest() {
        for (validator in listOf<SduiValidator>(catalog, composite)) {
            val errors =
                validator
                    .validateTree(
                        listOf(text("root", 10_000)),
                        "s",
                        ValidationMode.STRICT,
                        "urn:test:cap",
                    )
                    .errors
            assertEquals(MAX_COMPONENT_ERRORS + 1, errors.size)
            val last = errors.last()
            assertEquals(
                "Component has more than $MAX_COMPONENT_ERRORS validation errors; ${10_000 - MAX_COMPONENT_ERRORS} more are not listed",
                last.message,
            )
            assertEquals("/components/0", last.path)
        }
    }

    /**
     * With some of its errors not collected, a component is never kept with the collected ones
     * repaired.
     */
    @Test
    fun testLenientReplacesAComponentWhoseErrorsWereNotAllCollected() {
        for (validator in listOf<SduiValidator>(catalog, composite)) {
            val result =
                validator.validateTree(
                    listOf(text("root", MAX_COMPONENT_ERRORS + 1)),
                    "s",
                    ValidationMode.LENIENT,
                    "urn:test:cap",
                )
            val kept = result.validComponents.single()
            assertFalse(
                kept.keys.any { it.startsWith("u") },
                "no unchecked property survives: ${kept.keys.take(5)}",
            )
            assertEquals(JsonPrimitive("root"), kept["id"])
            assertTrue(
                "text" !in kept || kept["text"] != JsonPrimitive("hi"),
                "the component is the placeholder, not the original",
            )
        }
    }

    /**
     * The same for the other droppable kind: more unsafe-regex checks than the bound do not leave a
     * kept component.
     */
    @Test
    fun testLenientReplacesAComponentWithMoreUnsafeChecksThanTheBound() {
        fun field(checks: Int) = buildJsonObject {
            put("id", "root")
            put("component", "Field")
            put("text", "hi")
            put(
                "@checks",
                buildJsonArray {
                    repeat(checks) {
                        add(
                            buildJsonObject {
                                put(
                                    "condition",
                                    buildJsonObject {
                                        put("@call", "regex")
                                        put(
                                            "args",
                                            buildJsonObject {
                                                put("value", "x")
                                                put("pattern", "(a+)+$")
                                            },
                                        )
                                    },
                                )
                                put("message", "m$it")
                            }
                        )
                    }
                },
            )
        }
        val atBound =
            catalog.validateTree(listOf(field(MAX_COMPONENT_ERRORS)), "s", ValidationMode.LENIENT)
        assertEquals(MAX_COMPONENT_ERRORS, atBound.errors.size, atBound.errors.take(2).toString())
        assertEquals(
            JsonPrimitive("Field"),
            atBound.validComponents.single()["component"],
            "at the bound the component is kept, its checks dropped",
        )

        val over =
            catalog.validateTree(
                listOf(field(MAX_COMPONENT_ERRORS + 1)),
                "s",
                ValidationMode.LENIENT,
            )
        val kept = over.validComponents.single()
        assertTrue(
            kept["component"] != JsonPrimitive("Field") && "@checks" !in kept,
            "over the bound it is the placeholder: $kept",
        )
    }

    @Test
    fun testFiftyThousandMissingRequiredPropertiesAreListedUpToTheBound() {
        val wide = CatalogValidator.fromJsonObject(catalogJson(requiredCount = 50_000))
        val bare = buildJsonObject {
            put("id", "root")
            put("component", "Strict")
        }
        val errors = wide.validateTree(listOf(bare), "s", ValidationMode.STRICT).errors
        assertEquals(MAX_COMPONENT_ERRORS + 1, errors.size)
        assertTrue(
            "${50_000 - MAX_COMPONENT_ERRORS} more are not listed" in errors.last().message,
            errors.last().message,
        )
    }

    @Test
    fun testAMessageListsItsBoundOfErrorsAndCountsTheRestWhileLenientStillRepairsEveryComponent() {
        val nodes = List(300) { text(if (it == 0) "root" else "n$it", 2) }
        for (validator in listOf<SduiValidator>(catalog, composite)) {
            val strict = validator.validateTree(nodes, "s", ValidationMode.STRICT, "urn:test:cap")
            assertEquals(MAX_TREE_ERRORS + 1, strict.errors.size)
            assertEquals(
                "Message has more than $MAX_TREE_ERRORS validation errors; ${600 - MAX_TREE_ERRORS} more are not listed",
                strict.errors.last().message,
            )
            assertEquals("/components", strict.errors.last().path)
            assertFalse(strict.isValid)

            val lenient = validator.validateTree(nodes, "s", ValidationMode.LENIENT, "urn:test:cap")
            assertEquals(300, lenient.validComponents.size)
            assertTrue(
                lenient.validComponents.all { it.keys == setOf("id", "component", "text") },
                "each component is repaired from its own errors",
            )
        }
    }

    @Test
    fun testAMessageAtItsBoundListsEveryError() {
        val nodes = List(MAX_TREE_ERRORS / 2) { text(if (it == 0) "root" else "n$it", 2) }
        val errors = catalog.validateTree(nodes, "s", ValidationMode.STRICT).errors
        assertEquals(MAX_TREE_ERRORS, errors.size)
        assertTrue(errors.none { "more than" in it.message })
    }

    @Test
    fun testManyAgentOnlyCallsInOneComponentAreListedUpToTheBound() {
        val secret = buildJsonObject { put("@call", "secret") }
        val node = JsonObject(text("root", 0) + ("note" to JsonArray(List(5_000) { secret })))
        val errors = catalog.validateTree(listOf(node), "s", ValidationMode.STRICT).errors
        assertTrue(errors.size <= MAX_COMPONENT_ERRORS + 1, "${errors.size} errors")
        assertTrue("more are not listed" in errors.last().message, errors.last().message)
    }

    @Test
    fun testRequiredNamesPastTheBoundAreCountedExactly() {
        val wide = CatalogValidator.fromJsonObject(catalogJson(requiredCount = 1_000))
        val bare = buildJsonObject {
            put("id", "root")
            put("component", "Strict")
        }
        val errors = wide.validateTree(listOf(bare), "s", ValidationMode.STRICT).errors
        assertEquals(MAX_COMPONENT_ERRORS + 1, errors.size)
        assertEquals(
            "Component has more than $MAX_COMPONENT_ERRORS validation errors; 900 more are not listed",
            errors.last().message,
        )
    }

    /**
     * An unknown key keeps its whole path, because LENIENT finds the key to drop in it. A second
     * key spelled like the cut text of the first must not make the first survive.
     */
    @Test
    fun testAnUnknownLongKeyStaysDroppableAndCannotCollide() {
        val key = "K".repeat(1_000)
        // "/components/0/" is 14 characters, so a path cut after 256 keeps 242 characters of the
        // key.
        val twin = key.take(242) + "…"
        val node =
            JsonObject(text("root", 0) + (key to JsonPrimitive(1)) + (twin to JsonPrimitive(2)))
        for (validator in listOf<SduiValidator>(catalog, composite)) {
            val strict =
                validator.validateTree(listOf(node), "s", ValidationMode.STRICT, "urn:test:cap")
            assertEquals(
                listOf("/components/0/$key", "/components/0/$twin"),
                strict.errors.map { it.path },
                "the paths of unknown keys are not cut",
            )
            val lenient =
                validator.validateTree(listOf(node), "s", ValidationMode.LENIENT, "urn:test:cap")
            assertEquals(
                setOf("id", "component", "text"),
                lenient.validComponents.single().keys,
                "both unknown keys are dropped and the component is kept",
            )
        }
    }

    @Test
    fun testACompositionErrorUnderALongSlotIsCutInTheTreeList() {
        val slot = "S".repeat(1_000)
        val box =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:cap")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                "Box",
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                slot,
                                                buildJsonObject {
                                                    put(
                                                        "\$ref",
                                                        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ChildList",
                                                    )
                                                },
                                            )
                                        },
                                    )
                                    put("allowedChildren", buildJsonArray { add("Box") })
                                },
                            )
                            put("Leaf", buildJsonObject { put("properties", buildJsonObject {}) })
                        },
                    )
                }
            )
        val nodes =
            listOf(
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive("root"),
                        "component" to JsonPrimitive("Box"),
                        slot to buildJsonArray { add("leaf") },
                    )
                ),
                buildJsonObject {
                    put("id", "leaf")
                    put("component", "Leaf")
                },
            )
        val error =
            box.validateTree(nodes, "s", ValidationMode.STRICT).errors.single {
                it.code == A2uiError.UNALLOWED_CHILD
            }
        assertEquals(("/components/0/$slot").take(256) + "…", error.path)
    }

    private val cell =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:cap-ops:1.0.0",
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

    private fun cellWith(unknown: Int, ops: List<JsonElement>) =
        JsonObject(
            mapOf<String, JsonElement>(
                "id" to JsonPrimitive("root"),
                "component" to JsonPrimitive("Cell"),
            ) +
                (0 until unknown).associate { "u$it" to JsonPrimitive(it) } +
                ("modifier" to JsonArray(ops))
        )

    @Test
    fun testOpsPastTheOpBoundAreNotChecked() {
        val ops = List(40) { buildJsonObject { put("type", "nope$it") } }
        val errors = cell.validateTree(listOf(cellWith(0, ops)), "s", ValidationMode.STRICT).errors
        assertEquals(
            CatalogValidator.MAX_MODIFIER_OPS + 1,
            errors.size,
            "the count error and one error for each of the first ${CatalogValidator.MAX_MODIFIER_OPS} ops",
        )
        assertEquals("/components/0/modifier", errors.first().path)
        assertEquals("/components/0/modifier/31", errors.last().path)
    }

    /**
     * An op the branch check and the decoder both refuse, after the component's list is full: the
     * branch check's error is counted, so the op is not decoded again to count a second.
     */
    @Test
    fun testAnOpWithErrorsPastTheBoundIsNotReDecoded() {
        val ops =
            List(CatalogValidator.MAX_MODIFIER_OPS) {
                buildJsonObject {
                    put("type", "aspectRatio")
                    put("ratio", "text")
                }
            }
        val errors =
            cell
                .validateTree(
                    listOf(cellWith(MAX_COMPONENT_ERRORS, ops)),
                    "s",
                    ValidationMode.STRICT,
                )
                .errors
        assertEquals(MAX_COMPONENT_ERRORS + 1, errors.size)
        assertEquals(
            "Component has more than $MAX_COMPONENT_ERRORS validation errors; ${CatalogValidator.MAX_MODIFIER_OPS} more are not listed",
            errors.last().message,
        )
    }

    @Test
    fun testTheTreeOverflowTextIsReadBack() {
        val overflow = treeOverflowError(44, "s")
        assertEquals("/components", overflow.path)
        assertEquals(
            "Message has more than $MAX_TREE_ERRORS validation errors; 44 more are not listed",
            overflow.message,
        )
        assertEquals(44, notListedBy(overflow))
        val other =
            overflow.copy(
                message =
                    "Component has more than $MAX_COMPONENT_ERRORS validation errors; 44 more are not listed"
            )
        assertEquals(null, notListedBy(other))
        assertEquals(null, notListedBy(overflow.copy(path = "/components/0")))
    }

    @Test
    fun testAnErrorPastTheBoundIsCountedWithoutBeingBuilt() {
        fun error(index: Int) =
            A2uiError.Validation(message = "m$index", surfaceId = "s", path = "/p")

        val capped = CappedErrors(2)
        var built = 0
        repeat(5) { capped.addError { error(built++) } }
        assertEquals(2, built, "only the errors the list keeps are built")
        assertEquals(listOf("m0", "m1"), capped.map { it.message })
        assertEquals(3, capped.dropped)
        assertEquals(5, capped.addedCount(), "kept and counted, unlike size")

        // Any other list builds and keeps every error.
        val plain = mutableListOf<A2uiError.Validation>()
        var plainBuilt = 0
        repeat(5) { plain.addError { error(plainBuilt++) } }
        assertEquals(5, plainBuilt)
        assertEquals(5, plain.addedCount())
    }
}
