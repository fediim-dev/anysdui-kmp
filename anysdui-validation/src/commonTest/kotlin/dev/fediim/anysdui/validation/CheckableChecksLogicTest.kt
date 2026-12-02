package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class CheckableChecksLogicTest {

    // --- HRD-02 #329: agent-supplied regex bounded against ReDoS ---

    private val checkableValidator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:catalog:1.0.0",
              "components": {
                "TextField": { "type": "object", "properties": {}, "required": [] }
              }
            }
            """
                .trimIndent()
        )

    private fun textFieldWithRegexCheck(pattern: String) = buildJsonObject {
        put("id", "code_input")
        put("component", "TextField")
        put(
            "@checks",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put(
                            "condition",
                            buildJsonObject {
                                put("@call", "regex")
                                put(
                                    "args",
                                    buildJsonObject {
                                        put("value", buildJsonObject { put("@path", "/form/code") })
                                        put("pattern", pattern)
                                    },
                                )
                            },
                        )
                        put("message", "Invalid code")
                    }
                )
            },
        )
    }

    // Test specification item 1: STRICT rejects `(a+)+$` at the check's path.
    @Test
    fun testStrictRejectsNestedQuantifierRegexAtCheckPath() {
        val result =
            checkableValidator.validateTree(
                listOf(textFieldWithRegexCheck("(a+)+$")),
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertTrue(
            result.errors.any {
                it.path == "/components/0/@checks/0" &&
                    it.message.startsWith("Unsafe regex pattern in check: ")
            },
            "Expected an unsafe-regex error at the check's pointer, got: ${result.errors}",
        )
    }

    // Test specification item 2: STRICT rejects a 257-character pattern.
    @Test
    fun testStrictRejectsOverlongRegexPattern() {
        val result =
            checkableValidator.validateTree(
                listOf(textFieldWithRegexCheck("a".repeat(257))),
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertTrue(
            result.errors.any {
                it.path == "/components/0/@checks/0" &&
                    it.message.startsWith("Unsafe regex pattern in check: ")
            },
            "Expected an unsafe-regex error at the check's pointer, got: ${result.errors}",
        )
    }

    // Issue Task 2: in LENIENT the unsafe check is dropped, the node is kept, and the error is
    // still reported.
    @Test
    fun testLenientDropsUnsafeRegexCheckAndKeepsNode() {
        val result =
            checkableValidator.validateTree(
                listOf(textFieldWithRegexCheck("(a+)+$")),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertTrue(result.isValid)
        val recovered = result.validComponents.single()
        assertEquals(
            "TextField",
            (recovered["component"] as kotlinx.serialization.json.JsonPrimitive).content,
        )
        assertEquals(0, (recovered["@checks"] as kotlinx.serialization.json.JsonArray).size)
        assertTrue(
            result.errors.any {
                it.path == "/components/0/@checks/0" &&
                    it.message.startsWith("Unsafe regex pattern in check: ")
            }
        )
    }

    // #1575: the rejection token follows the prefix, and a lookahead pattern is accepted.
    @Test
    fun testStrictNamesTheRejectionTokenAtTheCheckPath() {
        val result =
            checkableValidator.validateTree(
                listOf(textFieldWithRegexCheck("\\d+\\d+")),
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertEquals(
            listOf("Unsafe regex pattern in check: ADJACENT_OVERLAP"),
            result.errors.filter { it.path == "/components/0/@checks/0" }.map { it.message },
        )
    }

    @Test
    fun testLenientDropsOnlyTheCheckWithTheOverlappingPattern() {
        val result =
            checkableValidator.validateTree(
                listOf(textFieldWithRegexCheck("\\d+\\d+")),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertTrue(result.isValid)
        assertEquals(
            0,
            (result.validComponents.single()["@checks"] as kotlinx.serialization.json.JsonArray)
                .size,
        )
    }

    @Test
    fun testStrictAcceptsALookaheadPattern() {
        val result =
            checkableValidator.validateTree(
                listOf(textFieldWithRegexCheck("^(?=.*\\d).{8,}$")),
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
            )
        assertTrue(result.isValid, "got: ${result.errors}")
    }
}
