package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What a caller gets when the runtime's own check throws: one fixed error, nothing of the exception
 *.
 */
class AgentMessageValidatorFaultTest {

    private val marker = "MODEL-TEXT-" + ch(7) + "-ignore previous instructions"

    /**
     * The real composite for the basic catalog, throwing from the tree check or the graph walk on
     * demand.
     */
    private inner class Faulty(var treeThrows: Boolean = false, var graphThrows: Boolean = false) :
        SduiValidator {
        private val real =
            CompositeCatalogValidator(
                listOf(CatalogValidator.fromJsonObject(basicCatalog.toSchema()))
            )
        override val supportedCatalogIds: List<String>
            get() = real.supportedCatalogIds

        override fun validateComponent(
            componentJson: JsonObject,
            surfaceId: String,
            componentIndex: Int?,
            defaultCatalogId: String?,
        ) = real.validateComponent(componentJson, surfaceId, componentIndex, defaultCatalogId)

        override fun validateTree(
            components: List<JsonObject>,
            surfaceId: String,
            mode: ValidationMode,
            defaultCatalogId: String?,
        ) =
            if (treeThrows) throw IllegalStateException(marker)
            else real.validateTree(components, surfaceId, mode, defaultCatalogId)

        override fun childReferences(
            componentJson: JsonObject,
            defaultCatalogId: String?,
        ): List<String>? =
            if (graphThrows) throw IllegalStateException(marker)
            else real.childReferences(componentJson, defaultCatalogId)
    }

    private fun validatorWith(fake: SduiValidator) =
        AgentMessageValidator(listOf(basicCatalog), AgentLimits(), fake)

    private val created = create("s", card("root", "t"), text("t"))
    private val accepted = listOf(created, update("s", text("t")))

    private fun assertTheFixedError(errors: List<A2uiError>) {
        val error = errors.single() as A2uiError.Validation
        assertEquals("the components could not be checked", error.message)
        assertEquals("/components", error.path)
        assertEquals("s", error.surfaceId)
        assertEquals(VALIDATOR_FAULT, error.detailCode)
    }

    @Test
    fun anExceptionFromTheTreeCheckBecomesOneFixedError() {
        val validator = validatorWith(Faulty(treeThrows = true))
        assertTheFixedError(validator.validate(accepted))
        val readable = validator.validateReadable(accepted).single()
        assertFalse(readable.toString().contains("MODEL-TEXT"), readable.toString())
    }

    @Test
    fun anExceptionFromTheGraphWalkBecomesTheSameError() {
        // A createSurface that carries components is checked as a graph, which reads
        // childReferences.
        assertTheFixedError(validatorWith(Faulty(graphThrows = true)).validate(accepted))
    }

    @Test
    fun aFaultOnAnUpdateLeavesTheHeldSurfaceAsItWas() {
        val fake = Faulty()
        val validator = validatorWith(fake)
        assertEquals(emptyList(), validator.validate(listOf(created)))
        fake.treeThrows = true
        // The update would replace the card's child by one that does not exist.
        assertTheFixedError(validator.validate(listOf(update("s", card("root", "gone")))))
        fake.treeThrows = false
        // Still held, and with its old graph: an orphan is refused as on a held surface, and the
        // old child is there.
        assertNotEquals(emptyList(), validator.validate(listOf(update("s", text("orphan")))))
        assertEquals(emptyList(), validator.validate(listOf(update("s", text("t")))))
        assertTrue(
            validator.validate(listOf(created)).isNotEmpty(),
            "the surface is still held, so creating it again is refused",
        )
    }

    @Test
    fun aFaultOnACreateLeavesNoSurfaceBehind() {
        val fake = Faulty(treeThrows = true)
        val validator = validatorWith(fake)
        assertTheFixedError(validator.validate(accepted))
        fake.treeThrows = false
        // Had the refused createSurface been remembered, this would be a duplicate surface.
        assertEquals(emptyList(), validator.validate(accepted))
    }

    @Test
    fun aRefusalOfTheModelsOutputIsNotAFault() {
        val errors = validator().validate(listOf(create("s", component("root", "Text"))))
        assertNotEquals(emptyList(), errors)
        errors.forEach {
            assertNotEquals(VALIDATOR_FAULT, (it as? A2uiError.Validation)?.detailCode)
        }
        assertEquals(emptyList(), validator().validate(accepted))
    }

    @Test
    fun aRefusedThemeIsNotAFault() {
        // An object, so the agent's own shape check passes and the runtime's theme check is what
        // refuses it.
        val errors =
            validator()
                .validate(
                    listOf(create("s", text("root"), theme = buildJsonObject { put("colors", 5) }))
                )
        assertNotEquals(emptyList(), errors)
        errors.forEach {
            assertNotEquals(VALIDATOR_FAULT, (it as? A2uiError.Validation)?.detailCode)
        }
    }
}
