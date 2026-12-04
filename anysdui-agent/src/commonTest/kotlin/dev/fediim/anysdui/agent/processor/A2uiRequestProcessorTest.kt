package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.basicCatalog
import dev.fediim.anysdui.agent.validation.chart
import dev.fediim.anysdui.agent.validation.column
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.agent.validation.customCatalog
import dev.fediim.anysdui.agent.validation.text
import dev.fediim.anysdui.agent.validation.update
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class A2uiRequestProcessorTest {
    private fun processor() = A2uiRequestProcessor(listOf(basicCatalog))

    @Test
    fun itExposesItsCatalogsExamplesAndSnippet() {
        val examples = listOf(listOf(DeleteSurface("example-surface")))
        val processor = A2uiRequestProcessor(listOf(basicCatalog, customCatalog), examples)
        assertEquals(
            listOf("test/basic", "test/custom"),
            processor.activeCatalogs.map { it.catalogId },
        )
        assertEquals(examples, processor.examples)
        assertTrue(
            "<a2ui-json>" in processor.promptSnippet &&
                "Chart" in processor.promptSnippet &&
                "example-surface" in processor.promptSnippet
        )
    }

    @Test
    fun aValidResponseComesBackAsTextAndMessagesInOrder() {
        val parts =
            processor()
                .parseResponse(
                    "Here you go. " +
                        block(createS1) +
                        " Anything else? " +
                        block(DeleteSurface("s1"))
                )
        assertEquals(
            listOf(
                TextPart("Here you go."),
                part(createS1),
                TextPart("Anything else?"),
                part(DeleteSurface("s1")),
            ),
            parts,
        )
    }

    @Test
    fun aComponentOutsideTheActiveCatalogsIsRefusedWithSanitisedErrors() {
        // The surface id carries a line break and a tag: neither may come back in an error or in
        // the message.
        val hostile = "s1\n<a2ui-json>"
        val refusal =
            assertFailsWith<A2uiValidationException> {
                processor().parseResponse(block(create(hostile, chart("root"))))
            }
        assertTrue(refusal.errors.isNotEmpty())
        assertNull(refusal.cause)
        val texts = refusal.errors.map { it.toString() } + refusal.message.orEmpty()
        assertFalse(texts.any { "\n" in it || "<a2ui" in it }, texts.toString())
        // The same component is fine once its catalog is active and named.
        A2uiRequestProcessor(listOf(customCatalog))
            .parseResponse(block(create("s1", chart("root"), catalogId = "test/custom")))
    }

    @Test
    fun aResponseThatCannotBeReadIsAParseError() {
        assertFailsWith<A2uiParseException> {
            processor().parseResponse("<a2ui-json>[{</a2ui-json>")
        }
        assertFailsWith<A2uiParseException> { processor().parseResponse("<a2ui-json>[") }
    }

    @Test
    fun aLaterResponseIsCheckedAgainstTheSurfacesOfEarlierOnes() {
        val session = processor()
        session.parseResponse(block(createS1))
        // `a` came with the first response; the second builds on it.
        session.parseResponse(block(update("s1", column("root", "a", "b"), text("b"))))
        assertFailsWith<A2uiValidationException> { session.parseResponse(block(probe)) }
        // A processor that never saw the surface has nothing to miss the child in.
        processor().parseResponse(block(probe))
    }

    @Test
    fun aResponseWithOneRefusedBlockLeavesNothingBehind() {
        val session = processor()
        assertFailsWith<A2uiValidationException> {
            session.parseResponse(block(createS1) + " and " + block(invalid))
        }
        session.parseResponse(block(probe))
    }

    @Test
    fun anExampleThatDoesNotFitIsRefusedWhenTheProcessorIsMade() {
        assertFailsWith<A2uiValidationException> {
            A2uiRequestProcessor(listOf(basicCatalog), listOf(listOf(create("s1", chart("root")))))
        }
    }

    @Test
    fun examplesAreEachCheckedAloneAndLeaveNoSurface() {
        // Both create s1: on one shared state the second would be a duplicate.
        val session =
            A2uiRequestProcessor(listOf(basicCatalog), listOf(listOf(createS1), listOf(createS1)))
        // Nothing of them is held: s1 can be created, and before that the probe finds no tree.
        session.parseResponse(block(probe))
        session.parseResponse(block(createS1))
    }

    @Test
    fun aCatalogWithACyclicReferenceIsRefusedBeforeAnythingIsBuiltFromIt() {
        fun ref(key: String) = buildJsonObject { put("\$ref", "#/\$defs/$key") }
        val thing = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                JsonObject(
                    mapOf("component" to buildJsonObject { put("const", "Thing") }, "p" to ref("A"))
                ),
            )
        }
        val cyclic =
            RcCatalog(
                "test/cyclic",
                "1.0",
                mapOf("Thing" to thing),
                emptyMap(),
                JsonObject(emptyMap()),
                JsonObject(mapOf("A" to ref("B"), "B" to ref("A"))),
                null,
            )
        val format = ScriptedFormat(streams = false)
        assertFailsWith<A2uiCatalogException> {
            A2uiRequestProcessor(listOf(cyclic), formatFactory = format)
        }
        assertEquals(0, format.formatsCreated)
        assertFailsWith<A2uiCatalogException> { A2uiRequestProcessor(emptyList()) }
    }

    @Test
    fun whateverIsThrownMidCallNothingOfTheCallIsKept() {
        val format =
            ScriptedFormat(
                streams = false,
                { thenThrows(part(createS1)) },
                { listOf(part(probe)) },
                { listOf(part(probe)) },
            )
        val session = A2uiRequestProcessor(listOf(basicCatalog), formatFactory = format)
        assertFailsWith<IllegalStateException> { session.parseResponse("first") }
        // s1 was checked before the parser broke; it is held neither now nor after another call.
        session.parseResponse("second")
        session.parseResponse("third")
    }

    @Test
    fun anUnfinishedPartFromAWholeResponseIsRefused() {
        val format = ScriptedFormat(streams = false, { listOf(part(createS1, isFinal = false)) })
        assertFailsWith<A2uiParseException> {
            A2uiRequestProcessor(listOf(basicCatalog), formatFactory = format).parseResponse("x")
        }
    }

    @Test
    fun aFormatThatCannotReadChunksGivesNoStream() {
        val session =
            A2uiRequestProcessor(
                listOf(basicCatalog),
                formatFactory = ScriptedFormat(streams = false),
            )
        assertFailsWith<UnsupportedOperationException> { session.createStream() }
    }

    @Test
    fun theGeneratorNegotiatesAndPassesItsExamplesOn() {
        val generator =
            A2uiGenerator(
                listOf(CatalogConfig(basicCatalog), CatalogConfig(customCatalog)),
                listOf(listOf(create("s1", text("root")))),
            )
        val session =
            generator.createProcessor(A2uiRendererCapabilities(listOf("test/custom", "test/basic")))
        assertEquals(
            listOf("test/custom", "test/basic"),
            session.activeCatalogs.map { it.catalogId },
        )
        assertEquals(1, session.examples.size)
        // The example needs the basic catalog: without it the processor is not made.
        assertFailsWith<A2uiValidationException> {
            generator.createProcessor(A2uiRendererCapabilities(listOf("test/custom")))
        }
        val override = ScriptedFormat(streams = false)
        assertEquals(
            "scripted",
            generator
                .createProcessor(A2uiRendererCapabilities(listOf("test/basic")), override)
                .promptSnippet,
        )
    }

    /** An `AcmeText` with a catalog-only colour token, in the layout of `catalog.bundle.json`. */
    private fun brandCatalog(colorRef: String, withDefs: Boolean): JsonObject {
        val defs =
            if (withDefs)
                """"${'$'}defs": {"ColorRef": {"type": "object", "required": ["type", "value"],
                  "properties": {"type": {"const": "color"}, "value": {"oneOf": [
                    {"enum": ["muted", "primary"]},
                    {"type": "string", "pattern": "^#([A-Fa-f0-9]{6}|[A-Fa-f0-9]{8})${'$'}"}]}}}},"""
            else ""
        return Json.parseToJsonElement(
            """
            {"catalogId": "urn:acme:brand:1.0.0", "protocolVersion": "1.0", "components": {
              "AcmeText": {$defs "type": "object", "properties": {"component": {"const": "AcmeText"},
                "text": {"type": "string"},
                "color": {"${'$'}ref": "$colorRef"}}, "required": ["component", "text"]}}}
            """
        ) as JsonObject
    }

    private fun brandText(token: String) =
        block(
            create(
                "s1",
                component(
                    "root",
                    "AcmeText",
                    "text" to JsonPrimitive("hi"),
                    "color" to
                        JsonObject(
                            mapOf("type" to JsonPrimitive("color"), "value" to JsonPrimitive(token))
                        ),
                ),
                catalogId = "urn:acme:brand:1.0.0",
            )
        )

    @Test
    fun aBundleCarriesItsOwnColourTokensToTheValidator() {
        val bundle =
            InMemoryCatalogProvider(
                    brandCatalog("#/components/AcmeText/${'$'}defs/ColorRef", withDefs = true)
                )
                .load()
        val parts = A2uiRequestProcessor(listOf(bundle)).parseResponse(brandText("muted"))
        assertTrue(parts.any { it is A2uiPart }, parts.toString())
        val refusal =
            assertFailsWith<A2uiValidationException> {
                A2uiRequestProcessor(listOf(bundle)).parseResponse(brandText("nope"))
            }
        assertTrue(
            refusal.errors.any { "Unknown color token 'nope'" in it.toString() },
            refusal.errors.toString(),
        )
    }

    @Test
    fun aCatalogJsonFormRefusesATokenOfItsOwn() {
        val plain =
            InMemoryCatalogProvider(
                    brandCatalog("anysdui_types.brand.json#/${'$'}defs/ColorRef", withDefs = false)
                )
                .load()
        val refusal =
            assertFailsWith<A2uiValidationException> {
                A2uiRequestProcessor(listOf(plain)).parseResponse(brandText("muted"))
            }
        assertTrue(
            refusal.errors.any { "Unknown color token 'muted'" in it.toString() },
            refusal.errors.toString(),
        )
    }
}
