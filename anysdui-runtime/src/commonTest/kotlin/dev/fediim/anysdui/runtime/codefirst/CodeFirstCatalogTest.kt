package dev.fediim.anysdui.runtime.codefirst

import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** #1447: construction refusals and validation against the generated document. */
class CodeFirstCatalogTest {

    private fun component(name: String, vararg properties: ComponentProperty) =
        CodeFirstComponent(name, "A $name.", properties.toList(), content = { _, _ -> })

    private fun message(block: () -> Unit): String =
        assertFailsWith<IllegalArgumentException> { block() }.message.orEmpty()

    @Test
    fun duplicateComponentNameIsRefused() {
        assertTrue(
            "'Badge'" in
                message {
                    CodeFirstCatalog("urn:t", listOf(component("Badge"), component("Badge")))
                }
        )
    }

    @Test
    fun duplicatePropertyNameIsRefused() {
        val message = message {
            component(
                "Badge",
                ComponentProperty.string("label", "a"),
                ComponentProperty.string("label", "b"),
            )
        }
        assertTrue("'label'" in message, message)
    }

    @Test
    fun badNamesAreRefused() {
        message { component("1x") }
        message { ComponentProperty.string("1x", "x") }
        assertTrue("component" in message { ComponentProperty.string("component", "x") })
    }

    private fun handWritten(name: String, propertyKey: String) =
        object : CatalogComponent {
            override val name = name
            override val schema = buildJsonObject {
                put("properties", buildJsonObject { put(propertyKey, buildJsonObject {}) })
            }

            override fun isReady(node: ComponentNode, scope: RenderScope) = true

            @androidx.compose.runtime.Composable
            override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    @Test
    fun handWrittenComponentsMeetTheIdentifierRule() {
        assertTrue("'1x'" in message { CodeFirstCatalog("urn:t", listOf(handWritten("1x", "a"))) })
        assertTrue("'2y'" in message { CodeFirstCatalog("urn:t", listOf(handWritten("Ok", "2y"))) })
        CodeFirstCatalog("urn:t", listOf(handWritten("Ok", "label")))
    }

    @Test
    fun rendererLackingAListedComponentIsNamed() {
        val loaded =
            CodeFirstCatalog("urn:t", listOf(component("Badge"), component("Other"))).document.let {
                RcCatalog.fromJson(it, protocolVersion = "1.0")
            }
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:r"
                override val supportedComponentNames = setOf("Badge")

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        assertTrue("'Other'" in message { loaded.componentsRenderedBy(renderer) })
    }

    private fun validate(
        registration: dev.fediim.anysdui.validation.CatalogRegistration<*>,
        node: JsonObject,
    ) = registration.validator.validateTree(listOf(node), "s", ValidationMode.STRICT, "urn:t")

    @Test
    fun missingRequiredPropertyIsRejected() {
        val registration =
            CodeFirstCatalog(
                    "urn:t",
                    listOf(component("Badge", ComponentProperty.string("title", "t", true))),
                )
                .registration()
        val bad = buildJsonObject {
            put("id", "root")
            put("component", "Badge")
        }
        val good = buildJsonObject {
            put("id", "root")
            put("component", "Badge")
            put("title", "x")
        }
        val errors = validate(registration, bad).errors
        assertTrue(errors.any { "title" in it.toString() }, errors.toString())
        assertEquals(emptyList(), validate(registration, good).errors)
    }

    @Test
    fun undeclaredWeightFollowsTheValidator() {
        val without = CodeFirstCatalog("urn:t", listOf(component("Badge"))).registration()
        val with =
            CodeFirstCatalog(
                    "urn:t",
                    listOf(
                        component(
                            "Badge",
                            ComponentProperty.custom(
                                "weight",
                                "w",
                                JsonObject(mapOf("type" to JsonPrimitive("number"))),
                            ),
                        )
                    ),
                )
                .registration()
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Badge")
            put("weight", 1)
        }
        // Observed: STRICT rejects a property the component does not declare, `weight` included.
        val errors = validate(without, node).errors
        assertTrue(
            errors.any { "Unknown property 'weight' for component 'Badge'" in it.toString() },
            errors.toString(),
        )
        assertEquals(emptyList(), validate(with, node).errors)
    }

    @Test
    fun leafDefinitionRefIsInlinedAndNonLeafRefStays() {
        fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject
        val base =
            RcCatalog(
                catalogId = "urn:b",
                protocolVersion = "1.0",
                components =
                    mapOf(
                        "Box" to
                            obj(
                                """{"properties":{
                                    "w":{"${'$'}ref":"#/${'$'}defs/W","description":"mine"},
                                    "n":{"${'$'}ref":"#/${'$'}defs/N"}}}"""
                            )
                    ),
                functions = emptyMap(),
                theme = JsonObject(emptyMap()),
                definitions =
                    obj(
                        """{"W":{"type":"number"},
                            "N":{"properties":{"x":{"type":"string"}}}}"""
                    ),
                instructions = null,
                declaredProtocolVersion = "1.0",
            )
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:r"
                override val supportedComponentNames = setOf("Box")

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val components = base.componentsRenderedBy(renderer)
        CodeFirstCatalog("urn:t", components)
        val properties = components.single().schema["properties"] as JsonObject
        val w = properties["w"] as JsonObject
        assertEquals(JsonPrimitive("number"), w["type"])
        assertEquals(JsonPrimitive("mine"), w["description"])
        assertEquals(null, w["\$ref"])
        assertEquals(obj("""{"${'$'}ref":"#/${'$'}defs/N"}"""), properties["n"])
    }

