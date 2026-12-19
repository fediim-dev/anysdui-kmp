package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun j(text: String): JsonObject = Json.parseToJsonElement(text.replace('^', '$')).jsonObject

class CompositeRegistryTest {

    private fun rfcProfileCard(): JsonObject =
        j(
            """
            {
              "name": "ProfileCard",
              "properties": [
                {"name": "label", "type": "TEXT", "default": "Name"},
                {"name": "enabled", "type": "BOOLEAN", "default": true},
                {"name": "variant", "type": "VARIANT", "default": "primary", "variantOptions": ["primary", "secondary"]},
                {"name": "icon", "type": "INSTANCE_SWAP"},
                {"name": "extras", "type": "SLOT"}
              ],
              "body": [
                {"id": "root", "component": "M3Card", "content": ["title", "btn", {"^slot": "extras"}]},
                {"id": "title", "component": "M3Text", "text": {"^prop": "label"}},
                {"id": "btn", "component": "M3Button", "enabled": {"^prop": "enabled"}, "variant": {"^prop": "variant"}, "content": [{"^slot": "icon"}]}
              ]
            }
            """
        )

    private fun chainDef(name: String, next: String?): JsonObject =
        if (next == null) {
            j("""{"name":"$name","body":[{"id":"r","component":"M3Text","text":"x"}]}""")
        } else {
            j(
                """{"name":"$name","body":[{"id":"r","component":"M3Column","content":["n"]},{"id":"n","composite":"$next"}]}"""
            )
        }

    private fun fanOutDefs(width: Int, levels: Int): List<JsonObject> =
        (1..levels).map { level ->
            val name = "L$level"
            if (level == levels) {
                chainDef(name, null)
            } else {
                val ids = (0 until width).joinToString(",") { "\"n$it\"" }
                val children =
                    (0 until width).joinToString(",") {
                        """{"id":"n$it","composite":"L${level + 1}"}"""
                    }
                j(
                    """{"name":"$name","body":[{"id":"r","component":"M3Column","content":[$ids]},$children]}"""
                )
            }
        }

    @Test
    fun validatesRfc0012Definition() {
        val result = CompositeRegistry.validate(listOf(rfcProfileCard()))
        val ok = assertIs<CompositeCheckResult.Ok>(result)
        val def = ok.registry.definitions.getValue("ProfileCard")
        assertEquals("root", def.rootId)
        assertEquals(5, def.properties.size)
        assertEquals(3, def.body.size)
    }

