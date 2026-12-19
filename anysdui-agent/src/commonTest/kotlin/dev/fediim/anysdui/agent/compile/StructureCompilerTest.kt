package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeCheckResult
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.ontology.OntologyLoadException
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.agent.validation.SurfaceLinter
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun ref(type: String): String = """{"${'$'}ref": "common_types.json#/${'$'}defs/$type"}"""

private fun compDef(
    name: String,
    role: String,
    traits: List<String> = emptyList(),
    valueType: String? = null,
    required: List<String> = listOf("component"),
    allowedParents: List<String>? = null,
    allowedChildren: List<String>? = null,
    vararg props: Pair<String, String>,
): String {
    val ontology = buildList {
        add(""""role": "$role"""")
        add(""""traits": [${traits.joinToString(", ") { "\"$it\"" }}]""")
        if (valueType != null) add(""""valueType": "$valueType"""")
    }
    val extras = buildList {
        if (allowedParents != null) {
            add(""""allowedParents": [${allowedParents.joinToString(", ") { "\"$it\"" }}]""")
        }
        if (allowedChildren != null) {
            add(""""allowedChildren": [${allowedChildren.joinToString(", ") { "\"$it\"" }}]""")
        }
        add(
            """"metadata": {"extensions": {"anysdui_ontology": {${ontology.joinToString(", ")}}}}"""
        )
    }
    val propEntries =
        (listOf(""""component": {"const": "$name"}""") + props.map { (k, v) -> "\"$k\": $v" })
            .joinToString(", ")
    val reqEntries = required.joinToString(", ") { "\"$it\"" }
    return """"$name": {"type": "object", "properties": {$propEntries}, "required": [$reqEntries], ${extras.joinToString(", ")}}"""
}

private fun buildCatalog(catalogId: String, vararg defs: String): RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "$catalogId",
              "protocolVersion": "1.0",
              "components": {
                ${defs.joinToString(",\n")}
              }
            }
            """
        ) as JsonObject
    )

private val basicCatalog: RcCatalog =
    buildCatalog(
        "urn:test:basic:1.0",
        compDef(
            "Text",
            role = "display",
            traits = listOf("plain_text"),
            required = listOf("component", "text"),
            props = arrayOf("text" to ref("DynamicString")),
        ),
        compDef(
            "Icon",
            role = "display",
            required = listOf("component", "name"),
            props = arrayOf("name" to ref("DynamicString")),
        ),
        compDef(
            "TextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            required = listOf("component", "value"),
            props =
                arrayOf(
                    "label" to ref("DynamicString"),
                    "value" to ref("DynamicString"),
                ),
        ),
        compDef(
            "CheckBox",
            role = "input",
            traits = listOf("interactive", "two_way", "checkable"),
            valueType = "boolean",
            required = listOf("component", "value"),
            props =
                arrayOf(
                    "label" to ref("DynamicString"),
                    "value" to ref("DynamicBoolean"),
                ),
        ),
        compDef(
            "Slider",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "number",
            required = listOf("component", "value"),
            props = arrayOf("value" to ref("DynamicNumber")),
        ),
        compDef(
            "ChoicePicker",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "stringList",
            required = listOf("component", "value"),
            props = arrayOf("value" to ref("DynamicStringList")),
        ),
        compDef(
            "Button",
            role = "action",
            traits = listOf("has_children", "interactive"),
            required = listOf("component", "child", "action"),
            props = arrayOf("child" to ref("Child"), "action" to ref("Action")),
        ),
        compDef(
            "Column",
            role = "container",
            traits = listOf("has_children"),
            required = listOf("component", "children"),
            props = arrayOf("children" to ref("ChildList")),
        ),
        compDef(
            "Card",
            role = "container",
            traits = listOf("has_children", "card"),
            required = listOf("component", "child"),
            props = arrayOf("child" to ref("Child")),
        ),
        compDef(
            "List",
            role = "container",
            traits = listOf("has_children", "scrollable"),
            required = listOf("component", "children"),
            props = arrayOf("children" to ref("ChildList")),
        ),
        compDef(
            "Tabs",
            role = "navigation",
            traits = listOf("has_children"),
            required = listOf("component", "tabs"),
            props =
                arrayOf(
                    "tabs" to
                        """
                        {
                          "type": "array",
                          "minItems": 1,
                          "items": {
                            "type": "object",
                            "properties": {
                              "title": ${ref("DynamicString")},
                              "child": ${ref("Child")}
                            },
                            "required": ["title", "child"],
                            "additionalProperties": false
                          }
                        }
                        """
                            .trimIndent()
                ),
        ),
        compDef(
            "Modal",
            role = "overlay",
            traits = listOf("has_children"),
            required = listOf("component", "trigger", "content"),
            props = arrayOf("trigger" to ref("Child"), "content" to ref("Child")),
        ),
    )

private val supplementalChartCatalog: RcCatalog =
    buildCatalog(
        "urn:test:charts:1.0",
        compDef(
            "SparkLine",
            role = "display",
            required = listOf("component", "values"),
            props = arrayOf("values" to """{"type": "array", "items": {"type": "number"}}"""),
        ),
    )

private val foundationCatalog: RcCatalog =
    buildCatalog(
        "urn:test:foundation:1.0",
        compDef(
            "BasicText",
            role = "display",
            traits = listOf("plain_text"),
            required = listOf("component", "text"),
            props = arrayOf("text" to ref("DynamicString")),
        ),
        compDef(
            "BasicTextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            required = listOf("component", "value"),
            props = arrayOf("value" to ref("DynamicString")),
        ),
        compDef(
            "BasicButton",
            role = "action",
            traits = listOf("has_children", "interactive"),
            required = listOf("component", "content", "onClick"),
            props = arrayOf("content" to ref("ChildList"), "onClick" to ref("Action")),
        ),
        compDef(
            "BasicColumn",
            role = "container",
            traits = listOf("has_children"),
            required = listOf("component", "content"),
            props = arrayOf("content" to ref("ChildList")),
        ),
    )

private val material3Catalog: RcCatalog =
    buildCatalog(
        "urn:test:material3:1.0",
        compDef(
            "M3Text",
            role = "display",
            traits = listOf("plain_text"),
            required = listOf("component", "text"),
            props = arrayOf("text" to ref("DynamicString")),
        ),
        compDef(
            "M3OutlinedTextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            required = listOf("component", "value"),
            props = arrayOf("value" to ref("DynamicString")),
        ),
        compDef(
            "M3Button",
            role = "action",
            traits = listOf("has_children", "interactive"),
            required = listOf("component", "content", "onClick"),
            props = arrayOf("content" to ref("ChildList"), "onClick" to ref("Action")),
        ),
        compDef(
            "M3SingleChoiceSegmentedButtonRow",
            role = "input",
            traits = listOf("bounded_children", "has_children", "interactive", "two_way"),
            valueType = "string",
            required = listOf("component", "content", "value"),
            allowedChildren = listOf("M3SegmentedButton"),
            props = arrayOf("content" to ref("ChildList"), "value" to ref("DynamicString")),
        ),
        compDef(
            "M3SegmentedButton",
            role = "input",
            traits = listOf("has_children", "interactive", "requires_parent"),
            required = listOf("component", "label", "onClick"),
            allowedParents = listOf("M3SingleChoiceSegmentedButtonRow"),
            props = arrayOf("label" to ref("Child"), "onClick" to ref("Action")),
        ),
        compDef(
            "M3Column",
            role = "container",
            traits = listOf("has_children"),
            required = listOf("component", "content"),
            props = arrayOf("content" to ref("ChildList")),
        ),
    )

private val cupertinoCatalog: RcCatalog =
    buildCatalog(
        "urn:test:cupertino:1.0",
        compDef(
            "CupertinoText",
            role = "display",
            traits = listOf("plain_text"),
            required = listOf("component", "text"),
            props = arrayOf("text" to ref("DynamicString")),
        ),
        compDef(
            "CupertinoTextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            required = listOf("component", "value"),
            props = arrayOf("value" to ref("DynamicString")),
        ),
        compDef(
            "CupertinoButton",
            role = "action",
            traits = listOf("interactive"),
            required = listOf("component", "label", "onClick"),
            props = arrayOf("label" to ref("DynamicString"), "onClick" to ref("Action")),
        ),
        compDef(
            "CupertinoColumn",
            role = "container",
            traits = listOf("has_children"),
            required = listOf("component", "content"),
            props = arrayOf("content" to ref("ChildList")),
        ),
    )

private fun parseJson(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

private fun compositeRegistryOf(vararg rawDefs: String): CompositeRegistry {
    val defs = rawDefs.map { parseJson(it) }
    return assertIs<CompositeCheckResult.Ok>(CompositeRegistry.validate(defs)).registry
}

class StructureCompilerTest {

    @Test
    fun createSurfaceProducesDeterministicRootFirstWireMessagesAndPassesStrictValidation() {
        val input =
            parseJson(
                """
                {
                  "surfaceId": "signin",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Card",
                    "child": {
                      "component": "Column",
                      "children": [
                        {"component": "Text", "text": "Sign in"},
                        {"id": "email_input", "component": "TextField", "label": "Email", "${'$'}bind": "/form/email"},
                        {"component": "Button", "child": {"component": "Text", "text": "Go"}, "${'$'}event": "submit_signin"}
                      ]
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val compiler = StructureCompiler(listOf(basicCatalog))
        val first = compiler.compile(input)
        val second = compiler.compile(input)
        assertEquals(first, second)

        val createSurface = first.messages.filterIsInstance<CreateSurface>().single()
        val updateComponents = first.messages.filterIsInstance<UpdateComponents>().single()
        val updateDataModel = first.messages.filterIsInstance<UpdateDataModel>().single()

        assertEquals("signin", createSurface.surfaceId)
        assertEquals(basicCatalog.catalogId, createSurface.catalogId)
        assertEquals("signin", updateComponents.surfaceId)
        assertEquals("signin", updateDataModel.surfaceId)

        val ids = updateComponents.components.map { it.getValue("id").jsonPrimitive.content }
        assertEquals("root", ids.first())
        assertTrue("email_input" in ids, "explicit id should be preserved by default: $ids")
        assertTrue(first.synthesizedIds.isNotEmpty())

        // Parents must appear before their children in UpdateComponents.
        val indexById = ids.withIndex().associate { (idx, id) -> id to idx }
        val cardChildId = updateComponents.components[0].getValue("child").jsonPrimitive.content
        assertTrue(indexById.getValue("root") < indexById.getValue(cardChildId))

        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(first.messages),
        )
    }

    @Test
    fun preserveExplicitIdsFalseResynthesizesNonRootIdsAndStampsSupplementalCatalogId() {
        val input =
            parseJson(
                """
                {
                  "surfaceId": "dash",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"id": "explicit_title", "component": "Text", "text": "Metrics"},
                      {"id": "explicit_chart", "component": "SparkLine", "values": [1, 2, 3]}
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        val compiler = StructureCompiler(listOf(basicCatalog, supplementalChartCatalog))
        val result =
            compiler.compile(
                input,
                StructureCompileOptions(
                    mode = StructureCompileMode.CREATE,
                    preserveExplicitIds = false,
                ),
            )
        val updateComponents = result.messages.filterIsInstance<UpdateComponents>().single()
        val ids = updateComponents.components.map { it.getValue("id").jsonPrimitive.content }
        assertEquals("root", ids.first())
        assertFalse("explicit_title" in ids, "explicit_title should be re-synthesized: $ids")
        assertFalse("explicit_chart" in ids, "explicit_chart should be re-synthesized: $ids")

        val chartNode =
            updateComponents.components.single {
                it.getValue("component").jsonPrimitive.content == "SparkLine"
            }
        assertEquals(
            supplementalChartCatalog.catalogId,
            chartNode["@catalogId"]?.jsonPrimitive?.content,
        )
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog, supplementalChartCatalog))
                .validate(result.messages),
        )
    }

    @Test
    fun universalIterativeSlotHoistingCoversChildChildListTabsModalAndDynamicTemplates() {
        val input =
            parseJson(
                """
                {
                  "surfaceId": "slots",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {
                        "component": "Card",
                        "child": {"component": "Text", "text": "Inside card"}
                      },
                      {
                        "component": "Tabs",
                        "tabs": [
                          {"title": "First", "child": {"component": "Text", "text": "Tab 1"}},
                          {"title": "Second", "child": {"component": "Text", "text": "Tab 2"}}
                        ]
                      },
                      {
                        "component": "Modal",
                        "trigger": {"component": "Text", "text": "Open"},
                        "content": {"component": "Text", "text": "Body"}
                      },
                      {
                        "component": "List",
                        "children": {
                          "path": "/items",
                          "template": {"component": "Text", "text": {"@path": "label"}}
                        }
                      }
                    ]
                  },
                  "dataModel": {
                    "items": [{"label": "Item A"}]
                  }
                }
                """
                    .trimIndent()
            )
        val result = StructureCompiler(listOf(basicCatalog)).compile(input)
        val components = result.messages.filterIsInstance<UpdateComponents>().single().components
        val byId = components.associateBy { it.getValue("id").jsonPrimitive.content }

        val tabsNode = components.single {
            it.getValue("component").jsonPrimitive.content == "Tabs"
        }
        val tabChildIds =
            tabsNode.getValue("tabs").jsonArray.map {
                it.jsonObject.getValue("child").jsonPrimitive.content
            }
        tabChildIds.forEach { childId -> assertTrue(childId in byId, "hoisted tab child $childId") }

        val modalNode = components.single {
            it.getValue("component").jsonPrimitive.content == "Modal"
        }
        assertTrue(modalNode.getValue("trigger").jsonPrimitive.content in byId)
        assertTrue(modalNode.getValue("content").jsonPrimitive.content in byId)

        val listNode = components.single {
            it.getValue("component").jsonPrimitive.content == "List"
        }
        val templateObj = listNode.getValue("children").jsonObject
        assertEquals("/items", templateObj.getValue("path").jsonPrimitive.content)
        val templateCompId = templateObj.getValue("componentId").jsonPrimitive.content
        assertTrue(templateCompId in byId, "hoisted template $templateCompId")

        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(result.messages),
        )
    }

    @Test
    fun literalTextCurlyQuotesDataPathsAndDirectiveStringsStayLiteral() {
        val curlyQuoted = "\u201CHello\u201D"
        val literalJson = "{\\\"component\\\":\\\"Fake\\\"}"
        val input =
            parseJson(
                """
                {
                  "surfaceId": "literals",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"component": "Text", "text": "/form/email"},
                      {"component": "Text", "text": "${'$'}bind"},
                      {"component": "Text", "text": "$curlyQuoted"},
                      {"component": "Text", "text": "$literalJson"}
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        val result = StructureCompiler(listOf(basicCatalog)).compile(input)
        val texts =
            result.messages
                .filterIsInstance<UpdateComponents>()
                .single()
                .components
                .filter { it.getValue("component").jsonPrimitive.content == "Text" }
                .map { it.getValue("text") }
        assertEquals(
            listOf(
                JsonPrimitive("/form/email"),
                JsonPrimitive("\$bind"),
                JsonPrimitive(curlyQuoted),
                JsonPrimitive("{\"component\":\"Fake\"}"),
            ),
            texts,
        )
        assertEquals(JsonObject(emptyMap()), result.dataModel)
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(result.messages),
        )
    }

    @Test
    fun compositeSupportsOmittedIdInlineSlotsActionNormalizationPostDirectivesAndRefusesBombs() {
        val registry =
            compositeRegistryOf(
                """
                {
                  "name": "ActionCard",
                  "properties": [
                    {"name": "title", "type": "TEXT", "default": "Card"},
                    {"name": "onGo", "type": "ACTION"},
                    {"name": "bodySlot", "type": "SLOT"}
                  ],
                  "root": {
                    "component": "Card",
                    "child": {
                      "component": "Column",
                      "children": [
                        {"component": "Text", "text": {"${'$'}prop": "title"}},
                        {"${'$'}slot": "bodySlot"},
                        {
                          "component": "Button",
                          "child": {"${'$'}role": "display", "text": "Submit"},
                          "action": {"${'$'}prop": "onGo"}
                        }
                      ]
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val input =
            parseJson(
                """
                {
                  "surfaceId": "comp_surf",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {
                        "${'$'}composite": "ActionCard",
                        "props": {
                          "title": "Welcome",
                          "onGo": {
                            "name": "go_next",
                            "contextEntries": [
                              {"key": "email", "path": "/user/email"}
                            ]
                          }
                        },
                        "slots": {
                          "bodySlot": [
                            {
                              "component": "TextField",
                              "label": "Email",
                              "${'$'}bind": "/user/email"
                            }
                          ]
                        }
                      }
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        val compiler = StructureCompiler(listOf(basicCatalog), registry)
        val result = compiler.compile(input)
        val components = result.messages.filterIsInstance<UpdateComponents>().single().components
        assertTrue(components.none { "\$composite" in it || "composite" in it })
        assertTrue(components.any { it["component"] == JsonPrimitive("TextField") })
        val button = components.single { it["component"] == JsonPrimitive("Button") }
        val eventObj = button.getValue("action").jsonObject.getValue("event").jsonObject
        assertEquals("go_next", eventObj.getValue("name").jsonPrimitive.content)
        assertEquals(
            JsonObject(mapOf("@path" to JsonPrimitive("/user/email"))),
            eventObj.getValue("context").jsonObject.getValue("email"),
        )
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(result.messages),
        )

        // Fan-out composite bomb exceeds AgentLimits.maxComponentsPerSurface and must fail closed.
        val bombRegistry =
            compositeRegistryOf(
                """
                {
                  "name": "Leaf",
                  "body": [{"id": "r", "component": "Text", "text": "leaf"}]
                }
                """
                    .trimIndent(),
                """
                {
                  "name": "Pair",
                  "body": [
                    {"id": "r", "component": "Column", "children": ["a", "b", "c", "d"]},
                    {"id": "a", "composite": "Leaf"},
                    {"id": "b", "composite": "Leaf"},
                    {"id": "c", "composite": "Leaf"},
                    {"id": "d", "composite": "Leaf"}
                  ]
                }
                """
                    .trimIndent(),
            )
        val bombInput =
            parseJson(
                """
                {
                  "surfaceId": "bomb",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {"${'$'}composite": "Pair"}
                }
                """
                    .trimIndent()
            )
        val ex =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(
                        listOf(basicCatalog),
                        bombRegistry,
                        AgentLimits(maxComponentsPerSurface = 3),
                    )
                    .compile(bombInput)
            }
        assertNull(ex.cause)
        assertTrue(ex.errors.isNotEmpty())
    }

    @Test
    fun roleResolvesViaOntologyReasonerAndRefusesUnknownRoles() {
        val reasoner = OntologyReasoner.fromCatalogs(listOf(basicCatalog))
        val resolvedInput = reasoner.resolveRole("input", basicCatalog.catalogId)
        assertTrue(resolvedInput.isNotEmpty())

        val input =
            parseJson(
                """
                {
                  "surfaceId": "roles",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "${'$'}role": "container",
                    "children": [
                      {"${'$'}role": "display", "text": "Hello"},
                      {"${'$'}role": "input", "${'$'}bind": "/profile/name"}
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        val result = StructureCompiler(listOf(basicCatalog)).compile(input)
        val components = result.messages.filterIsInstance<UpdateComponents>().single().components
        assertTrue(components.any { it["component"] == JsonPrimitive(resolvedInput.first()) })
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(result.messages),
        )

        val badRole =
            parseJson(
                """
                {
                  "surfaceId": "roles_bad",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {"${'$'}role": "nonexistent_role"}
                }
                """
                    .trimIndent()
            )
        val ex =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(listOf(basicCatalog)).compile(badRole)
            }
        assertNull(ex.cause)
        assertTrue(ex.errors.isNotEmpty())
    }

    @Test
    fun formEventContextAutoWiresInIrCompilerWhileDirectJsonSurfaceLinterRemainsNonMutating() {
        val input =
            parseJson(
                """
                {
                  "surfaceId": "form",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"id": "email", "component": "TextField", "${'$'}bind": "/form/email"},
                      {"id": "agree", "component": "CheckBox", "${'$'}bind": "/form/agree"},
                      {"id": "submit", "component": "Button", "child": {"component": "Text", "text": "Send"}, "${'$'}event": "submit_form"}
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        val result = StructureCompiler(listOf(basicCatalog)).compile(input)
        val components = result.messages.filterIsInstance<UpdateComponents>().single().components
        val submit = components.single { it.getValue("id").jsonPrimitive.content == "submit" }
        val context =
            submit
                .getValue("action")
                .jsonObject
                .getValue("event")
                .jsonObject
                .getValue("context")
                .jsonObject
        val boundPaths =
            context.values.mapNotNull { (it as? JsonObject)?.get("@path")?.jsonPrimitive?.content }
        assertTrue(
            "/form/email" in boundPaths,
            "expected /form/email in auto-wired context: $context",
        )
        assertTrue(
            "/form/agree" in boundPaths,
            "expected /form/agree in auto-wired context: $context",
        )

        // Contrast with raw Direct JSON SurfaceLinter: strictly non-mutating and reports
        // UNBOUND_FORM_INPUTS.
        val rawAction = parseJson("""{"event":{"name":"submit_form","context":{}}}""")
        val rawMessages =
            listOf(
                create(
                    "s_raw",
                    component(
                        "root",
                        "Column",
                        "children" to
                            JsonArray(listOf(JsonPrimitive("email"), JsonPrimitive("submit"))),
                    ),
                    component("email", "TextField", "value" to JsonPrimitive("raw@example.com")),
                    component(
                        "submit",
                        "Button",
                        "child" to JsonPrimitive("lbl"),
                        "action" to rawAction,
                    ),
                    component("lbl", "Text", "text" to JsonPrimitive("Send")),
                    catalogId = basicCatalog.catalogId,
                )
            )
        val linter = SurfaceLinter(listOf(CatalogValidator.fromJsonObject(basicCatalog.toSchema())))
        val findings = linter.lint(rawMessages)
        assertTrue(findings.any { it.code == SurfaceLinter.UNBOUND_FORM_INPUTS })
        val rawCreate = rawMessages.single()
        val rawSubmit = rawCreate.components!!.single { it["id"] == JsonPrimitive("submit") }
        assertEquals(rawAction, rawSubmit["action"])
    }

    @Test
    fun editModeHandlesDeleteIdsRejectsRootAndDanglingRefsAndEmitsPerPointerDataUpdates() {
        val baseMessages =
            listOf(
                CreateSurface("edit_s", basicCatalog.catalogId),
                UpdateComponents(
                    "edit_s",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to
                                JsonArray(
                                    listOf(JsonPrimitive("keep_title"), JsonPrimitive("old_note"))
                                ),
                        ),
                        component("keep_title", "Text", "text" to JsonPrimitive("Keep")),
                        component("old_note", "Text", "text" to JsonPrimitive("Remove")),
                    ),
                ),
                UpdateDataModel(
                    "edit_s",
                    "/",
                    parseJson("""{"untouched": "stay", "form": {"email": "old@example.com"}}"""),
                ),
            )
        val compiler = StructureCompiler(listOf(basicCatalog))
        val editOptions =
            StructureCompileOptions(
                mode = StructureCompileMode.EDIT,
                surfaceId = "edit_s",
                catalogId = basicCatalog.catalogId,
                preserveExplicitIds = true,
                baseMessages = baseMessages,
            )

        // Valid incremental EDIT removing old_note while updating root and /form/email.
        val validPatch =
            parseJson(
                """
                {
                  "surfaceId": "edit_s",
                  "upsert": [
                    {
                      "id": "root",
                      "component": "Column",
                      "children": ["keep_title", {"id": "new_note", "component": "Text", "text": "Added"}]
                    }
                  ],
                  "deleteIds": ["old_note"],
                  "dataModel": {
                    "form": {"email": "new@example.com"}
                  }
                }
                """
                    .trimIndent()
            )
        val compiled = compiler.compile(validPatch, editOptions)
        assertTrue(compiled.messages.none { it is CreateSurface })
        val updatedComps =
            compiled.messages.filterIsInstance<UpdateComponents>().single().components
        val updatedIds = updatedComps.map { it.getValue("id").jsonPrimitive.content }
        assertTrue("root" in updatedIds)
        assertTrue("new_note" in updatedIds)
        assertFalse("old_note" in updatedIds)

        val dataUpdates = compiled.messages.filterIsInstance<UpdateDataModel>()
        assertTrue(
            dataUpdates.any {
                it.path == "/form/email" && it.value == JsonPrimitive("new@example.com")
            },
            "expected per-pointer UpdateDataModel for /form/email, got $dataUpdates",
        )
        assertTrue(
            dataUpdates.none { it.path == "/" },
            "must not overwrite untouched root dataModel",
        )
        assertEquals(
            JsonPrimitive("stay"),
            compiled.dataModel["untouched"],
        )

        // Reject deleting "root".
        val deleteRootPatch =
            parseJson("""{"surfaceId": "edit_s", "upsert": [], "deleteIds": ["root"]}""")
        assertFailsWith<StructureCompileException> {
            compiler.compile(deleteRootPatch, editOptions)
        }

        // Reject deleting "old_note" when unpatched base "root" still references "old_note".
        val danglingDeletePatch =
            parseJson("""{"surfaceId": "edit_s", "upsert": [], "deleteIds": ["old_note"]}""")
        assertFailsWith<StructureCompileException> {
            compiler.compile(danglingDeletePatch, editOptions)
        }
    }

    @Test
    fun acceptsStrictSchemaLoweringShapesCreateSurfaceAndEditPatch() {
        val compiler = StructureCompiler(listOf(basicCatalog))
        val loweredCreate =
            parseJson(
                """
                {
                  "surfaceId": "lowered_create",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"id": "email", "component": "TextField", "${'$'}bind": "/user/email"},
                      {
                        "id": "list",
                        "component": "List",
                        "children": {
                          "path": "/items",
                          "componentId": {"component": "Text", "text": {"@path": "label"}}
                        }
                      },
                      {
                        "id": "save",
                        "component": "Button",
                        "child": {"component": "Text", "text": "Save"},
                        "${'$'}event": {
                          "name": "save_profile",
                          "contextEntries": [
                            {"key": "email", "path": "/user/email"},
                            {"key": "step", "numberValue": 2},
                            {"key": "ok", "booleanValue": true}
                          ]
                        }
                      }
                    ]
                  },
                  "dataModelEntries": [
                    {"path": "/user/email", "stringValue": "ada@example.com"},
                    {"path": "/user/active", "booleanValue": true},
                    {"path": "/count", "numberValue": 4},
                    {"path": "/tags", "stringListValue": ["alpha", "beta"]}
                  ]
                }
                """
                    .trimIndent()
            )
        val created = compiler.compile(loweredCreate)
        assertEquals(
            JsonPrimitive("ada@example.com"),
            created.dataModel.getValue("user").jsonObject.getValue("email"),
        )
        assertEquals(JsonPrimitive(4), created.dataModel.getValue("count"))
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(created.messages),
        )

        val loweredPatch =
            parseJson(
                """
                {
                  "surfaceId": "lowered_create",
                  "upsert": [
                    {"id": "email", "component": "TextField", "label": "Work email", "${'$'}bind": "/user/email"}
                  ],
                  "deleteIds": [],
                  "dataModelEntries": [
                    {"path": "/user/email", "stringValue": "grace@example.com"}
                  ]
                }
                """
                    .trimIndent()
            )
        val edited =
            compiler.compile(
                loweredPatch,
                StructureCompileOptions(
                    mode = StructureCompileMode.EDIT,
                    surfaceId = "lowered_create",
                    catalogId = basicCatalog.catalogId,
                    baseMessages = created.messages,
                ),
            )
        val validator = AgentMessageValidator(listOf(basicCatalog))
        assertEquals(emptyList(), validator.validate(created.messages))
        assertEquals(emptyList(), validator.validate(edited.messages))
    }

    @Test
    fun valueTypeSynthesisAndCoercionProduceTypedDataModel() {
        val input =
            parseJson(
                """
                {
                  "surfaceId": "types",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"component": "TextField", "${'$'}bind": "/str"},
                      {"component": "CheckBox", "${'$'}bind": "/boolDefault"},
                      {"component": "CheckBox", "${'$'}bind": "/boolCoerced"},
                      {"component": "Slider", "${'$'}bind": "/numDefault"},
                      {"component": "Slider", "${'$'}bind": "/numCoerced"},
                      {"component": "ChoicePicker", "${'$'}bind": "/listDefault"}
                    ]
                  },
                  "dataModel": {
                    "boolCoerced": "false",
                    "numCoerced": "42"
                  }
                }
                """
                    .trimIndent()
            )
        val result = StructureCompiler(listOf(basicCatalog)).compile(input)
        assertEquals(JsonPrimitive(""), result.dataModel["str"])
        assertEquals(JsonPrimitive(false), result.dataModel["boolDefault"])
        assertEquals(JsonPrimitive(false), result.dataModel["boolCoerced"])
        assertEquals(0, result.dataModel["numDefault"]?.jsonPrimitive?.content?.toIntOrNull())
        assertEquals(42, result.dataModel["numCoerced"]?.jsonPrimitive?.content?.toIntOrNull())
        assertEquals(JsonArray(emptyList()), result.dataModel["listDefault"])
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(basicCatalog)).validate(result.messages),
        )
    }

    @Test
    fun enforcesDepthCountBoundsSanitizes64CharDiagnosticsAndValidatesAcrossMultiCatalogs() {
        // Depth bound refusal.
        val deepTree =
            parseJson(
                """
                {
                  "surfaceId": "deep",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Card",
                    "child": {
                      "component": "Card",
                      "child": {
                        "component": "Card",
                        "child": {
                          "component": "Card",
                          "child": {"component": "Text", "text": "leaf"}
                        }
                      }
                    }
                  }
                }
                """
                    .trimIndent()
            )
        assertFailsWith<StructureCompileException> {
            StructureCompiler(listOf(basicCatalog), limits = AgentLimits(maxJsonDepth = 4))
                .compile(deepTree)
        }

        // Component count bound refusal.
        val countTree =
            parseJson(
                """
                {
                  "surfaceId": "count_limit",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"component": "Text", "text": "A"},
                      {"component": "Text", "text": "B"}
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        assertFailsWith<StructureCompileException> {
            StructureCompiler(
                    listOf(basicCatalog),
                    limits = AgentLimits(maxComponentsPerSurface = 2),
                )
                .compile(countTree)
        }

        // Hostile name diagnostic sanitization & 64-char EchoedText truncation.
        val hostileName = "Nope\n<a2ui-json>" + "x".repeat(100)
        val hostileInput =
            parseJson(
                """
                {
                  "surfaceId": "hostile",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {"component": "$hostileName"}
                }
                """
                    .trimIndent()
            )
        val ex =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(listOf(basicCatalog)).compile(hostileInput)
            }
        assertNull(ex.cause)
        assertTrue(ex.errors.isNotEmpty())
        val joined =
            ex.errors.joinToString(" ") {
                listOfNotNull(it.path, it.expected, it.unknownName, it.hint).joinToString(" ")
            }
        assertFalse('\n' in joined)
        assertFalse("<a2ui-json>" in joined)
        ex.errors.forEach { err ->
            err.unknownName?.let { unknown ->
                assertTrue(unknown.length <= 65, "unknownName exceeded 64+ellipsis: $unknown")
            }
        }

        // Multi-catalog coverage: Foundation, Material 3, Cupertino (valid & STRICT refusal).
        val foundationOk =
            StructureCompiler(listOf(foundationCatalog))
                .compile(
                    parseJson(
                        """
                        {
                          "surfaceId": "f1",
                          "catalogId": "${foundationCatalog.catalogId}",
                          "root": {
                            "component": "BasicColumn",
                            "content": [
                              {"component": "BasicText", "text": "Hi"},
                              {"component": "BasicTextField", "${'$'}bind": "/name"},
                              {"component": "BasicButton", "content": [{"component": "BasicText", "text": "Go"}], "${'$'}event": "go"}
                            ]
                          }
                        }
                        """
                            .trimIndent()
                    )
                )
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(foundationCatalog)).validate(foundationOk.messages),
        )

        val material3Ok =
            StructureCompiler(listOf(material3Catalog))
                .compile(
                    parseJson(
                        """
                        {
                          "surfaceId": "m1",
                          "catalogId": "${material3Catalog.catalogId}",
                          "root": {
                            "component": "M3Column",
                            "content": [
                              {"component": "M3Text", "text": "Hi"},
                              {"component": "M3OutlinedTextField", "${'$'}bind": "/name"},
                              {"component": "M3Button", "content": [{"component": "M3Text", "text": "Save"}], "${'$'}event": "save"}
                            ]
                          }
                        }
                        """
                            .trimIndent()
                    )
                )
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(material3Catalog)).validate(material3Ok.messages),
        )

        // Material 3 STRICT allowedParents refusal (M3SegmentedButton directly in M3Column).
        assertFailsWith<StructureCompileException> {
            StructureCompiler(listOf(material3Catalog))
                .compile(
                    parseJson(
                        """
                        {
                          "surfaceId": "m_bad",
                          "catalogId": "${material3Catalog.catalogId}",
                          "root": {
                            "component": "M3Column",
                            "content": [
                              {"component": "M3SegmentedButton", "label": {"component": "M3Text", "text": "A"}, "${'$'}event": "pick"}
                            ]
                          }
                        }
                        """
                            .trimIndent()
                    )
                )
        }

        val cupertinoOk =
            StructureCompiler(listOf(cupertinoCatalog))
                .compile(
                    parseJson(
                        """
                        {
                          "surfaceId": "c1",
                          "catalogId": "${cupertinoCatalog.catalogId}",
                          "root": {
                            "component": "CupertinoColumn",
                            "content": [
                              {"component": "CupertinoText", "text": "Hi"},
                              {"component": "CupertinoTextField", "${'$'}bind": "/name"},
                              {"component": "CupertinoButton", "label": "Done", "${'$'}event": "done"}
                            ]
                          }
                        }
                        """
                            .trimIndent()
                    )
                )
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(cupertinoCatalog)).validate(cupertinoOk.messages),
        )
    }

    @Test
    fun programmaticDeepJsonObjectAndMaxBlockCharsFailWithoutStackOverflow() {
        // Build a 200-level nested JsonObject programmatically (exceeds 128 default maxJsonDepth).
        var deep: JsonObject = parseJson("""{"component": "Text", "text": "leaf"}""")
        repeat(200) {
            deep = JsonObject(mapOf("component" to JsonPrimitive("Card"), "child" to deep))
        }
        val deepInput =
            JsonObject(
                mapOf(
                    "surfaceId" to JsonPrimitive("deep_prog"),
                    "catalogId" to JsonPrimitive(basicCatalog.catalogId),
                    "root" to deep,
                )
            )
        val depthEx =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(listOf(basicCatalog)).compile(deepInput)
            }
        assertNull(depthEx.cause)
        assertTrue(depthEx.errors.isNotEmpty())

        // Enforce maxBlockChars in iterative checkInputBounds.
        val oversizedInput =
            parseJson(
                """
                {
                  "surfaceId": "big",
                  "catalogId": "${basicCatalog.catalogId}",
                  "root": {"component": "Text", "text": "${"a".repeat(300)}"}
                }
                """
                    .trimIndent()
            )
        val blockEx =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(listOf(basicCatalog), limits = AgentLimits(maxBlockChars = 128))
                    .compile(oversizedInput)
            }
        assertNull(blockEx.cause)
        assertTrue(blockEx.errors.isNotEmpty())
    }

    @Test
    fun editModeEdgeCasesCoverCapSwapEmptyBaseCoercionNonObjectContextAndPreserveIdsFalse() {
        // 1. Replacing deleted components near maxComponentsPerSurface where (deleted + upserted) >
        // cap
        //    but merged <= cap must succeed.
        val smallLimits = AgentLimits(maxComponentsPerSurface = 3)
        val base3 =
            listOf(
                CreateSurface("cap_edit", basicCatalog.catalogId),
                UpdateComponents(
                    "cap_edit",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to
                                JsonArray(listOf(JsonPrimitive("old_1"), JsonPrimitive("old_2"))),
                        ),
                        component("old_1", "Text", "text" to JsonPrimitive("Old 1")),
                        component("old_2", "Text", "text" to JsonPrimitive("Old 2")),
                    ),
                ),
            )
        val swapPatch =
            parseJson(
                """
                {
                  "surfaceId": "cap_edit",
                  "upsert": [
                    {
                      "id": "root",
                      "component": "Column",
                      "children": [
                        {"id": "new_1", "component": "Text", "text": "New 1"},
                        {"id": "new_2", "component": "Text", "text": "New 2"}
                      ]
                    }
                  ],
                  "deleteIds": ["old_1", "old_2"]
                }
                """
                    .trimIndent()
            )
        val swapped =
            StructureCompiler(listOf(basicCatalog), limits = smallLimits)
                .compile(
                    swapPatch,
                    StructureCompileOptions(
                        mode = StructureCompileMode.EDIT,
                        surfaceId = "cap_edit",
                        catalogId = basicCatalog.catalogId,
                        baseMessages = base3,
                    ),
                )
        val swappedComps = swapped.messages.filterIsInstance<UpdateComponents>().single().components
        assertEquals(3, swappedComps.size)

        // 2. EDIT with empty baseMessages + catalogId compiles cleanly.
        val emptyBaseResult =
            StructureCompiler(listOf(basicCatalog))
                .compile(
                    parseJson(
                        """
                        {
                          "surfaceId": "no_base",
                          "upsert": [
                            {"id": "root", "component": "Text", "text": "Standalone patch"}
                          ]
                        }
                        """
                            .trimIndent()
                    ),
                    StructureCompileOptions(
                        mode = StructureCompileMode.EDIT,
                        surfaceId = "no_base",
                        catalogId = basicCatalog.catalogId,
                        baseMessages = emptyList(),
                    ),
                )
        assertTrue(emptyBaseResult.messages.none { it is CreateSurface })
        assertEquals(
            1,
            emptyBaseResult.messages.filterIsInstance<UpdateComponents>().single().components.size,
        )

        // 3. EDIT coercing an existing baseDataModel string ("false") to boolean emits
        // UpdateDataModel.
        val baseWithStringBool =
            listOf(
                CreateSurface("coerce_edit", basicCatalog.catalogId),
                UpdateComponents(
                    "coerce_edit",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to JsonArray(listOf(JsonPrimitive("agree_box"))),
                        ),
                        component(
                            "agree_box",
                            "CheckBox",
                            "value" to JsonObject(mapOf("@path" to JsonPrimitive("/form/agree"))),
                        ),
                    ),
                ),
                UpdateDataModel("coerce_edit", "/", parseJson("""{"form": {"agree": "false"}}""")),
            )
        val coercedEdit =
            StructureCompiler(listOf(basicCatalog))
                .compile(
                    parseJson(
                        """
                        {
                          "surfaceId": "coerce_edit",
                          "upsert": [
                            {"id": "agree_box", "component": "CheckBox", "${'$'}bind": "/form/agree"}
                          ]
                        }
                        """
                            .trimIndent()
                    ),
                    StructureCompileOptions(
                        mode = StructureCompileMode.EDIT,
                        surfaceId = "coerce_edit",
                        catalogId = basicCatalog.catalogId,
                        preserveExplicitIds = false,
                        baseMessages = baseWithStringBool,
                    ),
                )
        // preserveExplicitIds = false still keeps existing reserved ID "agree_box" in EDIT mode.
        val coercedIds =
            coercedEdit.messages.filterIsInstance<UpdateComponents>().single().components.map {
                it.getValue("id").jsonPrimitive.content
            }
        assertEquals(listOf("agree_box"), coercedIds)
        assertTrue(
            coercedEdit.messages.any {
                it is UpdateDataModel &&
                    it.path == "/form/agree" &&
                    it.value == JsonPrimitive(false)
            },
            "expected coerced UpdateDataModel for /form/agree: ${coercedEdit.messages}",
        )

        // 4. Non-object $event.context must fail closed instead of being silently dropped.
        val badContextEx =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(listOf(basicCatalog))
                    .compile(
                        parseJson(
                            """
                            {
                              "surfaceId": "bad_ctx",
                              "catalogId": "${basicCatalog.catalogId}",
                              "root": {
                                "component": "Button",
                                "child": {"component": "Text", "text": "Go"},
                                "${'$'}event": {"name": "go", "context": "not-an-object"}
                              }
                            }
                            """
                                .trimIndent()
                        )
                    )
            }
        assertNull(badContextEx.cause)
        assertTrue(badContextEx.errors.any { "/context" in it.path })

        // 5. Duplicate IDs in upsert must fail closed before returning incremental
        // UpdateComponents.
        val dupBase =
            listOf(
                CreateSurface("dup_edit", basicCatalog.catalogId),
                UpdateComponents(
                    "dup_edit",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to JsonArray(listOf(JsonPrimitive("item_a"))),
                        ),
                        component("item_a", "Text", "text" to JsonPrimitive("Init")),
                    ),
                ),
            )
        val dupUpsertEx =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(listOf(basicCatalog))
                    .compile(
                        parseJson(
                            """
                            {
                              "surfaceId": "dup_edit",
                              "upsert": [
                                {"id": "item_a", "component": "Text", "text": "One"},
                                {"id": "item_a", "component": "Text", "text": "Two"}
                              ]
                            }
                            """
                                .trimIndent()
                        ),
                        StructureCompileOptions(
                            mode = StructureCompileMode.EDIT,
                            surfaceId = "dup_edit",
                            catalogId = basicCatalog.catalogId,
                            baseMessages = dupBase,
                        ),
                    )
            }
        assertNull(dupUpsertEx.cause)
        assertTrue(dupUpsertEx.errors.any { "/upsert" in it.path })

        // 6. Combined UpdateComponents + UpdateDataModel exceeding maxMessagesPerResponse must
        // fail.
        val msgCapBase =
            listOf(
                CreateSurface("msg_cap_edit", basicCatalog.catalogId),
                UpdateComponents(
                    "msg_cap_edit",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to JsonArray(listOf(JsonPrimitive("keep_a"))),
                        ),
                        component("keep_a", "Text", "text" to JsonPrimitive("Keep")),
                    ),
                ),
            )
        val tooManyMessagesEx =
            assertFailsWith<StructureCompileException> {
                StructureCompiler(
                        listOf(basicCatalog),
                        limits = AgentLimits(maxMessagesPerResponse = 3),
                    )
                    .compile(
                        parseJson(
                            """
                            {
                              "surfaceId": "msg_cap_edit",
                              "upsert": [{"id": "root", "component": "Column", "children": ["keep_a"]}],
                              "dataModelEntries": [
                                {"path": "/a", "stringValue": "1"},
                                {"path": "/b", "stringValue": "2"},
                                {"path": "/c", "stringValue": "3"}
                              ]
                            }
                            """
                                .trimIndent()
                        ),
                        StructureCompileOptions(
                            mode = StructureCompileMode.EDIT,
                            surfaceId = "msg_cap_edit",
                            catalogId = basicCatalog.catalogId,
                            baseMessages = msgCapBase,
                        ),
                    )
            }
        assertNull(tooManyMessagesEx.cause)
        assertTrue(tooManyMessagesEx.errors.any { "maxMessagesPerResponse" in it.expected })
    }

    @Test
    fun `auto-applies weight 1 on multi-text Row in CREATE and EDIT modes without altering explicit weights or fixed widths`() {
        val weightedCatalog =
            buildCatalog(
                "urn:test:weighted:1.0",
                """
                "Row": {
                  "type": "object",
                  "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children", "horizontal_container"] } } },
                  "properties": {
                    "component": { "const": "Row" },
                    "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "RowScope" }
                  },
                  "required": ["component", "children"]
                }
                """
                    .trimIndent(),
                """
                "Column": {
                  "type": "object",
                  "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children", "vertical_container"] } } },
                  "properties": {
                    "component": { "const": "Column" },
                    "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "ColumnScope" },
                    "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] },
                    "modifier": { "type": "array" }
                  },
                  "required": ["component", "children"]
                }
                """
                    .trimIndent(),
                """
                "Text": {
                  "type": "object",
                  "metadata": { "extensions": { "anysdui_ontology": { "role": "display", "traits": ["plain_text"] } } },
                  "properties": {
                    "component": { "const": "Text" },
                    "text": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" },
                    "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] },
                    "modifier": { "type": "array" }
                  },
                  "required": ["component", "text"]
                }
                """
                    .trimIndent(),
            )

        val compiler = StructureCompiler(listOf(weightedCatalog))
        val createIr =
            parseJson(
                """
                {
                  "surfaceId": "profile_card",
                  "root": {
                    "component": "Row",
                    "children": [
                      {
                        "id": "bio_col",
                        "component": "Column",
                        "children": [
                          {"component": "Text", "text": "Ada Lovelace"},
                          {"component": "Text", "text": "Mathematician"}
                        ]
                      },
                      {
                        "id": "badge_txt",
                        "component": "Text",
                        "text": "Active",
                        "weight": 2
                      },
                      {
                        "id": "fixed_txt",
                        "component": "Text",
                        "text": "99",
                        "modifier": [{"type": "size", "width": 48}]
                      },
                      {
                        "id": "role_txt",
                        "component": "Text",
                        "text": "Admin"
                      }
                    ]
                  }
                }
                """
                    .trimIndent()
            )
        val compiled = compiler.compile(createIr)
        val comps =
            (compiled.messages.first { it is UpdateComponents } as UpdateComponents).components
        val bioCol = comps.first { it["id"]?.jsonPrimitive?.content == "bio_col" }
        val badgeTxt = comps.first { it["id"]?.jsonPrimitive?.content == "badge_txt" }
        val fixedTxt = comps.first { it["id"]?.jsonPrimitive?.content == "fixed_txt" }
        val roleTxt = comps.first { it["id"]?.jsonPrimitive?.content == "role_txt" }

        assertEquals(JsonPrimitive(1), bioCol["weight"])
        assertEquals(JsonPrimitive(2), badgeTxt["weight"], "explicit weight must stay untouched")
        assertNull(fixedTxt["weight"], "fixed-width child must stay unweighted")
        assertEquals(JsonPrimitive(1), roleTxt["weight"])

        // EDIT mode adding a second flexible sibling weights only the upserted sibling, leaving
        // base unchanged.
        val baseMsgs =
            listOf(
                CreateSurface("edit_row", weightedCatalog.catalogId),
                UpdateComponents(
                    "edit_row",
                    listOf(
                        component(
                            "root",
                            "Row",
                            "children" to JsonArray(listOf(JsonPrimitive("base_txt"))),
                        ),
                        component("base_txt", "Text", "text" to JsonPrimitive("Existing")),
                    ),
                ),
            )
        val editResult =
            compiler.compile(
                parseJson(
                    """
                    {
                      "surfaceId": "edit_row",
                      "upsert": [
                        {"id": "root", "component": "Row", "children": ["base_txt", "added_txt"]},
                        {"id": "added_txt", "component": "Text", "text": "Added"}
                      ]
                    }
                    """
                        .trimIndent()
                ),
                StructureCompileOptions(
                    mode = StructureCompileMode.EDIT,
                    surfaceId = "edit_row",
                    catalogId = weightedCatalog.catalogId,
                    baseMessages = baseMsgs,
                ),
            )
        val editComps =
            (editResult.messages.first { it is UpdateComponents } as UpdateComponents).components
        val addedTxt = editComps.first { it["id"]?.jsonPrimitive?.content == "added_txt" }
        assertEquals(JsonPrimitive(1), addedTxt["weight"])
        assertTrue(editComps.none { it["id"]?.jsonPrimitive?.content == "base_txt" })
    }

    @Test
    fun `expands OntologyOverlay archetype IR nodes and rejects colliding composite names`() {
        val overlay =
            OntologyOverlay.parse(
                """
                {
                  "version": 1,
                  "archetypes": {
                    "HeroBanner": {
                      "properties": [
                        {"name": "headline", "type": "TEXT", "default": "Welcome"}
                      ],
                      "root": {
                        "component": "Column",
                        "children": [
                          {"component": "Text", "text": {"${'$'}prop": "headline"}}
                        ]
                      }
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val compiler = StructureCompiler(listOf(basicCatalog), ontologyOverlay = overlay)
        val res =
            compiler.compile(
                parseJson(
                    """
                    {
                      "surfaceId": "arch_demo",
                      "root": {
                        "${'$'}archetype": "HeroBanner",
                        "props": {"headline": "Hello World"}
                      }
                    }
                    """
                        .trimIndent()
                )
            )
        val comps = (res.messages.first { it is UpdateComponents } as UpdateComponents).components
        assertTrue(comps.any { it["text"]?.jsonPrimitive?.content == "Hello World" })

        val baseDup =
            CompositeRegistry.fromJsonString(
                """
                {
                  "version": 1,
                  "composites": [
                    {
                      "name": "HeroBanner",
                      "body": [{"id": "root", "component": "Text", "text": "Dup"}]
                    }
                  ]
                }
                """
                    .trimIndent()
            )
        assertFailsWith<OntologyLoadException> {
            StructureCompiler(
                listOf(basicCatalog),
                compositeRegistry = baseDup,
                ontologyOverlay = overlay,
            )
        }
    }
}
