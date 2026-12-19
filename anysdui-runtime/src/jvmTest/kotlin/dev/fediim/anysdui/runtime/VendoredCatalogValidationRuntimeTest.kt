package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.*

class VendoredCatalogValidationRuntimeTest {

    /**
     * #336: every vendored catalog accepts `accessibility.live` and `hidden` in STRICT, and the
     * modifier a generated renderer builds for that node carries them. The semantics half reads the
     * runtime modifier, so it does not vary by catalog; the validation half does.
     */
    @Test
    fun liveAndHiddenAccessibilityValidateAndReachSemanticsForEveryVendoredCatalog() {
        val catalogFiles =
            listOf(
                "compose-foundation-catalog.json",
                "compose-material3-catalog.json",
                "compose-3d-catalog.json",
                "compose-charts-catalog.json",
                "compose-cupertino-catalog.json",
                "compose-markdown-catalog.json",
                "compose-xr-catalog.json",
            )
        for (name in catalogFiles) {
            val text =
                listOf(File("contract/catalogs/$name"), File("../contract/catalogs/$name"))
                    .first { it.exists() }
                    .readText()
            val catalog = Json.parseToJsonElement(text).jsonObject
            val componentName =
                catalog
                    .getValue("components")
                    .jsonObject
                    .entries
                    .let { components ->
                        // The A2UI basic components declare no `modifier`: any component then.
                        components.firstOrNull { (_, definition) ->
                            "\"modifier\"" in definition.toString()
                        } ?: components.first()
                    }
                    .key
            val props = buildJsonObject {
                put("id", "n")
                put("component", componentName)
                put(
                    "@accessibility",
                    buildJsonObject {
                        put("label", "L")
                        put("live", "assertive")
                        put("hidden", true)
                    },
                )
            }

            val errors =
                CatalogValidator.fromJsonString(text)
                    .validateComponent(props, surfaceId = "surf_1", componentIndex = 0)
            assertTrue(
                errors.none { "accessibility" in it.path },
                "$componentName of $name: $errors",
            )

            val scope =
                RenderScope(
                    SurfaceState(surfaceId = "surf_1", catalogId = "c"),
                    dev.fediim.anysdui.runtime.conformance.SurfaceExpectations.NoRenderer,
                )
            assertEquals(
                buildJsonObject {
                    put("label", "L")
                    put("live", "assertive")
                    put("hidden", true)
                },
                derivedAccessibility(scope, ComponentNode("n", componentName, props)),
                "$componentName of $name",
            )
        }
    }
}
