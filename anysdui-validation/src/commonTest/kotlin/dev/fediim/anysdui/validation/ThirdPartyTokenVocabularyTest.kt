package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The token vocabulary of a catalog that declares its own `@SduiTheme` tokens. */
class ThirdPartyTokenVocabularyTest {

    private fun catalog(id: String, ownColorDefs: String = ""): String =
        """
        {"catalogId": "$id", $ownColorDefs "components": {
          "Brand": {"type": "object",
            "properties": {
              "component": {"const": "Brand"},
              "color": {"${'$'}ref": "anysdui_types.brand.json#/${'$'}defs/ColorRef"},
              "style": {"${'$'}ref": "anysdui_types.brand.json#/${'$'}defs/TypographyRef"},
              "icon": {"${'$'}ref": "anysdui_types.brand.json#/${'$'}defs/IconRef"}},
            "required": ["component"]}}}
        """

    private fun ref(type: String, vararg tokens: String): String =
        """{"type": "object", "required": ["type", "value"], "properties": {
            "type": {"const": "$type"},
            "value": {"oneOf": [{"enum": [${tokens.joinToString { "\"$it\"" }}]},
              {"type": "string", "pattern": "^#([A-Fa-f0-9]{6})${'$'}"}]}}}"""

    private fun types(
        color: String = ref("color", "primary", "muted"),
        typography: String = ref("typography", "headline"),
        icon: String = ref("icon", "cart"),
    ) = """{"${'$'}defs": {"ColorRef": $color, "TypographyRef": $typography, "IconRef": $icon}}"""

    private fun node(property: String, type: String, value: String): JsonObject = buildJsonObject {
        put("id", "root")
        put("component", "Brand")
        put(
            property,
            buildJsonObject {
                put("type", type)
                put("value", value)
            },
        )
    }

    private fun errorsFor(
        validator: CatalogValidator,
        property: String,
        type: String,
        value: String,
        catalogId: String = "urn:acme:brand:1.0.0",
    ): List<String> =
        validator
            .validateTree(
                listOf(node(property, type, value)),
                "s1",
                ValidationMode.STRICT,
                catalogId,
            )
            .errors
            .map { it.message }

    private fun brand(typesJson: String?) =
        CatalogValidator.fromJsonString(catalog("urn:acme:brand:1.0.0"), typesJson)

    @Test
    fun theTypesDocumentSuppliesTheDeclaredTokens() {
        val validator = brand(types())
        assertEquals(emptyList(), errorsFor(validator, "color", "color", "muted"))
        assertEquals(emptyList(), errorsFor(validator, "color", "color", "#112233"))
        assertEquals(emptyList(), errorsFor(validator, "style", "typography", "headline"))
        assertEquals(emptyList(), errorsFor(validator, "icon", "icon", "cart"))
    }

    @Test
    fun anUndeclaredTokenIsRefused() {
        val validator = brand(types())
        assertTrue(
            errorsFor(validator, "color", "color", "nope").any {
                "Unknown color token 'nope'" in it
            }
        )
        assertTrue(
            errorsFor(validator, "style", "typography", "nope").any {
                "Unknown typography token 'nope'" in it
            }
        )
        assertTrue(
            errorsFor(validator, "icon", "icon", "nope").any { "Unknown icon token 'nope'" in it }
        )
    }

    @Test
    fun withoutTheTypesDocumentTheTokenIsRefused() {
        assertTrue(
            errorsFor(brand(null), "color", "color", "muted").any {
                "Unknown color token 'muted'" in it
            }
        )
    }

    @Test
    fun anIllShapedTypesDocumentGivesAnEmptyVocabularyAndNoThrow() {
        val illShaped =
            listOf(
                """{"${'$'}defs": {}}""",
                """{"${'$'}defs": {"ColorRef": 5}}""",
                """{"${'$'}defs": {"ColorRef": {"properties": 5}}}""",
                """{"${'$'}defs": {"ColorRef": {"properties": {"value": 5}}}}""",
                """{"${'$'}defs": {"ColorRef": {"properties": {"value": {"enum": "muted"}}}}}""",
                """{"${'$'}defs": {"ColorRef": {"properties": {"value": {"enum": ["muted", 1]}}}}}""",
                """{"${'$'}defs": {"ColorRef": {"properties": {"value": {"oneOf": [5]}}}}}""",
            )
        for (doc in illShaped) {
            val errors = errorsFor(brand(doc), "color", "color", "muted")
            assertTrue(errors.any { "Unknown color token 'muted'" in it }, "$doc: $errors")
        }
    }

    @Test
    fun aBuiltInSlugKeepsItsOwnSetAndIgnoresTheTypesDocument() {
        val id = "urn:anysdui:compose-material3:1.0.0"
        val validator =
            CatalogValidator.fromJsonString(
                catalog(id),
                types(color = ref("color", "brandOnly")),
            )
        assertTrue(
            errorsFor(validator, "color", "color", "brandOnly", id).any {
                "Unknown color token 'brandOnly'" in it
            }
        )
        assertFalse(validator.colorTokens.contains("brandOnly"))
        assertEquals(emptyList(), errorsFor(validator, "color", "color", "primary", id))
    }