    @Test
    fun titleAndDescriptionAreWrittenIntoTheDocument() {
        val components = listOf(component("Badge"))
        val both = CodeFirstCatalog("urn:t", components, title = "T", description = "D").document
        assertEquals(JsonPrimitive("T"), both["title"])
        assertEquals(JsonPrimitive("D"), both["description"])
        assertEquals(
            listOf("catalogId", "title", "description"),
            both.keys.toList().let { it.subList(it.indexOf("catalogId"), it.size).take(3) },
        )
        val titleOnly = CodeFirstCatalog("urn:t", components, title = "T").document
        assertEquals(JsonPrimitive("T"), titleOnly["title"])
        assertTrue("description" !in titleOnly)
        val empty = CodeFirstCatalog("urn:t", components, title = "", description = "").document
        assertTrue("title" !in empty && "description" !in empty)
    }

    @Test
    fun documentIsUnchangedWithoutTitleAndDescription() {
        val badge = component("Badge", ComponentProperty.string("label", "l", true))
        val before =
            RcCatalog(
                    catalogId = "urn:t",
                    protocolVersion = "1.0",
                    components = mapOf(badge.name to badge.schema),
                    functions = emptyMap(),
                    theme = JsonObject(emptyMap()),
                    definitions = JsonObject(emptyMap()),
                    instructions = "i",
                    declaredProtocolVersion = "1.0",
                )
                .toSchema()
        val plain = CodeFirstCatalog("urn:t", listOf(badge), instructions = "i").document
        assertEquals(before.toString(), plain.toString())
        fun titled() = CodeFirstCatalog("urn:t", listOf(badge), emptyMap(), "i", "T", "D")
        assertEquals(titled().document.toString(), titled().document.toString())
        assertEquals(before, JsonObject(titled().document - "title" - "description"))
    }

    @Test
    fun titledCatalogStillValidatesInStrictMode() {
        val registration =
            CodeFirstCatalog(
                    "urn:t",
                    listOf(component("Badge", ComponentProperty.string("label", "l", true))),
                    title = "T",
                    description = "D",
                )
                .registration()
        val bad = buildJsonObject {
            put("id", "root")
            put("component", "Badge")
        }
        val good = buildJsonObject {
            put("id", "root")
            put("component", "Badge")
            put("label", "x")
        }
        val errors = validate(registration, bad).errors
        assertTrue(errors.any { "label" in it.toString() }, errors.toString())
        assertEquals(emptyList(), validate(registration, good).errors)
    }

