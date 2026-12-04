package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.MAX_SCHEMA_WALK_DEPTH
import dev.fediim.anysdui.validation.validation.SCHEMA_WALK_TOO_DEEP
import dev.fediim.anysdui.validation.validation.cutPath
import dev.fediim.anysdui.validation.validation.validateCallsBySchema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * #743: a call nested in a value the catalog types through its own `$defs` or an `anyOf` is
 * validated at ingress.
 */
class CallsBehindLocalRefTest {

    private fun types(name: String) =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/$name"

    private fun local(name: String) = buildJsonObject { put("\$ref", "#/\$defs/$name") }

    private fun text() = buildJsonObject { put("\$ref", types("DynamicString")) }

    private fun obj(vararg properties: Pair<String, JsonElement>) = buildJsonObject {
        put("type", "object")
        put("properties", JsonObject(properties.toMap()))
    }

    private fun list(items: JsonElement) = buildJsonObject {
        put("type", "array")
        put("items", items)
    }

    private fun allOf(vararg branches: JsonElement) = buildJsonObject {
        putJsonArray("allOf") { branches.forEach { add(it) } }
    }

    private fun anyOf(vararg branches: JsonElement) = buildJsonObject {
        putJsonArray("anyOf") { branches.forEach { add(it) } }
    }

    private fun component(property: String, schema: JsonElement) = obj(property to schema)

    /** A schema object that counts how often the walk reads it. */
    private class Counted(private val content: Map<String, JsonElement>) :
        Map<String, JsonElement> by content {
        var reads = 0

        override fun get(key: String): JsonElement? {
            if (key == "\$ref") reads++
            return content[key]
        }
    }

    /** A check rule's JSON that counts how often the walk reads its `condition`. */
    private class CountedRule(private val content: Map<String, JsonElement>) :
        Map<String, JsonElement> by content {
        var reads = 0

        override fun get(key: String): JsonElement? {
            if (key == "condition") reads++
            return content[key]
        }
    }

    private fun rule(condition: JsonElement) = CountedRule(mapOf("condition" to condition))

    private val fanEnd = Counted(obj("label" to text()))
    private val twin =
        Counted(allOf(obj("a" to local("Twin"), "label" to text()), obj("a" to local("Twin"))))
    private val twinList =
        Counted(allOf(list(local("TwinList")), list(local("TwinList")), obj("label" to text())))

