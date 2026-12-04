package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.MAX_COMPONENT_ERRORS
import dev.fediim.anysdui.validation.validation.MAX_ERROR_PATH_CHARS
import dev.fediim.anysdui.validation.validation.childPath
import dev.fediim.anysdui.validation.validation.cutPath
import dev.fediim.anysdui.validation.validation.rejectAgentOnlyCalls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #862: the agentOnly walk holds no path text for the children it has yet to visit. */
class ValidationCostJvmTest {

    /**
     * One long key over many items: a path string per waiting item would hold twice the test JVM's
     * heap, so the walk finishes only if it keeps none.
     */
    @Test
    fun testALongKeyOverManyItemsIsWalkedWithoutAPathPerItem() {
        val items = 20_000
        // A JVM that reports no limit gives Long.MAX_VALUE; the key is then as long as a 64 GB heap
        // would ask for.
        val keyLength = (minOf(Runtime.getRuntime().maxMemory(), 64L shl 30) * 2 / items).toInt()
        assertTrue(
            keyLength > 10_000,
            "the key must be long enough to tell the two walks apart: $keyLength",
        )
        val key = "k".repeat(keyLength)
        val secret = buildJsonObject { put("@call", "secret") }
        val value =
            JsonObject(
                mapOf(
                    key to
                        JsonArray(List(items) { if (it == items - 1) secret else JsonPrimitive(1) })
                )
            )
        val catalog =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:cost")
                    put("components", buildJsonObject {})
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
            )
        val found = mutableListOf<A2uiError.Validation>()

        rejectAgentOnlyCalls(
            value,
            "s",
            "/at",
            found,
            FunctionScope(
                "urn:test:cost",
                mapOf("urn:test:cost" to catalog),
                leaf = LeafAllowance(null),
            ),
        )

