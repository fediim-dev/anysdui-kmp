package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.RcCatalogException
import dev.fediim.anysdui.validation.catalog.RcCatalogMetadataException
import dev.fediim.anysdui.validation.validation.MAX_COMPOSITION_ERRORS
import dev.fediim.anysdui.validation.validation.compositionErrors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * #334: catalog `allowedParents`/`allowedChildren`, the implicit `Surface` parent and its
 * reservation.
 */
class CompositionConstraintsTest {

    private val childList =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ChildList"

    private fun catalog(id: String, components: String) =
        CatalogValidator.fromJsonString("""{ "catalogId": "$id", "components": { $components } }""")

    private val custom =
        catalog(
            "custom",
            """
        "Row": { "type": "object", "properties": { "children": { "${'$'}ref": "$childList" } } },
        "Column": { "type": "object", "properties": { "children": { "${'$'}ref": "$childList" } } },
        "ColumnHeader": { "allowedParents": ["Column"] },
        "RestrictedBox": { "allowedChildren": ["Text", "Button"], "properties": { "children": { "${'$'}ref": "$childList" } } },
        "Text": { "type": "object" },
        "Video": { "type": "object" },
        "Banner": { "allowedParents": ["Surface"] },
        "Sidebar": { "allowedParents": ["Column"] }
        """
                .trimIndent(),
        )

