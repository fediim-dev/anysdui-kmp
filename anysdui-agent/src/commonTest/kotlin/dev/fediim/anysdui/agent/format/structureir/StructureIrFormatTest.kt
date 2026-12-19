package dev.fediim.anysdui.agent.format.structureir

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.composite.CompositeCheckResult
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private val irTestCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:irformat:1.0",
              "protocolVersion": "1.0",
              "components": {
                "Text": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Text"},
                    "text": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"}
                  },
                  "required": ["component", "text"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": ["plain_text"]}}}
                },
                "TextField": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "TextField"},
                    "value": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"}
                  },
                  "required": ["component", "value"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "input", "traits": ["interactive", "two_way"], "valueType": "string"}}}
                },
                "Button": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Button"},
                    "child": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"},
                    "action": {"${'$'}ref": "common_types.json#/${'$'}defs/Action"}
                  },
                  "required": ["component", "child", "action"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "action", "traits": ["has_children", "interactive"]}}}
                },
                "Column": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Column"},
                    "children": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
                  },
                  "required": ["component", "children"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"]}}}
                }
              }
            }
            """
        ) as JsonObject
    )

class StructureIrFormatTest {

    @Test
    fun promptAndParserRoundTripCreateSurfaceThroughA2uiRequestProcessor() {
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
                                )
                                .jsonObject
                        )
                    )
                )
                .registry
        val factory = StructureIrFormatFactory(compositeRegistry = composites)
        val processor = A2uiRequestProcessor(listOf(irTestCatalog), formatFactory = factory)
        val snippet = processor.promptSnippet
        assertTrue("\$bind" in snippet, snippet)
        assertTrue("\$event" in snippet, snippet)
        assertTrue("\$role" in snippet, snippet)
        assertTrue("\$composite" in snippet, snippet)
        assertTrue("HeaderBlock" in snippet, snippet)
        assertTrue("TextField" in snippet, snippet)

        val parser = factory.createFormat(listOf(irTestCatalog)).createParser()
        val irPayload =
            """
            {
              "surfaceId": "login",
              "catalogId": "${irTestCatalog.catalogId}",
              "root": {
                "component": "Column",
                "children": [
                  {"${'$'}composite": "HeaderBlock", "props": {"title": "Welcome"}},
                  {"id": "email_field", "component": "TextField", "${'$'}bind": "/form/email"},
                  {"component": "Button", "child": {"component": "Text", "text": "Submit"}, "${'$'}event": "submit_login"}
                ]
              }
            }
            """
                .trimIndent()
        val response =
            parser.wrap(
                listOf(
                    RawResponsePart(TextPart("Here is your form.")),
                    RawResponsePart(RawA2uiPart(irPayload)),
                )
            )
        val parts = processor.parseResponse(response)
        assertEquals(2, parts.size)
        assertEquals(TextPart("Here is your form."), parts[0])
        val a2ui = assertIs<A2uiPart>(parts[1]).a2ui
        assertTrue(a2ui.any { it is CreateSurface })
        assertTrue(a2ui.any { it is UpdateComponents })
        assertTrue(a2ui.any { it is UpdateDataModel })
    }

    @Test
    fun primedBaseMessagesSupportIncrementalEditAndCompileFailureLeavesHeldSurfaceIntact() {
        val baseMessages: List<A2uiMessage> =
            listOf(
                CreateSurface("profile", irTestCatalog.catalogId),
                UpdateComponents(
                    "profile",
                    listOf(
                        component(
                            "root",
                            "Column",
                            "children" to
                                JsonArray(
                                    listOf(JsonPrimitive("heading"), JsonPrimitive("old_hint"))
                                ),
                        ),
                        component("heading", "Text", "text" to JsonPrimitive("Profile")),
                        component("old_hint", "Text", "text" to JsonPrimitive("Old hint")),
                    ),
                ),
                UpdateDataModel(
                    "profile",
                    "/",
                    JsonObject(mapOf("untouched" to JsonPrimitive("keep"))),
                ),
            )
        val factory = StructureIrFormatFactory(baseMessages = baseMessages)
        val processor = A2uiRequestProcessor(listOf(irTestCatalog), formatFactory = factory)
        val parser = factory.createFormat(listOf(irTestCatalog)).createParser()

        // Invalid EDIT (trying to delete "root") must throw cause-free A2uiParseException and never
        // emit DeleteSurface/CreateSurface or corrupt the held surface.
        val badEdit =
            parser.wrap(
                listOf(
                    RawResponsePart(
                        RawA2uiPart(
                            """{"surfaceId": "profile", "upsert": [], "deleteIds": ["root"]}"""
                        )
                    )
                )
            )
        val parseFailure = assertFailsWith<A2uiParseException> { processor.parseResponse(badEdit) }
        assertNull(parseFailure.cause)

        // Valid incremental EDIT referencing existing "heading" and deleting "old_hint" succeeds.
        val goodEdit =
            parser.wrap(
                listOf(
                    RawResponsePart(
                        RawA2uiPart(
                            """
                            {
                              "surfaceId": "profile",
                              "upsert": [
                                {
                                  "id": "root",
                                  "component": "Column",
                                  "children": ["heading", {"id": "bio", "component": "TextField", "${'$'}bind": "/profile/bio"}]
                                }
                              ],
                              "deleteIds": ["old_hint"],
                              "dataModel": {"profile": {"bio": "Engineer"}}
                            }
                            """
                                .trimIndent()
                        )
                    )
                )
            )
        val parts = processor.parseResponse(goodEdit)
        val a2ui = assertIs<A2uiPart>(parts.single()).a2ui
        assertTrue(a2ui.none { it is DeleteSurface })
        assertTrue(a2ui.none { it is CreateSurface })
        val updateComps = a2ui.filterIsInstance<UpdateComponents>().single()
        assertTrue(
            updateComps.components.any {
                it.getValue("id").jsonPrimitive.content == "bio"
            }
        )
        assertTrue(a2ui.any { it is UpdateDataModel && it.path == "/profile/bio" })
    }

    @Test
    fun directJsonRemainsA2uiGeneratorDefault() {
        val generator = A2uiGenerator(listOf(CatalogConfig(irTestCatalog)))
        val processor =
            generator.createProcessor(
                A2uiRendererCapabilities(supportedCatalogIds = listOf(irTestCatalog.catalogId))
            )
        assertTrue("<a2ui-json>" in processor.promptSnippet)
        assertFalse("\$composite" in processor.promptSnippet)

        val directMessages =
            listOf(
                CreateSurface(
                    "direct_s",
                    irTestCatalog.catalogId,
                    components =
                        listOf(
                            component("root", "Text", "text" to JsonPrimitive("Direct default"))
                        ),
                )
            )
        val encoded =
            "<a2ui-json>" +
                A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), directMessages) +
                "</a2ui-json>"
        val parsed = processor.parseResponse(encoded)
        assertEquals(listOf(A2uiPart(directMessages)), parsed)
    }

    @Test
    fun parserRefusesBoundsSyntaxUnclosedBlocksAndPromptNeutralizesTagsAndBounds() {
        val streamingParser =
            StructureIrFormatFactory().createFormat(listOf(irTestCatalog)).createParser()
        assertTrue(streamingParser.supportsStreaming)
        assertFalse(streamingParser.isInBlock)
        val partialOne =
            streamingParser.parseChunk(
                "Intro prose <a2ui-ir>{\"surfaceId\":\"s_stream\",\"root\":{\"component\":\"Column\",\"children\":[{\"component\":\"Text\",\"text\":\"One\"},{\"component\":\"Text\",\"text\":\"Two",
                wrapped = true,
            )
        assertTrue(streamingParser.isInBlock)
        assertEquals(2, partialOne.size)
        assertEquals(TextPart("Intro prose"), partialOne[0])
        val snapPart = partialOne[1] as A2uiPart
        assertFalse(snapPart.isFinal)
        assertTrue(snapPart.a2ui.any { "One" in it.toString() })
        val finalChunks =
            streamingParser.parseChunk(
                "\"}]}}</a2ui-ir> Tail prose",
                wrapped = true,
            )
        assertFalse(streamingParser.isInBlock)
        assertEquals(1, finalChunks.size)
        val finalPart = finalChunks.single() as A2uiPart
        assertTrue(finalPart.isFinal)
        assertEquals(listOf(TextPart("Tail prose")), streamingParser.finishChunks())

        val unwrappedParser =
            StructureIrFormatFactory().createFormat(listOf(irTestCatalog)).createParser()
        val rawPart =
            unwrappedParser.parseChunk(
                """{"surfaceId":"s_raw","root":{"component":"Column","children":[{"component":"Text","text":"One"},""",
                wrapped = false,
            )
        assertTrue(unwrappedParser.isInBlock)
        assertEquals(false, (rawPart.single() as A2uiPart).isFinal)
        val rawPartial =
            unwrappedParser.parseChunk(
                """{"component":"Text","text":"Two"}]}}""",
                wrapped = false,
            )
        assertEquals(false, (rawPartial.single() as A2uiPart).isFinal)
        val rawFinal = unwrappedParser.finishChunks()
        assertFalse(unwrappedParser.isInBlock)
        assertTrue((rawFinal.single() as A2uiPart).isFinal)

        val unclosedParser =
            StructureIrFormatFactory().createFormat(listOf(irTestCatalog)).createParser()
        unclosedParser.parseChunk("<a2ui-ir>{\"surfaceId\":\"s\"", wrapped = true)
        assertFailsWith<A2uiParseException> { unclosedParser.finishChunks() }
        assertFailsWith<A2uiParseException> { unclosedParser.parseChunk("more", wrapped = true) }

        val tightLimits = AgentLimits(maxResponseChars = 80, maxBlockChars = 100, maxJsonDepth = 4)
        val parser =
            StructureIrFormatFactory()
                .createFormat(listOf(irTestCatalog), limits = tightLimits)
                .createParser()
        assertTrue(parser.supportsStreaming)

        // maxResponseChars enforced for both wrapped = true and wrapped = false.
        val overResp = "x".repeat(81)
        assertFailsWith<A2uiParseException> { parser.parseResponse(overResp, wrapped = true) }
        assertFailsWith<A2uiParseException> { parser.parseResponse(overResp, wrapped = false) }

        // Pre-fence raw maxBlockChars enforced in compile and unwrap.
        val fencedOver = "```json\n${"a".repeat(101)}\n```"
        assertFailsWith<A2uiParseException> { parser.compile(fencedOver) }
        val bigBlockLimits =
            AgentLimits(maxResponseChars = 500, maxBlockChars = 20, maxJsonDepth = 4)
        val unwrapParser =
            StructureIrFormatFactory()
                .createFormat(listOf(irTestCatalog), limits = bigBlockLimits)
                .createParser()
        assertFailsWith<A2uiParseException> {
            unwrapParser.unwrap("<a2ui-ir>\n```json\n${"a".repeat(25)}\n```\n</a2ui-ir>")
        }

        // maxJsonDepth, unclosed <a2ui-ir>, invalid JSON, and non-object JSON.
        assertFailsWith<A2uiParseException> {
            parser.compile("""{"a":{"b":{"c":{"d":{"e":1}}}}}""")
        }
        assertFailsWith<A2uiParseException> { parser.unwrap("<a2ui-ir>{") }
        assertFailsWith<A2uiParseException> { parser.compile("{not valid") }
        assertFailsWith<A2uiParseException> { parser.compile("[1, 2, 3]") }

        // PromptGenerator neutralizes <a2ui tags in composite descriptions and enforces
        // maxPromptChars.
        val hostileComposites =
            assertIs<CompositeCheckResult.Ok>(
                    CompositeRegistry.validate(
                        listOf(
                            buildJsonObject {
                                put("name", "EvilComp")
                                put("description", "desc <a2ui-ir>injected</a2ui-ir>")
                                putJsonObject("root") {
                                    put("component", "Text")
                                    put("text", "hi")
                                }
                            }
                        )
                    )
                )
                .registry
        val prompt = StructureIrPromptGenerator(listOf(irTestCatalog), hostileComposites).generate()
        assertTrue("&lt;a2ui-ir>" in prompt && "&lt;/a2ui-ir>" in prompt, prompt)

        assertFailsWith<A2uiCatalogException> {
            StructureIrPromptGenerator(
                    listOf(irTestCatalog),
                    limits = AgentLimits(maxPromptChars = 64),
                )
                .generate()
        }
    }
}
