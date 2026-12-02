package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The pure ingress integrity rules of #375; [SurfaceHostIntegrityTest] covers which host runs
 * which.
 */
class ComponentIntegrityTest {

    private val limit = MAX_COMPONENT_NESTING_DEPTH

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

    // --- Depth ---

    /** A `Blob` whose JSON is [levels] deep, the component object being level 1. */
    private fun blob(levels: Int): JsonObject {
        var value: JsonElement = JsonPrimitive("leaf")
        repeat(levels - 1) { value = buildJsonObject { put("k", value) } }
        return node("root", "Blob") { put("data", value) }
    }

    private fun message(vararg nodes: JsonObject, checkIdentifiers: Boolean = true) =
        ComponentIntegrity.messageErrors(nodes.toList(), "s1", limit, checkIdentifiers)

    // #1917: JSON depth counts from the message, as upstream's global limit does: the message,
    // `updateComponents` and `components` are 3 levels above the component, so it may nest 47.
    @Test
    fun jsonNestingIsAcceptedAtTheLimitFromTheMessageAndRejectedPastIt() {
        assertEquals(emptyList(), message(blob(limit - 3)))
        val errors = message(blob(limit - 2))
        assertEquals(listOf(A2uiError.RECURSION_LIMIT_EXCEEDED), codes(errors))
        assertTrue(
            errors.single().message.startsWith("Global recursion limit exceeded") &&
                errors.single().message.endsWith("deeper than $limit levels from the message"),
            errors.single().message,
        )
    }

    private fun chain(length: Int, link: (String, String) -> JsonObject): Map<String, JsonObject> =
        (0 until length).associate { i ->
            "c$i" to if (i == length - 1) text("c$i") else link("c$i", "c${i + 1}")
        }

    @Test
    fun aChainOfChildrenIsAcceptedAtTheLimitAndRejectedPastIt() {
        assertNull(ComponentIntegrity.depthError(chain(limit + 1, ::card), "s1", limit))
        val error = ComponentIntegrity.depthError(chain(limit + 2, ::card), "s1", limit)
        assertEquals(A2uiError.RECURSION_LIMIT_EXCEEDED, error?.code)
    }

    @Test
    fun aChainThroughANestedSlotCountsToo() {
        assertNull(ComponentIntegrity.depthError(chain(limit + 1, ::tabs), "s1", limit))
        assertEquals(
            A2uiError.RECURSION_LIMIT_EXCEEDED,
            ComponentIntegrity.depthError(chain(limit + 2, ::tabs), "s1", limit)?.code,
        )
    }

    @Test
    fun aChainMadeLongerOnlyThroughASecondParentIsRejected() {
        // root reaches `tail0` directly (a chain of 4) and through 48 `p` nodes (a chain of 52).
        val long = (0 until 48).map { i -> card("p$i", if (i == 47) "tail0" else "p${i + 1}") }
        // Both child orders, so the short path is walked first in one of them whatever order the
        // walk takes.
        for (root in listOf(column("root", "tail0", "p0"), column("root", "p0", "tail0"))) {
            val nodes =
                listOf(root, card("tail0", "tail1"), card("tail1", "tail2"), text("tail2")) + long
            val candidate = nodes.associateBy { (it.getValue("id") as JsonPrimitive).content }
            assertEquals(
                A2uiError.RECURSION_LIMIT_EXCEEDED,
                ComponentIntegrity.depthError(candidate, "s1", limit)?.code,
            )
            assertNull(ComponentIntegrity.depthError(candidate - "p0", "s1", limit))
        }
    }

    @Test
    fun aChainOfNonStringReferencesCountsToo() {
        // The renderer resolves a child id from any primitive, so `child: 7` names the component
        // with id "7".
        fun numbered(length: Int) =
            (1..length).associate { i ->
                "$i" to if (i == length) text("$i") else node("$i", "Card") { put("child", i + 1) }
            }
        assertNull(ComponentIntegrity.depthError(numbered(limit + 1), "s1", limit))
        assertEquals(
            A2uiError.RECURSION_LIMIT_EXCEEDED,
            ComponentIntegrity.depthError(numbered(limit + 2), "s1", limit)?.code,
        )
    }

    @Test
    fun aBackEdgeFromTheLeafAddsNoLevel() {
        fun looped(length: Int) =
            chain(length, ::card) + ("c${length - 1}" to card("c${length - 1}", "c0"))
        assertNull(ComponentIntegrity.depthError(looped(limit + 1), "s1", limit))
        assertEquals(
            A2uiError.RECURSION_LIMIT_EXCEEDED,
            ComponentIntegrity.depthError(looped(limit + 2), "s1", limit)?.code,
        )
    }

    @Test
    fun aCycleIsNotALongChain() {
        val ring = mapOf("root" to card("root", "b"), "b" to card("b", "root"))
        assertNull(ComponentIntegrity.depthError(ring, "s1", limit))
    }

    // --- Syntax ---

