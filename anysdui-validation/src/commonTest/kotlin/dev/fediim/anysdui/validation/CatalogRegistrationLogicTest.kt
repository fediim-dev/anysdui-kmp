package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * #962: [CatalogRegistration] with a [CatalogIdentity] that is not a renderer, as a host that only
 * validates has.
 */
class CatalogRegistrationLogicTest {

    private class Identity(override val catalogId: String) : CatalogIdentity

    private class Several(override val supportedCatalogIds: List<String>) : CatalogIdentity {
        override val catalogId: String
            get() = supportedCatalogIds.first()
    }

    private fun validator(catalogId: String) =
        CatalogValidator(catalogId = catalogId, components = emptyMap())

    @Test
    fun aRegistrationRefusesAnIdentityAndAValidatorOfDifferentCatalogs() {
        val failure =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration(Identity("urn:a"), validator("urn:b"))
            }
        assertTrue("'urn:a'" in failure.message!! && "'urn:b'" in failure.message!!)

        val registration = CatalogRegistration(Identity("urn:a"), validator("urn:a"))
        assertEquals("urn:a", registration.catalogId)
        assertEquals(
            listOf("urn:a"),
            registration.renderer.supportedCatalogIds,
            "one catalog id by default",
        )
    }

    @Test
    fun toValidatorCollapsesOneRegistrationAndCompositesSeveral() {
        val a = validator("urn:a")
        val one = listOf(CatalogRegistration(Identity("urn:a"), a))
        assertSame(a, one.toValidator())

        val two =
            listOf(
                CatalogRegistration(Identity("urn:a"), a),
                CatalogRegistration(Several(listOf("urn:b")), validator("urn:b")),
            )
        val composite = two.toValidator()
        assertTrue(composite is CompositeCatalogValidator)
        assertEquals(listOf("urn:a", "urn:b"), composite.supportedCatalogIds)
    }

    @Test
    fun toValidatorRefusesAnEmptyList() {
        assertFailsWith<IllegalArgumentException> {
            emptyList<CatalogRegistration<Identity>>().toValidator()
        }
        assertFailsWith<IllegalArgumentException> { CatalogRegistration.toValidator(emptyList()) }
    }

    @Test
    fun checkPrecedenceComparesTheOrderedCatalogIdsOfAnyIdentity() {
        val validators =
            listOf(
                    CatalogRegistration(Identity("urn:a"), validator("urn:a")),
                    CatalogRegistration(Identity("urn:b"), validator("urn:b")),
                )
                .toValidator()

        CatalogRegistration.checkPrecedence(Several(listOf("urn:a", "urn:b")), validators)
        CatalogRegistration.checkPrecedence(Identity("urn:a"), null)
        val failure =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration.checkPrecedence(Several(listOf("urn:b", "urn:a")), validators)
            }
        assertTrue(failure.message!!.startsWith("Catalog precedence mismatch"))
    }
}
