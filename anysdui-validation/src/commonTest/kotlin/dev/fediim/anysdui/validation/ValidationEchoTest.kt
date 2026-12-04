package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.rejectAgentOnlyCalls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #862: an error repeats a bounded part of a catalog's list, and the agentOnly walk names the same
 * paths as before.
 */
class ValidationEchoTest {

    private fun names(count: Int) = buildJsonArray { repeat(count) { add("value_$it") } }

    private fun catalog(enumSize: Int, allowedSize: Int) =
        CatalogValidator.fromJsonObject(
            buildJsonObject {
                put("catalogId", "urn:test:echo")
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
                                            "tone",
                                            buildJsonObject {
                                                put("type", "string")
                                                put("enum", names(enumSize))
                                            },
                                        )
                                        put(
                                            "child",
                                            buildJsonObject {
                                                put(
                                                    "\$ref",
                                                    "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ComponentId",
                                                )
                                            },
                                        )
                                    },
                                )
                                put("allowedChildren", names(allowedSize))
                            },
                        )
                        put(
                            "Leaf",
                            buildJsonObject {
                                put("properties", buildJsonObject {})
                                put("allowedParents", names(allowedSize))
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

    private fun node(id: String, component: String, vararg properties: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive(id), "component" to JsonPrimitive(component)) + properties
        )

    private fun errors(catalog: CatalogValidator, vararg nodes: JsonObject) =
        catalog.validateTree(nodes.toList(), "s", ValidationMode.STRICT).errors

    @Test
    fun testAnEnumErrorRepeatsAtMostSixteenOfAHundredThousandValues() {
        val message =
            errors(catalog(100_000, 1), node("root", "Box", "tone" to JsonPrimitive("nope")))
                .single { "enum" in it.message }
                .message
        assertTrue(message.length < 500, "${message.length} characters")
        assertTrue(
            "value_15, and 99984 more]" in message && "value_16" !in message,
            message.take(400),
        )
    }

    @Test
    fun testAShortEnumIsRepeatedWholeAsBefore() {
        val message =
            errors(catalog(3, 1), node("root", "Box", "tone" to JsonPrimitive("nope")))
                .single { "enum" in it.message }
                .message
        assertEquals(
            "Invalid value for enum property 'tone': expected one of [value_0, value_1, value_2], got '\"nope\"'",
            message,
        )
    }

    @Test
    fun testSixteenValuesAreRepeatedWholeAndTheSeventeenthIsCounted() {
        assertEquals((0 until 16).joinToString(", ") { "v$it" }, echoedList(List(16) { "v$it" }))
        assertEquals(
            (0 until 16).joinToString(", ") { "v$it" } + ", and 1 more",
            echoedList(List(17) { "v$it" }),
        )
        assertTrue(
            echoedList(listOf("x".repeat(100_000), "line\nbreak")).let {
                it.length < 100 && "\n" !in it
            }
        )
    }

    @Test
    fun testParentAndChildErrorsRepeatAtMostSixteenAllowedNames() {
        val found =
            errors(
                catalog(1, 100_000),
                node("root", "Box", "child" to JsonPrimitive("leaf")),
                node("leaf", "Leaf"),
            )
        val child = found.single { it.code == A2uiError.UNALLOWED_CHILD }.message
        val parent =
            found.single { it.code == A2uiError.UNALLOWED_PARENT && "'leaf'" in it.message }.message
        for ((message, ending) in
            listOf(child to "and 99984 more.", parent to "and 99984 more].")) {
            assertTrue(
                message.length < 600 && ending in message,
                "${message.length} characters: ${message.take(200)}",
            )
        }
    }

    @Test
    fun testTheAgentOnlyWalkNamesKeysAndIndexesFromItsStart() {
        val secret = buildJsonObject { put("@call", "secret") }
        val value = buildJsonObject {
            put(
                "a",
                buildJsonArray {
                    add(0)
                    add(buildJsonObject { put("b", secret) })
                    add(secret)
                },
            )
            put("c", secret)
            put("", secret)
            put("d/e", buildJsonArray { add(buildJsonArray { add(secret) }) })
        }
        val scope =
            FunctionScope(
                "urn:test:echo",
                mapOf("urn:test:echo" to catalog(1, 1)),
                leaf = LeafAllowance(null),
            )
        val found = mutableListOf<A2uiError.Validation>()
        rejectAgentOnlyCalls(value, "s", "/components/0/action", found, scope)
        assertEquals(
            setOf(
                "/components/0/action/a/1/b",
                "/components/0/action/a/2",
                "/components/0/action/c",
                "/components/0/action/",
                "/components/0/action/d~1e/0/0",
            ),
            found.map { it.path }.toSet(),
        )
        assertEquals(5, found.size)
    }

    @Test
    fun testALongRequiredNameIsCutInItsMessageAndPath() {
        val long = "N".repeat(1_000)
        val required =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:echo")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                "Strict",
                                buildJsonObject {
                                    put("properties", buildJsonObject {})
                                    put("required", buildJsonArray { add(long) })
                                },
                            )
                            put(
                                "Caller",
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "label",
                                                buildJsonObject {
                                                    put(
                                                        "\$ref",
                                                        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicString",
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "functions",
                        buildJsonObject {
                            put(
                                "fn",
                                buildJsonObject {
                                    put("returnType", "string")
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put("type", "object")
                                                    put("properties", buildJsonObject {})
                                                    put("required", buildJsonArray { add(long) })
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                }
            )
        val property = errors(required, node("root", "Strict")).single()
        val argument =
            errors(
                    required,
                    node(
                        "root",
                        "Caller",
                        "label" to
                            buildJsonObject {
                                put("@call", "fn")
                                put("args", buildJsonObject {})
                            },
                    ),
                )
                .single()
        for (error in listOf(property, argument)) {
            assertTrue(error.message.length < 200, "${error.message.length} characters")
            assertTrue(
                error.path.orEmpty().length <= 257,
                "${error.path.orEmpty().length} characters",
            )
        }
    }

    @Test
    fun testALongReturnTypeIsCutInItsMessage() {
        val long = "T".repeat(1_000)
        val declared =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:echo")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                "Caller",
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "label",
                                                buildJsonObject {
                                                    put(
                                                        "\$ref",
                                                        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicString",
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "functions",
                        buildJsonObject {
                            put("fn", buildJsonObject { put("returnType", long) })
                        },
                    )
                }
            )
        val message =
            errors(
                    declared,
                    node("root", "Caller", "label" to buildJsonObject { put("@call", "fn") }),
                )
                .single()
                .message
        assertTrue(message.length < 200, "${message.length} characters")
        assertTrue("does not accept" in message, message)
    }

    @Test
    fun testALongComponentNameIsCutInItsMessages() {
        val long = "C".repeat(1_000)
        val declared =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:echo")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                long,
                                buildJsonObject {
                                    put("properties", buildJsonObject {})
                                    put("required", buildJsonArray { add("need") })
                                },
                            )
                        },
                    )
                }
            )
        val found = errors(declared, node("root", long, "zzz" to JsonPrimitive(1)))
        assertEquals(2, found.size, found.toString())
        for (error in found) {
            assertTrue(error.message.length < 300, "${error.message.length} characters")
            assertTrue("for component '${echoedId(long)}'" in error.message, error.message)
        }
    }

    @Test
    fun testAnUnknownComponentNameIsCutAndKeepsToOneLine() {
        val name = "N".repeat(10) + "\n" + "\u202E" + "M".repeat(99_988)
        val found = errors(catalog(2, 2), node("root", name))
        assertEquals(1, found.size, found.toString())
        val message = found.single().message
        assertTrue(message.startsWith("Unknown component: "), message)
        assertTrue(message.length < 200, "${message.length} characters")
        assertFalse('\n' in message || '\u202E' in message, message)
    }

    @Test
    fun testALongFunctionNameIsCutInItsMessages() {
        val long = "F".repeat(1_000)
        val declared =
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", "urn:test:echo")
                    put(
                        "components",
                        buildJsonObject {
                            put(
                                "Caller",
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "label",
                                                buildJsonObject {
                                                    put(
                                                        "\$ref",
                                                        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicString",
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "functions",
                        buildJsonObject {
                            put(
                                long,
                                buildJsonObject {
                                    put("returnType", "string")
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put("type", "object")
                                                    put("properties", buildJsonObject {})
                                                    put("required", buildJsonArray { add("need") })
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                }
            )
        val call = buildJsonObject {
            put("@call", long)
            put("args", buildJsonObject { put("zzz", 1) })
        }
        val found = errors(declared, node("root", "Caller", "label" to call))
        assertEquals(2, found.size, found.toString())
        for (error in found) {
            assertTrue(error.message.length < 300, "${error.message.length} characters")
            assertTrue("'${echoedId(long)}'" in error.message, error.message)
        }
    }

    private fun tokenCatalog(count: Int, catalogId: String = "urn:test:tokens"): CatalogValidator {
        fun tokens(prefix: String) = buildJsonObject {
            put("enum", buildJsonArray { repeat(count) { add("$prefix$it") } })
        }
        return CatalogValidator(
            catalogId,
            emptyMap(),
            buildJsonObject {
                put("ColorRef", tokens("color_"))
                put("TypographyRef", tokens("type_"))
                put("IconRef", tokens("icon_"))
            },
        )
    }

    private fun unknownTokenMessages(catalog: CatalogValidator): List<String> =
        listOf(
                catalog.validateColorRef(
                    buildJsonObject {
                        put("type", "color")
                        put("value", "nope")
                    }
                ),
                catalog.validateTypographyRef(
                    buildJsonObject {
                        put("type", "typography")
                        put("value", "nope")
                    }
                ),
                catalog.validateIconRef(
                    buildJsonObject {
                        put("type", "icon")
                        put("value", "nope")
                    }
                ),
            )
            .map { it.single().message }

    @Test
    fun testUnknownTokenErrorsRepeatAtMostSixteenDeclaredTokens() {
        for (message in unknownTokenMessages(tokenCatalog(100_000))) {
            assertTrue(message.length < 600, "${message.length} characters")
            assertTrue(message.endsWith("and 99984 more]"), message.takeLast(60))
        }
    }

    @Test
    fun testFewDeclaredTokensReadAsBefore() {
        assertEquals(
            listOf(
                "Unknown color token 'nope' for catalog 'urn:test:tokens'. Declared tokens: [color_0, color_1, color_2]",
                "Unknown typography token 'nope' for catalog 'urn:test:tokens'. Declared tokens: [type_0, type_1, type_2]",
                "Unknown icon token 'nope' for catalog 'urn:test:tokens'. Declared tokens: [icon_0, icon_1, icon_2]",
            ),
            unknownTokenMessages(tokenCatalog(3)),
        )
    }

    @Test
    fun testALongCatalogIdIsCutInTokenMessages() {
        val id = "urn:test:" + "x".repeat(10_000)
        for (message in unknownTokenMessages(tokenCatalog(3, id))) {
            assertTrue(message.length < 1_000, "${message.length} characters")
            assertTrue("for catalog '${echoedId(id)}'." in message, message.take(200))
        }
    }

    // ---- #423 part 3: echoedId and echoedValue (T15) ----

    private fun hasUnpairedSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) i += 2
            else if (c.isSurrogate()) return true else i++
        }
        return false
    }

    @Test
    fun testEchoedIdReplacesFormatCharactersTagsAndLoneSurrogatesInTheKeptPart() {
        val head =
            "\uDC00" +
                "\u202E\u200B\u200D\uFEFF" +
                "\uDB40\uDC41" +
                "\uD83D\uDE00" +
                "x".repeat(21) +
                "\uD800" +
                "y".repeat(9)
        assertEquals(40, head.length)
        val echoed = echoedId(head + "z".repeat(99_960))!!
        assertTrue(echoed.length <= 65, "${echoed.length} characters")
        assertTrue(echoed.none { it.category == CharCategory.FORMAT }, echoed)
        assertFalse(hasUnpairedSurrogate(echoed), echoed)
        assertTrue("\uD83D\uDE00" in echoed, "the emoji is kept")
    }

    @Test
    fun testALoneSurrogateAtEitherEndBecomesAReplacementCharacterWithNoCut() {
        assertEquals("abcdefghi\uFFFD", echoedId("abcdefghi\uD800"))
        assertEquals("\uFFFDbcdefghij", echoedId("\uDC00bcdefghij"))
    }

    @Test
    fun testACutThroughASurrogatePairDropsTheHighHalf() {
        assertEquals("a".repeat(63) + "\u2026", echoedId("a".repeat(63) + "\uD83D\uDE00tail"))
    }

    @Test
    fun testEchoedTextIsTheOneSharedRule() {
        assertEquals(null, echoedId(null))
        assertEquals("a".repeat(8), echoedText("a".repeat(8), 8))
        assertEquals("a".repeat(8) + "\u2026", echoedText("a".repeat(9), 8))
        for (unsafe in listOf("\u0000", "\u000A", "\u0085", "\u2028", "\u202E", "\u2066")) {
            assertEquals("a\uFFFDb", echoedText("a" + unsafe + "b", 8), unsafe)
        }
        assertEquals("a\uD83D\uDE00b", echoedText("a\uD83D\uDE00b", 8))
        val tag = "a\uDB40\uDC41b"
        assertEquals(echoedText(tag, 8), ExpressionEvaluator.sanitize(tag, 8))
        assertEquals("a\uFFFDb", ExpressionEvaluator.sanitize(tag, 8))
    }

    @Test
    fun testEchoedValueBoundsAStringANumberAndAContainer() {
        val string = echoedValue(JsonPrimitive("s".repeat(100_000)))
        assertTrue(string.length <= 67 && string.startsWith("\"") && string.endsWith("\""), string)
        @OptIn(ExperimentalSerializationApi::class)
        val number = echoedValue(JsonUnquotedLiteral("9".repeat(100_000)))
        assertTrue(number.length <= 65, "${number.length} characters")
        val keys = buildJsonObject { repeat(1_000) { put("key$it", "v") } }
        assertEquals("an object", echoedValue(keys))
        assertEquals("an array", echoedValue(buildJsonArray { repeat(1_000) { add("v") } }))
        assertEquals("null", echoedValue(null))
        assertEquals("null", echoedValue(JsonNull))
        assertEquals("\"x\"", echoedValue(JsonPrimitive("x")))
        assertEquals("12", echoedValue(JsonPrimitive(12)))
    }

    @Test
    fun testReportDeliversOneBoundedLine() {
        val seen = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { seen += it }
        try {
            SduiDiagnostics.report("a".repeat(50_000) + "\n" + "b".repeat(50_000))
        } finally {
            SduiDiagnostics.handler = previous
        }
        assertEquals(1, seen.size)
        assertTrue(seen.single().length <= 1_025, "${seen.single().length} characters")
        assertFalse('\n' in seen.single())
    }

    @Test
    fun testReportAppliesTheEchoedIdRuleAtItsOwnBound() {
        fun reported(text: String): String {
            val seen = mutableListOf<String>()
            val previous = SduiDiagnostics.handler
            SduiDiagnostics.handler = { seen += it }
            try {
                SduiDiagnostics.report(text)
            } finally {
                SduiDiagnostics.handler = previous
            }
            return seen.single()
        }
        assertEquals("a\uFFFDb", reported("a\uDB40\uDC41b"))
        assertEquals("a\uFFFDb", reported("a\uDC00b"))
        assertEquals("a\uFFFDb\uFFFDc\uFFFD", reported("a\nb\u2028c\u202E"))
        assertEquals("a".repeat(1_023) + "\u2026", reported("a".repeat(1_023) + "\uD83D\uDE00tail"))
        assertEquals("a\uD83D\uDE00b", reported("a\uD83D\uDE00b"))
    }

    // ---- #423 part 3: validators repeat a bounded part of a value or key (T16) ----

    private val defs = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/"
    private val longText = "a".repeat(50_000) + "\n" + "b".repeat(49_999)

    @OptIn(ExperimentalSerializationApi::class)
    private val longDigits: JsonElement = JsonUnquotedLiteral("9".repeat(100_000))

    private fun ref(name: String) = buildJsonObject { put("\$ref", defs + name) }

    private class ValueRow(
        val property: String,
        val definition: JsonObject,
        val short: JsonElement,
        val long: JsonElement,
    )

    private fun rows(): List<ValueRow> {
        fun row(
            name: String,
            definition: JsonObject,
            wrap: (JsonElement) -> JsonElement = { it },
            short: JsonElement = JsonPrimitive("x"),
            long: JsonElement = JsonPrimitive(longText),
        ) = ValueRow(name, definition, wrap(short), wrap(long))
        fun modifier(type: String, key: String): (JsonElement) -> JsonElement = { value ->
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("type", type)
                        put(key, value)
                    }
                )
            }
        }
        fun checks(
            key: String,
            vararg fixed: Pair<String, JsonElement>,
        ): (JsonElement) -> JsonElement = { value ->
            buildJsonArray { add(JsonObject(mapOf(key to value) + fixed)) }
        }
        val arrayOf: (JsonElement) -> JsonElement = { buildJsonArray { add(it) } }
        // The bound of a `length` check: a string or an array is no number.
        val lengthMin: (JsonElement) -> JsonElement = { value ->
            buildJsonArray {
                add(
                    buildJsonObject {
                        put(
                            "condition",
                            buildJsonObject {
                                put("@call", "length")
                                put("args", buildJsonObject { put("min", value) })
                            },
                        )
                    }
                )
            }
        }
        return listOf(
            row("dynamicString", ref("DynamicString"), arrayOf),
            row("dynamicNumber", ref("DynamicNumber")),
            row("dynamicBoolean", ref("DynamicBoolean")),
            row("accessibility", ref("AccessibilityAttributes")),
            row("checkable", ref("Checkable")),
            row("condition", ref("Checkable"), checks("condition")),
            row(
                "message",
                ref("Checkable"),
                checks("message", "condition" to JsonPrimitive(true)),
                JsonPrimitive(12),
                longDigits,
            ),
            row("checkMin", ref("Checkable"), lengthMin),
            row(
                "checkMinArray",
                ref("Checkable"),
                lengthMin,
                long = buildJsonArray { repeat(1_000) { add("item_$it") } },
            ),
            row("action", ref("Action")),
            row("color", ref("ColorRef")),
            row("typography", ref("TypographyRef")),
            row("icon", ref("IconRef")),
            row("dimen", ref("DimenRef")),
            row("elevation", ref("ElevationRef")),
            row("shape", ref("ShapeRef")),
            row("brush", ref("BrushRef")),
            row("textStyle", ref("TextStyleOverride")),
            row("modifiers", ref("ModifierOps")),
            row("opNotAnObject", ref("ModifierOps"), arrayOf),
            row("padding", ref("ModifierOps"), modifier("padding", "top")),
            row("clickableRole", ref("ModifierOps"), modifier("clickable", "role")),
            row("alignment", ref("ModifierOps"), modifier("align", "alignment")),
            row("border", ref("ModifierOps"), modifier("border", "width")),
            row(
                "gradient",
                ref("BrushRef"),
                { value ->
                    buildJsonObject {
                        put("type", "linearGradient")
                        put("colors", value)
                    }
                },
            ),
            row("fontSize", ref("TextStyleOverride"), { buildJsonObject { put("fontSize", it) } }),
            row(
                "tokenValue",
                ref("ColorRef"),
                { value ->
                    buildJsonObject {
                        put("type", "color")
                        put("value", value)
                    }
                },
                JsonPrimitive(12),
                longDigits,
            ),
            row(
                "corner",
                ref("ShapeRef"),
                { value ->
                    buildJsonObject {
                        put("type", "roundedCorner")
                        put("all", value)
                    }
                },
            ),
            row(
                "tone",
                buildJsonObject {
                    put("type", "string")
                    put(
                        "enum",
                        buildJsonArray {
                            add("a")
                            add("b")
                        },
                    )
                },
            ),
            row("size", buildJsonObject { put("type", "number") }),
            row("weight", buildJsonObject { put("type", "number") }),
        )
    }

    private fun echoCatalogFor(rows: List<ValueRow>) =
        CatalogValidator.fromJsonObject(
            buildJsonObject {
                put("catalogId", "urn:test:echo3")
                put(
                    "components",
                    buildJsonObject {
                        put(
                            "Box",
                            buildJsonObject {
                                put(
                                    "properties",
                                    JsonObject(rows.associate { it.property to it.definition }),
                                )
                            },
                        )
                    },
                )
            }
        )

    private fun messagesFor(catalog: CatalogValidator, property: String, value: JsonElement) =
        errors(catalog, node("root", "Box", property to value)).map { it.message }

    @Test
    fun testAValidatorRepeatsAtMostSixtyFourCharactersOfAValue() {
        val rows = rows()
        val catalog = echoCatalogFor(rows)
        for (row in rows) {
            val baseline = messagesFor(catalog, row.property, row.short)
            val found = messagesFor(catalog, row.property, row.long)
            assertTrue(baseline.isNotEmpty(), "${row.property}: no error for the short value")
            assertEquals(baseline.size, found.size, "${row.property}: $found")
            for ((short, long) in baseline.zip(found)) {
                assertTrue(
                    long.length <= short.length + 70 && long.length < 400,
                    "${row.property}: ${long.length} characters, ${long.take(150)}",
                )
                assertFalse('\n' in long, row.property)
            }
        }
    }

    private fun keyed(
        type: String?,
        vararg fixed: Pair<String, JsonElement>,
    ): (String) -> JsonElement = { key ->
        JsonObject(
            (if (type == null) emptyMap() else mapOf("type" to JsonPrimitive(type))) +
                fixed +
                (key to JsonPrimitive(1))
        )
    }

    @Test
    fun testAValidatorRepeatsAtMostSixtyFourCharactersOfAKey() {
        val color = "color" to JsonPrimitive("#112233")
        val families: Map<String, Pair<String, (String) -> JsonElement>> =
            mapOf(
                "accessibility" to ("AccessibilityAttributes" to keyed(null)),
                "checkRule" to
                    ("Checkable" to
                        { key ->
                            buildJsonArray {
                                add(keyed(null, "condition" to JsonPrimitive(true))(key))
                            }
                        }),
                "color" to ("ColorRef" to keyed("color", "value" to JsonPrimitive("#112233"))),
                "typography" to
                    ("TypographyRef" to keyed("typography", "value" to JsonPrimitive("body"))),
                "icon" to ("IconRef" to keyed("icon", "value" to JsonPrimitive("home"))),
                "dimen" to ("DimenRef" to keyed("dimen", "value" to JsonPrimitive("m"))),
                "elevation" to
                    ("ElevationRef" to keyed("elevation", "value" to JsonPrimitive("m"))),
                "shapeToken" to ("ShapeRef" to keyed("shape", "value" to JsonPrimitive("m"))),
                "rounded" to ("ShapeRef" to keyed("roundedCorner")),
                "circle" to ("ShapeRef" to keyed("circle")),
                "rectangle" to ("ShapeRef" to keyed("rectangle")),
                "solid" to ("BrushRef" to keyed("solid", color)),
                "linear" to ("BrushRef" to keyed("linearGradient")),
                "radial" to ("BrushRef" to keyed("radialGradient")),
                "sweep" to ("BrushRef" to keyed("sweepGradient")),
                "shader" to ("BrushRef" to keyed("shader")),
                "mesh" to ("BrushRef" to keyed("meshGradient")),
                "textStyle" to ("TextStyleOverride" to keyed(null)),
            ) +
                listOf(
                        "padding",
                        "size",
                        "weight",
                        "align",
                        "alignHorizontally",
                        "alignVertically",
                        "sizeIn",
                        "aspectRatio",
                        "offset",
                        "wrapContentWidth",
                        "wrapContentSize",
                        "fillMaxWidth",
                        "background",
                        "clickable",
                        "border",
                        "clip",
                        "shadow",
                        "alpha",
                        "rotate",
                        "scale",
                        "zIndex",
                        "testTag",
                        "graphicsLayer",
                    )
                    .associate { type ->
                        type to
                            ("ModifierOps" to
                                { key: String ->
                                    buildJsonArray { add(keyed(type)(key)) }
                                })
                    }
        val rows = families.map { (name, family) ->
            ValueRow(name, ref(family.first), JsonNull, JsonNull)
        }
        val catalog = echoCatalogFor(rows)
        val key = "k".repeat(100_000)
        for ((name, family) in families) {
            val found = messagesFor(catalog, name, family.second(key))
            assertTrue(found.any { "ndeclared property" in it }, "$name: $found".take(300))
            for (message in found) {
                assertTrue(message.length < 300, "$name: ${message.length} characters")
            }
        }
    }

    @Test
    fun testThousandsOfLongKeysInOneObjectGiveAtMostOneHundredAndOneShortErrors() {
        val catalog =
            echoCatalogFor(listOf(ValueRow("style", ref("TextStyleOverride"), JsonNull, JsonNull)))
        val style = buildJsonObject { repeat(1_000) { put("k$it" + "k".repeat(1_000), 1) } }
        val found = messagesFor(catalog, "style", style)
        assertTrue(found.size <= 101, "${found.size} errors")
        for (message in found) assertTrue(message.length < 300, "${message.length} characters")
    }

    @Test
    fun testALongTokenOrTypeIsCutInTheMessageThatNamesIt() {
        val long = "t".repeat(100_000)
        val tokenCatalog = tokenCatalog(3)
        fun ref(type: String, value: String) = buildJsonObject {
            put("type", type)
            put("value", value)
        }
        val messages =
            listOf(
                    tokenCatalog.validateColorRef(ref("color", long)),
                    tokenCatalog.validateColorRef(ref("color", "#" + long)),
                    tokenCatalog.validateTypographyRef(ref("typography", long)),
                    tokenCatalog.validateIconRef(ref("icon", long)),
                    tokenCatalog.validateBrushRef(buildJsonObject { put("type", long) }),
                    tokenCatalog.validateShapeRef(buildJsonObject { put("type", long) }),
                )
                .map { it.first().message }
        val check =
            errors(
                    echoCatalogFor(
                        listOf(ValueRow("checks", ref("Checkable"), JsonNull, JsonNull))
                    ),
                    node(
                        "root",
                        "Box",
                        "checks" to
                            buildJsonArray {
                                add(buildJsonObject { put("condition", longDigits) })
                            },
                    ),
                )
                .map { it.message }
        val op =
            errors(
                    echoCatalogFor(
                        listOf(ValueRow("modifiers", ref("ModifierOps"), JsonNull, JsonNull))
                    ),
                    node(
                        "root",
                        "Box",
                        "modifiers" to
                            buildJsonArray { add(buildJsonObject { put("type", long) }) },
                    ),
                )
                .map { it.message }
        for (message in messages + check + op) {
            assertTrue(message.length < 300 && '\n' !in message, "${message.length} characters")
        }
    }
}
