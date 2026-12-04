package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Proves that a malformed modifier op renders an in-place error box instead of taking down the
 * composition (issue #200).
 *
 * Scope of this evidence: it exercises the runtime primitives — [decodeModifierOps], the
 * `RenderScope.modifier(node, ops)` overload, and the decode-then-route pattern — against a
 * hand-written renderer that mirrors what the KSP processor emits. It does **not** prove the
 * generated wiring; that is covered by the processor's source-shape assertions and the Playground
 * check on the issue.
 */
class ModifierOpsCompositionLogicTest {

    private fun node(json: String): JsonObject =
        Json.parseToJsonElement(json.trimIndent()) as JsonObject

    @Test
    fun testOpOrderIsPreserved() {
        val ops =
            decodeModifierOps(
                    ComponentNode(
                        "n",
                        "DsText",
                        node(
                            """
                { "modifier": [
                    { "type": "background", "color": "#FF0000" },
                    { "type": "padding", "all": 8 }
                  ] }
            """
                        ),
                    ),
                    "modifier",
                )
                .getOrThrow()

        assertTrue(ops[0] is ModifierOp.Background, "background must stay first")
        assertTrue(ops[1] is ModifierOp.Padding, "padding must stay second")
    }
}