    @Test
    fun componentOntologyAndContainmentAreEmittedAndValidated() {
        val navItem =
            CodeFirstComponent(
                name = "NavItem",
                description = "Navigation item.",
                properties =
                    listOf(
                        ComponentProperty.dynamicString("value", "Selected key.", required = true),
                        ComponentProperty.action("onClick", "Tap action.", required = true),
                    ),
                role = SduiSemanticRole.NAVIGATION,
                traits = setOf("two_way"),
                valueType = "string",
                allowedParents = listOf("NavBar"),
            ) { _, _ ->
            }
        val navBar =
            CodeFirstComponent(
                name = "NavBar",
                description = "Navigation bar.",
                properties =
                    listOf(
                        ComponentProperty.childList(description = "Items.", required = true)
                            .withScope("RowScope")
                    ),
                role = SduiSemanticRole.NAVIGATION,
                allowedParents = listOf("Surface"),
                allowedChildren = listOf("NavItem"),
            ) { _, _ ->
            }
        val weighted =
            ComponentProperty.custom(
                    "weight",
                    "Flex weight.",
                    JsonObject(mapOf("type" to JsonPrimitive("number"))),
                )
                .withRequiredScopes("RowScope", "ColumnScope", "RowScope")
        val childSlot = ComponentProperty.child(description = "Single child.", scope = "BoxScope")

        val catalog = CodeFirstCatalog("urn:test:ont", listOf(navBar, navItem))
        val loaded = RcCatalog.fromJson(catalog.document, protocolVersion = "1.0")

        val barOnt =
            loaded
                .componentMetadata("NavBar")!!
                .getValue("extensions")
                .jsonObject
                .getValue("anysdui_ontology")
                .jsonObject
        assertEquals("navigation", barOnt.getValue("role").jsonPrimitive.content)
        assertEquals(
            listOf("bounded_children", "has_children", "requires_parent"),
            barOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
        )
        assertNull(barOnt["valueType"])

        val itemOnt =
            loaded
                .componentMetadata("NavItem")!!
                .getValue("extensions")
                .jsonObject
                .getValue("anysdui_ontology")
                .jsonObject
        assertEquals("navigation", itemOnt.getValue("role").jsonPrimitive.content)
        assertEquals(
            listOf("interactive", "requires_parent", "two_way"),
            itemOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("string", itemOnt.getValue("valueType").jsonPrimitive.content)

        val barProps = loaded.components.getValue("NavBar").getValue("properties").jsonObject
        assertEquals(
            "RowScope",
            barProps.getValue("children").jsonObject.getValue("x-scope").jsonPrimitive.content,
        )
        assertEquals(
            listOf("ColumnScope", "RowScope"),
            weighted.schema.getValue("x-requiresScope").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("BoxScope", childSlot.schema.getValue("x-scope").jsonPrimitive.content)
        assertEquals(
            "common_types.json#/\$defs/Child",
            childSlot.schema.getValue("\$ref").jsonPrimitive.content,
        )

        val barEntry = loaded.components.getValue("NavBar")
        assertEquals(
            listOf("Surface"),
            barEntry.getValue("allowedParents").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("NavItem"),
            barEntry.getValue("allowedChildren").jsonArray.map { it.jsonPrimitive.content },
        )

        val registration = catalog.registration()
        val validTree =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "NavBar")
                    put(
                        "children",
                        kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("i1"))),
                    )
                },
                buildJsonObject {
                    put("id", "i1")
                    put("component", "NavItem")
                    put("value", "home")
                    put(
                        "onClick",
                        buildJsonObject { put("event", buildJsonObject { put("name", "go") }) },
                    )
                },
            )
        assertEquals(
            emptyList(),
            registration.validator
                .validateTree(validTree, "s", ValidationMode.STRICT, "urn:test:ont")
                .errors,
        )
        val misplacedItemAsRoot =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "NavItem")
                    put("value", "home")
                    put(
                        "onClick",
                        buildJsonObject { put("event", buildJsonObject { put("name", "go") }) },
                    )
                }
            )
        val rootErrors =
            registration.validator
                .validateTree(misplacedItemAsRoot, "s", ValidationMode.STRICT, "urn:test:ont")
                .errors
        assertTrue(
            rootErrors.isNotEmpty(),
            "NavItem with allowedParents=[NavBar] must be refused at root",
        )
    }

    @Test
    fun componentOntologyAndScopeGuardsRejectInvalidInputs() {
        assertFailsWith<IllegalArgumentException> {
            CodeFirstComponent(
                name = "Bad",
                description = "Missing role.",
                properties = emptyList(),
                traits = setOf("card"),
            ) { _, _ ->
            }
        }
        assertFailsWith<IllegalArgumentException> {
            CodeFirstComponent(
                name = "Bad",
                description = "Missing role for valueType.",
                properties = emptyList(),
                valueType = "string",
            ) { _, _ ->
            }
        }
        assertFailsWith<IllegalArgumentException> {
            CodeFirstComponent(
                name = "Bad",
                description = "Invalid valueType.",
                properties = emptyList(),
                role = SduiSemanticRole.INPUT,
                valueType = "object",
            ) { _, _ ->
            }
        }
        assertFailsWith<IllegalArgumentException> {
            CodeFirstComponent(
                name = "Bad",
                description = "Empty parents.",
                properties = emptyList(),
                allowedParents = emptyList(),
            ) { _, _ ->
            }
        }
        assertFailsWith<IllegalArgumentException> {
            CodeFirstComponent(
                name = "Bad",
                description = "Invalid child id.",
                properties = emptyList(),
                allowedChildren = listOf("Bad-Child"),
            ) { _, _ ->
            }
        }
        assertFailsWith<IllegalArgumentException> {
            ComponentProperty.childList(description = "c").withScope(" ")
        }
        assertFailsWith<IllegalArgumentException> {
            ComponentProperty.string("s", "d").withRequiredScopes(" ")
        }

        // paramOrder is emitted in declared property order excluding modifier when role != null,
        // and omitted when role == null.
        val orderedDoc =
            CodeFirstCatalog(
                    "urn:t:order",
                    listOf(
                        CodeFirstComponent(
                            name = "ActionCard",
                            description = "Ordered card",
                            properties =
                                listOf(
                                    ComponentProperty.string("modifier", "Mod"),
                                    ComponentProperty.string("title", "Title", required = true),
                                    ComponentProperty.action("onClick", "Click"),
                                ),
                            role = SduiSemanticRole.ACTION,
                            content = { _, _ -> },
                        ),
                        component("PlainBadge", ComponentProperty.string("text", "Text")),
                    ),
                )
                .document
        val actionMeta =
            orderedDoc
                .getValue("components")
                .jsonObject
                .getValue("ActionCard")
                .jsonObject
                .getValue("metadata")
                .jsonObject
                .getValue("extensions")
                .jsonObject
                .getValue("anysdui_ontology")
                .jsonObject
        assertEquals(
            listOf("title", "onClick"),
            actionMeta.getValue("paramOrder").jsonArray.map { it.jsonPrimitive.content },
        )
        assertNull(
            orderedDoc
                .getValue("components")
                .jsonObject
                .getValue("PlainBadge")
                .jsonObject["metadata"]
        )
    }
}