    private fun node(
        id: String,
        component: String,
        children: List<String>? = null,
        catalogId: String? = null,
    ) = buildJsonObject {
        put("id", id)
        put("component", component)
        catalogId?.let { put("catalogId", it) }
        children?.let { ids ->
            put("children", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
        }
    }

    private fun strictErrors(
        validator: SduiValidator,
        vararg nodes: JsonObject,
        default: String? = "custom",
    ) = validator.validateTree(nodes.toList(), "s1", ValidationMode.STRICT, default).errors

    @Test
    fun unallowedParentHasExactMessageCodeAndPath() {
        val error =
            strictErrors(
                    custom,
                    node("root", "Row", listOf("invalid_header")),
                    node("invalid_header", "ColumnHeader"),
                )
                .single()
        assertEquals(
            "Component 'invalid_header' (ColumnHeader) cannot be placed under parent 'root' (Row). Allowed parents: ['Column'].",
            error.message,
        )
        assertEquals(A2uiError.UNALLOWED_PARENT, error.code)
        assertEquals("/components/1", error.path)
    }

    @Test
    fun unallowedChildHasExactMessageCodeAndPath() {
        val error =
            strictErrors(custom, node("root", "RestrictedBox", listOf("v1")), node("v1", "Video"))
                .single()
        assertEquals(
            "Container 'root' RestrictedBox cannot contain child 'v1' Video. Allowed children: Text, Button.",
            error.message,
        )
        assertEquals(A2uiError.UNALLOWED_CHILD, error.code)
        assertEquals("/components/0/children/0", error.path)
    }

    @Test
    fun hostileMessageYieldsBoundedCompositionErrors() {
        val longParent = "p".repeat(100_000)
        val duplicateRefs = List(5_000) { "v0" }
        val videos = (0 until 300).map { node("v$it", "Video") }
        val parent = node(longParent, "RestrictedBox", duplicateRefs + (1 until 300).map { "v$it" })
        val errors = strictErrors(custom, parent, *videos.toTypedArray())

        assertEquals(
            MAX_COMPOSITION_ERRORS + 1,
            errors.size,
            "100 distinct errors plus one shared overflow error",
        )
        assertTrue(
            errors.sumOf { it.message.length } < 50_000,
            "error text must not echo the 100 KB id per reference",
        )
        assertTrue(
            errors
                .first()
                .message
                .startsWith("Container '${"p".repeat(MAX_ECHOED_ID_LENGTH)}\u2026' RestrictedBox")
        )
        assertEquals(
            "Further composition errors omitted after the first $MAX_COMPOSITION_ERRORS.",
            errors.last().message,
        )
    }

    @Test
    fun lenientPlaceholdsEveryOffendingChildBeyondTheCap() {
        val videos = (0 until 150).map { node("v$it", "Video") }
        val parent = node("root", "RestrictedBox", videos.map { it["id"]!!.jsonPrimitive.content })
        val result =
            custom.validateTree(listOf(parent) + videos, "s1", ValidationMode.LENIENT, "custom")

        assertEquals(MAX_COMPOSITION_ERRORS + 1, result.errors.size)
        assertTrue(
            result.validComponents.drop(1).none {
                it["component"]?.jsonPrimitive?.content == "Video"
            }
        )
    }

    @Test
    fun rootSitsUnderTheImplicitSurface() {
        assertEquals(emptyList(), strictErrors(custom, node("root", "Banner")))
        val error = strictErrors(custom, node("root", "Sidebar")).single()
        assertEquals(
            "Component 'root' (Sidebar) cannot be placed under parent 'Surface' (Surface). Allowed parents: ['Column'].",
            error.message,
        )
        assertEquals(A2uiError.UNALLOWED_PARENT, error.code)
        assertEquals("/components/0", error.path)
    }

    @Test
    fun surfaceIsTheParentOfRootOnlyAndEveryParentIsChecked() {
        // An unreferenced non-root Sidebar is not placed under Surface.
        assertEquals(
            emptyList(),
            strictErrors(custom, node("root", "Column"), node("side", "Sidebar")),
        )
        // A root that is also a child has two parents: Surface and the Column.
        val rootSidebar =
            strictErrors(
                custom,
                node("root", "Sidebar", listOf("c")),
                node("c", "Column", listOf("root")),
            )
        assertEquals(1, rootSidebar.count { it.code == A2uiError.UNALLOWED_PARENT })
        assertTrue(
            "'Surface'" in rootSidebar.single { it.code == A2uiError.UNALLOWED_PARENT }.message
        )
        // A child under a Row and a Column is refused once, naming the Row, in either order.
        for (order in listOf(listOf("col", "row"), listOf("row", "col"))) {
            val parents = order.map {
                if (it == "row") node("row", "Row", listOf("h"))
                else node("col", "Column", listOf("h"))
            }
            val errors =
                strictErrors(
                    custom,
                    node("root", "Column", listOf("row", "col")),
                    *parents.toTypedArray(),
                    node("h", "ColumnHeader"),
                )
            val unallowed = errors.filter { it.code == A2uiError.UNALLOWED_PARENT }
            assertEquals(1, unallowed.size, "$order: $errors")
            assertTrue(
                "parent 'row' (Row)" in unallowed.single().message,
                unallowed.single().message,
            )
        }
    }

    @Test
    fun anEdgeAcrossCatalogsIsCheckedInAComposite() {
        val other = catalog("other", """ "Card": { "allowedParents": ["Column"] } """)
        val composite = CompositeCatalogValidator.of(custom, other)
        val error =
            strictErrors(
                    composite,
                    node("root", "Row", listOf("c")),
                    node("c", "Card", catalogId = "other"),
                )
                .single()
        assertEquals(A2uiError.UNALLOWED_PARENT, error.code)
        assertEquals("/components/1", error.path)
        assertEquals(
            emptyList(),
            strictErrors(
                composite,
                node("root", "Column", listOf("c")),
                node("c", "Card", catalogId = "other"),
            ),
        )
    }

    @Test
    fun aTemplateChildIsChecked() {
        val box = buildJsonObject {
            put("id", "root")
            put("component", "RestrictedBox")
            put(
                "children",
                buildJsonObject {
                    put("componentId", "tpl")
                    put("path", "/items")
                },
            )
        }
        val error = strictErrors(custom, box, node("tpl", "Video")).single()
        assertEquals(A2uiError.UNALLOWED_CHILD, error.code)
        assertEquals("/components/0/children", error.path)
    }

    @Test
    fun lenientPlaceholdsTheOffendingChild() {
        val result =
            custom.validateTree(
                listOf(node("root", "Row", listOf("h")), node("h", "ColumnHeader")),
                "s1",
                ValidationMode.LENIENT,
                "custom",
            )
        assertTrue(result.isValid)
        assertEquals("Row", result.validComponents[0]["component"]?.jsonPrimitive?.content)
        assertEquals("Text", result.validComponents[1]["component"]?.jsonPrimitive?.content)
        assertEquals("h", result.validComponents[1]["id"]?.jsonPrimitive?.content)
        assertEquals(listOf(A2uiError.UNALLOWED_PARENT), result.errors.map { it.code })
    }

    @Test
    fun aSurfaceComponentIsRejected() {
        val error = strictErrors(custom, node("root", "Surface")).single()
        assertEquals(
            "Component type 'Surface' is reserved for the surface's implicit root container",
            error.message,
        )
        assertEquals("/components/0/component", error.path)
    }

    @Test
    fun aCatalogDefiningSurfaceThrows() {
        assertFailsWith<IllegalArgumentException> {
            catalog("bad", """ "Surface": { "type": "object" } """)
        }
    }

    // ---- #423 part 3 (T18) ----

    private fun manyParentsOfOneChild() =
        List(1_000) { node("p$it", "RestrictedBox", listOf("v")) } + node("v", "Video")

    @Test
    fun oneChildOfAThousandRefusingParentsGetsOneRecoveryAndOneOverflowError() {
        val nodes = manyParentsOfOneChild()
        val found =
            compositionErrors(nodes, "s1") {
                custom.components[it["component"]!!.jsonPrimitive.content]
            }
        val childIndex = nodes.lastIndex
        assertEquals(listOf(childIndex), found.firstErrorByChild.keys.toList())
        assertTrue(
            found.firstErrorByChild.getValue(childIndex).message.startsWith("Container 'p0'"),
            found.firstErrorByChild.getValue(childIndex).message,
        )
        assertEquals(MAX_COMPOSITION_ERRORS + 1, found.errors.size)
        assertEquals(1, found.errors.count { it.message.startsWith("Further composition errors") })

        val lenient = custom.validateTree(nodes, "s1", ValidationMode.LENIENT, "custom")
        assertEquals(
            "Text",
            lenient.validComponents[childIndex]["component"]?.jsonPrimitive?.content,
        )
        assertEquals(MAX_COMPOSITION_ERRORS + 1, lenient.errors.size)
    }

    @Test
    fun longCatalogTypeNamesAreCutInBothCompositionMessages() {
        val parentType = "P".repeat(1_000)
        val childType = "C".repeat(1_000)
        val long =
            catalog(
                "long",
                """
            "$parentType": { "allowedChildren": ["Text"], "properties": { "children": { "${'$'}ref": "$childList" } } },
            "$childType": { "allowedParents": ["Column"] },
            "Text": { "type": "object" }
            """
                    .trimIndent(),
            )
        val found =
            strictErrors(
                long,
                node("root", parentType, listOf("c")),
                node("c", childType),
                default = "long",
            )
        assertEquals(
            setOf(A2uiError.UNALLOWED_CHILD, A2uiError.UNALLOWED_PARENT),
            found.map { it.code }.toSet(),
        )
        for (error in found) assertTrue(error.message.length < 400, "${error.message.length}")
    }

    @Test
    fun aLongUnknownPropertyKeyIsCutInTheMessageAndLenientStillDropsOnlyThatKey() {
        val key = "k".repeat(100_000)
        val label =
            catalog(
                "label",
                """ "Label": { "type": "object", "properties": { "text": { "type": "string" } } } """,
            )
        val withKey =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("root"),
                    "component" to JsonPrimitive("Label"),
                    "text" to JsonPrimitive("kept"),
                    key to JsonPrimitive(1),
                )
            )
        val result = label.validateTree(listOf(withKey), "s1", ValidationMode.LENIENT, "label")
        val error = result.errors.single()
        assertTrue(error.message.length < 200, "${error.message.length} characters")
        assertTrue(error.path.orEmpty().length > 100_000, "the path stays whole")
        val recovered = result.validComponents.single()
        assertEquals("Label", recovered["component"]?.jsonPrimitive?.content)
        assertEquals("kept", recovered["text"]?.jsonPrimitive?.content)
        assertTrue(key !in recovered)
    }

    @Test
    fun unallowedErrorsCarryTheirCodeAsDetailCode() {
        val parent =
            strictErrors(
                    custom,
                    node("root", "Row", listOf("invalid_header")),
                    node("invalid_header", "ColumnHeader"),
                )
                .single()
        assertEquals(A2uiError.UNALLOWED_PARENT, parent.detailCode)
        val child =
            strictErrors(custom, node("root", "RestrictedBox", listOf("v1")), node("v1", "Video"))
                .single()
        assertEquals(A2uiError.UNALLOWED_CHILD, child.detailCode)
    }

    /**
     * #1574: a list slot of 5,000 disallowed children reports at most the cap, each at its index.
     */
    @Test
    fun aHugeListOfDisallowedChildrenIsReportedAtMostUpToTheCapAtTheirIndexes() {
        val videos = (0 until 5_000).map { node("v$it", "Video") }
        val parent = node("root", "RestrictedBox", (0 until 5_000).map { "v$it" })
        val errors = strictErrors(custom, parent, *videos.toTypedArray())
        assertEquals(MAX_COMPOSITION_ERRORS + 1, errors.size)
        val children = errors.filter { it.code == A2uiError.UNALLOWED_CHILD }
        assertEquals(
            (0 until MAX_COMPOSITION_ERRORS).map { "/components/0/children/$it" },
            children.take(MAX_COMPOSITION_ERRORS).map { it.path },
        )
        assertTrue(errors.none { "-1" in it.path })
    }

    // ---- #2035 (RG-02): ComponentOntology, RcCatalog.ontologyOf, & nested containment ----

    @Test
    fun rcCatalogOntologyOfParsesKspAllOfAndCodeFirstFlatSchemas() {
        val kspDoc =
            Json.parseToJsonElement(
                    """
                {
                  "catalogId": "urn:test:ksp:1.0.0",
                  "protocolVersion": "1.0",
                  "components": {
                    "NavBar": {
                      "allOf": [
                        { "${'$'}ref": "common_types.json#/${'$'}defs/ComponentCommon" },
                        {
                          "properties": {
                            "component": { "const": "NavBar" },
                            "content": {
                              "${'$'}ref": "$childList",
                              "x-scope": "RowScope"
                            },
                            "weight": {
                              "type": "number",
                              "x-requiresScope": ["ColumnScope", "RowScope"]
                            }
                          }
                        }
                      ],
                      "allowedChildren": ["NavBarItem"],
                      "metadata": {
                        "extensions": {
                          "anysdui_ontology": {
                            "role": "navigation",
                            "traits": ["bounded_children", "has_children"],
                            "valueType": "string"
                          }
                        }
                      }
                    }
                  }
                }
                """
                        .trimIndent()
                )
                .jsonObject
        val kspCatalog = RcCatalog.fromJson(kspDoc)
        assertEquals(
            ComponentOntology(
                role = "navigation",
                traits = setOf("bounded_children", "has_children"),
                valueType = "string",
                allowedParents = null,
                allowedChildren = setOf("NavBarItem"),
                propertyScopes = mapOf("content" to "RowScope"),
                propertyRequiredScopes = mapOf("weight" to setOf("ColumnScope", "RowScope")),
            ),
            kspCatalog.ontologyOf("NavBar"),
        )
        assertEquals(ComponentOntology.EMPTY, kspCatalog.ontologyOf("Unknown"))

        val codeFirstDoc =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:test:codefirst:1.0.0",
                      "protocolVersion": "1.0",
                      "components": {
                        "NavBarItem": {
                          "type": "object",
                          "allowedParents": ["NavBar"],
                          "metadata": {
                            "extensions": {
                              "anysdui_ontology": {
                                "role": "navigation",
                                "traits": ["interactive", "requires_parent"]
                              }
                            }
                          },
                          "properties": {
                            "id": { "${'$'}ref": "common_types.json#/${'$'}defs/ComponentId" },
                            "component": { "const": "NavBarItem" },
                            "badge": {
                              "${'$'}ref": "common_types.json#/${'$'}defs/Child",
                              "x-scope": "BoxScope",
                              "x-requiresScope": ["RowScope"]
                            }
                          }
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject
        val codeFirstCatalog = RcCatalog.fromJson(codeFirstDoc)
        assertEquals(
            ComponentOntology(
                role = "navigation",
                traits = setOf("interactive", "requires_parent"),
                valueType = null,
                allowedParents = setOf("NavBar"),
                allowedChildren = null,
                propertyScopes = mapOf("badge" to "BoxScope"),
                propertyRequiredScopes = mapOf("badge" to setOf("RowScope")),
            ),
            codeFirstCatalog.ontologyOf("NavBarItem"),
        )
    }

    @Test
    fun rcCatalogOntologyOfFallsBackToEmptyForLegacyAndThirdPartyExtensions() {
        val doc =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:test:legacy:1.0.0",
                      "protocolVersion": "1.0",
                      "components": {
                        "LegacyText": {
                          "type": "object",
                          "metadata": {
                            "extensions": {
                              "vendor_extra": { "nested": [1, 2, 3], "role": 999 }
                            }
                          },
                          "properties": { "text": { "type": "string" } }
                        },
                        "LegacySidebar": {
                          "type": "object",
                          "allowedParents": ["Column"]
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject
        val catalog = RcCatalog.fromJson(doc)
        assertEquals(ComponentOntology.EMPTY, catalog.ontologyOf("LegacyText"))
        assertEquals(
            ComponentOntology(allowedParents = setOf("Column")),
            catalog.ontologyOf("LegacySidebar"),
        )
    }

    @Test
    fun rcCatalogRefusesMalformedAnysduiOntologyAndContainmentFields() {
        fun parse(componentsJson: String): RcCatalog =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        """
                    {
                      "catalogId": "urn:test:malformed:1.0.0",
                      "protocolVersion": "1.0",
                      "components": { $componentsJson }
                    }
                    """
                    )
                    .jsonObject
            )

        val badMetadataEntries =
            listOf(
                """"A": {"metadata": {"extensions": {"anysdui_ontology": []}}}""",
                """"A": {"metadata": {"extensions": {"anysdui_ontology": {"traits": []}}}}""",
                """"A": {"metadata": {"extensions": {"anysdui_ontology": {"role": 42, "traits": []}}}}""",
                """"A": {"metadata": {"extensions": {"anysdui_ontology": {"role": "unknown_role", "traits": []}}}}""",
                """"A": {"metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": "bad"}}}}""",
                """"A": {"metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": [1]}}}}""",
                """"A": {"metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": [], "valueType": "object"}}}}""",
            )
        for (entry in badMetadataEntries) {
            assertFailsWith<RcCatalogMetadataException>(entry) { parse(entry) }
        }

        val badCatalogEntries =
            listOf(
                """"A": {"allowedParents": "Column"}""",
                """"A": {"allowedChildren": [123]}""",
                """"A": {"properties": {"c": {"x-scope": 42}}}""",
                """"A": {"properties": {"w": {"x-requiresScope": "RowScope"}}}""",
                """"A": {"properties": {"w": {"x-requiresScope": [123]}}}""",
            )
        for (entry in badCatalogEntries) {
            assertFailsWith<RcCatalogException>(entry) { parse(entry) }
        }
    }

    @Test
    fun strictRejectsSurfaceOnlyChildUnderNestedParent() {
        val tabsCatalog =
            CatalogValidator.fromJsonString(
                """
                {
                  "catalogId": "tabs",
                  "components": {
                    "Tabs": {
                      "type": "object",
                      "properties": {
                        "tabs": {
                          "type": "array",
                          "items": {
                            "${'$'}ref": "#/${'$'}defs/TabItem"
                          }
                        }
                      }
                    },
                    "Banner": { "allowedParents": ["Surface"] },
                    "Text": { "type": "object" }
                  },
                  "${'$'}defs": {
                    "TabItem": {
                      "type": "object",
                      "properties": {
                        "title": { "type": "string" },
                        "child": { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/Child" }
                      }
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val tabsNode = buildJsonObject {
            put("id", "root")
            put("component", "Tabs")
            put(
                "tabs",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("title", "Tab 1")
                            put("child", "banner_1")
                        }
                    )
                },
            )
        }
        val result =
            tabsCatalog.validateTree(
                listOf(tabsNode, node("banner_1", "Banner")),
                "s1",
                ValidationMode.STRICT,
                "tabs",
            )
        assertFalse(result.isValid)
        assertEquals(emptyList(), result.validComponents)
        val error = result.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, error.code)
        assertEquals("/components/1", error.path)
        assertTrue("'Surface'" in error.message, error.message)
    }

    @Test
    fun strictEnforcesNestedTabsAndDefsBackedSlotContainmentAcrossSingleAndComposite() {
        val childRef = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/Child"
        val hostCatalog =
            CatalogValidator.fromJsonString(
                """
                {
                  "catalogId": "host",
                  "components": {
                    "Tabs": {
                      "type": "object",
                      "allowedChildren": ["TabContent"],
                      "properties": {
                        "tabs": {
                          "type": "array",
                          "items": { "${'$'}ref": "#/${'$'}defs/TabItem" }
                        }
                      }
                    },
                    "TabContent": { "type": "object" },
                    "TabOnlyItem": { "allowedParents": ["Tabs"] },
                    "Video": { "type": "object" }
                  },
                  "${'$'}defs": {
                    "TabItem": {
                      "type": "object",
                      "properties": {
                        "title": { "type": "string" },
                        "child": { "${'$'}ref": "$childRef" }
                      }
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val otherCatalog =
            CatalogValidator.fromJsonString(
                """
                {
                  "catalogId": "other",
                  "components": {
                    "ForeignCard": { "allowedParents": ["Column"] },
                    "TabOnlyForeign": { "allowedParents": ["Tabs"] }
                  }
                }
                """
                    .trimIndent()
            )

        fun tabsWithChild(childId: String, childCatalogId: String? = null): List<JsonObject> =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Tabs")
                    put(
                        "tabs",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("title", "First")
                                    put("child", childId)
                                }
                            )
                        },
                    )
                },
                buildJsonObject {
                    put("id", childId)
                    put(
                        "component",
                        when (childId) {
                            "v1" -> "Video"
                            "fc" -> "ForeignCard"
                            "tof" -> "TabOnlyForeign"
                            else -> "TabContent"
                        },
                    )
                    childCatalogId?.let { put("catalogId", it) }
                },
            )

        // Single-catalog STRICT refusal of disallowed nested child with exact JSON Pointer.
        val singleResult =
            hostCatalog.validateTree(tabsWithChild("v1"), "s1", ValidationMode.STRICT, "host")
        assertFalse(singleResult.isValid)
        assertEquals(emptyList(), singleResult.validComponents)
        val childError = singleResult.errors.single()
        assertEquals(A2uiError.UNALLOWED_CHILD, childError.code)
        assertEquals("/components/0/tabs/0/child", childError.path)

        // Single-catalog valid nested child passes STRICT.
        assertTrue(
            hostCatalog
                .validateTree(tabsWithChild("ok"), "s1", ValidationMode.STRICT, "host")
                .isValid
        )

        // CompositeCatalogValidator enforces nested $defs-backed containment across catalogs.
        val composite = CompositeCatalogValidator.of(hostCatalog, otherCatalog)
        val compositeResult =
            composite.validateTree(
                tabsWithChild("fc", "other"),
                "s1",
                ValidationMode.STRICT,
                "host",
            )
        assertFalse(compositeResult.isValid)
        assertEquals(emptyList(), compositeResult.validComponents)
        assertEquals(
            setOf(A2uiError.UNALLOWED_CHILD, A2uiError.UNALLOWED_PARENT),
            compositeResult.errors.map { it.code }.toSet(),
        )
        assertEquals(
            "/components/0/tabs/0/child",
            compositeResult.errors.first { it.code == A2uiError.UNALLOWED_CHILD }.path,
        )
        assertEquals(
            "/components/1",
            compositeResult.errors.first { it.code == A2uiError.UNALLOWED_PARENT }.path,
        )
    }

    @Test
    fun parsesAndValidatesComponentOntologyParamOrder() {
        val valid =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        """
                        {
                          "protocolVersion": "1.0",
                          "catalogId": "urn:test:param-order",
                          "components": {
                            "CustomButton": {
                              "type": "object",
                              "metadata": {
                                "extensions": {
                                  "anysdui_ontology": {
                                    "role": "action",
                                    "traits": ["interactive", "primary_action"],
                                    "paramOrder": ["onClick", "text", "enabled"]
                                  }
                                }
                              },
                              "properties": {
                                "component": { "const": "CustomButton" },
                                "text": { "type": "string" },
                                "enabled": { "type": "boolean" },
                                "onClick": { "type": "object" }
                              }
                            }
                          }
                        }
                        """
                    )
                    .jsonObject
            )
        assertEquals(
            listOf("onClick", "text", "enabled"),
            valid.ontologyOf("CustomButton").paramOrder,
        )

        assertFailsWith<RcCatalogMetadataException> {
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        """
                        {
                          "protocolVersion": "1.0",
                          "catalogId": "urn:test:bad-param-order",
                          "components": {
                            "Bad": {
                              "type": "object",
                              "metadata": {
                                "extensions": {
                                  "anysdui_ontology": {
                                    "role": "action",
                                    "paramOrder": "not-an-array"
                                  }
                                }
                              }
                            }
                          }
                        }
                        """
                    )
                    .jsonObject
            )
        }
        assertFailsWith<RcCatalogMetadataException> {
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        """
                        {
                          "protocolVersion": "1.0",
                          "catalogId": "urn:test:empty-param-order",
                          "components": {
                            "Bad": {
                              "type": "object",
                              "metadata": {
                                "extensions": {
                                  "anysdui_ontology": {
                                    "role": "action",
                                    "paramOrder": ["text", ""]
                                  }
                                }
                              }
                            }
                          }
                        }
                        """
                    )
                    .jsonObject
            )
        }
    }
}
