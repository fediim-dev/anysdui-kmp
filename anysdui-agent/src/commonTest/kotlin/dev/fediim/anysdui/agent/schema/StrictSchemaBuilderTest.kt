package dev.fediim.anysdui.agent.schema

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeOntology
import dev.fediim.anysdui.agent.composite.CompositeProperty
import dev.fediim.anysdui.agent.composite.CompositePropertyType
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class StrictSchemaBuilderTest {

    private val builder = StrictSchemaBuilder(AgentLimits())

    @Test
    fun emitsClosedObjectsWithoutAnnotationLeakageAndZeroRecursiveRefs() {
        val profile = sampleProfile()
        val schema =
            builder.build(
                generationProfile = profile,
                shortlist =
                    listOf("Column", "Card", "Text", "TextField", "Button", "Tabs", "Modal"),
                maxTreeDepth = 3,
                mode = StructureSchemaMode.CREATE_SURFACE,
            )

        assertEquals(
            "https://json-schema.org/draft/2020-12/schema",
            schema["\$schema"]?.jsonPrimitive?.content,
        )
        assertEquals(JsonPrimitive(false), schema["additionalProperties"])
        assertTrue("root" in schema.getValue("properties").jsonObject)
        assertTrue("dataModelEntries" in schema.getValue("properties").jsonObject)
        assertEquals(
            listOf("root"),
            schema.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )

        // Verify every object anywhere in schema has additionalProperties: false (unless it is a
        // pure $ref/anyOf wrapper)
        assertAllObjectsClosed(schema)
        // Verify zero x-*, returnType, metadata keys anywhere
        assertNoForbiddenKeys(schema)
        // Verify acyclic $defs and zero broken $refs
        val defs = schema.getValue("\$defs").jsonObject
        assertAcyclicDefs(defs)

        // Verify unrolled depth levels 0..3 exist
        for (depth in 0..3) {
            val nodeDef = defs["StructureNode_d$depth"]?.jsonObject
            assertNotNull(nodeDef, "Missing StructureNode_d$depth")
            val branches = nodeDef.getValue("anyOf").jsonArray
            assertTrue(branches.size <= 7, "Union size bounded by shortlist size")
        }
        assertFalse("StructureNode_d4" in defs)

        // Verify optional free-form object property was dropped and DynamicStringArg references
        // work
        val textSchema = defs.getValue("Comp_Text").jsonObject
        val textProps = textSchema.getValue("properties").jsonObject
        assertFalse("extraOpenMap" in textProps, "Free-form open object property must be dropped")
        assertTrue("id" in textProps)
        assertTrue("@accessibility" in textProps)
        assertTrue("\$bind" in textProps)
        assertTrue("\$event" in textProps)
        assertTrue("\$role" in textProps)
        val textRequired =
            textSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content }
        assertFalse("id" in textRequired, "id must be optional in Structure IR")
    }

    @Test
    fun replacesChildSlotsAndEditPatchModeAndDataModelEntries() {
        val profile = sampleProfile()
        val editSchema =
            builder.build(
                generationProfile = profile,
                shortlist = listOf("Column", "Tabs", "Modal", "Text"),
                maxTreeDepth = 2,
                mode = StructureSchemaMode.EDIT_PATCH,
            )

        val topProps = editSchema.getValue("properties").jsonObject
        assertTrue("upsert" in topProps)
        assertFalse("root" in topProps)
        assertEquals(
            listOf("upsert"),
            editSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )

        val defs = editSchema.getValue("\$defs").jsonObject
        // Check Tabs.tabs[].child at depth 0 points to Child_d0 (which reaches StructureNode_d1)
        val tabsD0 = defs.getValue("Comp_Tabs_d0").jsonObject
        val tabsItemChild =
            tabsD0
                .getValue("properties")
                .jsonObject
                .getValue("tabs")
                .jsonObject
                .getValue("items")
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("child")
                .jsonObject
        assertEquals("#/\$defs/Child_d0", tabsItemChild["\$ref"]?.jsonPrimitive?.content)

        // Check Modal trigger/content at depth 0 point to Child_d0
        val modalD0 = defs.getValue("Comp_Modal_d0").jsonObject
        val modalProps = modalD0.getValue("properties").jsonObject
        assertEquals(
            "#/\$defs/Child_d0",
            modalProps.getValue("trigger").jsonObject["\$ref"]?.jsonPrimitive?.content,
        )
        assertEquals(
            "#/\$defs/Child_d0",
            modalProps.getValue("content").jsonObject["\$ref"]?.jsonPrimitive?.content,
        )

        // At maxTreeDepth (d=2), Child_d2 must NOT point to StructureNode_d3; it is leaf id-only
        // (ComponentId)
        val childD2 = defs.getValue("Child_d2").jsonObject
        assertEquals("#/\$defs/ComponentId", childD2["\$ref"]?.jsonPrimitive?.content)

        // Closed DataModelEntry schema
        val dataEntry = defs.getValue("DataModelEntry").jsonObject
        assertEquals(JsonPrimitive(false), dataEntry["additionalProperties"])
        assertEquals(
            listOf("path"),
            dataEntry.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        val entryProps = dataEntry.getValue("properties").jsonObject
        assertTrue("path" in entryProps)
        assertTrue("stringValue" in entryProps)
        assertTrue("numberValue" in entryProps)
        assertTrue("booleanValue" in entryProps)
        assertTrue("stringListValue" in entryProps)

        // Closed IrEvent schema (string or {name, contextEntries})
        val irEvent = defs.getValue("IrEvent").jsonObject
        val eventBranches = irEvent.getValue("anyOf").jsonArray
        assertEquals(2, eventBranches.size)
        val eventObj = eventBranches[1].jsonObject
        assertEquals(JsonPrimitive(false), eventObj["additionalProperties"])
        assertEquals(
            listOf("name"),
            eventObj.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        assertTrue("contextEntries" in eventObj.getValue("properties").jsonObject)
    }

    @Test
    fun emitsClosedCompositeBranchesWithStrictPropsAndSlots() {
        val profile = sampleProfile()
        val statCard =
            CompositeDefinition(
                name = "StatCard",
                description = "Metric card with optional footer slot",
                ontology = CompositeOntology(role = "display", traits = listOf("card")),
                properties =
                    mapOf(
                        "title" to CompositeProperty("title", CompositePropertyType.TEXT),
                        "tone" to
                            CompositeProperty(
                                "tone",
                                CompositePropertyType.VARIANT,
                                default = JsonPrimitive("neutral"),
                                variantOptions = listOf("neutral", "positive", "critical"),
                            ),
                        "highlighted" to
                            CompositeProperty(
                                "highlighted",
                                CompositePropertyType.BOOLEAN,
                                default = JsonPrimitive(false),
                            ),
                        "badge" to CompositeProperty("badge", CompositePropertyType.INSTANCE_SWAP),
                        "actions" to CompositeProperty("actions", CompositePropertyType.SLOT),
                    ),
                body =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Text")
                            putJsonObject("text") { put("\$prop", "title") }
                        }
                    ),
                rootId = "root",
            )
        val registry = CompositeRegistry.fromDefinitions(listOf(statCard))
        val schema =
            builder.build(
                generationProfile = profile,
                shortlist = listOf("Column", "Text", "StatCard"),
                composites = registry,
                maxTreeDepth = 2,
            )

        assertAllObjectsClosed(schema)
        val defs = schema.getValue("\$defs").jsonObject
        assertAcyclicDefs(defs)

        val compD0 = defs.getValue("Composite_StatCard_d0").jsonObject
        val compProps = compD0.getValue("properties").jsonObject
        assertEquals(
            "StatCard",
            compProps.getValue("\$composite").jsonObject["const"]?.jsonPrimitive?.content,
        )
        assertEquals(
            "#/\$defs/CompositeProps_StatCard",
            compProps.getValue("props").jsonObject["\$ref"]?.jsonPrimitive?.content,
        )
        val propsSchema = defs.getValue("CompositeProps_StatCard").jsonObject
        assertEquals(JsonPrimitive(false), propsSchema["additionalProperties"])
        assertEquals(
            listOf("title"),
            propsSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        val toneSchema = propsSchema.getValue("properties").jsonObject.getValue("tone").jsonObject
        assertEquals(
            listOf("neutral", "positive", "critical"),
            toneSchema.getValue("enum").jsonArray.map { it.jsonPrimitive.content },
        )

        val slotsSchema = compProps.getValue("slots").jsonObject
        assertEquals(JsonPrimitive(false), slotsSchema["additionalProperties"])
        assertEquals(
            listOf("badge"),
            slotsSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        val badgeItems =
            slotsSchema
                .getValue("properties")
                .jsonObject
                .getValue("badge")
                .jsonObject
                .getValue("items")
                .jsonObject
        assertEquals(
            "#/\$defs/Child_d0",
            badgeItems["\$ref"]?.jsonPrimitive?.content,
        )
        assertEquals(
            "#/\$defs/StructureNode_d1",
            defs.getValue("Child_d0").jsonObject["\$ref"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun refusesEmptyOversizedUnknownAndInvalidDepthInputs() {
        val profile =
            sampleProfile(extraComponentCount = StrictSchemaBuilder.MAX_SHORTLIST_SIZE + 2)

        assertFailsWith<IllegalArgumentException> {
            builder.build(profile, emptyList())
        }

        val eighteen = (1..18).map { "Extra$it" }
        val built18 = builder.build(profile, eighteen, maxTreeDepth = 2)
        assertTrue("\$defs" in built18)

        val oversized = (1..StrictSchemaBuilder.MAX_SHORTLIST_SIZE + 1).map { "Extra$it" }
        assertFailsWith<IllegalArgumentException> {
            builder.build(profile, oversized)
        }

        val ex =
            assertFailsWith<IllegalArgumentException> {
                builder.build(profile, listOf("Text", "NoSuch<a2ui>Widget"))
            }
        assertFalse(ex.message.orEmpty().contains("<a2ui", ignoreCase = true))

        assertFailsWith<IllegalArgumentException> {
            builder.build(profile, listOf("Text"), maxTreeDepth = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            builder.build(profile, listOf("Text"), maxTreeDepth = AgentLimits().maxJsonDepth + 1)
        }

        val tightBuilder = StrictSchemaBuilder(AgentLimits(maxJsonDepth = 4))
        val deepProfile =
            Json.parseToJsonElement(
                    """{"catalogId":"urn:anysdui:deep:1.0","components":{"Text":{"type":"object","properties":{"nested":{"properties":{"leaf":{}}}}}}}"""
                )
                .jsonObject
        assertFailsWith<IllegalArgumentException> {
            tightBuilder.build(deepProfile, listOf("Text"), maxTreeDepth = 2)
        }

        // Nested object with "properties" before "required" and a required open object must fail
        val nestedRequiredOpenProfile =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:anysdui:nestedopen:1.0",
                      "protocolVersion": "1.0",
                      "${'$'}defs": { "ComponentId": { "type": "string" } },
                      "components": {
                        "BadWidget": {
                          "type": "object",
                          "properties": {
                            "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" },
                            "component": { "const": "BadWidget" },
                            "outer": {
                              "type": "object",
                              "properties": {
                                "nested": {
                                  "type": "object",
                                  "properties": { "openReq": { "type": "object" } },
                                  "required": ["openReq"]
                                }
                              },
                              "required": ["nested"]
                            }
                          },
                          "required": ["id", "component"]
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject
        val nestedOpenEx =
            assertFailsWith<IllegalArgumentException> {
                builder.build(nestedRequiredOpenProfile, listOf("BadWidget"))
            }
        assertTrue("openReq" in nestedOpenEx.message.orEmpty(), nestedOpenEx.message)

        val cyclicProfile =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:anysdui:cycle:1.0",
                      "protocolVersion": "1.0",
                      "${'$'}defs": {
                        "ComponentId": { "type": "string" },
                        "CycleA": { "${'$'}ref": "#/${'$'}defs/CycleB" },
                        "CycleB": { "${'$'}ref": "#/${'$'}defs/CycleA" }
                      },
                      "components": {
                        "BadWidget": {
                          "type": "object",
                          "additionalProperties": false,
                          "properties": {
                            "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" },
                            "component": { "const": "BadWidget" },
                            "loop": { "${'$'}ref": "#/${'$'}defs/CycleA" }
                          },
                          "required": ["id", "component"]
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject
        val cycleEx =
            assertFailsWith<IllegalArgumentException> {
                builder.build(cyclicProfile, listOf("BadWidget"))
            }
        assertTrue("Cycle detected" in cycleEx.message.orEmpty(), cycleEx.message)
    }

    private fun assertAllObjectsClosed(root: JsonElement) {
        val stack = ArrayDeque<JsonElement>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            when (val node = stack.removeLast()) {
                is JsonObject -> {
                    val typeEl = node["type"]
                    val isObjectType =
                        (typeEl as? JsonPrimitive)?.content == "object" ||
                            (typeEl as? JsonArray)?.any {
                                (it as? JsonPrimitive)?.content == "object"
                            } == true
                    if (isObjectType || "properties" in node) {
                        assertEquals(
                            JsonPrimitive(false),
                            node["additionalProperties"],
                            "Object schema must set additionalProperties=false: $node",
                        )
                    }
                    node.values.forEach(stack::addLast)
                }
                is JsonArray -> node.forEach(stack::addLast)
                else -> Unit
            }
        }
    }

    private fun assertNoForbiddenKeys(root: JsonElement) {
        val stack = ArrayDeque<JsonElement>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            when (val node = stack.removeLast()) {
                is JsonObject -> {
                    for ((k, v) in node) {
                        assertFalse(k.startsWith("x-"), "Leaked x-* key: $k")
                        assertFalse(k == "returnType", "Leaked returnType key")
                        assertFalse(k == "metadata", "Leaked metadata key")
                        stack.addLast(v)
                    }
                }
                is JsonArray -> node.forEach(stack::addLast)
                else -> Unit
            }
        }
    }

    private fun assertAcyclicDefs(defs: JsonObject) {
        val edges = HashMap<String, Set<String>>()
        for ((name, schema) in defs) {
            val refs = LinkedHashSet<String>()
            val stack = ArrayDeque<JsonElement>()
            stack.addLast(schema)
            while (stack.isNotEmpty()) {
                when (val node = stack.removeLast()) {
                    is JsonObject -> {
                        val ref = (node["\$ref"] as? JsonPrimitive)?.content
                        if (ref != null) {
                            assertTrue(
                                ref.startsWith("#/\$defs/"),
                                "Non-local \$ref in emitted schema: $ref",
                            )
                            val target = ref.removePrefix("#/\$defs/")
                            assertTrue(target in defs, "Dangling \$ref: $ref")
                            refs += target
                        }
                        node.values.forEach(stack::addLast)
                    }
                    is JsonArray -> node.forEach(stack::addLast)
                    else -> Unit
                }
            }
            edges[name] = refs
        }

        // Iterative 3-color DFS
        val state = HashMap<String, Int>() // 1 = visiting, 2 = done
        for (start in defs.keys) {
            if (state[start] == 2) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            state[start] = 1
            stack.addLast(start to edges.getValue(start).iterator())
            while (stack.isNotEmpty()) {
                val (node, iter) = stack.last()
                if (!iter.hasNext()) {
                    state[node] = 2
                    stack.removeLast()
                    continue
                }
                val next = iter.next()
                when (state[next]) {
                    1 -> error("Cycle detected in \$defs involving $node -> $next")
                    null -> {
                        state[next] = 1
                        stack.addLast(next to edges.getValue(next).iterator())
                    }
                }
            }
        }
    }

    private fun sampleProfile(extraComponentCount: Int = 0): JsonObject {
        val extras =
            (1..extraComponentCount).joinToString(",") { i ->
                """"Extra$i":{"type":"object","additionalProperties":false,"properties":{"id":{"${'$'}ref":"#/${'$'}defs/ComponentId"},"component":{"const":"Extra$i"}},"required":["id","component"]}"""
            }
        val extraSep = if (extras.isEmpty()) "" else ",$extras"
        val raw =
            """
            {
              "${'$'}schema": "https://json-schema.org/draft/2020-12/schema",
              "x-nonNormative": true,
              "catalogId": "urn:anysdui:test:1.0",
              "protocolVersion": "1.0",
              "${'$'}defs": {
                "ComponentId": { "type": "string" },
                "Child": { "${'$'}ref": "#/${'$'}defs/ComponentId" },
                "ChildList": {
                  "anyOf": [
                    { "type": "array", "items": { "${'$'}ref": "#/${'$'}defs/ComponentId" } },
                    { "type": "object", "additionalProperties": false, "properties": { "componentId": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "path": { "type": "string" } }, "required": ["componentId", "path"] }
                  ]
                },
                "AccessibilityAttributes": { "type": "object", "additionalProperties": false, "properties": { "label": { "${'$'}ref": "#/${'$'}defs/DynamicString" } } },
                "DataBinding": { "type": "object", "additionalProperties": false, "properties": { "@path": { "type": "string" } }, "required": ["@path"] },
                "DynamicString": { "anyOf": [{ "type": "string" }, { "${'$'}ref": "#/${'$'}defs/DataBinding" }, { "${'$'}ref": "#/${'$'}defs/FunctionCall" }] },
                "DynamicStringArg": { "anyOf": [{ "type": "string" }, { "${'$'}ref": "#/${'$'}defs/DataBinding" }] },
                "FunctionCall": { "anyOf": [{ "${'$'}ref": "#/${'$'}defs/anyFunction" }] },
                "anyFunction": { "anyOf": [{ "${'$'}ref": "#/functions/upper" }] },
                "Action": { "anyOf": [{ "type": "object", "additionalProperties": false, "properties": { "event": { "type": "object", "additionalProperties": false, "properties": { "name": { "type": "string" } }, "required": ["name"] } }, "required": ["event"] }] }
              },
              "functions": {
                "upper": {
                  "type": "object", "additionalProperties": false, "returnType": "string",
                  "properties": { "@call": { "const": "upper" }, "args": { "type": "object", "additionalProperties": false, "properties": { "value": { "${'$'}ref": "#/${'$'}defs/DynamicStringArg" } } } },
                  "required": ["@call"]
                }
              },
              "components": {
                "Column": { "type": "object", "additionalProperties": false, "metadata": { "extensions": { "anysdui_ontology": "drop" } }, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "Column" }, "children": { "${'$'}ref": "#/${'$'}defs/ChildList", "x-scope": "ColumnScope" } }, "required": ["id", "component", "children"], "x-example": { "component": "Column" } },
                "Card": { "type": "object", "additionalProperties": false, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "Card" }, "child": { "${'$'}ref": "#/${'$'}defs/Child" } }, "required": ["id", "component", "child"] },
                "Text": { "type": "object", "additionalProperties": false, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "Text" }, "text": { "${'$'}ref": "#/${'$'}defs/DynamicString" }, "extraOpenMap": { "type": "object", "additionalProperties": true } }, "required": ["id", "component", "text"] },
                "TextField": { "type": "object", "additionalProperties": false, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "TextField" }, "label": { "${'$'}ref": "#/${'$'}defs/DynamicString" }, "value": { "${'$'}ref": "#/${'$'}defs/DynamicString" } }, "required": ["id", "component", "label", "value"] },
                "Button": { "type": "object", "additionalProperties": false, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "Button" }, "child": { "${'$'}ref": "#/${'$'}defs/Child" }, "action": { "${'$'}ref": "#/${'$'}defs/Action" } }, "required": ["id", "component", "child", "action"] },
                "Tabs": { "type": "object", "additionalProperties": false, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "Tabs" }, "tabs": { "type": "array", "items": { "type": "object", "additionalProperties": false, "properties": { "title": { "${'$'}ref": "#/${'$'}defs/DynamicString" }, "child": { "${'$'}ref": "#/${'$'}defs/Child" } }, "required": ["title", "child"] } } }, "required": ["id", "component", "tabs"] },
                "Modal": { "type": "object", "additionalProperties": false, "properties": { "id": { "${'$'}ref": "#/${'$'}defs/ComponentId" }, "@accessibility": { "${'$'}ref": "#/${'$'}defs/AccessibilityAttributes" }, "component": { "const": "Modal" }, "trigger": { "${'$'}ref": "#/${'$'}defs/Child" }, "content": { "${'$'}ref": "#/${'$'}defs/Child" } }, "required": ["id", "component", "trigger", "content"] }$extraSep
              }
            }
            """
                .trimIndent()
        return kotlinx.serialization.json.Json.parseToJsonElement(raw).jsonObject
    }
}
