package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class BuiltInCompositesVendoredTest {

    private fun validatorFor(fileName: String): CatalogValidator =
        CatalogValidator.fromJsonObject(
            Json.parseToJsonElement(
                    File(AgentConformanceSuite.repoRoot, "contract/catalogs/$fileName").readText()
                )
                .jsonObject
        )

    @Test
    fun `all five built-in composites expand into STRICT-valid basic and material3 trees`() {
        val cases =
            listOf(
                BuiltInComposites.BASIC_CATALOG_ID to
                    validatorFor("compose-foundation-catalog.json"),
                BuiltInComposites.MATERIAL3_CATALOG_ID to
                    validatorFor("compose-material3-catalog.json"),
            )

        for ((catalogId, validator) in cases) {
            val registry = BuiltInComposites.forCatalog(catalogId)
            val expander = CompositeExpander(registry)

            for (name in BuiltInComposites.NAMES) {
                val instance = buildJsonObject {
                    put("id", "root")
                    put("\$composite", name)
                    putJsonObject("props") {}
                }
                val expanded =
                    assertIs<CompositeExpansionResult.Expanded>(expander.expand(listOf(instance)))
                val validation =
                    validator.validateTree(expanded.components, "s1", ValidationMode.STRICT)
                assertTrue(
                    validation.errors.isEmpty(),
                    "Built-in $name for $catalogId failed STRICT validation: ${validation.errors}",
                )
            }

            // Also verify FormCard with populated `fields` slot passes STRICT validation.
            val formWithSlot =
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("\$composite", "FormCard")
                        putJsonObject("props") { put("title", "Create account") }
                        putJsonObject("slots") {
                            put("fields", buildJsonArray { add(JsonPrimitive("name_input")) })
                        }
                    },
                    buildJsonObject {
                        put("id", "name_input")
                        put("component", "TextField")
                        put("label", "Full name")
                        put("value", "")
                    },
                )
            val expandedForm =
                assertIs<CompositeExpansionResult.Expanded>(expander.expand(formWithSlot))
            val formValidation =
                validator.validateTree(expandedForm.components, "s1", ValidationMode.STRICT)
            assertTrue(
                formValidation.errors.isEmpty(),
                "FormCard with slot for $catalogId failed STRICT validation: ${formValidation.errors}",
            )
        }
    }
}
