package dev.fediim.anysdui.runtime.codefirst

import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #1447: the document a code-first catalog builds from its declarations. */
class CodeFirstSchemaTest {

    private fun card(vararg extra: ComponentProperty) =
        CodeFirstComponent(
            name = "Card",
            description = "A card.",
            properties =
                listOf(
                    ComponentProperty.string("title", "The title.", required = true),
                    ComponentProperty.dynamicString("value", "The value."),
                    ComponentProperty.childList(description = "The content.", required = true),
                ) + extra,
            content = { _, _ -> },
        )

    private fun catalog(vararg extra: ComponentProperty) =
        CodeFirstCatalog("urn:test:card", listOf(card(*extra)))

    @Test
    fun documentLoadsAndListsExactlyTheDeclaredProperties() {
        val loaded = RcCatalog.fromJson(catalog().document, protocolVersion = "1.0")
        val entry = loaded.components.getValue("Card")
        assertEquals(
            setOf("component", "title", "value", "children"),
            entry.getValue("properties").jsonObject.keys,
        )
        assertEquals(
            listOf("component", "title", "children"),
            entry.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun propertyKindsGiveTheirSchemas() {
        val schema =
            catalog(
                    ComponentProperty.enum("size", "Size.", listOf("s", "m")),
                    ComponentProperty.custom(
                        "weight",
                        "Flex weight.",
                        JsonObject(mapOf("type" to JsonPrimitive("number"))),
                    ),
                    ComponentProperty.action(description = "Tap."),
                )
                .document
                .getValue("components")
                .jsonObject
                .getValue("Card")
                .jsonObject
                .getValue("properties")
                .jsonObject
        assertEquals(
            JsonArray(listOf(JsonPrimitive("s"), JsonPrimitive("m"))),
            schema.getValue("size").jsonObject["enum"],
        )
        assertEquals("number", schema.getValue("weight").jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(
            "common_types.json#/\$defs/Action",
            schema.getValue("action").jsonObject["\$ref"]?.jsonPrimitive?.content,
        )
        assertNull(schema.getValue("title").jsonObject["\$ref"])
    }

    @Test
    fun sameDeclarationsGiveEqualDocuments() {
        assertEquals(catalog().document, catalog().document)
    }
}