    /**
     * `Long.x`'s item is reached through [chainLinks] links: `Chain0`, then each to the next, each
     * inside an `allOf` when [wrapped].
     */
    private fun catalog(chainLinks: Int = 1, wrapped: Boolean = false) = buildJsonObject {
        put("catalogId", "urn:test:refs:1.0.0")
        putJsonObject("components") {
            // The shape of upstream's basic catalog: `tabs.items` is `#/$defs/TabItem`, and
            // `DynamicString` is a local definition.
            put("Tabs", component("tabs", list(local("TabItem"))))
            put("Menu", component("entries", list(local("Entry"))))
            put(
                "Icon",
                component(
                    "name",
                    buildJsonObject {
                        putJsonArray("anyOf") {
                            add(buildJsonObject { put("type", "string") })
                            add(obj("svgPath" to text()))
                        }
                    },
                ),
            )
            put("Tree", component("nodes", list(local("Node"))))
            put("Trail", component("first", allOf(local("Link"))))
            put("Loop", component("x", list(local("LoopA"))))
            put(
                "Button",
                component(
                    "action",
                    buildJsonObject {
                        putJsonArray("oneOf") {
                            add(local("EventWrapper"))
                            add(local("CallWrapper"))
                        }
                    },
                ),
            )
            put("Form", component("checks", list(local("CheckRule"))))
            put("Field", component("checks", allOf(local("Checkable"))))
            put("Shelf", component("rows", list(local("Row"))))
            put(
                "Pairs",
                component("x", obj("Aa" to local("EntryBody"), "BB" to local("EntryBody"))),
            )
            put("Wide", component("x", list(local("Fan0"))))
            put("Twins", component("x", allOf(local("Twin"))))
            put("TwinLists", component("x", allOf(local("TwinList"))))
            put("Long", component("x", list(local("Chain0"))))
            // A property whose whole schema is one local reference (#743 part 3).
            put("Panel", component("tabs", local("TabList")))
            put("Card", component("card", local("CardBody")))
            put("WholeTwin", component("x", local("Twin")))
            put("WholeLong", component("x", local("Chain0")))
            put("Either", component("x", anyOf(list(local("CheckRule")), obj())))
            put("Leaves", component("x", local("LeafFan0")))
            put("Forks", component("x", local("ForkTwin")))
        }
        putJsonObject("\$defs") {
            put("DynamicString", buildJsonObject { put("type", "string") })
            put("DynamicValue", buildJsonObject {})
            put(
                "TabItem",
                obj(
                    "title" to local("DynamicString"),
                    "child" to buildJsonObject { put("type", "string") },
                ),
            )
            put("TabList", list(local("TabItem")))
            put("CardBody", obj("child" to buildJsonObject { put("\$ref", types("Child")) }))
            // `CheckRule` is reached from 17 definitions on one value, and from both branches of
            // `ForkTwin`, which each step into `a` and come back, with a check rule at every level.
            for (i in 0 until 16) put(
                "LeafFan$i",
                allOf(local("LeafFan${i + 1}"), local("CheckRule")),
            )
            put("LeafFan16", local("CheckRule"))
            put(
                "ForkTwin",
                allOf(
                    obj("a" to local("ForkTwin"), "c" to local("CheckRule")),
                    obj("a" to local("ForkTwin"), "c" to local("CheckRule")),
                ),
            )
            put("Entry", local("EntryBody"))
            put("EntryBody", obj("label" to text()))
            put("Node", obj("label" to text(), "children" to list(local("Node"))))
            // `next/next` is one key: its position is not the `next` inside `next`.
            put(
                "Link",
                obj("label" to text(), "next" to local("Link"), "next/next" to local("Link")),
            )
            put("LoopA", allOf(local("LoopB"), obj("label" to text())))
            put("LoopB", local("LoopA"))
            put("EventWrapper", obj("event" to local("Event")))
            put("Event", obj("userMessage" to local("DynamicString")))
            put("CallWrapper", obj("functionCall" to buildJsonObject { put("type", "object") }))
            put("CheckRule", obj("condition" to local("DynamicValue")))
            put("Checkable", list(obj("condition" to local("DynamicValue"))))
            put("Row", obj("label" to text(), LONG_KEY to list(local("Row"))))
            // 2^16 paths lead from `Fan0` to `Fan16` (two into each of 16 definitions), all on the
            // same value.
            for (i in 0 until 16) put("Fan$i", allOf(local("Fan${i + 1}"), local("Fan${i + 1}")))
            put("Fan16", JsonObject(fanEnd))
            // Two branches each step into `a` and come back to `Twin`: 2^n paths to the value n
            // levels down.
            put("Twin", JsonObject(twin))
            put("TwinList", JsonObject(twinList))
            for (i in 0 until chainLinks - 1) put(
                "Chain$i",
                local("Chain${i + 1}").let { if (wrapped) allOf(it) else it },
            )
            put("Chain${chainLinks - 1}", obj("label" to text()))
        }
        putJsonObject("functions") {
            put(
                "open",
                buildJsonObject {
                    put("returnType", "string")
                    putJsonObject("properties") { putJsonObject("@call") { put("const", "open") } }
                },
            )
            put(
                "rows",
                buildJsonObject {
                    put("returnType", "array")
                    putJsonObject("properties") { putJsonObject("@call") { put("const", "rows") } }
                },
            )
        }
    }

    private val validator = CatalogValidator.fromJsonObject(catalog())

    private companion object {
        val LONG_KEY = "k".repeat(8_000)
    }

    private fun call(name: String) = JsonObject(mapOf("@call" to JsonPrimitive(name)))

