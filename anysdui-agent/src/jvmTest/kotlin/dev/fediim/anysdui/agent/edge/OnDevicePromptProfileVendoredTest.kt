package dev.fediim.anysdui.agent.edge

import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxPromptGenerator
import dev.fediim.anysdui.agent.format.semantic.SemanticSpecPromptGenerator
import dev.fediim.anysdui.agent.parser.PartialJsonSnapshot
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class OnDevicePromptProfileVendoredTest {

    private fun loadCatalog(filename: String): RcCatalog {
        val file =
            File("contract/catalogs/$filename").takeIf { it.isFile }
                ?: File("../contract/catalogs/$filename")
        assertTrue(file.isFile, "Missing vendored catalog at ${file.absolutePath}")
        return RcCatalog.fromJson(Json.parseToJsonElement(file.readText()).jsonObject)
    }

    @Test
    fun allFourFormatsStayUnderTokenBudgetOnFoundationAndMaterial3() {
        val foundation = loadCatalog("compose-foundation-catalog.json")
        val material3 = loadCatalog("compose-material3-catalog.json")
        val query =
            "Build a user sign-in form with email, password, remember-me toggle, and submit button"

        for (catalog in listOf(foundation, material3)) {
            for (format in OnDeviceFormat.entries) {
                val bundle =
                    OnDevicePromptBuilder.build(
                        catalogs = listOf(catalog),
                        query = query,
                        format = format,
                        budget = OnDevicePromptBudget(maxShortlistSize = 8),
                    )
                assertTrue(
                    bundle.estimatedTokens < 3_500,
                    "${catalog.catalogId} / ${format.wireId} exceeded 3500 tokens: ${bundle.estimatedTokens}",
                )
                assertTrue(
                    bundle.systemPrompt.contains("example.com"),
                    "${format.wireId} prompt must include non-placeholder URL guidance",
                )
                when (format) {
                    OnDeviceFormat.SEMANTIC,
                    OnDeviceFormat.DIRECT_JSON ->
                        assertNotNull(
                            bundle.responseJsonSchema,
                            "${format.wireId} should provide constrained JSON schema",
                        )
                    OnDeviceFormat.CALL_SYNTAX,
                    OnDeviceFormat.EXPRESS ->
                        assertNull(
                            bundle.responseJsonSchema,
                            "${format.wireId} should not emit JSON response schema",
                        )
                }
            }
        }
    }

    @Test
    fun constrainedFlatSchemaForbidsInlineObjectChildrenByGrammar() {
        val foundation = loadCatalog("compose-foundation-catalog.json")
        val shortlist = listOf("Column", "Row", "Card", "Text", "Button", "TextField")
        val schema =
            OnDeviceConstrainedSchema.buildFlatSurfaceSchema(
                catalog = foundation,
                shortlist = shortlist,
                includeRefusal = true,
            )

        val defs = schema["\$defs"]!!.jsonObject
        assertTrue(defs.size <= 4, "Expected <= 4 \$defs, got ${defs.keys}")
        val flatProps = defs["FlatComponent"]!!.jsonObject["properties"]!!.jsonObject

        // children must be array of ComponentId strings ONLY — no object union
        val childrenSchema = flatProps["children"]!!.jsonObject
        assertEquals("array", childrenSchema["type"]?.jsonPrimitive?.content)
        assertEquals(
            "#/\$defs/ComponentId",
            childrenSchema["items"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )

        // child must be a single ComponentId string ONLY — no inline object
        val childSchema = flatProps["child"]!!.jsonObject
        assertEquals("#/\$defs/ComponentId", childSchema["\$ref"]?.jsonPrimitive?.content)

        // component enum matches shortlist
        val compEnum =
            (flatProps["component"]!!.jsonObject["enum"] as JsonArray).map {
                it.jsonPrimitive.content
            }
        assertEquals(shortlist, compEnum)
    }

    @Test
    fun flatPayloadAdapterConvertsFullAndPartialStreamingJsonToStrictA2ui() {
        val foundation = loadCatalog("compose-foundation-catalog.json")
        val payloadJson =
            """
            {
              "surfaceId": "main",
              "catalogId": "${foundation.catalogId}",
              "components": [
                {"id": "root", "component": "Column", "children": ["title", "btn"]},
                {"id": "title", "component": "Text", "text": {"@path": "/header/title"}},
                {"id": "btn", "component": "Button", "child": "btn_lbl", "action": {"event": {"name": "submit"}}},
                {"id": "btn_lbl", "component": "Text", "text": "Continue"}
              ],
              "dataModelEntries": [
                {"path": "/header/title", "stringValue": "Welcome"}
              ]
            }
            """
                .trimIndent()
        val parsed = Json.parseToJsonElement(payloadJson).jsonObject
        val messages = OnDeviceFlatPayloadAdapter.toA2uiMessages(parsed, foundation.catalogId)

        assertEquals(1, messages.size)
        val create = messages.single() as CreateSurface
        assertEquals(4, create.components?.size)
        val headerObj = create.dataModel?.get("header") as JsonObject
        assertEquals("Welcome", (headerObj["title"] as JsonPrimitive).content)

        val errors = AgentMessageValidator(listOf(foundation)).freshSession().validate(messages)
        assertTrue(errors.isEmpty(), "Expected STRICT valid messages, got: $errors")

        // Streaming truncated prefix closed by PartialJsonSnapshot
        val truncated =
            """{"components":[{"id":"root","component":"Column","children":["title"]},{"id":"title","component":"Text","text":"Hi"},{"id":"incomplete","comp"""
        val partialObj = assertNotNull(PartialJsonSnapshot.parse(truncated))
        val partialMsgs =
            OnDeviceFlatPayloadAdapter.toA2uiMessages(partialObj, foundation.catalogId)
        assertEquals(1, partialMsgs.size)
        assertEquals(2, (partialMsgs.single() as CreateSurface).components?.size)

        // Edit mode lowers to UpdateComponents + UpdateDataModel
        val editMsgs =
            OnDeviceFlatPayloadAdapter.toA2uiMessages(parsed, foundation.catalogId, isEdit = true)
        assertTrue(editMsgs.first() is UpdateComponents)
        assertTrue(editMsgs.any { it is UpdateDataModel && it.path == "/header/title" })
    }

    @Test
    fun semanticAndCallSyntaxPromptsEmitNonPlaceholderUrlRule() {
        val foundation = loadCatalog("compose-foundation-catalog.json")
        val semPrompt = SemanticSpecPromptGenerator(listOf(foundation)).generate()
        val callPrompt = CallSyntaxPromptGenerator(listOf(foundation)).generate()
        assertTrue(semPrompt.contains("example.com"), "Semantic prompt must forbid example.com")
        assertTrue(callPrompt.contains("example.com"), "CallSyntax prompt must forbid example.com")
        assertTrue(callPrompt.contains("JSX"), "CallSyntax prompt must forbid JSX")
    }
}
