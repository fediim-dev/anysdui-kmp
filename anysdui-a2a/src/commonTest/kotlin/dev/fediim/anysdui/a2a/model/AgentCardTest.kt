package dev.fediim.anysdui.a2a.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class AgentCardTest {

    @Test
    fun spikeCardV03DecodesAndRoundTrips() {
        val card = A2aJson.decodeFromString(AgentCardV03.serializer(), SPIKE_CARD_V03)
        assertEquals("http://localhost:10002/", card.url)
        assertEquals("JSONRPC", card.preferredTransport)
        assertEquals("0.3.0", card.protocolVersion)
        assertEquals(true, card.capabilities.streaming)

        val reencoded = A2aJson.encodeToJsonElement(AgentCardV03.serializer(), card)
        assertEquals(
            A2aJson.parseToJsonElement(SPIKE_CARD_V03),
            reencoded,
            "every field of the recorded card is modelled",
        )
    }

    @Test
    fun spikeCardFlatA2uiParamsAreRead() {
        val card = A2aJson.decodeFromString(AgentCardV03.serializer(), SPIKE_CARD_V03)
        val extension = card.capabilities.extensions.orEmpty().single()
        assertEquals("1.0", a2uiExtensionVersion(extension.uri))
        val params = assertNotNull(a2uiAgentParams(extension))
        assertEquals(
            listOf("https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"),
            params.supportedCatalogIds,
        )
        assertEquals(false, params.acceptsInlineCatalogs)
    }

    @Test
    fun specSampleCardV10Decodes() {
        val card = A2aJson.decodeFromString(AgentCardV10.serializer(), SPEC_CARD_V10)
        assertEquals(
            listOf("JSONRPC", "GRPC", "HTTP+JSON"),
            card.supportedInterfaces.map { it.protocolBinding },
        )
        assertEquals(
            "https://georoute-agent.example.com/a2a/v1",
            card.supportedInterfaces.first().url,
        )
        assertEquals(true, card.capabilities.extendedAgentCard)
        val google = assertNotNull(card.securitySchemes?.get("google"))
        assertEquals(
            "https://accounts.google.com/.well-known/openid-configuration",
            google.openIdConnectSecurityScheme?.openIdConnectUrl,
        )
        // The sample's `security` is not the proto's `securityRequirements`, so it is an ignored
        // unknown key.
        assertNull(card.securityRequirements)
        assertEquals(2, card.skills.size)
        assertEquals(1, card.signatures?.size)
        assertEquals(
            JsonObject(A2aJson.parseToJsonElement(SPEC_CARD_V10).jsonObject - "security"),
            A2aJson.encodeToJsonElement(AgentCardV10.serializer(), card),
            "every other field of the sample survives a round trip",
        )
    }

    @Test
    fun securityRequirementsV10UseTheStringListWrapper() {
        val json = """{"schemes": {"google": {"list": ["openid", "email"]}}}"""
        val requirement = A2aJson.decodeFromString(SecurityRequirementV10.serializer(), json)
        assertEquals(listOf("openid", "email"), requirement.schemes.getValue("google").list)
    }

    @Test
    fun securitySchemesV03DecodeByTypeAndKeepIt() {
        val json =
            """{
            "key": {"type": "apiKey", "name": "X-Key", "in": "header"},
            "bearer": {"type": "http", "scheme": "bearer", "bearerFormat": "JWT"},
            "oauth": {"type": "oauth2", "flows": {"clientCredentials": {"tokenUrl": "https://t.example/token", "scopes": {"read": "Read"}}}},
            "oidc": {"type": "openIdConnect", "openIdConnectUrl": "https://o.example/.well-known/openid-configuration"},
            "mtls": {"type": "mutualTLS"}
        }"""
        val schemes =
            A2aJson.decodeFromString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.serializer<String>(),
                    SecuritySchemeV03.serializer(),
                ),
                json,
            )
        assertEquals("header", assertIs<SecuritySchemeV03.ApiKey>(schemes["key"]).location)
        assertEquals("JWT", assertIs<SecuritySchemeV03.Http>(schemes["bearer"]).bearerFormat)
        assertEquals(
            "https://t.example/token",
            assertIs<SecuritySchemeV03.OAuth2>(schemes["oauth"]).flows.clientCredentials?.tokenUrl,
        )
        assertIs<SecuritySchemeV03.OpenIdConnect>(schemes["oidc"])
        assertIs<SecuritySchemeV03.MutualTls>(schemes["mtls"])

        val encoded =
            A2aJson.encodeToJsonElement(SecuritySchemeV03.serializer(), schemes.getValue("key"))
                .jsonObject
        assertEquals(
            A2aJson.parseToJsonElement("""{"name": "X-Key", "in": "header", "type": "apiKey"}"""),
            encoded,
        )
    }
}
