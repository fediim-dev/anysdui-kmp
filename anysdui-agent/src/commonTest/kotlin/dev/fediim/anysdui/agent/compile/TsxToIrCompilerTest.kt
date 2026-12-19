package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.composite.CompositeCheckResult
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun tsxRef(type: String): String =
    """{"${'$'}ref": "common_types.json#/${'$'}defs/$type"}"""

private fun tsxCompDef(
    name: String,
    role: String,
    traits: List<String> = emptyList(),
    valueType: String? = null,
    required: List<String> = listOf("component"),
    vararg props: Pair<String, String>,
): String {
    val ontology = buildList {
        add(""""role": "$role"""")
        add(""""traits": [${traits.joinToString(", ") { "\"$it\"" }}]""")
        if (valueType != null) add(""""valueType": "$valueType"""")
    }
    val propEntries =
        (listOf(
                """"component": {"const": "$name"}""",
                """"@accessibility": ${tsxRef("AccessibilityAttributes")}""",
            ) + props.map { (k, v) -> "\"$k\": $v" })
            .joinToString(", ")
    val reqEntries = required.joinToString(", ") { "\"$it\"" }
    return """"$name": {"type": "object", "properties": {$propEntries}, "required": [$reqEntries], "metadata": {"extensions": {"anysdui_ontology": {${ontology.joinToString(", ")}}}}}"""
}

private val tsxBasicCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:tsx-basic:1.0",
              "protocolVersion": "1.0",
              "components": {
                ${tsxCompDef("Text", role = "display", traits = listOf("plain_text"), required = listOf("component", "text"), props = arrayOf("text" to tsxRef("DynamicString")))},
                ${tsxCompDef("TextField", role = "input", traits = listOf("interactive", "two_way"), valueType = "string", required = listOf("component", "value"), props = arrayOf("label" to tsxRef("DynamicString"), "value" to tsxRef("DynamicString"), "@checks" to """{"type": "array", "items": ${tsxRef("CheckRule")}}"""))},
                ${tsxCompDef("Button", role = "action", traits = listOf("has_children", "interactive"), required = listOf("component", "child", "action"), props = arrayOf("child" to tsxRef("Child"), "action" to tsxRef("Action")))},
                ${tsxCompDef("Column", role = "container", traits = listOf("has_children"), required = listOf("component", "children"), props = arrayOf("children" to tsxRef("ChildList")))},
                ${tsxCompDef("Row", role = "container", traits = listOf("has_children"), required = listOf("component", "children"), props = arrayOf("children" to tsxRef("ChildList")))}
              }
            }
            """
                .trimIndent()
        ) as JsonObject
    )

private val tsxM3Catalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:tsx-m3:1.0",
              "protocolVersion": "1.0",
              "components": {
                ${tsxCompDef("M3Text", role = "display", traits = listOf("plain_text"), required = listOf("component", "text"), props = arrayOf("text" to tsxRef("DynamicString")))},
                ${tsxCompDef("M3Column", role = "container", traits = listOf("has_children"), required = listOf("component", "content"), props = arrayOf("content" to tsxRef("ChildList")))},
                ${tsxCompDef("M3Button", role = "action", traits = listOf("has_children", "interactive"), required = listOf("component", "content", "action"), props = arrayOf("content" to tsxRef("ChildList"), "action" to tsxRef("Action")))}
              }
            }
            """
                .trimIndent()
        ) as JsonObject
    )

/**
 * RG-09 T3: TsxToIrCompiler lowering and STRICT compilation across directives, templates, and
 * modes.
 */
class TsxToIrCompilerTest {

    @Test
    fun `compiles declarative jsx, const literals, fragments, directives, accessibility, and checks`() {
        val composites =
            assertIs<CompositeCheckResult.Ok>(
                    CompositeRegistry.validate(
                        listOf(
                            Json.parseToJsonElement(
                                    """
                                    {
                                      "name": "HeaderBlock",
                                      "properties": [{"name": "title", "type": "TEXT", "default": "Title"}],
                                      "root": {"component": "Text", "text": {"${'$'}prop": "title"}}
                                    }
                                    """
                                        .trimIndent()
                                )
                                .jsonObject
                        )
                    )
                )
                .registry

        val tsx =
            """
            const heading = "Sign In";
            const initialData = { form: { email: "ada@example.com" } };
            <Surface surfaceId="login" catalogId="urn:test:tsx-basic:1.0" dataModel={initialData}>
              <Column>
                <>
                  <HeaderBlock title={heading} />
                  <Role ${'$'}role="display" text={data("/form/status")} />
                </>
                <TextField
                  id="email"
                  label="Email"
                  ${'$'}bind="/form/email"
                  accessibility={{ label: "Email input", live: "polite" }}
                  checks={[{ message: "Required", condition: { "@path": "/form/email" } }]}
                />
                <Button id="submit" ${'$'}event={{ name: "submit_login", context: { source: "btn" } }}>
                  <Text text="Submit" />
                </Button>
              </Column>
            </Surface>
            """
                .trimIndent()

        val compiler = TsxToIrCompiler(listOf(tsxBasicCatalog), compositeRegistry = composites)
        val ir = compiler.toStructureIr(tsx)
        assertEquals("login", ir["surfaceId"]?.jsonPrimitive?.content)
        assertTrue("root" in ir)

        val compiled = compiler.compile(tsx)
        assertTrue(compiled.messages.any { it is CreateSurface && it.surfaceId == "login" })
        val comps = compiled.messages.filterIsInstance<UpdateComponents>().single().components
        assertTrue(
            comps.any {
                it["component"] == JsonPrimitive("Text") && it["text"] == JsonPrimitive("Sign In")
            }
        )
        val emailField = comps.first { it["id"] == JsonPrimitive("email") }
        assertTrue("@accessibility" in emailField || "accessibility" in emailField)
        assertTrue("@checks" in emailField || "checks" in emailField)
        assertTrue(compiled.messages.any { it is UpdateDataModel })
        assertEquals(
            "ada@example.com",
            compiled.dataModel["form"]?.jsonObject?.get("email")?.jsonPrimitive?.content,
        )
    }

