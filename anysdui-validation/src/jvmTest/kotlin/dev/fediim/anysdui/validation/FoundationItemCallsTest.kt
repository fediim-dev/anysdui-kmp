package dev.fediim.anysdui.validation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #743: the foundation catalog gives `Tabs.tabs` and `ChoicePicker.options` an item schema, so a
 * call in a tab's title or an option's label is validated as a `DynamicString`, as in the basic
 * catalog.
 */
class FoundationItemCallsTest {

    /**
     * The vendored foundation catalog with one more function, `rows`, that returns an array: the
     * catalog has none.
     */
    private val validator: CatalogValidator = run {
        val file =
            listOf("contract/catalogs", "../contract/catalogs")
                .map { File(it, "compose-foundation-catalog.json") }
                .first { it.exists() }
        val catalog = Json.parseToJsonElement(file.readText()).jsonObject
        val rows =
            Json.parseToJsonElement(
                """{"returnType":"array","properties":{"@call":{"const":"rows"}}}"""
            )
        val functions = JsonObject(catalog.getValue("functions").jsonObject + ("rows" to rows))
        CatalogValidator.fromJsonString(JsonObject(catalog + ("functions" to functions)).toString())
    }

    private fun node(id: String, component: String, vararg props: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive(id), "component" to JsonPrimitive(component)) + props
        )

    private fun call(name: String, vararg args: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("@call" to JsonPrimitive(name)) +
                if (args.isEmpty()) emptyMap() else mapOf("args" to JsonObject(args.toMap()))
        )

    private fun tabs(vararg items: JsonObject) =
        listOf(
            node("root", "Tabs", "tabs" to JsonArray(items.toList())),
            node("c", "Text", "text" to JsonPrimitive("c")),
        )

    private fun tab(title: JsonElement) =
        JsonObject(mapOf("title" to title, "child" to JsonPrimitive("c")))

    private fun picker(vararg items: JsonObject) =
        listOf(
            node(
                "root",
                "ChoicePicker",
                "options" to JsonArray(items.toList()),
                "value" to JsonArray(emptyList()),
            )
        )

    private fun option(label: JsonElement) =
        JsonObject(mapOf("label" to label, "value" to JsonPrimitive("v")))

    private fun strictErrors(components: List<JsonObject>) =
        validator.validateTree(components, "s", ValidationMode.STRICT).errors.map {
            "${it.path}: ${it.message}"
        }

    private val declared =
        call("pluralize", "value" to JsonPrimitive(1), "other" to JsonPrimitive("items"))

    @Test
    fun aCallInATabTitleIsValidatedAsAString() {
        assertEquals(
            emptyList(),
            strictErrors(tabs(tab(declared))),
            "a declared function that returns a string",
        )
        assertEquals(
            listOf(
                "/components/0/tabs/0/title: Function 'rows' returns array, which DynamicString does not accept"
            ),
            strictErrors(tabs(tab(call("rows")))),
        )
        assertEquals(
            listOf(
                "/components/0/tabs/0/title: Unrecognized function 'nope' in a DynamicString value"
            ),
            strictErrors(tabs(tab(call("nope")))),
        )
    }

    @Test
    fun aCallInAnOptionLabelIsValidatedAsAString() {
        assertEquals(
            emptyList(),
            strictErrors(picker(option(declared))),
            "a declared function that returns a string",
        )
        assertEquals(
            listOf(
                "/components/0/options/0/label: Function 'rows' returns array, which DynamicString does not accept"
            ),
            strictErrors(picker(option(call("rows")))),
        )
        assertEquals(
            listOf(
                "/components/0/options/0/label: Unrecognized function 'nope' in a DynamicString value"
            ),
            strictErrors(picker(option(call("nope")))),
        )
    }

    /**
     * The item schema names the properties and requires none, so the shapes the components accept
     * today still pass.
     */
    @Test
    fun itemsTheComponentsAcceptTodayStillPass() {
        assertEquals(emptyList(), strictErrors(tabs(tab(JsonPrimitive("Episodes")))))
        assertEquals(
            emptyList(),
            strictErrors(tabs(JsonObject(mapOf("title" to JsonPrimitive("No child"))))),
            "a tab with no child",
        )
        assertEquals(
            emptyList(),
            strictErrors(
                tabs(
                    JsonObject(
                        mapOf(
                            "title" to JsonObject(mapOf("@path" to JsonPrimitive("/t"))),
                            "child" to JsonPrimitive("c"),
                        )
                    )
                )
            ),
        )
        assertEquals(emptyList(), strictErrors(picker(option(JsonPrimitive("Single")))))
        assertEquals(
            emptyList(),
            strictErrors(picker(JsonObject(mapOf("value" to JsonPrimitive("v"))))),
            "an option with no label",
        )
        assertEquals(
            emptyList(),
            strictErrors(
                picker(
                    JsonObject(
                        mapOf("value" to JsonPrimitive("v"), "note" to JsonPrimitive("extra"))
                    )
                )
            ),
            "a key the schema does not name",
        )
        assertEquals(emptyList(), strictErrors(picker()), "no options")
        // The plain types of the item schema are for the agent's reading; the validator checks
        // calls there, not types.
        assertEquals(
            emptyList(),
            strictErrors(
                picker(
                    JsonObject(mapOf("label" to JsonPrimitive("n"), "value" to JsonPrimitive(5)))
                )
            ),
            "a numeric value",
        )
        // A tab's `child` is typed `Child` in the A2UI catalog, so a non-string is refused.
        assertEquals(
            listOf(
                "/components/0/tabs/0/child: Expected Child (a component id string), got: a number. Send the child as its own entry in 'components' and put its id here"
            ),
            strictErrors(
                tabs(JsonObject(mapOf("title" to JsonPrimitive("t"), "child" to JsonPrimitive(5))))
            ),
            "a child that is no string",
        )
    }

    /**
     * What the item schema gives up: a call where the schema types no `Dynamic*` value (an option's
     * `value`, a key it does not name, the item itself) is no longer checked against the function
     * list. `Tabs` and `ChoicePicker` read those as plain values and never evaluate a call there,
     * and an `agentOnly` function is still refused in each. A tab's `child` is typed `Child`, so
     * any call there is refused as a non-string.
     */
    @Test
    fun aCallWhereTheItemSchemaTypesNoDynamicValueIsCheckedForAgentOnlyAlone() {
        fun positions(call: JsonObject) =
            mapOf(
                "a tab key the schema does not name" to
                    tabs(JsonObject(mapOf("title" to JsonPrimitive("t"), "note" to call))),
                "a tab that is a call" to tabs(call),
                "options[].value" to
                    picker(JsonObject(mapOf("label" to JsonPrimitive("l"), "value" to call))),
                "an option key the schema does not name" to
                    picker(
                        JsonObject(
                            mapOf(
                                "label" to JsonPrimitive("l"),
                                "value" to JsonPrimitive("v"),
                                "note" to call,
                            )
                        )
                    ),
                "an option that is a call" to picker(call),
            )
        assertEquals(
            emptyMap(),
            positions(call("nope"))
                .mapValues { strictErrors(it.value) }
                .filterValues { it.isNotEmpty() },
            "an undeclared function",
        )
        val childCall = JsonObject(mapOf("title" to JsonPrimitive("t"), "child" to call("nope")))
        assertEquals(
            listOf(
                "/components/0/tabs/0/child: Expected Child (a component id string), got: an object. Send the child as its own entry in 'components' and put its id here"
            ),
            strictErrors(tabs(childCall)),
            "a call as a tab's child",
        )
        val agentOnly = positions(call("setTheme")).mapValues { strictErrors(it.value) }
        assertEquals(
            emptyMap(),
            agentOnly.filterValues { errors -> errors.none { "agentOnly" in it } },
            "setTheme is agentOnly: $agentOnly",
        )
    }
}
