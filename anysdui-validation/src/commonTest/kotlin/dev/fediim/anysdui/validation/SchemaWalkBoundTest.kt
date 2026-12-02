package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.validateCallsBySchema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** #1613: the function-call schema walk of one message is bounded by steps, not depth alone. */
class SchemaWalkBoundTest {

    private fun local(name: String) = buildJsonObject { put("\$ref", "#/\$defs/$name") }

    private fun obj(vararg properties: Pair<String, JsonElement>) = buildJsonObject {
        put("type", "object")
        put("properties", JsonObject(properties.toMap()))
    }

    private fun list(items: JsonElement) = buildJsonObject {
        put("type", "array")
        put("items", items)
    }

    /** [branches] distinct `anyOf` branches, each an array the walk enters item by item. */
    private fun wide(branches: Int) = buildJsonObject {
        putJsonArray("anyOf") { repeat(branches) { add(list(obj("k$it" to local("Text")))) } }
    }

    private val catalog = buildJsonObject {
        put("catalogId", "urn:test:walk:1.0.0")
        putJsonObject("components") {
            put("Wide", obj("x" to wide(400), "y" to wide(400)))
            put(
                "Rows",
                obj(
                    "rows" to
                        buildJsonObject {
                            putJsonArray("anyOf") {
                                add(list(local("Row")))
                                add(obj("label" to local("Text")))
                            }
                        }
                ),
            )
        }
        putJsonObject("\$defs") {
            put("Text", buildJsonObject { put("type", "string") })
            put("Row", obj("label" to local("Text")))
        }
        putJsonObject("functions") {
            put(
                "open",
                buildJsonObject {
                    put("returnType", "string")
                    putJsonObject("properties") { putJsonObject("@call") { put("const", "open") } }
                },
            )
        }
    }

    private val validator = CatalogValidator.fromJsonObject(catalog)

    private fun call(name: String) = JsonObject(mapOf("@call" to JsonPrimitive(name)))

    /** 1,000 items, each holding an agent key and value the error must not echo. */
    private val heavy =
        JsonArray(List(1_000) { JsonObject(mapOf("agentKey" to JsonPrimitive("agentValue"))) })