    @Test
    fun `lowers data map templates into ChildList templates with relative paths and index`() {
        val tsx =
            """
            <Surface surfaceId="list_surface" catalogId="urn:test:tsx-basic:1.0">
              <Column id="root">
                {data("/items").map((item, idx) => (
                  <Row id="item_row">
                    <Text text={item.profile.name} />
                    <Text text={idx} />
                  </Row>
                ))}
              </Column>
            </Surface>
            """
                .trimIndent()

        val compiler = TsxToIrCompiler(listOf(tsxBasicCatalog))
        val ir = compiler.toStructureIr(tsx)
        val rootChildren = ir.getValue("root").jsonObject.getValue("children").jsonObject
        assertEquals("/items", rootChildren["path"]?.jsonPrimitive?.content)
        val template = rootChildren.getValue("template").jsonObject
        val rowChildren = template.getValue("children").jsonArray
        assertEquals(
            "profile/name",
            rowChildren[0].jsonObject.getValue("text").jsonObject["@path"]?.jsonPrimitive?.content,
        )
        assertEquals(
            "@index",
            rowChildren[1].jsonObject.getValue("text").jsonObject["@path"]?.jsonPrimitive?.content,
        )

        val compiled = compiler.compile(tsx)
        assertTrue(compiled.messages.any { it is CreateSurface })
    }

    @Test
    fun `resolves Child vs ChildList children and content across catalogs`() {
        val m3Tsx =
            """
            <Surface surfaceId="m3_s" catalogId="urn:test:tsx-m3:1.0">
              <M3Column id="root">
                <M3Text text="One" />
                <M3Button ${'$'}event="go">
                  <M3Text text="Go" />
                </M3Button>
              </M3Column>
            </Surface>
            """
                .trimIndent()

        val compiler = TsxToIrCompiler(listOf(tsxBasicCatalog, tsxM3Catalog))
        val m3Ir = compiler.toStructureIr(m3Tsx)
        val m3Root = m3Ir.getValue("root").jsonObject
        assertTrue("content" in m3Root)
        assertEquals(2, m3Root.getValue("content").jsonArray.size)
        val compiled = compiler.compile(m3Tsx)
        assertTrue(
            compiled.messages.any { it is CreateSurface && it.catalogId == "urn:test:tsx-m3:1.0" }
        )
    }

    @Test
    fun `edit mode compiles incremental Edit surface against baseMessages`() {
        val baseMessages =
            listOf(
                CreateSurface("profile", tsxBasicCatalog.catalogId),
                UpdateComponents(
                    "profile",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to
                                JsonArray(
                                    listOf(JsonPrimitive("heading"), JsonPrimitive("old_note"))
                                ),
                        ),
                        component("heading", "Text", "text" to JsonPrimitive("Profile")),
                        component("old_note", "Text", "text" to JsonPrimitive("Remove me")),
                    ),
                ),
            )

        val editTsx =
            """
            <Edit surfaceId="profile" deleteIds={["old_note"]} dataModel={{ status: "saved" }}>
              <Column id="root">
                <Text id="heading" text="Updated Profile" />
              </Column>
            </Edit>
            """
                .trimIndent()

        val compiler = TsxToIrCompiler(listOf(tsxBasicCatalog))
        val compiled =
            compiler.compile(
                editTsx,
                StructureCompileOptions(
                    mode = StructureCompileMode.EDIT,
                    baseMessages = baseMessages,
                ),
            )
        assertTrue(compiled.messages.none { it is CreateSurface })
        assertTrue(compiled.messages.none { it is DeleteSurface })
        val comps = compiled.messages.filterIsInstance<UpdateComponents>().single().components
        assertTrue(
            comps.any {
                it["id"] == JsonPrimitive("heading") &&
                    it["text"] == JsonPrimitive("Updated Profile")
            }
        )
        assertTrue(
            compiled.messages.any {
                it is UpdateDataModel && it.path == "/status" && it.value == JsonPrimitive("saved")
            }
        )
    }
}
