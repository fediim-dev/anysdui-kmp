package dev.fediim.anysdui.validation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.*

class VendoredCatalogValidationTest {

    private val catalogFile: File =
        listOf(
                File("contract/catalogs/sample-designsystem-catalog.json"),
                File("../contract/catalogs/sample-designsystem-catalog.json"),
            )
            .first { it.exists() }

    private val validator by lazy {
        CatalogValidator.fromJsonString(catalogFile.readText())
    }

    @Test
    fun testDsCardWithSpecShapedAccessibilityValidatesInStrictModeAgainstVendoredCatalog() {
        val validCard = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put(
                "accessibility",
                buildJsonObject {
                    put("label", "Accessible Card")
                    put("description", "Card Description")
                },
            )
        }

        val errors =
            validator.validateComponent(validCard, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            errors.isEmpty(),
            "DsCard with accessibility should validate with 0 errors in STRICT mode against vendored catalog: $errors",
        )
    }

    @Test
    fun testNodeWithUndeclaredPropertyIsRejectedInStrictModeAgainstVendoredCatalog() {
        val cardWithUndeclared = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put(
                "accessibility",
                buildJsonObject {
                    put("label", "Accessible Card")
                },
            )
            put("inventedProp", "disallowed")
        }

        val errors =
            validator.validateComponent(
                cardWithUndeclared,
                surfaceId = "surf_1",
                componentIndex = 0,
            )
        assertEquals(1, errors.size)
        assertEquals(
            "Unknown property 'inventedProp' for component 'DsCard'",
            errors.first().message,
        )
        assertEquals("/components/0/inventedProp", errors.first().path)
    }

    /**
     * MIG-05: the catalogs declare the basic functions, so their calls validate in STRICT
     * mode.
     */
    @Test
    fun basicFunctionCallValidatesAgainstVendoredCatalog() {
        val text = buildJsonObject {
            put("id", "text_1")
            put("component", "DsText")
            put(
                "text",
                buildJsonObject {
                    put("@call", "formatNumber")
                    put("args", buildJsonObject { put("value", 3) })
                },
            )
        }

        val errors = validator.validateComponent(text, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            errors.isEmpty(),
            "A formatNumber call should validate against the vendored catalog: $errors",
        )
    }

    /**
     * RFC-0004 A.6: the dotted model3d names are unknown to the compose-3d catalog (hard break, no
     * alias).
     */
    @Test
    fun dottedModel3dCallFailsStrictValidationAgainstCompose3dCatalog() {
        val compose3dFile =
            listOf(
                    File("contract/catalogs/compose-3d-catalog.json"),
                    File("../contract/catalogs/compose-3d-catalog.json"),
                )
                .first { it.exists() }
        val compose3dValidator = CatalogValidator.fromJsonString(compose3dFile.readText())
        val model = buildJsonObject {
            put("id", "model_1")
            put("component", "Model3D")
            put("src", "https://example.com/model.glb")
            put(
                "alt",
                buildJsonObject {
                    put("@call", "model3d.resetCamera")
                    put("args", buildJsonObject { put("componentId", "model_1") })
                },
            )
        }

        val errors =
            compose3dValidator.validateComponent(model, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            errors.any {
                it.message.contains(
                    "Function name 'model3d.resetCamera' must be a valid UAX #31 identifier"
                )
            },
            "A dotted model3d call must be rejected as a name that is no identifier: $errors",
        )
    }

    /**
     * #421: every vendored catalog declares `setTheme` as `agentOnly`, so no component of it can
     * bind it.
     */
    @Test
    fun agentOnlyFunctionBoundInAClickableOpFailsStrictValidationAgainstEveryVendoredCatalog() {
        val catalogFiles =
            listOf(
                "sample-designsystem-catalog.json",
                "compose-foundation-catalog.json",
                "compose-material-catalog.json",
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
                    .first { (_, definition) -> "\"modifier\"" in definition.toString() }
                    .key
            val node = buildJsonObject {
                put("id", "n")
                put("component", componentName)
                put(
                    "modifier",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", "clickable")
                                put(
                                    "action",
                                    buildJsonObject {
                                        put(
                                            "functionCall",
                                            buildJsonObject {
                                                put("@call", "setTheme")
                                                put("args", buildJsonObject {})
                                            },
                                        )
                                    },
                                )
                            }
                        )
                    },
                )
            }

            val errors =
                CatalogValidator.fromJsonString(text)
                    .validateComponent(node, surfaceId = "surf_1", componentIndex = 0)

            assertTrue(
                errors.any {
                    it.message ==
                        "Function 'setTheme' is agentOnly and cannot be bound in a component" &&
                        it.path == "/components/0/modifier/0/functionCall"
                },
                "$componentName of $name must refuse setTheme in a clickable op, got $errors",
            )
        }
    }
}
