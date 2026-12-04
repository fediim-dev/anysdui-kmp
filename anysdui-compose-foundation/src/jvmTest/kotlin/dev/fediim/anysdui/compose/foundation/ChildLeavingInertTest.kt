package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The inert copy of a leaving child (RFC-0006 MOT-03): no input, focus, semantics, writes,
 * actions or agent calls.
 */
@OptIn(ExperimentalTestApi::class)
class ChildLeavingInertTest : ChildMotionTestBase() {

    // d) ---------------------------------------------------------------------------------------

    private fun ComposeUiTest.tap(bounds: DpRect) {
        val x = (bounds.left.value + bounds.right.value) / 2f
        val y = (bounds.top.value + bounds.bottom.value) / 2f
        onRoot().performTouchInput { click(Offset(x, y)) }
        advance(32)
    }

    private val tappable = arrayOf("text" to JsonPrimitive("Bye"), "onClick" to clicked)

    @Test
    fun aLeavingChildCannotBeTapped() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", "a", "p"), probe("a"), probe("p", *tappable)),
            )
        with(f) {
            show(listenTo = "p")
            val p = bounds("p")
            tap(p)
            assertEquals(1, presses.filterIsInstance<PressInteraction.Press>().size, "control")

            update(column("root", "a"))
            advance(16)
            advance(50)
            tap(p)
            assertEquals(
                1,
                presses.filterIsInstance<PressInteraction.Press>().size,
                "the copy takes no press",
            )
        }
    }

    // e) ---------------------------------------------------------------------------------------

    @Test
    fun aLeavingChildCannotTakeFocusByRequestOrTraversal() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", "a", "p"), probe("a"), probe("p", *tappable)),
            )
        with(f) {
            show()
            // Control: the live p takes focus by request, and by traversal from its sibling.
            val live = rec.last("p")
            runOnUiThread { live.requester.requestFocus() }
            advance(16)
            assertTrue(rec.focused[live.serial] == true, "control: requested")
            runOnUiThread { rec.last("a").requester.requestFocus() }
            advance(16)
            assertFalse(rec.focused[live.serial] == true)
            runOnUiThread { focusManager!!.moveFocus(FocusDirection.Next) }
            advance(16)
            assertTrue(rec.focused[live.serial] == true, "control: traversal")

            // It leaves while focused.
            update(column("root", "a"))
            advance(16)
            val copy = rec.last("p")
            assertNotEquals(live.serial, copy.serial)
            assertFalse(rec.focused[copy.serial] == true, "not focused in the frame it leaves")

            runOnUiThread { copy.requester.requestFocus() }
            advance(16)
            assertFalse(rec.focused[copy.serial] == true, "a request is refused")

            runOnUiThread { rec.last("a").requester.requestFocus() }
            advance(16)
            runOnUiThread { focusManager!!.moveFocus(FocusDirection.Next) }
            advance(16)
            assertFalse(rec.focused[copy.serial] == true, "traversal skips it")
        }
    }

    // f) ---------------------------------------------------------------------------------------

    @Test
    fun aLeavingChildCannotWriteOrAct() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "a", "p"),
                    probe("a"),
                    probe("p", "value" to bound("/v"), "onClick" to clicked),
                ),
                buildJsonObject { put("v", "old") },
            )
        with(f) {
            show()
            // Control: live captures write and send.
            val live = rec.last("p")
            assertTrue(live.write("/w", JsonPrimitive(1)))
            assertEquals(JsonPrimitive(1), state.resolvePointer("/w"))
            live.update!!("live")
            assertEquals(JsonPrimitive("live"), state.resolvePointer("/v"))
            live.action()
            assertEquals(1, transport.actions.size)

            update(column("root", "a"))
            advance(16)
            val copy = rec.last("p")
            assertNotEquals(live.serial, copy.serial)
            assertFalse(copy.write("/w", JsonPrimitive(2)))
            copy.update!!("copy")
            copy.action()
            assertEquals(JsonPrimitive(1), state.resolvePointer("/w"))
            assertEquals(JsonPrimitive("live"), state.resolvePointer("/v"))
            assertEquals(1, transport.actions.size, "the copy's action sends nothing")
        }
    }

    // g) ---------------------------------------------------------------------------------------

    @Test
    fun aLeavingChildHasNoSemantics() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "a", "p"),
                    probe("a"),
                    probe("p", "text" to JsonPrimitive("Bye")),
                ),
            )
        with(f) {
            show()
            onAllNodesWithText("Bye").assertCountEquals(1)

            update(column("root", "a"))
            advance(16)
            advance(100)
            assertEquals(1, rec.composedCount("p"), "the copy is composed")
            onAllNodesWithText("Bye").assertCountEquals(0)
        }
    }

    // s) ---------------------------------------------------------------------------------------

    private fun declared(name: String) =
        """"$name": { "returnType": "string", "properties": { "@call": { "const": "$name" }, "args": { "type": "object", "properties": { "q": { "type": "string" } } } } }"""

    private val callValidator =
        CompositeCatalogValidator.of(
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$probeCatalog", "components": { "PCol": { "type": "object", "properties": { "children": {} }, "required": [] }, "Probe": { "type": "object", "properties": { "call": {} }, "required": [] } }, "functions": { ${declared("lookup")} } }"""
            )
        )

    @Test
    fun aLeavingChildNeverCallsTheAgent() = runComposeUiTest {
        fun lookup(q: String) = buildJsonObject {
            put("@call", "lookup")
            put("args", buildJsonObject { put("q", q) })
            put("catalogId", probeCatalog)
        }
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    node("root", "PCol", "children" to ids("live", "leaving")),
                    node("live", "Probe", "call" to lookup("live")),
                    node("leaving", "Probe", "call" to lookup("leaving")),
                ),
                validator = callValidator,
                catalog = probeCatalog,
            )
        with(f) {
            show()
            assertEquals(0, transport.calls.size, "nothing reads the binding yet")
            update(node("root", "PCol", "children" to ids("live")))
            advance(16)
            assertEquals(2, rec.composedCount("live") + rec.composedCount("leaving"))

            // Both placements now read the binding; only the live one may call.
            rec.counter.intValue++
            advance(16)
            advance(16)
            val calls = transport.calls
            assertEquals(1, calls.size, "control: the live placement's first read called once")
            assertEquals("live", (calls.single().callFunction.args["q"] as JsonPrimitive).content)
            assertEquals(1, rec.composedCount("leaving"), "the copy recomposed without a call")
        }
    }
}
