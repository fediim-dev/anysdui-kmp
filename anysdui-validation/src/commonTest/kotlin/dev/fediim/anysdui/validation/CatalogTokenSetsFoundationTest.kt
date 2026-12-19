package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #2013: the built-in `compose-foundation` token sets are the Material 3 ones. */
class CatalogTokenSetsFoundationTest {

    private val catalog =
        CatalogValidator.fromJsonString(
            """{"catalogId":"urn:anysdui:compose-foundation:x","components":{}}"""
        )

    @Test
    fun foundationResolvesMaterial3Tokens() {
        assertTrue("primary" in catalog.colorTokens)
        assertTrue("titleMedium" in catalog.typographyTokens)
        assertTrue("star" in catalog.iconTokens)
    }

    @Test
    fun foundationRejectsTheRemovedLiteralTokens() {
        assertFalse("black" in catalog.colorTokens)
        assertFalse("default" in catalog.typographyTokens)
        assertFalse("dummy" in catalog.iconTokens)
    }

    @Test
    fun foundationAndMaterial3ShareTheirSets() {
        val m3 =
            CatalogValidator.fromJsonString(
                """{"catalogId":"urn:anysdui:compose-material3:x","components":{}}"""
            )
        assertEquals(m3.colorTokens, catalog.colorTokens)
        assertEquals(m3.typographyTokens, catalog.typographyTokens)
        assertEquals(m3.iconTokens, catalog.iconTokens)
    }

    private val basicUrl = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

    @Test
    fun theA2uiBasicUrlIdGetsTheMaterial3Sets() {
        val basic = CatalogValidator.fromJsonString("""{"catalogId":"$basicUrl","components":{}}""")
        assertTrue("primary" in basic.colorTokens)
        assertTrue("titleMedium" in basic.typographyTokens)
        assertTrue("star" in basic.iconTokens)
        assertFalse("black" in basic.colorTokens)
        assertEquals(catalog.colorTokens, basic.colorTokens)
    }

    @Test
    fun anUnrelatedHttpsIdGetsNoBuiltInSet() {
        val other =
            CatalogValidator.fromJsonString(
                """{"catalogId":"https://example.com/catalogs/compose-foundation/catalog.json","components":{}}"""
            )
        assertTrue(other.colorTokens.isEmpty())
        assertTrue(other.typographyTokens.isEmpty())
        assertTrue(other.iconTokens.isEmpty())
    }
}
