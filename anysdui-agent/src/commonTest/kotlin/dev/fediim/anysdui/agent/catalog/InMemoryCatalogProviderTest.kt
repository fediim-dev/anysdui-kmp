package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.catalogDocument
import dev.fediim.anysdui.agent.localRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

class InMemoryCatalogProviderTest {
    private fun assertRefused(provider: InMemoryCatalogProvider): A2uiCatalogException =
        assertFailsWith<A2uiCatalogException> { provider.load() }

    @Test
    fun loadsWhatTheDocumentDeclares() {
        val catalog = InMemoryCatalogProvider(catalogDocument()).load()
        assertEquals("test/catalog", catalog.catalogId)
        assertEquals("1.0", catalog.protocolVersion)
        assertEquals(setOf("Text"), catalog.components.keys)
    }

    @Test
    fun suppliesWhatTheDocumentOmits() {
        val catalog =
            InMemoryCatalogProvider(
                    catalogDocument(catalogId = null, protocolVersion = null),
                    "1.0",
                    "given/id",
                )
                .load()
        assertEquals("given/id", catalog.catalogId)
        assertEquals("1.0", catalog.protocolVersion.removePrefix("v"))
    }

    @Test
    fun acceptsAStatedIdThatAgreesAndRefusesOneThatDoesNot() {
        InMemoryCatalogProvider(catalogDocument(), catalogId = "test/catalog").load()
        assertRefused(InMemoryCatalogProvider(catalogDocument(), catalogId = "other/catalog"))
    }

    @Test
    fun comparesVersionsWithoutTheLeadingV() {
        InMemoryCatalogProvider(catalogDocument(), protocolVersion = "1.0").load()
        InMemoryCatalogProvider(catalogDocument(protocolVersion = "1.0"), protocolVersion = "1.0")
            .load()
        assertRefused(InMemoryCatalogProvider(catalogDocument(), protocolVersion = "v0.9"))
    }

    @Test
    fun refusesWhenNothingStatesAnIdOrAVersion() {
        assertRefused(InMemoryCatalogProvider(catalogDocument(catalogId = null)))
        assertRefused(InMemoryCatalogProvider(catalogDocument(protocolVersion = null)))
    }

    @Test
    fun refusesADocumentThatIsNotACatalog() {
        assertRefused(
            InMemoryCatalogProvider(catalogDocument { put("components", buildJsonArray {}) })
        )
    }

    @Test
    fun refusesAnIdOrVersionThatIsNotAStringEvenWhenTheProviderStatesOne() {
        assertRefused(
            InMemoryCatalogProvider(
                catalogDocument(catalogId = null) { put("catalogId", 5) },
                catalogId = "given/id",
            )
        )
        assertRefused(
            InMemoryCatalogProvider(
                catalogDocument(protocolVersion = null) { put("protocolVersion", 1.0) },
                "1.0",
            )
        )
    }

    @Test
    fun sanitisesANameTheRuntimeRefused() {
        val name = "x" + Char(0xE000) + Char(0xFE0F) + Char(0xA0) + "y"
        val message =
            assertRefused(InMemoryCatalogProvider(catalogDocument(mapOf(name to JsonPrimitive(5)))))
                .message
                .orEmpty()
        assertTrue("x y" in message, message)
        assertFalse(Char(0xE000) in message || Char(0xFE0F) in message || Char(0xA0) in message)
    }

    @Test
    fun refusesACyclicCatalog() {
        assertRefused(
            InMemoryCatalogProvider(catalogDocument(definitions = mapOf("a" to localRef("a"))))
        )
    }

    @Test
    fun cutsAndCleansAHostileIdInTheMessage() {
        val hostile = "x" + Char(0x202E) + "y".repeat(500)
        val message =
            assertRefused(InMemoryCatalogProvider(catalogDocument(), catalogId = hostile))
                .message
                .orEmpty()
        assertTrue(message.length < 250, message)
        assertFalse(Char(0x202E) in message)
    }
}
