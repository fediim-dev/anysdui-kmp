package dev.fediim.anysdui.runtime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A renderer whose `Cell` remembers a token per item `name`; `Lazy` draws its rows lazily. */
internal class RowProbe(private val cellHeight: Int = 20) : CatalogRenderer {
    override val catalogId = "urn:test:rows"
    override val supportedComponentNames = setOf("Box", "Lazy", "Cell")
    val tokens = mutableMapOf<String, Any>()
    val active = mutableSetOf<String>()
    val listState = LazyListState()

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        when (node.component) {
            "Box" -> Column { scope.RenderChildren(node, "children") }
            "Lazy" -> {
                val rows = scope.rememberTemplateRows(node, "children")
                if (rows != null) {
                    LazyColumn(Modifier.height(200.dp), listState) { templateRows(rows) }
                } else {
                    Column { scope.RenderChildren(node, "children") }
                }
            }
            "Cell" -> {
                val name = (scope.resolveValue(path("name")) as? JsonPrimitive)?.content ?: "?"
                val index = (scope.resolveValue(path("@index")) as? JsonPrimitive)?.content
                val token = remember { Any() }
                tokens[name] = token
                DisposableEffect(name) {
                    active += name
                    onDispose { active -= name }
                }
                Box(
                    Modifier.height(cellHeight.dp).clickable {
                        scope.writeScoped("mark", JsonPrimitive("x"))
                    }
                ) {
                    BasicText("$name@$index")
                }
            }
        }
    }
}

internal fun path(p: String) = buildJsonObject { put("@path", p) }

internal fun comp(id: String, component: String, vararg props: Pair<String, Any>) =
    buildJsonObject {
        put("id", id)
        put("component", component)
        for ((k, v) in props) {
            when (v) {
                is List<*> ->
                    put(k, buildJsonArray { v.forEach { add(JsonPrimitive(it as String)) } })
                is JsonObject -> put(k, v)
                else -> put(k, v as String)
            }
        }
    }

internal fun template(path: String, id: String = "cell") = buildJsonObject {
    put("componentId", id)
    put("path", path)
}

internal fun item(name: String, id: JsonPrimitive? = null) = buildJsonObject {
    put("name", name)
    if (id != null) put("id", id)
}

@OptIn(ExperimentalTestApi::class)
class TemplateRowKeyTest {

    @Test
    fun keysUseTheIdElseTheIndex() {
        val items =
            JsonArray(
                listOf(
                    item("a", JsonPrimitive("x")),
                    item("b", JsonPrimitive(7)),
                    item("c", JsonPrimitive("7")),
                    item("d"),
                    item("e", JsonNull),
                    item("f", JsonPrimitive(true)),
                    JsonPrimitive("plain"),
                    JsonArray(emptyList()),
                    item("g", JsonPrimitive("x")),
                )
            )
        val keys = templateItemKeys(items, 100)
        assertEquals(listOf("\"x\"", "7", "\"7\"", "@3", "@4", "@5", "@6", "@7", "@8"), keys)
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(listOf("\"x\"", "7"), templateItemKeys(items, 2))
    }

    private fun surface(items: List<JsonObject>, rootComponent: String = "Box"): SurfaceState {
        val state = SurfaceState("s", "urn:test:rows")
        state.apply(
            CreateSurface(
                "s",
                "urn:test:rows",
                components =
                    listOf(
                        comp("root", rootComponent, "children" to template("/items")),
                        comp("cell", "Cell"),
                    ),
                dataModel = buildJsonObject { put("items", JsonArray(items)) },
            )
        )
        return state
    }

    private fun androidx.compose.ui.test.ComposeUiTest.show(state: SurfaceState, probe: RowProbe) {
        setContent {
            val scope = remember { RenderScope(state, probe, errorComponent = { _, _ -> }) }
            RenderRoot(scope, state.components.getValue("root"))
        }
        waitForIdle()
    }

    private fun insertAtZero(state: SurfaceState, items: List<JsonObject>) {
        state.apply(UpdateDataModel("s", "/items", JsonArray(items)))
    }

    private fun checkInsertAtZero(rootComponent: String, controlByPosition: Boolean) =
        runComposeUiTest {
            val probe = RowProbe()
            val old =
                if (controlByPosition) listOf(item("a"), item("b"))
                else listOf(item("a", JsonPrimitive("A")), item("b", JsonPrimitive("B")))
            val inserted =
                if (controlByPosition) listOf(item("n")) + old
                else listOf(item("n", JsonPrimitive("N"))) + old
            val state = surface(old, rootComponent)
            show(state, probe)
            val a = probe.tokens.getValue("a")
            val b = probe.tokens.getValue("b")
            insertAtZero(state, inserted)
            waitForIdle()
            if (controlByPosition) {
                // by position: row 1 now shows "a", but its token is the one row 1 had ("b")
                assertSame(b, probe.tokens.getValue("a"))
                onNodeWithText("a@1").assertExists()
            } else {
                assertSame(a, probe.tokens.getValue("a"))
                assertSame(b, probe.tokens.getValue("b"))
                onNodeWithText("a@1").assertExists()
                onNodeWithText("b@2").assertExists()
                // a relative write lands at the moved row's new path
                onNodeWithText("a@1").performClick()
                waitForIdle()
                assertEquals(JsonPrimitive("x"), state.dataModel.read("/items/1/mark"))
            }
        }

    @Test fun eagerRowsKeepTheirStateWhenAnItemIsInsertedAtZero() = checkInsertAtZero("Box", false)

    @Test fun eagerRowsWithoutIdsKeepTheirStateByPosition() = checkInsertAtZero("Box", true)

    @Test fun lazyRowsKeepTheirStateWhenAnItemIsInsertedAtZero() = checkInsertAtZero("Lazy", false)

    @Test
    fun changingAnIdResetsThatRowOnly() = runComposeUiTest {
        val probe = RowProbe()
        val old = listOf(item("a", JsonPrimitive("A")), item("b", JsonPrimitive("B")))
        val state = surface(old, "Lazy")
        show(state, probe)
        val a = probe.tokens.getValue("a")
        val b = probe.tokens.getValue("b")
        insertAtZero(state, listOf(item("a", JsonPrimitive("A2")), old[1]))
        waitForIdle()
        assertNotSame(a, probe.tokens.getValue("a"))
        assertSame(b, probe.tokens.getValue("b"))
    }
}