    @Test
    fun theFormerSampleSlugUsesItsOwnTypesDocument() {
        val id = "urn:anysdui:sample-designsystem:1.0.0"
        val withTypes = CatalogValidator.fromJsonString(catalog(id), types())
        assertEquals(emptyList(), errorsFor(withTypes, "color", "color", "muted", id))
        assertEquals(emptyList(), errorsFor(withTypes, "style", "typography", "headline", id))
        assertEquals(emptyList(), errorsFor(withTypes, "icon", "icon", "cart", id))
        for ((property, type, builtInOnly) in
            listOf(
                Triple("color", "color", "accent"),
                Triple("style", "typography", "caption"),
                Triple("icon", "icon", "user"),
            )) {
            assertTrue(
                errorsFor(withTypes, property, type, builtInOnly, id).any {
                    "Unknown $type token '$builtInOnly'" in it
                },
                builtInOnly,
            )
        }

        val bare = CatalogValidator.fromJsonString(catalog(id))
        assertEquals(emptySet(), bare.colorTokens)
        assertEquals(emptySet(), bare.typographyTokens)
        assertEquals(emptySet(), bare.iconTokens)
    }

    @Test
    fun theCatalogsOwnDefsWinOverTheTypesDocument() {
        val own = """"${'$'}defs": {"ColorRef": ${ref("color", "own")}},"""
        val validator =
            CatalogValidator.fromJsonString(
                catalog("urn:acme:brand:1.0.0", own),
                types(),
            )
        assertEquals(setOf("own"), validator.colorTokens)
    }

    private fun refused(kind: String, token: String, id: String) =
        "Unknown $kind token '$token' for catalog '$id'. Declared tokens: []"

    private fun ownDefs(colorRef: String) = """"${'$'}defs": {"ColorRef": $colorRef},"""

    @Test
    fun onlyAnExactBuiltInIdGetsABuiltInSet() {
        val builtInTokens =
            mapOf(
                "urn:acme:materials:1.0.0" to "primary",
                "urn:acme:material3-kit:1.0.0" to "primary",
                "https://example.com/foundation-kit/catalog.json" to "black",
                "urn:acme:sample-designsystem:1.0.0" to "primary",
                "urn:anysdui:compose-material3-extras:1.0.0" to "primary",
                "compose-material3" to "primary",
            )
        for ((id, token) in builtInTokens) {
            val withTypes = CatalogValidator.fromJsonString(catalog(id), types())
            assertEquals(emptyList(), errorsFor(withTypes, "color", "color", "muted", id), id)
            assertTrue(
                errorsFor(withTypes, "color", "color", "nope", id).any {
                    refused("color", "nope", id).replace("[]", "[primary, muted]") in it
                },
                id,
            )
            val bare = CatalogValidator.fromJsonString(catalog(id))
            assertTrue(
                errorsFor(bare, "color", "color", token, id).any {
                    refused("color", token, id) in it
                },
                id,
            )
            if ("material3" in id) {
                assertTrue(
                    errorsFor(bare, "style", "typography", "bodyLarge", id).any {
                        refused("typography", "bodyLarge", id) in it
                    },
                    id,
                )
                assertTrue(
                    errorsFor(bare, "icon", "icon", "arrowBack", id).any {
                        refused("icon", "arrowBack", id) in it
                    },
                    id,
                )
            }
        }
    }

    private val malformedColorRefs =
        listOf(
            "5",
            """{"properties": 5}""",
            """{"properties": {"value": 5}}""",
            """{"properties": {"value": {"enum": "muted"}}}""",
            """{"properties": {"value": {"oneOf": 5}}}""",
            """{"properties": {"value": {"oneOf": [5, {"enum": ["muted"]}]}}}""",
            """{"properties": {"value": {"oneOf": [{"enum": "muted"}]}}}""",
        )

    @Test
    fun aMalformedCatalogColorRefNeverThrowsAndAllowsNoToken() {
        val builtIn = "urn:anysdui:compose-material3:1.0.0"
        for (def in malformedColorRefs) {
            for ((id, token) in listOf("urn:acme:brand:1.0.0" to "muted", builtIn to "primary")) {
                val validator = CatalogValidator.fromJsonString(catalog(id, ownDefs(def)), types())
                assertEquals(emptySet(), validator.colorTokens, "$def $id")
                assertTrue(
                    errorsFor(validator, "color", "color", token, id).any {
                        refused("color", token, id) in it
                    },
                    "$def $id",
                )
            }
        }
    }

    @Test
    fun aWellFormedCatalogColorRefIsHonoured() {
        val validator =
            CatalogValidator.fromJsonString(
                catalog("urn:acme:brand:1.0.0", ownDefs(ref("color", "muted"))),
                types(color = ref("color", "other")),
            )
        assertEquals(emptyList(), errorsFor(validator, "color", "color", "muted"))
    }

    @Test
    fun aNonStringEnumItemNeverBecomesAToken() {
        for (item in listOf("1", "true", "null")) {
            val def = """{"properties": {"value": {"enum": ["muted", $item]}}}"""
            val validator =
                CatalogValidator.fromJsonString(
                    catalog("urn:acme:brand:1.0.0", ownDefs(def)),
                    types(),
                )
            assertEquals(emptySet(), validator.colorTokens, item)
            for (token in listOf(item, "muted")) {
                assertTrue(
                    errorsFor(validator, "color", "color", token).any {
                        refused("color", token, "urn:acme:brand:1.0.0") in it
                    },
                    "$item $token",
                )
            }
        }
    }

    @Test
    fun aCatalogColorRefWithoutAnEnumFallsThroughToTheTypesDocument() {
        val validator =
            CatalogValidator.fromJsonString(
                catalog("urn:acme:brand:1.0.0", ownDefs("""{"type": "string"}""")),
                types(),
            )
        assertEquals(emptyList(), errorsFor(validator, "color", "color", "muted"))
    }
}