    @Test
    fun refusesInvalidRfc0012DefaultsAndPropertyDeclarations() {
        val badDefs =
            listOf(
                j(
                    """{"name":"D","properties":[{"name":"t","type":"TEXT"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"t","type":"TEXT","default":123}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"b","type":"BOOLEAN"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"b","type":"BOOLEAN","default":"true"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"v","type":"VARIANT","default":"a"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"v","type":"VARIANT","variantOptions":[],"default":"a"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"v","type":"VARIANT","variantOptions":["a"],"default":"b"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"t","type":"TEXT","default":"a"},{"name":"t","type":"TEXT","default":"b"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":" ","type":"TEXT","default":"a"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"x","type":"UNKNOWN","default":"a"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
            )
        for (def in badDefs) {
            assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(listOf(def)), "$def")
        }
    }

    @Test
    fun refusesDuplicateIdsDuplicateCompositesBadMarkersAndBothOrNeitherTemplates() {
        val invalidSingletons =
            listOf(
                j("""{"name":"D","body":[]}"""),
                j("""{"name":"D","body":[{"id":"","component":"M3Text"}]}"""),
                j(
                    """{"name":"D","body":[{"id":"a","component":"M3Text"},{"id":"a","component":"M3Text"}]}"""
                ),
                j("""{"name":"D","body":[{"id":"a","composite":123}]}"""),
                j(
                    """{"name":"D","properties":[{"name":"s","type":"SLOT"}],"body":[{"id":"r","component":"M3Column","content":[{"^slot":"s"},{"^slot":"s"}]}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"t","type":"TEXT","default":"x"}],"body":[{"id":"r","component":"M3Column","content":[{"^slot":"t"}]}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"s","type":"SLOT"}],"body":[{"id":"r","component":"M3Text","text":{"^prop":"s"}}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"t","type":"TEXT","default":"x"}],"body":[{"id":"r","component":"M3Text","text":{"^prop":"t","extra":1}}]}"""
                ),
                j(
                    """{"name":"D","body":[{"id":"r","component":"M3Text"}],"root":{"component":"M3Text"}}"""
                ),
                j("""{"name":"D"}"""),
            )
        for (def in invalidSingletons) {
            assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(listOf(def)), "$def")
        }

        val dupNames =
            CompositeRegistry.validate(listOf(chainDef("Dup", null), chainDef("Dup", null)))
        val dupErr = assertIs<CompositeCheckResult.Failed>(dupNames).errors.single()
        assertTrue("declared twice" in dupErr.message, dupErr.message)
    }

    @Test
    fun enforcesCompositeCountByteDepthAndJsonDepthCaps() {
        val tooMany = (1..101).map { chainDef("D$it", null) }
        val countFail = assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(tooMany))
        assertEquals(CompositeLimitKind.MAX_COMPOSITES, countFail.errors.single().limit)
        assertTrue("D101" in countFail.errors.single().message)

        val tooBig =
            j(
                """{"name":"Big","body":[{"id":"r","component":"M3Text","text":"${"x".repeat(65_537)}"}]}"""
            )
        val byteFail =
            assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(listOf(tooBig)))
        assertEquals(CompositeLimitKind.MAX_COMPOSITE_BYTES, byteFail.errors.single().limit)
        assertTrue("Big" in byteFail.errors.single().message)

        val deepChain =
            (0 until 1_000).map { chainDef("C$it", if (it < 999) "C${it + 1}" else null) }
        val depthFail =
            assertIs<CompositeCheckResult.Failed>(
                CompositeRegistry.validate(deepChain, CompositeLimits(maxComposites = 1_000))
            )
        assertEquals(CompositeLimitKind.MAX_COMPOSITE_DEPTH, depthFail.errors.single().limit)

        var nestedJson = """{"id":"r","component":"M3Text","text":"x"}"""
        repeat(8) { nestedJson = """{"wrap":$nestedJson}""" }
        val deepDef =
            j("""{"name":"DeepJson","body":[{"id":"r","component":"M3Text","meta":$nestedJson}]}""")
        val jsonDepthFail =
            assertIs<CompositeCheckResult.Failed>(
                CompositeRegistry.validate(listOf(deepDef), CompositeLimits(maxJsonDepth = 6))
            )
        assertTrue("nested deeper" in jsonDepthFail.errors.single().message)
    }

    @Test
    fun refusesDeeplyNestedInMemoryJsonBeforeRecursiveSizing() {
        var deep = JsonObject(mapOf("leaf" to JsonPrimitive("x")))
        repeat(1_500) { deep = JsonObject(mapOf("wrap" to deep)) }
        val def =
            JsonObject(
                mapOf(
                    "name" to JsonPrimitive("Deep1500"),
                    "body" to
                        JsonArray(
                            listOf(
                                JsonObject(
                                    mapOf(
                                        "id" to JsonPrimitive("r"),
                                        "component" to JsonPrimitive("M3Text"),
                                        "meta" to deep,
                                    )
                                )
                            )
                        ),
                )
            )
        val fail =
            assertIs<CompositeCheckResult.Failed>(
                CompositeRegistry.validate(listOf(def), CompositeLimits(maxJsonDepth = 64))
            )
        assertTrue("nested deeper" in fail.errors.single().message, fail.errors.single().message)
    }

    @Test
    fun detectsCyclesUnknownRefsAndWalksDiamondsLinearly() {
        val cycleA = j("""{"name":"A","body":[{"id":"r","composite":"B"}]}""")
        val cycleB = j("""{"name":"B","body":[{"id":"r","composite":"A"}]}""")
        val self = j("""{"name":"S","body":[{"id":"r","composite":"S"}]}""")
        for (defs in listOf(listOf(cycleA, cycleB), listOf(self))) {
            val err =
                assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(defs))
                    .errors
                    .single()
            assertNull(err.limit)
            assertTrue("uses itself" in err.message, err.message)
        }

        val unknown = j("""{"name":"U","body":[{"id":"r","composite":"Ghost"}]}""")
        val unknownErr =
            assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(listOf(unknown)))
                .errors
                .single()
        assertTrue("Ghost" in unknownErr.message)

        val diamond =
            CompositeRegistry.validate(
                fanOutDefs(500, 4),
                CompositeLimits(maxComposites = 10),
            )
        val ok = assertIs<CompositeCheckResult.Ok>(diamond)
        assertTrue(ok.edgesFollowed <= 3 * 500, "edges=${ok.edgesFollowed}")
    }

    @Test
    fun supportsAdditiveNumberActionDataPathDescriptionAndOntology() {
        val def =
            j(
                """
                {
                  "name": "RichItem",
                  "description": "Item with additive props",
                  "ontology": {"role": "ListItem", "traits": ["Interactive", "Composite"]},
                  "properties": [
                    {"name": "count", "type": "NUMBER", "default": 42.5, "description": "Count"},
                    {"name": "reqNum", "type": "NUMBER"},
                    {"name": "path", "type": "DATA_PATH", "default": "/a~0b/c~1d"},
                    {"name": "reqPath", "type": "DATA_PATH"},
                    {"name": "tap", "type": "ACTION", "default": "submit"},
                    {"name": "ev", "type": "ACTION", "default": {"event": {"name": "go", "userMessage": {"^path": "/msg"}, "context": {"k": 1}}}},
                    {"name": "fn", "type": "ACTION", "default": {"functionCall": {"^call": "openUrl", "args": {"url": "https://fediim.dev"}, "catalogId": "urn:test:1"}}},
                    {"name": "reqAct", "type": "ACTION"}
                  ],
                  "body": [
                    {"id": "root", "component": "M3Column", "count": {"^prop": "count"}, "bind": {"^prop": "path"}, "onClick": {"^prop": "tap"}}
                  ]
                }
                """
                    .replace("\"^path\"", "\"@path\"")
                    .replace("\"^call\"", "\"@call\"")
            )
        val ok = assertIs<CompositeCheckResult.Ok>(CompositeRegistry.validate(listOf(def)))
        val parsed = ok.registry.definitions.getValue("RichItem")
        assertEquals("Item with additive props", parsed.description)
        assertEquals(
            CompositeOntology("ListItem", listOf("Interactive", "Composite")),
            parsed.ontology,
        )
        assertNull(parsed.properties.getValue("reqNum").default)
        assertNull(parsed.properties.getValue("reqPath").default)
        assertNull(parsed.properties.getValue("reqAct").default)
        assertEquals("Count", parsed.properties.getValue("count").description)
    }

    @Test
    fun refusesInvalidAdditivePropertyDefaultsAndStrictModeRestrictions() {
        val badAdditiveDefaults =
            listOf(
                j(
                    """{"name":"D","properties":[{"name":"n","type":"NUMBER","default":"1"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"n","type":"NUMBER","default":true}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"p","type":"DATA_PATH","default":"foo/bar"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"p","type":"DATA_PATH","default":"/bad~2"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"p","type":"DATA_PATH","default":"/trail~"}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":""}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":{"event":{"name":"tap"},"extra":1}}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":{"event":{"name":"tap"},"functionCall":{"@call":"f"}}}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":{"event":{"name":"   "}}}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":{"event":{"name":"tap","context":"notObject"}}}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":{"event":{"name":"tap","unknown":1}}}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
                j(
                    """{"name":"D","properties":[{"name":"a","type":"ACTION","default":{"functionCall":{"@call":"f","args":1}}}],"body":[{"id":"r","component":"M3Text"}]}"""
                ),
            )
        for (def in badAdditiveDefaults) {
            assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(listOf(def)), "$def")
        }

        val strictNum =
            j(
                """{"name":"D","properties":[{"name":"n","type":"NUMBER","default":1}],"body":[{"id":"r","component":"M3Text"}]}"""
            )
        assertIs<CompositeCheckResult.Failed>(
            CompositeRegistry.validate(
                listOf(strictNum),
                allowedPropertyTypes = CompositePropertyType.RFC_0012,
                strictRfc0012 = true,
            )
        )
    }

    @Test
    fun normalizesNestedIrRootAvoidingLiteralCollisionsAndSkippingNonUiSlots() {
        val nested =
            j(
                """
                {
                  "name": "NestedCard",
                  "properties": [
                    {"name": "label", "type": "TEXT", "default": "part_1"},
                    {"name": "onTap", "type": "ACTION", "default": "go"}
                  ],
                  "root": {
                    "component": "M3Card",
                    "content": [
                      {"component": "M3Text", "text": "part_1"},
                      {"id": "custom", "^composite": "SubCard", "props": {"id": "notABodyId", "component": "Literal"}},
                      {"component": "M3Button", "label": "Go", "^event": {"event": {"name": "tap", "context": {"component": "Fake", "id": "root"}}}}
                    ]
                  }
                }
                """
            )
        val sub = j("""{"name":"SubCard","root":{"component":"M3Box"}}""")
        val ok = assertIs<CompositeCheckResult.Ok>(CompositeRegistry.validate(listOf(nested, sub)))
        val def = ok.registry.definitions.getValue("NestedCard")
        assertEquals("root", def.rootId)
        assertEquals(4, def.body.size)
        val ids = def.body.map { it.getValue("id").jsonPrimitive.content }
        // "part_1" appears as a literal text string, so auto-generated part IDs skip "part_1".
        assertEquals(listOf("root", "part_2", "custom", "part_3"), ids)
        val subNode = def.body[2]
        assertEquals("SubCard", subNode.getValue("composite").jsonPrimitive.content)
        assertTrue("\$composite" !in subNode)
        // Strict RFC-0012 rejects "root" templates with a specific refusal message.
        val rootOnly = j("""{"name":"RootOnly","root":{"component":"M3Text","text":"hi"}}""")
        val strictRootFail =
            assertIs<CompositeCheckResult.Failed>(
                CompositeRegistry.validate(
                    listOf(rootOnly),
                    allowedPropertyTypes = CompositePropertyType.RFC_0012,
                    strictRfc0012 = true,
                )
            )
        assertTrue(
            "strict RFC-0012" in strictRootFail.errors.single().message,
            strictRootFail.errors.single().message,
        )
    }

    @Test
    fun refusesInvalidNestedIrRoots() {
        val other = j("""{"name":"Other","body":[{"id":"r","component":"M3Box"}]}""")
        val xorDefs =
            listOf(
                j("""{"name":"D","root":{"component":"M3Box","composite":"Other"}}"""),
                j("""{"name":"D","root":{"component":"M3Box","^composite":"Other"}}"""),
                j(
                    """{"name":"D","root":{"component":"M3Column","content":[{"component":"M3Box","composite":"Other"}]}}"""
                ),
                j(
                    """{"name":"D","root":{"component":"M3Column","content":[{"component":"M3Box","^composite":"Other"}]}}"""
                ),
            )
        for (def in xorDefs) {
            val fail =
                assertIs<CompositeCheckResult.Failed>(
                    CompositeRegistry.validate(listOf(other, def)),
                    "$def",
                )
            assertTrue(
                "cannot declare both" in fail.errors.single().message,
                fail.errors.single().message,
            )
        }

        val badRoots =
            listOf(
                j("""{"name":"D","root":{"composite":"Other","^composite":"Other"}}"""),
                j(
                    """{"name":"D","root":{"component":"M3Box","content":[{"id":"root","component":"M3Text"}]}}"""
                ),
                j("""{"name":"D","root":{"text":"missing component or composite"}}"""),
            )
        for (def in badRoots) {
            assertIs<CompositeCheckResult.Failed>(CompositeRegistry.validate(listOf(def)), "$def")
        }
    }

    @Test
    fun parsesVersionedStaticJsonAndRefusesMalformedEnvelopes() {
        val validJson =
            """
            {
              "version": 1,
              "catalogId": "urn:anysdui:test:1.0",
              "composites": [
                {
                  "name": "Badge",
                  "properties": [{"name": "text", "type": "TEXT", "default": "OK"}],
                  "root": {"component": "M3Text", "text": {"^prop": "text"}}
                }
              ]
            }
            """
                .replace('^', '$')
        val registry = CompositeRegistry.fromJsonString(validJson)
        assertTrue("Badge" in registry.definitions)

        val badJsonInputs =
            listOf(
                """{"version":2,"composites":[]}""",
                """{"version":"1","composites":[]}""",
                """{"composites":[]}""",
                """{"version":1,"composites":[],"extra":true}""",
                """{"version":1,"catalogId":"  ","composites":[]}""",
                """{"version":1,"composites":{}}""",
                """[]""",
                """{not json""",
                """{"version":1,"composites":[{"name":"A","body":[{"id":"r","composite":"A"}]}]}""",
            )
        for (bad in badJsonInputs) {
            val ex =
                assertFailsWith<CompositeLoadException>(bad) {
                    CompositeRegistry.fromJsonString(bad)
                }
            assertNull(ex.cause)
        }

        assertFailsWith<CompositeLoadException> {
            CompositeRegistry.fromJsonString(validJson, maxChars = validJson.length - 1)
        }
        assertFailsWith<CompositeLoadException> {
            CompositeRegistry.fromJsonString(validJson, limits = CompositeLimits(maxJsonDepth = 2))
        }
        assertEquals(MAX_JSON_DEPTH, AgentLimits().maxJsonDepth)
    }
}