    @Test
    fun messageRulesReportDuplicatesAndTheFirstNonIdentifierId() {
        val errors = message(text("root"), text("a-b"), text("root"), text("1st"))
        assertEquals(
            listOf(A2uiError.DUPLICATE_COMPONENT_ID, A2uiError.VALIDATION_FAILED),
            codes(errors),
        )
        val id = errors.last() as A2uiError.Validation
        assertEquals("/components/1/id" to A2uiError.INVALID_VALUE, id.path to id.detailCode)
        assertTrue(
            "Component id 'a-b' must be a valid" in id.message && "(and 1 more)" in id.message,
            id.message,
        )

        assertEquals(
            listOf(A2uiError.DUPLICATE_COMPONENT_ID),
            codes(message(text("root"), text("a-b"), text("root"), checkIdentifiers = false)),
        )
    }

    // --- Bounds ---

    @Test
    fun echoedIdsAreCutAndCounted() {
        val long = "x".repeat(300)
        val cut = "x".repeat(MAX_ECHOED_ID_LENGTH) + "…"
        val duplicate = message(text(long), text(long)).single().message
        assertTrue(cut in duplicate && long !in duplicate, duplicate)
        val dangling = graph(column("root", long)).single().message
        assertTrue(cut in dangling && long !in dangling, dangling)

        val orphans = (0 until 20).map { text("o$it") }
        val error = graph(text("root"), *orphans.toTypedArray()).single()
        assertEquals(
            MAX_ECHOED_CYCLE_IDS,
            Regex("'o\\d+'").findAll(error.message).count(),
            error.message,
        )
        assertTrue("(and 12 more)" in error.message, error.message)
    }

    @Test
    fun everyMessageCutsTheIdsItEchoes() {
        val long = "x".repeat(300)
        val ring = (0 until 10).map { "n$it" + long }
        val messages =
            listOf(
                    message(text("9$long")),
                    message(node(long, "Blob") { put("data", (blob(limit + 1).getValue("data"))) }),
                    graph(column("root", long), column(long, long)),
                    graph(
                        column("root", ring[0]),
                        *ring
                            .mapIndexed { i, id -> card(id, ring[(i + 1) % ring.size]) }
                            .toTypedArray(),
                    ),
                    listOfNotNull(
                        ComponentIntegrity.depthError(
                            chain(limit + 2) { id, child -> card(id + long, child + long) }
                                .mapKeys { it.key + long },
                            "s1",
                            limit,
                        )
                    ),
                )
                .flatten()
                .map { it.message }

        assertEquals(5, messages.size, "$messages")
        for (text in messages) assertTrue(
            long !in text && "x".repeat(MAX_ECHOED_ID_LENGTH + 1) !in text,
            text,
        )
        assertTrue(
            "(+3)" in messages[3],
            "a cycle longer than $MAX_ECHOED_CYCLE_IDS ids is counted: ${messages[3]}",
        )
    }

    @Test
    fun echoedIdsCannotForgeLogLines() {
        val forged = "a\nb\u001b[31m\u2028c"
        val text = message(text(forged), text(forged), checkIdentifiers = false).single().message
        assertTrue(text.none { it.isISOControl() || it == '\u2028' }, text)
        assertTrue("a\uFFFDb\uFFFD[31m\uFFFDc" in text, text)
    }

    @Test
    fun aDanglingChildNamesItsFieldForAnArrayItemAndASingleChild() {
        val validator =
            CatalogValidator.fromJsonString(
                """
                { "catalogId": "urn:test:field", "components": {
                  "Stack": { "type": "object", "properties": { "slots": { "type": "array", "items": { "REF": "common_types.json#/DEFS/ComponentId" } } } },
                  "Card": { "type": "object", "properties": { "child": { "REF": "common_types.json#/DEFS/ComponentId" } } } } }
                """
                    .replace("REF", "\$ref")
                    .replace("DEFS", "\$defs")
            )

        fun danglingMessage(parent: JsonObject, withField: Boolean): String {
            val candidate = mapOf("held" to text("held"), "p" to parent)
            val errors =
                ComponentIntegrity.graphErrors(
                    candidate,
                    candidate.keys,
                    "p",
                    "s1",
                    declaredChildren = { validator.childReferences(it, "urn:test:field") },
                    childField =
                        if (withField)
                            { node, id ->
                                validator.childReferenceField(node, id, "urn:test:field")
                            }
                        else { _, _ -> null },
                )
            return errors.single { it.code == A2uiError.DANGLING_REFERENCE }.message
        }

        val stack =
            node("p", "Stack") {
                putJsonArray("slots") {
                    add("held")
                    add("missing")
                }
            }
        assertTrue(
            "references non-existent component 'missing' in field 'slots[1]'" in
                danglingMessage(stack, true)
        )
        assertTrue(
            "in field 'child'" in danglingMessage(card("p", "missing"), true),
            danglingMessage(card("p", "missing"), true),
        )
        assertTrue("in field" !in danglingMessage(stack, false))
    }
}