        // The key is cut by `echoedId`. What the test guards is that the walk keeps no text per
        // waiting item, which would be an OutOfMemoryError.
        assertEquals(
            listOf("/at/${echoedId(key)}/${items - 1}"),
            found.map { it.path },
        )
    }

    /**
     * The same key over many `agentOnly` calls, through `validateTree`: a kept path per error would
     * again need twice the heap, so validation finishes only if it keeps a bounded number of
     * errors.
     */
    @Test
    fun testALongKeyOverManyAgentOnlyCallsKeepsABoundedNumberOfErrors() {
        val items = 20_000
        val keyLength = (minOf(Runtime.getRuntime().maxMemory(), 64L shl 30) * 2 / items).toInt()
        assertTrue(
            keyLength > 10_000,
            "the key must be long enough to tell the two apart: $keyLength",
        )
        val secret = buildJsonObject { put("@call", "secret") }
        val catalog =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:cost")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                "Box",
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject { put("note", buildJsonObject {}) },
                                    )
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
            )
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Box")
            put(
                "note",
                JsonObject(mapOf("k".repeat(keyLength) to JsonArray(List(items) { secret }))),
            )
        }

        val errors = catalog.validateTree(listOf(node), "s", ValidationMode.STRICT).errors

        assertTrue(
            errors.size <= dev.fediim.anysdui.validation.validation.MAX_COMPONENT_ERRORS + 1,
            "${errors.size} errors",
        )
        assertTrue("more are not listed" in errors.last().message, errors.last().message)
        // Part 3: a kept path is cut, whatever the key above the calls.
        assertTrue(
            errors.all { it.path.orEmpty().length <= MAX_ERROR_PATH_CHARS + 1 },
            "longest path ${errors.maxOf { it.path.orEmpty().length }}",
        )
    }

    private val zeros by lazy { JsonArray(List(ITEMS_UNDER_A_KEY) { JsonPrimitive(0) }) }

    private fun boxCatalog(property: String, schema: JsonObject) =
        CatalogValidator.fromJsonObject(
            buildJsonObject {
                put("catalogId", "urn:test:cost")
                put(
                    "components",
                    buildJsonObject {
                        put(
                            "Box",
                            buildJsonObject {
                                put("properties", buildJsonObject { put(property, schema) })
                            },
                        )
                    },
                )
            }
        )

    private fun box(property: String, value: JsonElement) = buildJsonObject {
        put("id", "root")
        put("component", "Box")
        put(property, value)
    }

    private val arrayOfAnything = buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject {})
    }

    /** The milliseconds [run] took, and its result. */
    private fun timed(run: () -> ValidationResult): Pair<Long, ValidationResult> {
        val started = System.nanoTime()
        val result = run()
        return (System.nanoTime() - started) / 1_000_000 to result
    }

    /** The milliseconds [run] took, after checking that its result is valid. */
    private fun validMillis(run: () -> ValidationResult): Long {
        val (elapsedMs, result) = timed(run)
        assertTrue(result.errors.isEmpty(), "${result.errors.size} errors")
        assertTrue(result.isValid)
        return elapsedMs
    }

    /**
     * #953: about 0.98 MB of `0` items (490,000) under a catalog name of 512,000 characters. A path
     * string per item copied the name 490,000 times: cases (a) and (b) took 26 s and 27 s on the
     * tree before this change and 0.16 s and 0.19 s after. Case (c) is a ChildList property of that
     * name over 400,000 items that are no ids: each item raised an error with a path below the
     * property, and it took 20 s before and 0.16 s after. Bound 3 s for each (at least 5 times
     * below before, at least 5 times above after, L13). The report's 8,000-character name took 0.8
     * s before, too little to tell the two apart (L21). Measured at a load average of 6 to 8.
     */
    @Test
    fun testItemsUnderALongCatalogKeyAreWalkedInTime() {
        val name = "k".repeat(512_000)
        // (a) the name is a key inside the property's inline schema.
        val inner =
            boxCatalog(
                "note",
                buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject { put(name, arrayOfAnything) })
                },
            )
        val inlineMs = validMillis {
            inner.validateTree(
                listOf(box("note", JsonObject(mapOf(name to zeros)))),
                "s",
                ValidationMode.STRICT,
            )
        }
        // (b) the name is the catalog property itself.
        val outer = boxCatalog(name, arrayOfAnything)
        val propertyMs = validMillis {
            outer.validateTree(listOf(box(name, zeros)), "s", ValidationMode.STRICT)
        }
        // (c) the name is a ChildList property over items that are no ids: each item raises an
        // error with a path below the property, and 100 are kept.
        val children =
            boxCatalog(
                name,
                buildJsonObject {
                    put(
                        "\$ref",
                        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ChildList",
                    )
                },
            )
        val (childMs, childResult) =
            timed {
                children.validateTree(
                    listOf(box(name, JsonArray(List(CHILD_ITEMS) { JsonPrimitive(0) }))),
                    "s",
                    ValidationMode.STRICT,
                )
            }
        assertTrue(
            childResult.errors.size <= MAX_COMPONENT_ERRORS + 1,
            "${childResult.errors.size} errors",
        )
        assertTrue(
            "more are not listed" in childResult.errors.last().message,
            childResult.errors.last().message,
        )
        assertTrue(
            childMs < T15_BOUND_MS,
            "(c) ChildList items took $childMs ms, bound $T15_BOUND_MS ms",
        )
        assertTrue(
            inlineMs < T15_BOUND_MS,
            "(a) key in the inline schema took $inlineMs ms, bound $T15_BOUND_MS ms",
        )
        assertTrue(
            propertyMs < T15_BOUND_MS,
            "(b) property name took $propertyMs ms, bound $T15_BOUND_MS ms",
        )
    }

    /**
     * 512 required names of 256,000 characters over 200 components that have none of them: a
     * component keeps 100 errors and counts the rest, so the errors past the bound must not be
     * built (#862 part 3). Building them took 11.5 s on the tree before this change and 0.09 s
     * after. Bound 2 s (at least 5 times below before, at least 5 times above after, L13). The
     * plan's 65,536 names of 21 characters took 2 s before and about as long after, too little to
     * tell the two apart (L21). Measured at a load average of 6 to 8.
     */
    @Test
    fun testMissingRequiredNamesPastTheBoundAreCountedWithoutBuildingThem() {
        val names =
            List(REQUIRED_NAMES) { "required_property_$it".padEnd(REQUIRED_NAME_CHARS, 'x') }
        val catalog =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:cost")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                "Strict",
                                buildJsonObject {
                                    put("properties", buildJsonObject {})
                                    put("required", JsonArray(names.map { JsonPrimitive(it) }))
                                },
                            )
                        },
                    )
                }
            )
        val bare =
            List(REQUIRED_COMPONENTS) {
                buildJsonObject {
                    put("id", "c$it")
                    put("component", "Strict")
                }
            }
        val started = System.nanoTime()
        val result = catalog.validateTree(bare, "s", ValidationMode.STRICT)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(256 + 1, result.errors.size)
        assertTrue(elapsedMs < T18_BOUND_MS, "took $elapsedMs ms, bound $T18_BOUND_MS ms")
    }

    /**
     * A parent or a step of millions of characters costs the same as a short one: only the first
     * 256 characters are read and copied. Wall-clock: copying the whole input 2,000 times would
     * take seconds.
     */
    @Test
    fun testChildPathCopiesAtMostTheBoundWhateverTheLengthOfItsInputs() {
        val huge = "h".repeat(8_000_000)
        val elapsed = measureTime {
            repeat(2_000) {
                childPath(huge, "k")
                childPath("/p", huge)
                cutPath(huge)
            }
        }
        assertTrue(elapsed < 1.seconds, "took $elapsed")
    }

    private companion object {
        const val T15_BOUND_MS = 3_000
        const val CHILD_ITEMS = 400_000
        const val REQUIRED_NAMES = 512
        const val REQUIRED_NAME_CHARS = 256_000
        const val REQUIRED_COMPONENTS = 200
        const val T18_BOUND_MS = 2_000

        /** Zeros written as "0," are 2 bytes each: about 0.98 MB. */
        const val ITEMS_UNDER_A_KEY = 490_000
    }
}
