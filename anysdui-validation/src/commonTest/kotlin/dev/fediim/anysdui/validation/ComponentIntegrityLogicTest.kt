package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The pure ingress integrity rules of #375; [SurfaceHostIntegrityTest] covers which host runs
 * which.
 */
class ComponentIntegrityLogicTest {

    private fun node(
        id: String,
        component: String,
        build: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject = buildJsonObject {
        put("id", id)
        put("component", component)
        build()
    }

    private fun column(id: String, vararg children: String) =
        node(id, "Column") { putJsonArray("children") { children.forEach { add(it) } } }

    private fun card(id: String, child: String) = node(id, "Card") { put("child", child) }

    private fun text(id: String, text: String = "t") = node(id, "Text") { put("text", text) }

    private fun tabs(id: String, child: String) =
        node(id, "Tabs") { putJsonArray("tabs") { add(buildJsonObject { put("child", child) }) } }

    /**
     * The slots a catalog would declare here: `Column.children` (ids or a template) and
     * `Card.child`.
     */
    private val declared: (JsonObject) -> List<String>? = { n ->
        when ((n["component"] as JsonPrimitive).content) {
            "Column" ->
                when (val children = n["children"]) {
                    is JsonArray -> children.map { (it as JsonPrimitive).content }
                    is JsonObject ->
                        listOf((children.getValue("componentId") as JsonPrimitive).content)
                    else -> emptyList()
                }
            "Card" -> listOf((n.getValue("child") as JsonPrimitive).content)
            else -> emptyList()
        }
    }

    private fun graph(vararg nodes: JsonObject, messageIds: Set<String>? = null): List<A2uiError> {
        val candidate = nodes.associateBy { (it.getValue("id") as JsonPrimitive).content }
        return ComponentIntegrity.graphErrors(
            candidate,
            messageIds ?: candidate.keys,
            "root",
            "s1",
            declared,
        )
    }

    private fun codes(errors: List<A2uiError>) = errors.map { it.code }

    // --- Graph rules ---

    @Test
    fun aComponentNamingItselfIsASelfReference() {
        val errors = graph(column("root", "root"))
        assertEquals(listOf(A2uiError.SELF_REFERENCE), codes(errors))
        assertTrue("Self-reference detected" in errors.single().message)
        assertEquals(emptyList(), graph(column("root", "a"), text("a")))
    }

    @Test
    fun twoComponentsNamingEachOtherAreACycle() {
        val errors = graph(column("root", "c1"), column("c1", "root"))
        assertEquals(listOf(A2uiError.CIRCULAR_REFERENCE), codes(errors))
        assertTrue(
            "Circular reference detected" in errors.single().message &&
                "c1" in errors.single().message
        )
        assertEquals(emptyList(), graph(column("root", "c1"), column("c1")))
    }

    @Test
    fun aCycleTheRootDoesNotReachIsStillACycle() {
        assertTrue(
            A2uiError.CIRCULAR_REFERENCE in
                codes(graph(text("root"), card("a", "b"), card("b", "a")))
        )
    }

    @Test
    fun aChildSlotNamingNoComponentDangles() {
        val errors = graph(column("root", "missing"))
        assertEquals(listOf(A2uiError.DANGLING_REFERENCE), codes(errors))
        assertTrue(
            "Dangling reference" in errors.single().message &&
                "'missing'" in errors.single().message
        )

        val template =
            node("root", "Column") {
                putJsonObject("children") {
                    put("componentId", "row")
                    put("path", "/items")
                }
            }
        assertEquals(listOf(A2uiError.DANGLING_REFERENCE), codes(graph(template)))
        assertEquals(emptyList(), graph(template, text("row")))
    }

    @Test
    fun onlyAnUnreachableComponentTheMessageCarriesIsAnOrphan() {
        val errors = graph(text("root"), text("orphan"))
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), codes(errors))
        assertEquals("Component 'orphan' is not reachable from 'root'", errors.single().message)

        assertEquals(
            "Components 'a', 'b' are not reachable from 'root'",
            graph(text("root"), text("a"), text("b")).single().message,
        )

        assertEquals(emptyList(), graph(text("root"), text("detached"), messageIds = setOf("root")))
        // A caller that passes every candidate id judges the whole surface.
        assertEquals(
            listOf(A2uiError.ORPHANED_COMPONENT),
            codes(graph(text("root"), text("detached"), messageIds = setOf("root", "detached"))),
        )
    }

    @Test
    fun aChildSharedByTwoParentsIsAccepted() {
        assertEquals(
            emptyList(),
            graph(
                column("root", "a", "b"),
                card("a", "shared"),
                card("b", "shared"),
                text("shared"),
            ),
        )
    }

    @Test
    fun aChildHeldInANestedOrUndeclaredSlotIsNotAnOrphan() {
        assertEquals(emptyList(), graph(tabs("root", "panel"), text("panel")))
        val legacy = node("root", "Legacy") { putJsonArray("children") { add("a") } }
        assertEquals(emptyList(), graph(legacy, text("a")))
    }

    // --- Syntax ---

    @Test
    fun jsonPointerSyntax() {
        for (valid in listOf("", "/", "/a~1b/c~0d", "/items/01")) assertTrue(
            ComponentIntegrity.isJsonPointer(valid),
            valid,
        )
        for (invalid in listOf("invalid path [0]", "a/b", "/a~2", "/a~")) assertFalse(
            ComponentIntegrity.isJsonPointer(invalid),
            invalid,
        )
    }

    @Test
    fun identifierSyntax() {
        for (valid in
            listOf(
                "root",
                "_a1",
                "žluťoučký",
                "\uD835\uDC65Label",
                "a\u0301",
                "a\u203Fb",
                "_",
            )) assertTrue(
            ComponentIntegrity.isIdentifier(valid),
            valid,
        )
        for (invalid in
            listOf(
                "123invalid_id",
                "a-b",
                "",
                "a b",
                "@root",
                "\uD83D\uDE00",
                "a\u00BD",
                "\uD835",
            )) assertFalse(
            ComponentIntegrity.isIdentifier(invalid),
            invalid,
        )
    }

    // --- Bounds ---

    @Test
    fun aGraphBreakingEveryRuleGivesOneErrorPerRule() {
        val errors =
            graph(
                column("root", "root", "gone1", "gone2"),
                card("a", "b"),
                card("b", "a"),
                card("c", "c"),
                text("o1"),
                text("o2"),
            )
        assertEquals(
            listOf(
                A2uiError.SELF_REFERENCE,
                A2uiError.DANGLING_REFERENCE,
                A2uiError.CIRCULAR_REFERENCE,
                A2uiError.ORPHANED_COMPONENT,
            ),
            codes(errors),
        )
    }
}
