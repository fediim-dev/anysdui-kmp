package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.composite.SduiTreeBuilder.h
import dev.fediim.anysdui.agent.composite.SduiTreeBuilder.propMarker
import dev.fediim.anysdui.agent.composite.SduiTreeBuilder.slotMarker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class BuiltInCompositesTest {

    @Test
    fun `SduiTreeBuilder flatten produces deterministic prefix__type_n IDs and pre-order output`() {
        val tree =
            h(
                component = "Column",
                children =
                    listOf(
                        h("Text", props = mapOf("text" to JsonPrimitive("One"))),
                        h("Text", props = mapOf("text" to JsonPrimitive("Two"))),
                        slotMarker("extra"),
                        h(
                            component = "Card",
                            namedSlots =
                                mapOf(
                                    "child" to
                                        h("Text", props = mapOf("text" to JsonPrimitive("Inside")))
                                ),
                        ),
                    ),
            )

        val first = SduiTreeBuilder.flatten(tree, rootId = "hero")
        val second = SduiTreeBuilder.flatten(tree, rootId = "hero")
        assertEquals(first, second, "Repeated flatten calls must be deterministic")

        val ids = first.map { it.getValue("id").jsonPrimitive.content }
        assertEquals(
            listOf("hero", "hero__Text_1", "hero__Text_2", "hero__Card_1", "hero__Text_3"),
            ids,
        )
        val rootChildren = first[0].getValue("children").jsonArray
        assertEquals("hero__Text_1", rootChildren[0].jsonPrimitive.content)
        assertEquals("hero__Text_2", rootChildren[1].jsonPrimitive.content)
        assertEquals(buildJsonObject { put("\$slot", "extra") }, rootChildren[2])
        assertEquals("hero__Card_1", rootChildren[3].jsonPrimitive.content)
        assertEquals("hero__Text_3", first[3].getValue("child").jsonPrimitive.content)
    }

    @Test
    fun `SduiTreeBuilder avoids colliding with explicit IDs and supports namedListSlots`() {
        val tree =
            h(
                component = "M3TopAppBar",
                id = "bar",
                props = mapOf("title" to propMarker("title")),
                namedListSlots =
                    mapOf(
                        "actions" to
                            listOf(
                                h(
                                    "Text",
                                    id = "bar__Text_1",
                                    props = mapOf("text" to JsonPrimitive("A")),
                                ),
                                h("Text", props = mapOf("text" to JsonPrimitive("B"))),
                            )
                    ),
            )

        val flat = SduiTreeBuilder.flatten(tree)
        val ids = flat.map { it.getValue("id").jsonPrimitive.content }
        assertEquals(listOf("bar", "bar__Text_1", "bar__Text_2"), ids)
        val actions = flat[0].getValue("actions").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("bar__Text_1", "bar__Text_2"), actions)
    }

    @Test
    fun `SduiTreeBuilder rejects invalid inputs, duplicate explicit IDs, collisions, and oversized trees`() {
        assertFailsWith<IllegalArgumentException> { h("   ") }
        assertFailsWith<IllegalArgumentException> { h("Text", id = "  ") }
        assertFailsWith<IllegalArgumentException> { h("Column", childrenSlot = "") }
        assertFailsWith<IllegalArgumentException> {
            h("Column", childrenSlot = "id", children = listOf(h("Text")))
        }
        assertFailsWith<IllegalArgumentException> {
            h("Column", childrenSlot = "component", children = listOf(h("Text")))
        }
        assertFailsWith<IllegalArgumentException> {
            h("Text", props = mapOf("id" to JsonPrimitive("x")))
        }
        assertFailsWith<IllegalArgumentException> {
            h("Text", props = mapOf("component" to JsonPrimitive("Text")))
        }
        assertFailsWith<IllegalArgumentException> {
            h(
                component = "Column",
                props = mapOf("children" to JsonArray(emptyList())),
                children = listOf(h("Text")),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            h(
                component = "Card",
                props = mapOf("child" to JsonPrimitive("x")),
                namedSlots = mapOf("child" to h("Text")),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            h(
                component = "Column",
                children = listOf(h("Text")),
                namedSlots = mapOf("children" to h("Text")),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            h(
                component = "Column",
                children = listOf(h("Text")),
                namedListSlots = mapOf("children" to listOf(h("Text"))),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            h(
                component = "Card",
                namedSlots = mapOf("child" to h("Text")),
                namedListSlots = mapOf("child" to listOf(h("Text"))),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            h("Card", namedSlots = mapOf(" " to h("Text")))
        }
        assertFailsWith<IllegalArgumentException> {
            h("Card", namedSlots = mapOf("id" to h("Text")))
        }
        assertFailsWith<IllegalArgumentException> {
            h("Card", namedListSlots = mapOf(" " to listOf(h("Text"))))
        }
        assertFailsWith<IllegalArgumentException> {
            h("Card", namedListSlots = mapOf("component" to listOf(h("Text"))))
        }
        assertFailsWith<IllegalArgumentException> {
            h(
                "Card",
                props = mapOf("actions" to JsonArray(emptyList())),
                namedListSlots = mapOf("actions" to listOf(h("Text"))),
            )
        }
        assertFailsWith<IllegalArgumentException> { propMarker(" ") }
        assertFailsWith<IllegalArgumentException> { slotMarker("") }

        val validTree = h("Column", children = listOf(h("Text"), h("Text")))
        assertFailsWith<IllegalArgumentException> {
            SduiTreeBuilder.flatten(validTree, rootId = " ")
        }
        assertFailsWith<IllegalArgumentException> {
            SduiTreeBuilder.flatten(validTree, maxComponents = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            SduiTreeBuilder.flatten(validTree, maxComponents = 2)
        }

        val duplicateIds =
            h(
                component = "Column",
                children = listOf(h("Text", id = "dup"), h("Text", id = "dup")),
            )
        assertFailsWith<IllegalArgumentException> { SduiTreeBuilder.flatten(duplicateIds) }

        val collidesWithRoot = h(component = "Column", children = listOf(h("Text", id = "root")))
        assertFailsWith<IllegalArgumentException> {
            SduiTreeBuilder.flatten(collidesWithRoot, rootId = "root")
        }
    }

    @Test
    fun `BuiltInComposites exposes all five composites for basic and material3 and expands deterministically`() {
        for (catalogId in
            listOf(BuiltInComposites.BASIC_CATALOG_ID, BuiltInComposites.MATERIAL3_CATALOG_ID)) {
            val registry = BuiltInComposites.forCatalog(catalogId)
            assertEquals(BuiltInComposites.NAMES, registry.definitions.keys)
            val expander = CompositeExpander(registry)

            for (name in BuiltInComposites.NAMES) {
                val instance = buildJsonObject {
                    put("id", "root")
                    put("\$composite", name)
                    putJsonObject("props") {}
                }
                val first =
                    assertIs<CompositeExpansionResult.Expanded>(expander.expand(listOf(instance)))
                val second =
                    assertIs<CompositeExpansionResult.Expanded>(expander.expand(listOf(instance)))
                assertEquals(
                    first.components,
                    second.components,
                    "$catalogId::$name must expand deterministically",
                )
                assertTrue(first.components.isNotEmpty())
                assertEquals("root", first.components.first().getValue("id").jsonPrimitive.content)
            }
        }
        assertEquals(
            CompositeRegistry.EMPTY,
            BuiltInComposites.forCatalog("urn:example:unknown:1.0.0"),
        )
    }

    @Test
    fun `FormCard splices fields slot and mergeWith preserves user overrides`() {
        val registry = BuiltInComposites.forCatalog(BuiltInComposites.BASIC_CATALOG_ID)
        val expander = CompositeExpander(registry)
        val input =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("\$composite", "FormCard")
                    putJsonObject("props") {
                        put("title", "Contact")
                        put("submitLabel", "Send")
                    }
                    putJsonObject("slots") {
                        put("fields", buildJsonArray { add(JsonPrimitive("email_field")) })
                    }
                },
                buildJsonObject {
                    put("id", "email_field")
                    put("component", "TextField")
                    put("label", "Email")
                    put("value", "")
                },
            )
        val expanded = assertIs<CompositeExpansionResult.Expanded>(expander.expand(input))
        val column =
            expanded.components.first { it.getValue("component").jsonPrimitive.content == "Column" }
        val columnChildren = column.getValue("children").jsonArray.map { it.jsonPrimitive.content }
        assertTrue("email_field" in columnChildren)

        val userDef =
            CompositeDefinition(
                name = "MetricCard",
                properties = emptyMap(),
                body =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Text")
                            put("text", "Custom Metric")
                        }
                    ),
                rootId = "root",
                description = "User override",
            )
        val merged =
            BuiltInComposites.mergeWith(
                CompositeRegistry.fromDefinitions(listOf(userDef)),
                BuiltInComposites.BASIC_CATALOG_ID,
            )
        assertEquals(BuiltInComposites.NAMES, merged.definitions.keys)
        assertEquals("User override", merged.definitions.getValue("MetricCard").description)
        assertEquals(
            "Structured card with title, subtitle, optional form fields slot, and primary submit button.",
            merged.definitions.getValue("FormCard").description,
        )
    }
}
