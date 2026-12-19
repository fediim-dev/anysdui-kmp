package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #2016: `compose-material` is no built-in slug; only `compose-material3` and foundation are. */
class CatalogTokenSetsBuiltInSlugsTest {

    private fun catalog(slug: String, types: String? = null) =
        CatalogValidator.fromJsonString(
            """{"catalogId":"urn:anysdui:$slug:x","components":{}}""",
            types,
        )

    @Test
    fun removedMaterialSlugResolvesLikeAnUnknownSlug() {
        val removed = catalog("compose-material")
        val unknown = catalog("unknown")
        assertEquals(unknown.colorTokens, removed.colorTokens)
        assertEquals(unknown.typographyTokens, removed.typographyTokens)
        assertTrue(removed.colorTokens.isEmpty() && removed.typographyTokens.isEmpty())
    }

    @Test
    fun removedMaterialSlugStillUsesAnExtensionTypesEnum() {
        val types = """{"${'$'}defs":{"ColorRef":{"properties":{"value":{"enum":["brand"]}}}}}"""
        assertEquals(setOf("brand"), catalog("compose-material", types).colorTokens)
    }

    @Test
    fun material3KeepsItsBuiltInSets() {
        val m3 = catalog("compose-material3")
        assertTrue("primary" in m3.colorTokens)
        assertTrue("titleMedium" in m3.typographyTokens)
    }
}