    private fun wideNode() =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("n"),
                "component" to JsonPrimitive("Wide"),
                "x" to heavy,
                "y" to heavy,
            )
        )

    private fun scope() =
        FunctionScope(
            validator.catalogId,
            mapOf(validator.catalogId to validator),
            leaf = LeafAllowance(null),
        )

    @Test
    fun aSpentWalkAddsOneErrorAtEachPropertyEchoingNoAgentContent() {
        val errors = validator.validateTree(listOf(wideNode()), "s", ValidationMode.STRICT).errors
        val spent = errors.filter { it.message == SCHEMA_WALK_EXHAUSTED }
        assertEquals(listOf("/components/0/x", "/components/0/y"), spent.map { it.path })
        for (error in spent) {
            assertFalse("agentKey" in error.message || "agentValue" in error.message)
        }
    }

    @Test
    fun anOrdinaryMessageWithCallsUnderAnyOfAndItemsSpendsUnderATenth() {
        val value = JsonArray(List(3) { JsonObject(mapOf("label" to call("open"))) })
        val errors = mutableListOf<A2uiError.Validation>()
        val scope = scope()
        val schema = catalog["components"]!!.let { it as JsonObject }["Rows"] as JsonObject
        val rows = (schema["properties"] as JsonObject)["rows"] as JsonObject
        validator.validateCallsBySchema(rows, value, "s", "/p", errors, scope)
        assertEquals(emptyList(), errors.map { it.message })
        assertTrue(scope.leaf.walk.stepsSpent > 0, "the walk is charged")
        assertTrue(
            scope.leaf.walk.stepsSpent < scope.leaf.walk.stepsCredited / 10,
            "${scope.leaf.walk.stepsSpent}",
        )
    }

    @Test
    fun aNestedWalkSharesTheOuterAllowanceAndTheOuterGuardReports() {
        val walk = SchemaWalkAllowance()
        val errors = mutableListOf<A2uiError.Validation>()
        walk.guarded(JsonPrimitive(1), "s", "/outer", errors) {
            val credited = walk.stepsCredited
            walk.guarded(heavy, "s", "/outer/args/a", errors) {
                assertEquals(credited, walk.stepsCredited, "a nested guard credits nothing")
                while (true) walk.charge()
            }
        }
        assertEquals(
            listOf("/outer" to SCHEMA_WALK_EXHAUSTED),
            errors.map { it.path to it.message },
        )
        assertEquals(walk.stepsCredited, walk.stepsSpent, "nothing is spent past the credit")
    }

    @Test
    fun lenientHandlesASpentWalkAsAnyOtherPropertyError() {
        val strict = validator.validateTree(listOf(wideNode()), "s", ValidationMode.STRICT)
        assertFalse(strict.isValid)
        val lenient = validator.validateTree(listOf(wideNode()), "s", ValidationMode.LENIENT)
        assertTrue(lenient.isValid)
        assertTrue(lenient.errors.any { it.message == SCHEMA_WALK_EXHAUSTED })
        val kept = lenient.validComponents.single()
        assertEquals(JsonPrimitive("n"), kept["id"])
        assertTrue("x" !in kept && "y" !in kept, "$kept")
    }

    /** The call walk alone at 256 KB: 128,000 items under 5,000 branches spend the whole credit. */
    @Test
    fun theWorstCallWalkAt256KbStaysWithinTheBound() {
        val huge =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:walk-huge:1.0.0")
                    putJsonObject("components") { put("Huge", obj("z" to wide(5_000))) }
                    putJsonObject("\$defs") {
                        put("Text", buildJsonObject { put("type", "string") })
                    }
                }
            )
        val zeros = JsonArray(List(128_000) { JsonPrimitive(0) })
        val node =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("n"),
                    "component" to JsonPrimitive("Huge"),
                    "z" to zeros,
                )
            )
        lateinit var errors: List<A2uiError.Validation>
        val elapsed = measureTime {
            errors = huge.validateTree(listOf(node), "s", ValidationMode.STRICT).errors
        }
        println("T5 call walk at 256 KB: ${elapsed.inWholeMilliseconds} ms")
        assertTrue(errors.any { it.message == SCHEMA_WALK_EXHAUSTED }, "walk bounded")
        // The slowest target's bound per 256 KB, as for the leaf checks (L22).
        assertTrue(elapsed < 2.seconds, "took $elapsed")
    }

    /** One allowance per message: walks that each fit alone run out across components. */
    @Test
    fun theWalkAllowanceIsSharedByAllComponentsOfAMessage() {
        val few = JsonArray(List(10) { JsonObject(mapOf("k" to JsonPrimitive("v"))) })
        val nodes =
            List(10) {
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive("n$it"),
                        "component" to JsonPrimitive("Wide"),
                        "x" to few,
                        "y" to few,
                    )
                )
            }
        val spent =
            validator.validateTree(nodes, "s", ValidationMode.STRICT).errors.filter {
                it.message == SCHEMA_WALK_EXHAUSTED
            }
        assertTrue(spent.none { it.path.startsWith("/components/0/") }, "$spent")
        assertTrue(spent.any { it.path.startsWith("/components/9/") }, "$spent")
    }

    /** A slot's call is checked once per position, however many branches name the slot. */
    @Test
    fun manySlotBranchesAroundAWideFormatStringCallStayWithinTheBound() {
        val slots =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:walk-slots:1.0.0")
                    putJsonObject("components") {
                        put(
                            "Slots",
                            obj(
                                "z" to
                                    buildJsonObject {
                                        putJsonArray("anyOf") {
                                            repeat(5_000) { add(local("DynamicString")) }
                                        }
                                    }
                            ),
                        )
                    }
                }
            )
        val args = JsonObject(List(20_000) { "a$it" to JsonPrimitive(0) }.toMap())
        val node =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("n"),
                    "component" to JsonPrimitive("Slots"),
                    "z" to
                        JsonObject(mapOf("@call" to JsonPrimitive("formatString"), "args" to args)),
                )
            )
        lateinit var errors: List<A2uiError.Validation>
        val elapsed = measureTime {
            errors = slots.validateTree(listOf(node), "s", ValidationMode.STRICT).errors
        }
        assertTrue(errors.isNotEmpty())
        assertTrue(errors.size <= 20_001, "each undeclared argument is reported once")
        assertTrue(elapsed < 2.seconds, "took $elapsed")
    }

    /** An items-less array's item is walked once per position, however many branches name it. */
    @Test
    fun manyItemlessArrayBranchesAroundAWideFormatStringCallStayWithinTheBound() {
        val arrays =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:walk-arrays:1.0.0")
                    putJsonObject("components") {
                        put(
                            "Arrays",
                            obj(
                                "z" to
                                    buildJsonObject {
                                        putJsonArray("anyOf") {
                                            repeat(5_000) {
                                                add(buildJsonObject { put("type", "array") })
                                            }
                                        }
                                    }
                            ),
                        )
                    }
                }
            )
        val args = JsonObject(List(20_000) { "a$it" to JsonPrimitive(0) }.toMap())
        val wideCall = JsonObject(mapOf("@call" to JsonPrimitive("formatString"), "args" to args))
        val node =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("n"),
                    "component" to JsonPrimitive("Arrays"),
                    "z" to JsonArray(listOf(wideCall)),
                )
            )
        val elapsed = measureTime {
            arrays.validateTree(listOf(node), "s", ValidationMode.STRICT)
        }
        assertTrue(elapsed < 2.seconds, "took $elapsed")
    }

    /** A shape check runs once per checked name and position, whatever path the refs take. */
    @Test
    fun manyShapeRefsOfOneNameAroundAWideArrayStayWithinTheBound() {
        val shapes =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:walk-shapes:1.0.0")
                    putJsonObject("components") {
                        put(
                            "Shapes",
                            obj(
                                "z" to
                                    buildJsonObject {
                                        putJsonArray("allOf") {
                                            repeat(5_000) {
                                                add(
                                                    buildJsonObject {
                                                        put("\$ref", "#/x$it/ChildList")
                                                    }
                                                )
                                            }
                                        }
                                    }
                            ),
                        )
                    }
                }
            )
        val numbers = JsonArray(List(20_000) { JsonPrimitive(it) })
        val node =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("n"),
                    "component" to JsonPrimitive("Shapes"),
                    "z" to numbers,
                )
            )
        lateinit var errors: List<A2uiError.Validation>
        val elapsed = measureTime {
            errors = shapes.validateTree(listOf(node), "s", ValidationMode.STRICT).errors
        }
        val byPath = errors.groupingBy { it.path to it.message }.eachCount()
        assertTrue(byPath.values.all { it == 1 }, "each item is reported once")
        assertTrue(elapsed < 2.seconds, "took $elapsed")
    }
}
