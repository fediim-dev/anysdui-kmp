package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.A2UI_RENDERER_CAPABILITIES_KEY
import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.MessageV03
import dev.fediim.anysdui.a2a.model.MessageV10
import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.RoleV03
import dev.fediim.anysdui.a2a.model.RoleV10
import dev.fediim.anysdui.a2a.model.a2uiRendererCapabilities
import dev.fediim.anysdui.a2a.model.decodeA2uiPayload
import dev.fediim.anysdui.a2a.model.isA2uiPart
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.protocol.A2uiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal const val CATALOG_ID = "a2a/catalog"

internal val testCatalog =
    InMemoryCatalogProvider(
            Json.parseToJsonElement(
                """
        {"catalogId": "a2a/catalog", "protocolVersion": "1.0", "components": {
          "Text": {"type": "object", "properties": {"component": {"const": "Text"}, "text": {"type": "string"}},
            "required": ["component", "text"]}
        }}
        """
            ) as JsonObject
        )
        .load()

/** Prose, one block of two messages, prose. */
internal const val RESPONSE =
    "Here you go.\n<a2ui-json>\n" +
        """[{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"a2a/catalog","components":""" +
        """[{"id":"root","component":"Text","text":"Hello"}]}},""" +
        """{"version":"1.0","updateDataModel":{"surfaceId":"s1","path":"/name","value":"Ada"}}]""" +
        "\n</a2ui-json>\nDone."

/**
 * A2A 0.3 and 1.0: what the SDK returns survives the wire model of `anysdui-a2a` and reads back as
 * sent.
 */
class A2aRoundTripTest {
    private val generator = A2uiGenerator(listOf(CatalogConfig(testCatalog)))

    /** A renderer's message as the client side builds it, through the wire. */
    private fun request(ids: List<String>): MessageV10 {
        val sent =
            MessageV10(
                messageId = "m1",
                role = RoleV10.ROLE_USER,
                parts = emptyList(),
                metadata =
                    JsonObject(
                        mapOf(A2UI_RENDERER_CAPABILITIES_KEY to a2uiRendererCapabilities(ids))
                    ),
            )
        return A2aJson.decodeFromString(
            MessageV10.serializer(),
            A2aJson.encodeToString(MessageV10.serializer(), sent),
        )
    }

    private fun decoded(data: kotlinx.serialization.json.JsonElement): List<A2uiMessage> =
        decodeA2uiPayload(data).map { it.getOrThrow() }

    @Test
    fun capabilitiesFromAMessageOpenASession() {
        val capabilities =
            rendererCapabilitiesFromA2aMetadata(
                request(listOf("other/catalog", CATALOG_ID)).metadata
            )
        assertEquals(listOf("other/catalog", CATALOG_ID), capabilities.supportedCatalogIds)
        assertEquals(
            listOf(CATALOG_ID),
            generator.createProcessor(capabilities).activeCatalogs.map { it.catalogId },
        )
    }

    @Test
    fun aResponseSurvivesTheWireOfVersion10() {
        val session = sessionForA2a(generator, request(listOf(CATALOG_ID)))
        val expected =
            generator
                .createProcessor(
                    rendererCapabilitiesFromA2aMetadata(request(listOf(CATALOG_ID)).metadata)
                )
                .parseResponse(RESPONSE)
                .filterIsInstance<A2uiPart>()
                .single()
                .a2ui
        assertEquals(2, expected.size)

        val reply = replyOverA2a(session, RESPONSE, "m2")
        val received =
            A2aJson.decodeFromString(
                MessageV10.serializer(),
                A2aJson.encodeToString(MessageV10.serializer(), reply),
            )
        assertEquals(RoleV10.ROLE_AGENT, received.role)
        assertEquals(listOf(false, true, false), received.parts.map { it.isA2uiPart() })
        assertEquals("Here you go.", received.parts[0].text)
        assertEquals("Done.", received.parts[2].text)
        assertEquals(expected, decoded(received.parts[1].data!!))
    }

    @Test
    fun aResponseSurvivesTheWireOfVersion03() {
        val parts = sessionForA2a(generator, request(listOf(CATALOG_ID))).parseResponse(RESPONSE)
        val expected = parts.filterIsInstance<A2uiPart>().single().a2ui
        val reply =
            MessageV03(messageId = "m2", role = RoleV03.AGENT, parts = parts.toA2aPartsV03())
        val received =
            A2aJson.decodeFromString(
                MessageV03.serializer(),
                A2aJson.encodeToString(MessageV03.serializer(), reply),
            )
        // One data part per message in 0.3.
        assertEquals(listOf(false, true, true, false), received.parts.map { it.isA2uiPart() })
        assertEquals("Here you go.", (received.parts[0] as PartV03.Text).text)
        assertEquals("Done.", (received.parts[3] as PartV03.Text).text)
        assertEquals(
            expected,
            received.parts.filterIsInstance<PartV03.Data>().flatMap { decoded(it.data) },
        )
    }

    @Test
    fun aMessageWithoutCapabilitiesOpensNoSession() {
        val plain = MessageV10(messageId = "m1", role = RoleV10.ROLE_USER, parts = emptyList())
        assertFailsWith<A2uiCatalogException> { sessionForA2a(generator, plain) }
        // Capabilities that name no registered catalog are refused too: nothing to render with.
        assertFailsWith<A2uiCatalogException> {
            sessionForA2a(generator, request(listOf("other/catalog")))
        }
    }
}
