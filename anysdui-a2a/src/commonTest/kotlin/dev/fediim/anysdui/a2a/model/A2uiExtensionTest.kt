package dev.fediim.anysdui.a2a.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * The renderer-relevant cases of upstream `conformance/extensions/a2a/a2a_integration.yaml` (A2UI
 * c2d8426).
 */
class A2uiExtensionTest {

    private fun uri(version: String) = "https://a2ui.org/a2a-extension/a2ui/v$version"

    @Test
    fun uriIsBuiltAndParsed() {
        assertEquals(uri("0.8"), a2uiExtensionUri("0.8"))
        assertEquals(uri("1.0"), a2uiExtensionUri("1.0"))
        assertEquals("1.0", a2uiExtensionVersion(uri("1.0")))
        assertNull(a2uiExtensionVersion("https://example.com/extensions/geolocation/v1"))
        assertNull(a2uiExtensionVersion("https://a2ui.org/a2a-extension/a2ui/v"))
    }

    @Test
    fun selectsTheNewestSharedVersion() {
        // test_select_newest
        val requested = listOf("0.1.0", "1.2.0", "0.8.0", "1.10.0").map(::uri)
        val advertised = listOf("0.1.0", "1.2.0", "1.10.0", "2.0.0").map(::uri)
        assertEquals(uri("1.10.0"), selectNewestA2uiExtension(requested, advertised))
    }

    @Test
    fun activationNeedsAVersionBothSidesShare() {
        // test_try_activate_success, test_try_activate_not_requested,
        // test_try_activate_extension_failure
        assertEquals(uri("0.8"), selectNewestA2uiExtension(listOf(uri("0.8")), listOf(uri("0.8"))))
        assertNull(selectNewestA2uiExtension(emptyList(), listOf(uri("0.8"))))
        assertNull(selectNewestA2uiExtension(listOf("other"), listOf("other", uri("0.8"))))
        assertNull(
            selectNewestA2uiExtension(listOf(uri("1.x")), listOf(uri("1.x"))),
            "a non-numeric version is skipped",
        )
    }

    @Test
    fun agentExtensionParamsAreTheFlatVersionObject() {
        // test_get_extension_minimal / _with_inline / _with_catalogs: the A2UI extension spec says
        // params corresponds to the "1.0" object, so the fields sit directly under params.
        assertNull(a2uiAgentExtension().params)
        assertEquals(uri("1.0"), a2uiAgentExtension().uri)
        assertEquals(
            A2aJson.parseToJsonElement("""{"acceptsInlineCatalogs": true}""").jsonObject,
            a2uiAgentExtension(acceptsInlineCatalogs = true).params,
        )
        assertEquals(
            A2aJson.parseToJsonElement("""{"supportedCatalogIds": ["a", "b", "c"]}""").jsonObject,
            a2uiAgentExtension(supportedCatalogIds = listOf("a", "b", "c")).params,
        )
    }

    @Test
    fun agentParamsAreReadWrappedFlatOrAbsent() {
        val wrapped =
            AgentExtension(
                uri("1.0"),
                params =
                    A2aJson.parseToJsonElement(
                            """{"1.0": {"supportedCatalogIds": ["a"], "acceptsInlineCatalogs": true}}"""
                        )
                        .jsonObject,
            )
        assertEquals(A2uiAgentParams(listOf("a"), true), a2uiAgentParams(wrapped))
        assertEquals(
            A2uiAgentParams(listOf("a"), true),
            a2uiAgentParams(a2uiAgentExtension(listOf("a"), acceptsInlineCatalogs = true)),
        )
        val flat =
            AgentExtension(
                uri("1.0"),
                params = buildJsonObject { put("acceptsInlineCatalogs", true) },
            )
        assertEquals(A2uiAgentParams(emptyList(), true), a2uiAgentParams(flat))
        assertEquals(A2uiAgentParams(), a2uiAgentParams(AgentExtension(uri("1.0"))))
        assertNull(a2uiAgentParams(AgentExtension("https://example.com/ext/v1")))
    }

    @Test
    fun rendererCapabilitiesAndDataModelUseTheBareVersionKeys() {
        assertEquals(
            A2aJson.parseToJsonElement("""{"1.0": {"supportedCatalogIds": ["urn:a"]}}"""),
            a2uiRendererCapabilities(listOf("urn:a")),
        )
        val inline = buildJsonObject { put("catalogId", "urn:inline") }
        assertEquals(
            A2aJson.parseToJsonElement(
                """{"1.0": {"supportedCatalogIds": ["urn:a"], "inlineCatalogs": [{"catalogId": "urn:inline"}]}}"""
            ),
            a2uiRendererCapabilities(listOf("urn:a"), listOf(inline)),
        )
        assertEquals(
            A2aJson.parseToJsonElement(
                """{"version": "1.0", "surfaces": {"s1": {"name": "Ada"}}}"""
            ),
            a2uiRendererDataModel(mapOf("s1" to buildJsonObject { put("name", "Ada") })),
        )
        assertEquals("a2uiRendererCapabilities", A2UI_RENDERER_CAPABILITIES_KEY)
        assertEquals("a2uiRendererDataModel", A2UI_RENDERER_DATA_MODEL_KEY)
        assertEquals(JsonObject(emptyMap()), a2uiRendererDataModel(emptyMap())["surfaces"])
    }

    @Test
    fun aPrefixedVersionKeyIsNotReadAsParams() {
        // #1567: only the bare "1.0" wraps the params; a "v1.0" key reads as flat params with no
        // ids.
        val extension =
            AgentExtension(
                uri("1.0"),
                params =
                    A2aJson.parseToJsonElement("""{"v1.0": {"supportedCatalogIds": ["x"]}}""")
                        .jsonObject,
            )
        assertEquals(A2uiAgentParams(), a2uiAgentParams(extension))
        assertEquals("1.0", A2UI_VERSION)
        assertEquals("https://a2ui.org/a2a-extension/a2ui/v1.0", a2uiExtensionUri(A2UI_VERSION))
    }
}
