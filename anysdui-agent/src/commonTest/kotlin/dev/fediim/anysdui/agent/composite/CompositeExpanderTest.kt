package dev.fediim.anysdui.agent.composite

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun j(text: String): JsonObject = Json.parseToJsonElement(text.replace('^', '$')).jsonObject

class CompositeExpanderTest {

    private fun registryOf(
        vararg defs: JsonObject,
        limits: CompositeLimits = CompositeLimits(),
        strictRfc0012: Boolean = false,
    ): CompositeRegistry {
        val types =
            if (strictRfc0012) CompositePropertyType.RFC_0012
            else CompositePropertyType.entries.toSet()
        return assertIs<CompositeCheckResult.Ok>(
                CompositeRegistry.validate(defs.toList(), limits, types, strictRfc0012)
            )
            .registry
    }

    private fun plain(id: String) = j("""{"id":"$id","component":"M3Text","text":"$id"}""")

    private val profileCardDef =
        j(
            """
            {
              "name": "ProfileCard",
              "properties": [
                {"name": "label", "type": "TEXT", "default": "Name"},
                {"name": "enabled", "type": "BOOLEAN", "default": true},
                {"name": "variant", "type": "VARIANT", "default": "primary", "variantOptions": ["primary", "ghost"]},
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
    fun fastPathReturnsImmediatelyWithZeroEmittedNodes() {
        val nodes = listOf(plain("a"), plain("b"))
        val res = CompositeExpander(CompositeRegistry.EMPTY).expand(nodes)
        val expanded = assertIs<CompositeExpansionResult.Expanded>(res)
        assertEquals(0, expanded.emittedNodes)
        assertEquals(nodes, expanded.components)

        // Strict RFC-0012 ignores "$composite" on plain components on the fast path.
        val dollarPlain = j("""{"id":"p","component":"M3Text","^composite":"Ignore"}""")
        val strictRes =
            CompositeExpander(CompositeRegistry.EMPTY, strictRfc0012 = true)
                .expand(listOf(dollarPlain))
        val strictExpanded = assertIs<CompositeExpansionResult.Expanded>(strictRes)
        assertEquals(0, strictExpanded.emittedNodes)
    }

    @Test
    fun expandsRfc0012AndEnforcesStrictMode() {
        val reg = registryOf(profileCardDef, strictRfc0012 = true)
        val expander = CompositeExpander(reg, strictRfc0012 = true)
        val inst =
            j(
                """{"id":"c1","composite":"ProfileCard","props":{"label":"Alice","enabled":false,"variant":"ghost"},"slots":{"icon":["ic"],"extras":["e1"]}}"""
            )
        val expanded =
            assertIs<CompositeExpansionResult.Expanded>(
                expander.expand(listOf(inst, plain("ic"), plain("e1")))
            )
        val byId = expanded.components.associateBy { it.getValue("id").jsonPrimitive.content }
        assertEquals(setOf("c1", "c1__title", "c1__btn", "ic", "e1"), byId.keys)
        assertEquals("Alice", byId.getValue("c1__title").getValue("text").jsonPrimitive.content)
        assertEquals(JsonPrimitive(false), byId.getValue("c1__btn")["enabled"])
        assertEquals(
            listOf("ic"),
            byId.getValue("c1__btn").getValue("content").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("c1__title", "c1__btn", "e1"),
            byId.getValue("c1").getValue("content").jsonArray.map { it.jsonPrimitive.content },
        )

        // Strict mode rejects "$composite" when alongside a real instance.
        val mixed =
            expander.expand(
                listOf(
                    inst,
                    j("""{"id":"c2","^composite":"ProfileCard","slots":{"icon":["ic2"]}}"""),
                    plain("ic"),
                    plain("e1"),
                    plain("ic2"),
                )
            )
        val mixedRefused = assertIs<CompositeExpansionResult.Refused>(mixed)
        assertTrue("strict RFC-0012" in mixedRefused.error.message, mixedRefused.error.message)

        // Strict mode rejects a pre-built CompositeDefinition whose body contains "$composite".
        val dollarBodyReg =
            CompositeRegistry.fromDefinitions(
                listOf(
                    CompositeDefinition(
                        name = "DollarBody",
                        properties = emptyMap(),
                        body =
                            listOf(
                                j("""{"id":"root","component":"M3Column","content":["n"]}"""),
                                j("""{"id":"n","^composite":"Leaf"}"""),
                            ),
                        rootId = "root",
                    ),
                    CompositeDefinition(
                        name = "Leaf",
                        properties = emptyMap(),
                        body = listOf(j("""{"id":"r","component":"M3Text","text":"ok"}""")),
                        rootId = "r",
                    ),
                )
            )
        val dollarBodyRefused =
            assertIs<CompositeExpansionResult.Refused>(
                CompositeExpander(dollarBodyReg, strictRfc0012 = true)
                    .expand(listOf(j("""{"id":"x","composite":"DollarBody"}""")))
            )
        assertTrue(
            "strict RFC-0012" in dollarBodyRefused.error.message,
            dollarBodyRefused.error.message,
        )
    }

    @Test
    fun expandsAdditivePropsAndNestedIrRootWithoutLiteralCollisions() {
        val nested =
            j(
                """
                {
                  "name": "CounterCard",
                  "properties": [
                    {"name": "count", "type": "NUMBER", "default": 1},
                    {"name": "bindPath", "type": "DATA_PATH"},
                    {"name": "onSelect", "type": "ACTION"}
                  ],
                  "root": {
                    "component": "M3Card",
                    "content": [
                      {"component": "M3Text", "text": "part_1", "value": {"^prop": "count"}},
                      {"component": "M3TextField", "^bind": {"^prop": "bindPath"}},
                      {"component": "M3Button", "^event": {"^prop": "onSelect"}}
                    ]
                  }
                }
                """
            )
        val reg = registryOf(nested)
        val expander = CompositeExpander(reg)
        val inst =
            j(
                """
                {
                  "id": "card1",
                  "^composite": "CounterCard",
                  "props": {
                    "count": 7,
                    "bindPath": "/user~1profile/score",
                    "onSelect": {"event": {"name": "picked", "context": {"source": "card"}}}
                  }
                }
                """
            )
        val expanded = assertIs<CompositeExpansionResult.Expanded>(expander.expand(listOf(inst)))
        val byId = expanded.components.associateBy { it.getValue("id").jsonPrimitive.content }
        // Literal "part_1" caused IR normalizer to start child IDs at part_2..part_4.
        assertEquals(setOf("card1", "card1__part_2", "card1__part_3", "card1__part_4"), byId.keys)
        assertEquals(JsonPrimitive(7), byId.getValue("card1__part_2")["value"])
        assertEquals(
            JsonPrimitive("/user~1profile/score"),
            byId.getValue("card1__part_3")["\$bind"],
        )
        assertEquals(
            j("""{"event":{"name":"picked","context":{"source":"card"}}}"""),
            byId.getValue("card1__part_4")["\$event"],
        )

        // Missing required additive prop -> Refused.
        val missingReq =
            j("""{"id":"card2","composite":"CounterCard","props":{"onSelect":"tap"}}""")
        val refused =
            assertIs<CompositeExpansionResult.Refused>(expander.expand(listOf(missingReq)))
        assertTrue("required" in refused.error.message, refused.error.message)

        // Invalid additive values -> Refused.
        val badProps =
            listOf(
                j(
                    """{"id":"c","composite":"CounterCard","props":{"count":"7","bindPath":"/a","onSelect":"tap"}}"""
                ),
                j(
                    """{"id":"c","composite":"CounterCard","props":{"bindPath":"noSlash","onSelect":"tap"}}"""
                ),
                j(
                    """{"id":"c","composite":"CounterCard","props":{"bindPath":"/bad~2","onSelect":"tap"}}"""
                ),
                j(
                    """{"id":"c","composite":"CounterCard","props":{"bindPath":"/a","onSelect":""}}"""
                ),
                j(
                    """{"id":"c","composite":"CounterCard","props":{"bindPath":"/a","onSelect":{"event":{"name":"go"},"bad":1}}}"""
                ),
            )
        for (bad in badProps) {
            assertIs<CompositeExpansionResult.Refused>(expander.expand(listOf(bad)), "$bad")
        }
    }

    @Test
    fun refusesComponentPayloadAndDepthBombsEarly() {
        val limits = CompositeLimits(maxComponents = 200, maxCompositeDepth = 4)
        val bombReg = registryOf(*fanOutDefs(10, 4).toTypedArray(), limits = limits)
        val bombRes =
            CompositeExpander(bombReg, limits).expand(listOf(j("""{"id":"i","composite":"L1"}""")))
        val bombRefused = assertIs<CompositeExpansionResult.Refused>(bombRes)
        assertEquals(CompositeLimitKind.MAX_COMPONENTS, bombRefused.error.limit)
        assertTrue(
            bombRefused.emittedNodes <= limits.maxComponents * (limits.maxCompositeDepth + 1) + 1,
            "emittedNodes=${bombRefused.emittedNodes}",
        )

        // Large prop repeated across 1000 nodes stops early on MAX_PAYLOAD_BYTES.
        val uses =
            (0 until 1_000).joinToString(",") {
                """{"id":"n$it","component":"M3Text","text":{"^prop":"t"}}"""
            }
        val ids = (0 until 1_000).joinToString(",") { "\"n$it\"" }
        val bigPropDef =
            j(
                """{"name":"BigProp","properties":[{"name":"t","type":"TEXT","default":""}],"body":[{"id":"r","component":"M3Column","content":[$ids]},$uses]}"""
            )
        val payloadLimits =
            CompositeLimits(
                maxComponents = 2_000,
                maxCompositeBytes = 1_048_576,
                maxPayloadBytes = 262_144,
            )
        val payloadReg = registryOf(bigPropDef, limits = payloadLimits)
        val payloadRes =
            CompositeExpander(payloadReg, payloadLimits)
                .expand(
                    listOf(
                        j(
                            """{"id":"i","composite":"BigProp","props":{"t":"${"x".repeat(64 * 1024)}"}}"""
                        )
                    )
                )
        val payloadRefused = assertIs<CompositeExpansionResult.Refused>(payloadRes)
        assertEquals(CompositeLimitKind.MAX_PAYLOAD_BYTES, payloadRefused.error.limit)
        assertTrue(
            payloadRefused.emittedNodes <= payloadLimits.maxPayloadBytes / (64 * 1024) + 2,
            "emittedNodes=${payloadRefused.emittedNodes}",
        )

        // Depth limit enforced during expansion when expander limit < registry limit.
        val chainReg =
            registryOf(
                *((1..4).map { chainDef("D$it", if (it < 4) "D${it + 1}" else null) })
                    .toTypedArray()
            )
        val tightDepth = CompositeLimits(maxCompositeDepth = 2)
        val depthRes =
            CompositeExpander(chainReg, tightDepth)
                .expand(listOf(j("""{"id":"i","composite":"D1"}""")))
        val depthRefused = assertIs<CompositeExpansionResult.Refused>(depthRes)
        assertEquals(CompositeLimitKind.MAX_COMPOSITE_DEPTH, depthRefused.error.limit)

        // initialPayloadBytes contributes to MAX_PAYLOAD_BYTES.
        val tinyReg = registryOf(chainDef("Leaf", null))
        val initialOver =
            CompositeExpander(tinyReg, CompositeLimits(maxPayloadBytes = 100))
                .expand(listOf(j("""{"id":"i","composite":"Leaf"}""")), initialPayloadBytes = 95)
        assertEquals(
            CompositeLimitKind.MAX_PAYLOAD_BYTES,
            assertIs<CompositeExpansionResult.Refused>(initialOver).error.limit,
        )
    }

    @Test
    fun literalPropValuesNeverReExpandOrRewriteBodyIds() {
        val def =
            j(
                """
                {
                  "name": "EchoCard",
                  "properties": [
                    {"name": "label", "type": "TEXT", "default": "ok"},
                    {"name": "act", "type": "ACTION", "default": "go"}
                  ],
                  "body": [
                    {"id": "root", "component": "M3Card", "content": ["title"]},
                    {"id": "title", "component": "M3Text", "text": {"^prop": "label"}, "onClick": {"^prop": "act"}}
                  ]
                }
                """
            )
        val reg = registryOf(def)
        val expander = CompositeExpander(reg)

        val propInjection = """{"^prop":"label"}""".replace('^', '$')
        val slotInjection = """{"^slot":"s"}""".replace('^', '$')
        val inst1 =
            j(
                """
                {
                  "id": "e1",
                  "composite": "EchoCard",
                  "props": {
                    "label": "title",
                    "act": {"event": {"name": "go", "context": {"nested": {"^prop": "label"}, "slotStr": "^slot", "ref": "title"}}}
                  }
                }
                """
            )
        val res1 = assertIs<CompositeExpansionResult.Expanded>(expander.expand(listOf(inst1)))
        val byId1 = res1.components.associateBy { it.getValue("id").jsonPrimitive.content }
        val titleNode = byId1.getValue("e1__title")
        // "title" stays "title", never rewritten to "e1__title".
        assertEquals("title", titleNode.getValue("text").jsonPrimitive.content)
        val ctx =
            titleNode
                .getValue("onClick")
                .jsonObject
                .getValue("event")
                .jsonObject
                .getValue("context")
                .jsonObject
        assertEquals(JsonObject(mapOf("\$prop" to JsonPrimitive("label"))), ctx.getValue("nested"))
        assertEquals("title", ctx.getValue("ref").jsonPrimitive.content)

        for (literal in listOf(propInjection, slotInjection)) {
            val inst =
                CompositeExpander(reg)
                    .expand(
                        listOf(
                            JsonObject(
                                mapOf(
                                    "id" to JsonPrimitive("e2"),
                                    "composite" to JsonPrimitive("EchoCard"),
                                    "props" to JsonObject(mapOf("label" to JsonPrimitive(literal))),
                                )
                            )
                        )
                    )
            val exp = assertIs<CompositeExpansionResult.Expanded>(inst)
            val text =
                exp.components
                    .first { it.getValue("id").jsonPrimitive.content == "e2__title" }
                    .getValue("text")
                    .jsonPrimitive
                    .content
            assertEquals(literal, text)
        }
        assertFalse(propInjection.isEmpty())
    }

    @Test
    fun refusesSlotCycleReachableFromOwnSlots() {
        val reg = registryOf(profileCardDef)
        val root = j("""{"id":"root","component":"M3Column","content":["card1"]}""")
        val own = j("""{"id":"card1","composite":"ProfileCard","slots":{"icon":["root"]}}""")
        val refused =
            assertIs<CompositeExpansionResult.Refused>(
                CompositeExpander(reg).expand(listOf(root, own))
            )
        assertTrue(
            "is reachable from its own slots" in refused.error.message,
            refused.error.message,
        )
    }

    @Test
    fun refusesSingleNodeSelfSlotCycle() {
        val selfSlotDef =
            j(
                """
                {
                  "name": "SelfSlot",
                  "properties": [{"name": "kids", "type": "SLOT"}],
                  "body": [{"id": "root", "component": "Column", "children": {"^slot": "kids"}}]
                }
                """
            )
        val reg = registryOf(selfSlotDef)
        val inst = j("""{"id":"c1","composite":"SelfSlot","slots":{"kids":["c1"]}}""")
        val refused =
            assertIs<CompositeExpansionResult.Refused>(CompositeExpander(reg).expand(listOf(inst)))
        assertTrue(
            "is reachable from its own slots" in refused.error.message,
            refused.error.message,
        )
    }

    @Test
    fun nestedPropsAndNonUiKeysNeverRewriteBodyIds() {
        val styledBtn =
            j(
                """
                {
                  "name": "StyledBtn",
                  "properties": [
                    {"name": "variant", "type": "VARIANT", "default": "secondary", "variantOptions": ["primary", "secondary"]},
                    {"name": "label", "type": "TEXT", "default": "ok"}
                  ],
                  "body": [
                    {"id": "root", "component": "M3Button", "variant": {"^prop": "variant"}, "text": {"^prop": "label"}}
                  ]
                }
                """
            )
        val outerCard =
            j(
                """
                {
                  "name": "OuterCard",
                  "body": [
                    {"id": "root", "component": "M3Card", "content": ["primary", "title", "btn"]},
                    {"id": "primary", "component": "M3Text", "text": "p"},
                    {"id": "title", "component": "M3Text", "text": "t"},
                    {"id": "btn", "composite": "StyledBtn", "props": {"variant": "primary", "label": "title"}}
                  ]
                }
                """
            )
        val reg1 = registryOf(styledBtn, outerCard)
        val exp1 =
            assertIs<CompositeExpansionResult.Expanded>(
                CompositeExpander(reg1).expand(listOf(j("""{"id":"c1","composite":"OuterCard"}""")))
            )
        val byId1 = exp1.components.associateBy { it.getValue("id").jsonPrimitive.content }
        val btn = byId1.getValue("c1__btn")
        assertEquals("primary", btn.getValue("variant").jsonPrimitive.content)
        assertEquals("title", btn.getValue("text").jsonPrimitive.content)

        val nestedCard =
            j(
                """
                {
                  "name": "NestedCard",
                  "root": {
                    "component": "M3Button",
                    "label": "Go",
                    "^bind": {"^path": "root"},
                    "^event": {"event": {"name": "tap", "context": {"component": "Fake", "id": "root"}}},
                    "functionCall": {"^call": "nav", "args": {"target": "root"}}
                  }
                }
                """
                    .replace("\"^path\"", "\"@path\"")
                    .replace("\"^call\"", "\"@call\"")
            )
        val reg2 = registryOf(nestedCard)
        val exp2 =
            assertIs<CompositeExpansionResult.Expanded>(
                CompositeExpander(reg2)
                    .expand(listOf(j("""{"id":"card1","composite":"NestedCard"}""")))
            )
        val node = exp2.components.single()
        assertEquals(
            "root",
            node
                .getValue("\$event")
                .jsonObject
                .getValue("event")
                .jsonObject
                .getValue("context")
                .jsonObject
                .getValue("id")
                .jsonPrimitive
                .content,
        )
        assertEquals(
            "root",
            node
                .getValue("functionCall")
                .jsonObject
                .getValue("args")
                .jsonObject
                .getValue("target")
                .jsonPrimitive
                .content,
        )
        assertEquals(
            "root",
            node.getValue("\$bind").jsonObject.getValue("@path").jsonPrimitive.content,
        )
    }

    @Test
    fun enforcesInitialPayloadBytesOnFastPathAndPreventsIntOverflow() {
        val fastOver =
            CompositeExpander(CompositeRegistry.EMPTY, CompositeLimits(maxPayloadBytes = 100))
                .expand(listOf(plain("a")), initialPayloadBytes = 101)
        val fastRefused = assertIs<CompositeExpansionResult.Refused>(fastOver)
        assertEquals(CompositeLimitKind.MAX_PAYLOAD_BYTES, fastRefused.error.limit)

        val leafReg = registryOf(chainDef("Leaf", null))
        val overflowCheck =
            CompositeExpander(leafReg, CompositeLimits(maxPayloadBytes = Int.MAX_VALUE))
                .expand(
                    listOf(j("""{"id":"i","composite":"Leaf"}""")),
                    initialPayloadBytes = Int.MAX_VALUE - 5,
                )
        val overflowRefused = assertIs<CompositeExpansionResult.Refused>(overflowCheck)
        assertEquals(CompositeLimitKind.MAX_PAYLOAD_BYTES, overflowRefused.error.limit)
    }
}