    private fun node(component: String, property: String, value: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("n"),
                "component" to JsonPrimitive(component),
                property to value,
            )
        )

    private fun item(key: String, value: JsonElement) =
        JsonArray(listOf(JsonObject(mapOf(key to value))))

    private fun under(key: String, levels: Int, value: JsonElement): JsonElement =
        (1..levels).fold(value) { inner, _ -> JsonObject(mapOf(key to inner)) }

    private fun errorsOf(component: JsonObject, with: CatalogValidator = validator) =
        with.validateTree(listOf(component), "s", ValidationMode.STRICT).errors.map {
            it.path to it.message
        }

    private val unknown = "Unrecognized function 'nope'"

    /**
     * #1577: a catalog's `$defs` that never ends (`Loop`, or a chain past the depth bound) fails
     * its value closed at the property, after the walk's own error.
     */
    private fun leafErrorAt(property: String) =
        "/components/0/$property" to
            "Invalid value for property '$property': does not match its catalog definition"

    private val loopPath = "/components/0/x/0/label"

    private fun List<Pair<String, String>>.short() = map { (at, message) ->
        at to message.take(unknown.length)
    }

    /**
     * Each position behind a local reference or an `anyOf`, holding [value]; the key is the error
     * path.
     */
    private fun positions(value: JsonElement): Map<String, JsonObject> =
        mapOf(
            "/components/0/tabs/0/title" to node("Tabs", "tabs", item("title", value)),
            // A second item of the same definition, and a definition that holds itself with no
            // array between.
            "/components/0/tabs/1/title" to
                node(
                    "Tabs",
                    "tabs",
                    JsonArray(item("title", JsonPrimitive("A")) + item("title", value)),
                ),
            "/components/0/first/next/next/label" to
                node("Trail", "first", under("next", 2, JsonObject(mapOf("label" to value)))),
            "/components/0/entries/0/label" to node("Menu", "entries", item("label", value)),
            "/components/0/name/svgPath" to
                node("Icon", "name", JsonObject(mapOf("svgPath" to value))),
            "/components/0/nodes/0/children/0/children/0/label" to
                node("Tree", "nodes", item("children", item("children", item("label", value)))),
            "/components/0/x/0/label" to node("Loop", "x", item("label", value)),
            "/components/0/action/event/userMessage" to
                node(
                    "Button",
                    "action",
                    under("event", 1, JsonObject(mapOf("userMessage" to value))),
                ),
        )

    @Test
    fun testAnUndeclaredFunctionBehindALocalRefOrAnAnyOfIsRejected() {
        for ((path, component) in positions(call("nope"))) assertEquals(
            listOf(path to unknown) +
                (if (path == loopPath)
                    listOf(leafErrorAt("x").let { it.first to it.second.take(unknown.length) })
                else emptyList()),
            errorsOf(component).short(),
            path,
        )
    }

    @Test
    fun testAPositionBehindALocalRefTakesOnlyAReturnTypeItsSlotAccepts() {
        for ((path, component) in positions(call("rows"))) {
            assertEquals(
                listOf(
                    path to "Function 'rows' returns array, which DynamicString does not accept"
                ) + (if (path == loopPath) listOf(leafErrorAt("x")) else emptyList()),
                errorsOf(component),
                path,
            )
        }
    }

    @Test
    fun testADeclaredCallAndPlainDataBehindALocalRefAreAccepted() {
        for (value in listOf(call("open"), JsonPrimitive("text"))) {
            for ((path, component) in positions(value)) assertEquals(
                if (path == loopPath) listOf(leafErrorAt("x")) else emptyList(),
                errorsOf(component),
                "$value at $path",
            )
        }
    }

    @Test
    fun testACheckRuleBehindALocalRefIsValidated() {
        val at = "/components/0/checks/0/condition"
        // `Form`: `checks` is a list of a local `CheckRule`; `Field`: a local `Checkable`.
        for (component in listOf("Form", "Field")) {
            assertEquals(
                listOf(at to unknown),
                errorsOf(node(component, "checks", item("condition", call("nope")))).short(),
                component,
            )
            assertEquals(
                emptyList(),
                errorsOf(node(component, "checks", item("condition", call("required")))),
                "$component: an undeclared built-in runs locally",
            )
        }
        assertEquals(
            listOf(
                "/components/0/checks/0/extra" to
                    "Undeclared property 'extra' in CheckRule (permitted: condition, message)"
            ),
            errorsOf(
                node(
                    "Form",
                    "checks",
                    JsonArray(
                        listOf(
                            JsonObject(
                                mapOf("condition" to call("open"), "extra" to JsonPrimitive(1))
                            )
                        )
                    ),
                )
            ),
        )
        // Inside a branch the value need not fit the rule, so the reference is not entered.
        for (name in listOf("nope", "required")) assertEquals(
            emptyList(),
            errorsOf(node("Either", "x", item("condition", call(name)))),
            name,
        )
    }

    @Test
    fun testAPositionBehindAPropertyThatIsOneLocalRefIsValidated() {
        fun tabs(value: JsonElement) =
            node(
                "Panel",
                "tabs",
                JsonArray(item("title", JsonPrimitive("A")) + item("title", value)),
            )
        assertEquals(
            listOf("/components/0/tabs/1/title" to unknown),
            errorsOf(tabs(call("nope"))).short(),
        )
        assertEquals(
            listOf(
                "/components/0/tabs/1/title" to
                    "Function 'rows' returns array, which DynamicString does not accept"
            ),
            errorsOf(tabs(call("rows"))),
        )
        for (value in listOf(call("open"), JsonPrimitive("text"))) assertEquals(
            emptyList(),
            errorsOf(tabs(value)),
            "$value",
        )

        // A child reference inside the definition is shape-checked.
        val badChild =
            errorsOf(node("Card", "card", JsonObject(mapOf("child" to JsonPrimitive(5)))))
        assertEquals(listOf("/components/0/card/child"), badChild.map { it.first })
        assertTrue(badChild.single().second.startsWith("Expected Child"), "$badChild")

        // A whole value that is a call is refused once, not once for each rule.
        assertEquals(
            listOf("/components/0/tabs" to "Unrecognized function 'nope' in a DynamicValue value"),
            errorsOf(node("Panel", "tabs", call("nope"))),
        )
    }

    @Test
    fun testAWholeSchemaThatIsOneLocalRefKeepsTheWalksBounds() {
        twin.reads = 0
        val levels = 20
        assertEquals(
            listOf("/components/0/x" + "/a".repeat(levels) + "/label" to unknown),
            errorsOf(
                    node(
                        "WholeTwin",
                        "x",
                        under("a", levels, JsonObject(mapOf("label" to call("nope")))),
                    )
                )
                .short(),
        )
        // #1577: the leaf walk reads `Twin` once per level too (S7's memo), the walk's reads plus
        // its.
        assertEquals(2 * (levels + 1), twin.reads, "2^$levels paths lead to the last level")

        // The property's schema is step 0, `Chain0` step 1, `label` step links + 1.
        val deepest =
            CatalogValidator.fromJsonObject(catalog(chainLinks = MAX_SCHEMA_WALK_DEPTH - 1))
        assertEquals(
            listOf("/components/0/x/label" to unknown),
            errorsOf(node("WholeLong", "x", JsonObject(mapOf("label" to call("nope")))), deepest)
                .short(),
        )
        val past = CatalogValidator.fromJsonObject(catalog(chainLinks = MAX_SCHEMA_WALK_DEPTH))
        assertEquals(
            listOf("/components/0/x/label" to SCHEMA_WALK_TOO_DEEP, leafErrorAt("x")),
            errorsOf(node("WholeLong", "x", JsonObject(mapOf("label" to call("nope")))), past),
        )
    }

    @Test
    fun testACheckRuleAtTheEndOfManyPathsIsValidatedOncePerPosition() {
        val leaf = rule(call("nope"))
        assertEquals(
            listOf("/components/0/x/condition" to unknown),
            errorsOf(node("Leaves", "x", JsonObject(leaf))).short(),
        )
        assertEquals(1, leaf.reads, "the rule reached from 17 definitions is read once")

        val levels = 20
        val rules = List(levels + 1) { rule(call("nope")) }
        val value =
            rules.foldRight<CountedRule, JsonElement?>(null) { rule, below ->
                JsonObject(
                    buildMap {
                        put("c", JsonObject(rule))
                        if (below != null) put("a", below)
                    }
                )
            }
        assertEquals(
            List(levels + 1) { level ->
                "/components/0/x" + "/a".repeat(level) + "/c/condition" to unknown
            },
            errorsOf(node("Forks", "x", value!!)).short(),
        )
        assertEquals(List(levels + 1) { 1 }, rules.map { it.reads }, "one read at each level")
    }

    @Test
    fun testTheWalkKeepsNoCopyOfAPathForEachPosition() {
        // 20,000 items under eight keys of 8,000 characters: a record that held each item's path
        // would hold 1.2 GB,
        // more than the test worker's default heap, so this fails as an OutOfMemoryError (no
        // maxHeapSize is set here).
        val items =
            JsonArray(
                List(20_000) { JsonObject(mapOf("label" to JsonPrimitive("a"))) } +
                    JsonObject(mapOf("label" to call("nope")))
            )
        val rows =
            (1..8).fold<Int, JsonElement>(items) { inner, _ ->
                JsonArray(listOf(JsonObject(mapOf(LONG_KEY to inner))))
            }
        val errors = errorsOf(node("Shelf", "rows", rows)).short()
        assertEquals(listOf(unknown), errors.map { it.second })
        // The path is cut; what is guarded is one error and no path text per walked
        // position.
        val uncut = "/components/0/rows" + "/0/$LONG_KEY".repeat(8) + "/20000/label"
        assertEquals(cutPath(uncut), errors.single().first)
    }

    @Test
    fun testADefinitionReachedThroughManyBranchesIsAppliedToAValueOnce() {
        fanEnd.reads = 0
        assertEquals(
            listOf("/components/0/x/0/label" to unknown),
            errorsOf(node("Wide", "x", item("label", call("nope")))).short(),
        )
        // #1577: once by the call walk and once by the leaf walk.
        assertEquals(
            2,
            fanEnd.reads,
            "the definition at the end of 2^16 paths is read once per walk",
        )
    }

    @Test
    fun testBranchesThatStepIntoTheValueAndComeBackApplyADefinitionOncePerLevel() {
        twin.reads = 0
        val levels = 20
        val path = "/components/0/x" + "/a".repeat(levels) + "/label"
        assertEquals(
            listOf(path to unknown),
            errorsOf(
                    node(
                        "Twins",
                        "x",
                        under("a", levels, JsonObject(mapOf("label" to call("nope")))),
                    )
                )
                .short(),
        )
        // `Twin` itself is read once per level; each read walks its two branches.
        assertEquals(levels + 1, twin.reads, "2^$levels paths lead to the last level")

        // The same through arrays: two branches each type the items as `TwinList`.
        twinList.reads = 0
        val nested =
            (1..levels).fold<Int, JsonElement>(JsonObject(mapOf("label" to call("nope")))) {
                inner,
                _ ->
                JsonArray(listOf(inner))
            }
        assertEquals(
            listOf("/components/0/x" + "/0".repeat(levels) + "/label" to unknown),
            errorsOf(node("TwinLists", "x", nested)).short(),
        )
        assertEquals(levels + 1, twinList.reads)
    }

    @Test
    fun testAKeyThatLooksLikeAPathIsToldApartFromTheWalkItLooksLike() {
        // `first/next/next` is reached as one key and as two; the key's `/` is escaped, so the two
        // print different error paths, and both are validated.
        val value =
            JsonObject(
                mapOf(
                    "next/next" to JsonObject(mapOf("label" to call("nope"))),
                    "next" to
                        JsonObject(mapOf("next" to JsonObject(mapOf("label" to call("rows"))))),
                )
            )
        assertEquals(
            setOf(
                "/components/0/first/next~1next/label" to unknown,
                "/components/0/first/next/next/label" to
                    "Function 'rows' returns array, which DynamicString does not accept"
                        .take(unknown.length),
            ),
            errorsOf(node("Trail", "first", value)).short().toSet(),
        )
    }

    @Test
    fun testTwoKeysOfOneHashCodeAreTwoPositions() {
        assertEquals("Aa".hashCode(), "BB".hashCode())
        val value =
            JsonObject(
                mapOf(
                    "Aa" to JsonObject(mapOf("label" to call("nope"))),
                    "BB" to JsonObject(mapOf("label" to call("rows"))),
                )
            )
        assertEquals(
            listOf("/components/0/x/Aa/label", "/components/0/x/BB/label"),
            errorsOf(node("Pairs", "x", value)).map { it.first },
        )
    }

    @Test
    fun testTheWalkStopsAtItsDepthBoundWithAnErrorNotAnUncheckedValue() {
        // The property's schema is step 0, its item 1, each link one more, then `label`: links + 2
        // steps.
        val deepest =
            CatalogValidator.fromJsonObject(catalog(chainLinks = MAX_SCHEMA_WALK_DEPTH - 2))
        assertEquals(
            listOf("/components/0/x/0/label" to unknown),
            errorsOf(node("Long", "x", item("label", call("nope"))), deepest).short(),
        )

        val past = CatalogValidator.fromJsonObject(catalog(chainLinks = MAX_SCHEMA_WALK_DEPTH - 1))
        for (value in listOf(call("nope"), JsonPrimitive("text"))) {
            assertEquals(
                listOf("/components/0/x/0/label" to SCHEMA_WALK_TOO_DEEP, leafErrorAt("x")),
                errorsOf(node("Long", "x", item("label", value)), past),
                "one step more is not taken, and the value is refused whatever it holds: $value",
            )
        }
        assertTrue(
            errorsOf(node("Long", "x", JsonArray(emptyList())), past).isEmpty(),
            "no item, nothing to refuse",
        )

        // A branch is a step too: with each link inside an `allOf`, a link costs two, and `label`
        // is step 2 × links + 1.
        val wrappedDeepest =
            CatalogValidator.fromJsonObject(
                catalog(chainLinks = MAX_SCHEMA_WALK_DEPTH / 2 - 1, wrapped = true)
            )
        assertEquals(
            listOf("/components/0/x/0/label" to unknown),
            errorsOf(node("Long", "x", item("label", call("nope"))), wrappedDeepest).short(),
        )
        val wrappedPast =
            CatalogValidator.fromJsonObject(
                catalog(chainLinks = MAX_SCHEMA_WALK_DEPTH / 2, wrapped = true)
            )
        assertEquals(
            listOf("/components/0/x/0/label" to SCHEMA_WALK_TOO_DEEP, leafErrorAt("x")),
            errorsOf(node("Long", "x", item("label", call("nope"))), wrappedPast),
        )
    }

    @Test
    fun testAValueNestedPastTheBoundIsRefusedWhereTheWalkStops() {
        // Called as `validateComponent` reaches it, with no depth check of the tree before it: two
        // steps per level.
        fun walk(levels: Int): List<Pair<String, String>> {
            val errors = mutableListOf<A2uiError.Validation>()
            val scope =
                FunctionScope(
                    validator.catalogId,
                    mapOf(validator.catalogId to validator),
                    leaf = LeafAllowance(null),
                )
            validator.validateCallsBySchema(
                local("Link"),
                under("next", levels, JsonObject(mapOf("label" to call("nope")))),
                "s",
                "/p",
                errors,
                scope,
            )
            return errors.map { it.path to it.message }
        }
        val reached = MAX_SCHEMA_WALK_DEPTH / 2 - 1
        assertEquals(
            listOf(cutPath("/p" + "/next".repeat(reached) + "/label") to unknown),
            walk(reached).short(),
        )
        assertEquals(
            listOf(
                cutPath("/p" + "/next".repeat(MAX_SCHEMA_WALK_DEPTH / 2)) to SCHEMA_WALK_TOO_DEEP
            ),
            walk(10_000),
        )
        // A cut path no longer shows the depth the walk stopped at: one level past the last value
        // that is checked is refused.
        assertEquals(listOf(SCHEMA_WALK_TOO_DEEP), walk(reached + 1).map { it.second })
    }
}
