package dev.fediim.anysdui.validation

import dev.fediim.anysdui.validation.validation.MAX_COMPONENT_ERRORS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1081: a `ChildList` array holds component id strings only, and a `Child`, `ChildList` or
 * `ComponentId` reference nested in a property's schema is checked like one at a component's top
 * level.
 */
class ChildReferenceShapeTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "urn:test:child-shapes",
          "DEFS": { "Section": { "type": "object", "properties": {
            "body": { "REF": "common_types.json#/DEFS/Child" },
            "rows": { "REF": "common_types.json#/DEFS/ChildList" },
            "owner": { "REF": "common_types.json#/DEFS/ComponentId" } } },
            "ComponentId": { "type": "string" } },
          "functions": {
            "focus": { "returnType": "string", "properties": { "args": { "type": "object", "properties": {
              "targets": { "REF": "common_types.json#/DEFS/ChildList" },
              "target": { "REF": "common_types.json#/DEFS/ComponentId" } } } } },
            "secret": { "returnType": "string", "allowedCallers": "agentOnly" } },
          "components": {
            "Text": { "type": "object", "properties": { "text": { "REF": "common_types.json#/DEFS/DynamicString" } } },
            "Column": { "type": "object", "properties": { "children": { "REF": "common_types.json#/DEFS/ChildList" } } },
            "Holder": { "type": "object", "properties": { "child": { "REF": "common_types.json#/DEFS/ComponentId" } } },
            "Tabs": { "type": "object", "properties": { "tabs": { "type": "array", "items": { "type": "object", "properties": {
              "title": { "REF": "common_types.json#/DEFS/DynamicString" },
              "child": { "REF": "common_types.json#/DEFS/Child" } } } } } },
            "Panel": { "type": "object", "properties": {
              "sections": { "type": "array", "items": { "REF": "#/DEFS/Section" } },
              "ids": { "type": "array", "items": { "REF": "#/DEFS/ComponentId" } },
              "lead": { "REF": "#/DEFS/Section" },
              "twice": { "allOf": [ { "oneOf": [ { "REF": "#/DEFS/Section" }, { "type": "object" } ] }, { "REF": "#/DEFS/Section" } ] },
              "footer": { "allOf": [ { "type": "object", "properties": { "child": { "REF": "common_types.json#/DEFS/Child" } } } ] },
              "either": { "oneOf": [ { "REF": "common_types.json#/DEFS/Child" }, { "type": "object" } ] },
              "any": { "anyOf": [ { "type": "object", "properties": { "child": { "REF": "common_types.json#/DEFS/Child" } } }, { "type": "object" } ] } } }
          } }"""
                .replace("REF", "\$ref")
                .replace("DEFS", "\$defs")
        )

    private fun node(json: String) = Json.parseToJsonElement(json) as JsonObject

    private fun strict(vararg nodes: JsonObject) =
        validator.validateTree(nodes.toList(), "s1", ValidationMode.STRICT).errors

    private val inlineText = node("""{"id": "title", "component": "Text", "text": "Hi"}""")

    private val notAnId: List<JsonElement> =
        listOf(
            inlineText,
            JsonPrimitive(5),
            JsonPrimitive(true),
            JsonNull,
            JsonArray(listOf(JsonPrimitive("a"))),
        )

    private fun column(vararg children: JsonElement) = buildJsonObject {
        put("id", "root")
        put("component", "Column")
        put("children", JsonArray(children.toList()))
    }

    // --- ChildList items ---

    @Test
    fun aChildListOfInlineComponentsIsRefusedAtTheItem() {
        val error = strict(column(inlineText)).single()
        assertEquals("/components/0/children/0", error.path)
        assertTrue(
            "component id string" in error.message && "an object" in error.message,
            error.message,
        )
        assertTrue(
            "'components'" in error.message,
            "the message says where the child goes: ${error.message}",
        )
    }

    @Test
    fun everyItemThatIsNotAStringIsRefusedAndTheStringsBesideItAreNot() {
        for (bad in notAnId) {
            val errors = strict(column(JsonPrimitive("a"), bad, JsonPrimitive("b")))
            assertEquals(listOf("/components/0/children/1"), errors.map { it.path }, "for $bad")
        }
    }

    @Test
    fun aChildListErrorNeverEchoesTheItem() {
        val big = buildJsonObject {
            put("id", "x")
            put("payload", "z".repeat(10_000))
        }
        val error = strict(column(big)).single()
        assertTrue("zzz" !in error.message && error.message.length < 200, error.message)
    }

    @Test
    fun idsATemplateAndAnEmptyListAreStillAccepted() {
        val a = node("""{"id": "a", "component": "Text"}""")
        assertEquals(emptyList(), strict(column(JsonPrimitive("a")), a).map { it.message })
        assertEquals(emptyList(), strict(column()).map { it.message })
        val template =
            node(
                """{"id": "root", "component": "Column", "children": {"componentId": "a", "path": "/rows"}}"""
            )
        assertEquals(emptyList(), strict(template, a).map { it.message })
    }

    @Test
    fun manyBadItemsAreCappedLikeAnyOtherComponentErrors() {
        val errors = validator.validateComponent(column(*Array(5_000) { inlineText }), "s1", 0)
        assertEquals(MAX_COMPONENT_ERRORS + 1, errors.size)
        assertTrue("more are not listed" in errors.last().message, errors.last().message)
    }

    // --- nested references ---

    private fun tabs(child: JsonElement) = buildJsonObject {
        put("id", "root")
        put("component", "Tabs")
        put(
            "tabs",
            JsonArray(
                listOf(
                    buildJsonObject {
                        put("title", "A")
                        put("child", child)
                    }
                )
            ),
        )
    }

    @Test
    fun aTabChildThatIsNotAStringIsRefusedAtItsPath() {
        for (bad in notAnId) {
            val error = strict(tabs(bad)).single()
            assertEquals("/components/0/tabs/0/child", error.path, "for $bad")
            assertTrue("Expected Child" in error.message && "Hi" !in error.message, error.message)
        }
    }

    @Test
    fun aTabChildThatIsAnIdIsAccepted() {
        assertEquals(
            emptyList(),
            strict(tabs(JsonPrimitive("a")), node("""{"id": "a", "component": "Text"}""")).map {
                it.message
            },
        )
        // The validator does not check `required`, so a tab without a child is as valid as before.
        assertEquals(
            emptyList(),
            strict(node("""{"id": "root", "component": "Tabs", "tabs": [{"title": "A"}]}""")).map {
                it.message
            },
        )
    }

    @Test
    fun aReferenceBehindACatalogLocalDefinitionIsChecked() {
        val panel =
            node(
                """{"id": "root", "component": "Panel", "sections": [
              {"body": "a", "rows": ["a"], "owner": "a"},
              {"body": {"id": "x"}, "rows": ["a", 5], "owner": 7}]}"""
            )
        assertEquals(
            listOf(
                "/components/0/sections/1/body",
                "/components/0/sections/1/rows/1",
                "/components/0/sections/1/owner",
            ),
            strict(panel, node("""{"id": "a", "component": "Text"}""")).map { it.path },
        )
    }

    @Test
    fun aReferenceInAnAllOfBranchIsRequiredAndOneInAOneOfOrAnyOfBranchIsNot() {
        fun panel(key: String, value: String) =
            node("""{"id": "root", "component": "Panel", "$key": $value}""")
        assertEquals(
            listOf("/components/0/footer/child"),
            strict(panel("footer", """{"child": {"id": "x"}}""")).map { it.path },
        )
        // Another branch may accept the value, and the walk does not decide which branch a value
        // fits.
        assertEquals(emptyList(), strict(panel("either", """{"id": "x"}""")).map { it.message })
        assertEquals(
            emptyList(),
            strict(panel("any", """{"child": {"id": "x"}}""")).map { it.message },
        )
    }

    @Test
    fun aDefinitionFirstReachedThroughAOneOfIsStillRequiredWhereAnAllOfNamesIt() {
        val panel = node("""{"id": "root", "component": "Panel", "twice": {"body": {"id": "x"}}}""")
        assertEquals(listOf("/components/0/twice/body"), strict(panel).map { it.path })
    }

    @Test
    fun aReferenceInsideADefinitionThatIsAPropertysWholeSchemaIsChecked() {
        // The shape dispatch has no rule for `Section`, so the walk follows it.
        val panel = node("""{"id": "root", "component": "Panel", "lead": {"body": {"id": "x"}}}""")
        assertEquals(listOf("/components/0/lead/body"), strict(panel).map { it.path })
    }

    @Test
    fun aTopLevelComponentIdPropertyIsCheckedLikeAChild() {
        val error =
            strict(node("""{"id": "root", "component": "Holder", "child": {"id": "x"}}""")).single()
        assertEquals("/components/0/child", error.path)
        assertEquals(
            emptyList(),
            strict(
                    node("""{"id": "root", "component": "Holder", "child": "a"}"""),
                    node("""{"id": "a", "component": "Text"}"""),
                )
                .map { it.message },
        )
    }

    @Test
    fun aChildListThatIsNeitherAnArrayNorATemplateIsNamedByKindOnly() {
        val big = buildJsonObject { put("payload", "z".repeat(10_000)) }
        val column = buildJsonObject {
            put("id", "root")
            put("component", "Column")
            put("children", big)
        }
        val panel = buildJsonObject {
            put("id", "root")
            put("component", "Panel")
            put("sections", JsonArray(listOf(buildJsonObject { put("rows", big) })))
        }
        for ((node, path) in
            listOf(column to "/components/0/children", panel to "/components/0/sections/0/rows")) {
            val error = strict(node).single()
            assertEquals(path, error.path)
            assertTrue(
                "Expected ChildList" in error.message && "an object" in error.message,
                error.message,
            )
            assertTrue(
                "zzz" !in error.message && error.message.length < 200,
                error.message.take(300),
            )
        }
    }

    @Test
    fun aCatalogLocalDefinitionNamedComponentIdIsCheckedByName() {
        fun panel(ids: String) = node("""{"id": "root", "component": "Panel", "ids": $ids}""")
        assertEquals(
            listOf("/components/0/ids/1"),
            strict(panel("""["a", {"id": "x"}]""")).map { it.path },
        )
        assertEquals(emptyList(), strict(panel("""["a", "b"]""")).map { it.message })
    }

    @Test
    fun aFunctionArgumentDeclaredAsAChildReferenceIsCheckedTheSameWay() {
        fun text(args: String) =
            node(
                """{"id": "root", "component": "Text", "text": {"@call": "focus", "args": $args}}"""
            )
        assertEquals(
            emptyList(),
            strict(text("""{"targets": ["a"], "target": "a"}""")).map { it.message },
        )
        assertEquals(
            listOf("/components/0/text/args/targets/0", "/components/0/text/args/target"),
            strict(text("""{"targets": [{"id": "x"}], "target": 5}""")).map { it.path },
        )
    }

    @Test
    fun aCallInATopLevelComponentIdPropertyIsRefusedAsAShape() {
        val error =
            strict(node("""{"id": "root", "component": "Holder", "child": {"@call": "secret"}}"""))
                .single()
        assertTrue("Expected Child" in error.message, error.message)
    }

    // --- LENIENT ---

    @Test
    fun lenientReplacesTheComponentWithThePlaceholderAndReportsTheError() {
        for (bad in listOf(column(inlineText), tabs(inlineText))) {
            val result = validator.validateTree(listOf(bad), "s1", ValidationMode.LENIENT)
            assertTrue(result.isValid)
            assertEquals(1, result.errors.size)
            val kept = result.validComponents.single()
            assertEquals(JsonPrimitive("root"), kept["id"])
            assertEquals(
                JsonPrimitive("Text"),
                kept["component"],
                "the placeholder, not the ${bad["component"]}",
            )
            assertTrue("children" !in kept && "tabs" !in kept, "$kept")
        }
    }
}
