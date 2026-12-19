package dev.fediim.anysdui.agent.format.express

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ExpressFormatTest {

    private val testCatalogJson =
        Json.parseToJsonElement(
                """
                {
                  "catalogId": "urn:test:express:1.0",
                  "protocolVersion": "1.0",
                  "components": {
                    "Column": {
                      "type": "object",
                      "properties": {
                        "component": { "const": "Column" },
                        "children": { "type": "array", "items": { "type": "string" } },
                        "modifier": { "type": "array", "items": { "type": "object" } }
                      },
                      "required": ["component", "children"]
                    },
                    "Text": {
                      "type": "object",
                      "properties": {
                        "component": { "const": "Text" },
                        "text": {},
                        "variant": { "type": "string", "enum": ["body", "caption"] }
                      },
                      "required": ["component", "text"]
                    },
                    "Button": {
                      "type": "object",
                      "properties": {
                        "component": { "const": "Button" },
                        "child": { "type": "string" },
                        "action": { "type": "object" }
                      },
                      "required": ["component", "child", "action"]
                    }
                  }
                }
                """
                    .trimIndent()
            )
            .jsonObject

    private val testCatalog = RcCatalog.fromJson(testCatalogJson)
    private val validator = CatalogValidator.fromJsonObject(testCatalogJson)

    @Test
    fun `compiles compact Express DSL into STRICT-valid A2UI 1_0 messages and round-trips via decompile`() {
        val format = ExpressFormatFactory().createFormat(listOf(testCatalog))
        val prompt = format.promptGenerator.generate()
        assertTrue("<a2ui-express>" in prompt)
        assertTrue("Column" in prompt && "Text" in prompt && "Button" in prompt)

        val parser = format.createParser()
        val dsl =
            """
            @surface demo
            $/user/name = "Ada"
            $/count = 3
            root = Column(children=[head, btn], modifier=[{type: "padding", all: 16}])
            head = Text($/user/name, variant=body)
            btn = Button(child=btn_lbl, action=@event(save_profile, source="header"))
            btn_lbl = Text("Save")
            """
                .trimIndent()

        val wrapped =
            parser.wrap(
                listOf(
                    RawResponsePart(TextPart("Here is your layout:")),
                    RawResponsePart(RawA2uiPart(dsl)),
                )
            )
        assertTrue(parser.hasFormatContent(wrapped, complete = true))
        val parts = parser.parseResponse(wrapped, wrapped = true)
        assertEquals(2, parts.size)
        assertIs<TextPart>(parts[0])
        val a2uiPart = assertIs<A2uiPart>(parts[1])
        val messages = a2uiPart.a2ui

        val create = assertIs<CreateSurface>(messages[0])
        assertEquals("demo", create.surfaceId)
        assertEquals("urn:test:express:1.0", create.catalogId)

        val update = assertIs<UpdateComponents>(messages[1])
        assertEquals(4, update.components.size)
        assertEquals(
            listOf("head", "btn"),
            update.components[0].getValue("children").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            "/user/name",
            update.components[1]
                .getValue("text")
                .jsonObject
                .getValue("@path")
                .jsonPrimitive
                .content,
        )
        assertEquals(
            "save_profile",
            update.components[2]
                .getValue("action")
                .jsonObject
                .getValue("event")
                .jsonObject
                .getValue("name")
                .jsonPrimitive
                .content,
        )

        val validation = validator.validateTree(update.components, "demo", ValidationMode.STRICT)
        assertTrue(validation.errors.isEmpty(), "Expected STRICT valid, got ${validation.errors}")

        val data1 = assertIs<UpdateDataModel>(messages[2])
        assertEquals("/user/name", data1.path)
        assertEquals(JsonPrimitive("Ada"), data1.value)
        val data2 = assertIs<UpdateDataModel>(messages[3])
        assertEquals("/count", data2.path)
        assertEquals(JsonPrimitive(3), data2.value)

        // Round-trip: decompile -> compile must reproduce identical A2UI messages.
        val decompiled = parser.decompile(messages)
        val recompiled = parser.compile(decompiled)
        assertEquals(messages, recompiled)
    }

    @Test
    fun `ExpressParser automatically falls back to Flat-JSON when block starts with JSON`() {
        val parser = ExpressFormatFactory().createFormat(listOf(testCatalog)).createParser()
        val flatJson =
            """
            [
              {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:test:express:1.0"}},
              {"version":"1.0","updateComponents":{"surfaceId":"s1","components":[{"id":"root","component":"Text","text":"Fallback OK"}]}}
            ]
            """
                .trimIndent()
        val messages = parser.compile(flatJson)
        assertEquals(2, messages.size)
        val update = assertIs<UpdateComponents>(messages[1])
        assertEquals(
            "Fallback OK",
            update.components.single().getValue("text").jsonPrimitive.content,
        )
    }

    @Test
    fun `ExpressParser rejects malformed syntax, unknown components, duplicates, unclosed blocks, and limits`() {
        val limits =
            AgentLimits(
                maxResponseChars = 200,
                maxBlockChars = 150,
                maxComponentsPerSurface = 2,
                maxJsonDepth = 3,
            )
        val parser =
            ExpressFormatFactory().createFormat(listOf(testCatalog), limits = limits).createParser()

        // Unclosed <a2ui-express> block
        assertFalse(parser.hasFormatContent("<a2ui-express>\nroot = Text(\"Hi\")", complete = true))
        val unclosed =
            assertFailsWith<A2uiParseException> {
                parser.parseResponse("<a2ui-express>\nroot = Text(\"Hi\")", wrapped = true)
            }
        assertNull(unclosed.cause)

        // maxResponseChars breach
        assertFailsWith<A2uiParseException> {
            parser.parseResponse("x".repeat(201), wrapped = false)
        }
        assertFailsWith<A2uiParseException> {
            parser.unwrap("x".repeat(201))
        }

        // maxBlockChars breach
        assertFailsWith<A2uiParseException> {
            parser.compile("root = Text(\"${"a".repeat(150)}\")")
        }

        // Unknown component
        val unknown =
            assertFailsWith<A2uiParseException> {
                parser.compile("root = NonExistent(text=\"Hi\")")
            }
        assertTrue("NonExistent" in unknown.message.orEmpty())
        assertNull(unknown.cause)

        // Duplicate id
        assertFailsWith<A2uiParseException> {
            parser.compile("root = Text(\"A\")\nroot = Text(\"B\")")
        }

        // maxComponentsPerSurface breach
        assertFailsWith<A2uiParseException> {
            parser.compile("a = Text(\"1\")\nb = Text(\"2\")\nc = Text(\"3\")")
        }

        // maxJsonDepth breach (nested arrays deeper than 3)
        assertFailsWith<A2uiParseException> {
            parser.compile("$/nested = [[[[1]]]]")
        }

        // Malformed syntax (missing parens / unclosed string / invalid JSON pointer / bad \u)
        assertFailsWith<A2uiParseException> { parser.compile("root = Text") }
        assertFailsWith<A2uiParseException> { parser.compile("root = Text(\"unclosed)") }
        assertFailsWith<A2uiParseException> { parser.compile("\$/bad~2ptr = 1") }
        assertFailsWith<A2uiParseException> { parser.compile("root = Text(\"bad\\u12GZ\")") }
    }

    @Test
    fun `ExpressParser enforces maxMessagesPerResponse, event depth, close-tag inside strings, escapes, directives, and edge round-trips`() {
        val msgLimited =
            ExpressFormatFactory()
                .createFormat(
                    listOf(testCatalog),
                    limits = AgentLimits(maxMessagesPerResponse = 3, maxJsonDepth = 3),
                )
                .createParser()

        // Single block exceeding maxMessagesPerResponse (CreateSurface + UpdateComponents + 2 data
        // = 4 > 3)
        assertFailsWith<A2uiParseException> {
            msgLimited.compile("root = Text(\"ok\")\n$/a = 1\n$/b = 2")
        }

        // Multi-block parseResponse accumulating across blocks (2 + 2 = 4 > 3)
        val twoBlocks =
            "<a2ui-express>\nroot = Text(\"A\")\n</a2ui-express>\n<a2ui-express>\nroot = Text(\"B\")\n</a2ui-express>"
        assertFailsWith<A2uiParseException> { msgLimited.parseResponse(twoBlocks, wrapped = true) }

        // Nested @event exceeding maxJsonDepth = 3 (outer event=3 + inner event=3 -> 6 > 3)
        assertFailsWith<A2uiParseException> {
            msgLimited.compile("$/ev = @event(outer, nested=@event(inner, k=1))")
        }
        // Bare @event inside 2 arrays exceeds maxJsonDepth = 3 (2 + 2 = 4 > 3)
        assertFailsWith<A2uiParseException> {
            msgLimited.compile("$/ev = [[@event(go)]]")
        }

        val parser = ExpressFormatFactory().createFormat(listOf(testCatalog)).createParser()

        // Close tag inside string literal must NOT truncate block; escapes (\b, \f, \u2022) decode
        // cleanly
        val withTagAndEscapes =
            """<a2ui-express>
@catalog urn:custom:cat:1.0
@surface_root = Text(
  text="bullet \u2022 \b\f </a2ui-express> ok"
)
$/sci = 1.0E-5
</a2ui-express>"""
        assertTrue(parser.hasFormatContent(withTagAndEscapes, complete = true))
        val parsedParts = parser.parseResponse(withTagAndEscapes, wrapped = true)
        val compiled = assertIs<A2uiPart>(parsedParts.single()).a2ui
        val create = assertIs<CreateSurface>(compiled[0])
        assertEquals("urn:custom:cat:1.0", create.catalogId)
        val textComp = assertIs<UpdateComponents>(compiled[1]).components.single()
        assertEquals("@surface_root", textComp.getValue("id").jsonPrimitive.content)
        assertEquals(
            "bullet \u2022 \b\u000C </a2ui-express> ok",
            textComp.getValue("text").jsonPrimitive.content,
        )
        val sciData = assertIs<UpdateDataModel>(compiled[2])
        assertEquals(1.0e-5, sciData.value.jsonPrimitive.content.toDouble())

        // Round-trip: escapes, scientific notation, pointer with spaces, non-ident event context
        // key
        val edgeMessages =
            listOf(
                CreateSurface(surfaceId = "edge", catalogId = "urn:test:express:1.0"),
                UpdateComponents(
                    surfaceId = "edge",
                    components =
                        listOf(
                            Json.parseToJsonElement(
                                    """{"id":"t1","component":"Text","text":{"@path":"/user name/first"}}"""
                                )
                                .jsonObject,
                            Json.parseToJsonElement(
                                    """{"id":"b1","component":"Button","child":"t1","action":{"event":{"name":"go","context":{"bad key":1}}}}"""
                                )
                                .jsonObject,
                            Json.parseToJsonElement(
                                    """{"id":"t2","component":"Text","text":"ctrl:\b\f\u0007\u2022"}"""
                                )
                                .jsonObject,
                        ),
                ),
                UpdateDataModel(surfaceId = "edge", path = "/rate", value = JsonPrimitive(1.0e-5)),
            )
        val decompiled = parser.decompile(edgeMessages)
        assertEquals(edgeMessages, parser.compile(decompiled))

        // ExpressPromptGenerator with examples, empty catalogs refusal, and maxPromptChars refusal
        val withExamples =
            ExpressFormatFactory()
                .createFormat(listOf(testCatalog), examples = listOf(edgeMessages))
                .promptGenerator
                .generate()
        assertTrue("### Examples" in withExamples)
        assertFailsWith<dev.fediim.anysdui.agent.catalog.A2uiCatalogException> {
            ExpressPromptGenerator(emptyList())
        }
        assertFailsWith<dev.fediim.anysdui.agent.catalog.A2uiCatalogException> {
            ExpressPromptGenerator(listOf(testCatalog), limits = AgentLimits(maxPromptChars = 32))
                .generate()
        }
    }
}
