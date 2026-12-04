package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntSize
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1578 (ledger L11): an unknown component type and a reference cycle draw a zero-size node and are
 * reported to the agent, whatever hook draws them.
 */
@OptIn(ExperimentalTestApi::class)
class RenderFallbackTest {

    private object Renderer : CatalogRenderer {
        override val catalogId = "urn:test:fallback"
        override val supportedComponentNames = setOf("Box", "Label")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            when (node.component) {
                "Box" ->
                    Column {
                        (node["children"] as? JsonArray)?.forEach {
                            scope.RenderChild((it as JsonPrimitive).content)
                        }
                    }
                "Label" ->
                    BasicText(
                        (scope.resolveValue(node["text"]) as? JsonPrimitive)?.content.orEmpty()
                    )
                else -> scope.UnknownComponent(node)
            }
        }
    }

    private fun obj(id: String, component: String, vararg props: Pair<String, Any>) =
        buildJsonObject {
            put("id", id)
            put("component", component)
            for ((key, value) in props) {
                when (value) {
                    is List<*> ->
                        put(
                            key,
                            buildJsonArray { value.forEach { add(JsonPrimitive(it as String)) } },
                        )
                    is JsonObject -> put(key, value)
                    else -> put(key, value as String)
                }
            }
        }

    private class Fixture(val host: SurfaceHost, val transport: FixtureTransport) {
        val errors: List<A2uiError.Surface>
            get() = transport.sentMessages.filterIsInstance<A2uiError.Surface>()

        fun sent(code: String) = errors.filter { it.code == code }
    }

    private fun fixture(components: List<JsonObject>, dataModel: JsonObject? = null): Fixture {
        val transport = FixtureTransport(emptyList())
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        host.apply(
            CreateSurface("s", Renderer.catalogId, components = components, dataModel = dataModel)
        )
        return Fixture(host, transport)
    }

    private fun fallbacks(nodes: List<SemanticsNode>): List<RenderFallback> = nodes.mapNotNull {
        it.config.getOrNull(A2uiRenderFallback)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.fallbackNodes(): List<SemanticsNode> =
        onAllNodes(SemanticsMatcher("fallback") { it.config.contains(A2uiRenderFallback) }, true)
            .fetchSemanticsNodes()

    private fun androidx.compose.ui.test.ComposeUiTest.show(
        fixture: Fixture,
        unknownComponent: (@Composable (ComponentNode) -> Unit)? = null,
        errorComponent: (@Composable (ComponentNode, Throwable) -> Unit)? = null,
    ) {
        val state = fixture.host.getSurface("s")!!
        setContent {
            val scope = remember {
                RenderScope(
                    state,
                    Renderer,
                    unknownComponent = unknownComponent,
                    errorComponent = errorComponent,
                )
            }
            RenderRoot(scope, state.components.getValue("root"))
        }
        waitForIdle()
    }

    @Test
    fun anUnknownTypeDrawsAZeroSizeFallbackAndIsReported() = runComposeUiTest {
        val f = fixture(listOf(obj("root", "Box", "children" to listOf("x")), obj("x", "Mystery")))
        show(f)
        val nodes = fallbackNodes()
        assertEquals(listOf(RenderFallback("x", "unknown-type")), fallbacks(nodes))
        assertEquals(IntSize.Zero, nodes.single().size)
        assertEquals(1, f.sent(A2uiError.UNKNOWN_COMPONENT_TYPE).size)
    }

    @Test
    fun aCycleDrawsAZeroSizeFallbackAndIsReported() = runComposeUiTest {
        val f =
            fixture(
                listOf(
                    obj("root", "Box", "children" to listOf("a")),
                    obj("a", "Box", "children" to listOf("root")),
                )
            )
        show(f)
        val nodes = fallbackNodes()
        assertEquals(listOf(RenderFallback("root", "cyclic")), fallbacks(nodes))
        assertEquals(IntSize.Zero, nodes.single().size)
        assertEquals(1, f.sent(A2uiError.CYCLIC_REFERENCE).size)
    }

    @Test
    fun threeRecompositionsSendExactlyOneOfEachCode() = runComposeUiTest {
        val f =
            fixture(
                listOf(
                    obj("root", "Box", "children" to listOf("t", "x", "a")),
                    obj("t", "Label", "text" to buildJsonObject { put("@path", "/n") }),
                    obj("x", "Mystery"),
                    obj("a", "Box", "children" to listOf("root")),
                ),
                buildJsonObject { put("n", "0") },
            )
        show(f)
        for (n in 1..3) {
            f.host.apply(UpdateDataModel("s", "/n", JsonPrimitive("$n")))
            waitForIdle()
        }
        onNodeWithText("3").assertExists()
        assertEquals(1, f.sent(A2uiError.UNKNOWN_COMPONENT_TYPE).size)
        assertEquals(1, f.sent(A2uiError.CYCLIC_REFERENCE).size)
    }

    @Test
    fun anUnknownComponentHookDrawsAndTheSameErrorIsSent() = runComposeUiTest {
        val f = fixture(listOf(obj("root", "Box", "children" to listOf("x")), obj("x", "Mystery")))
        show(f, unknownComponent = { BasicText("hook:${it.id}") })
        onNodeWithText("hook:x").assertExists()
        assertEquals(emptyList(), fallbacks(fallbackNodes()))
        assertEquals(1, f.sent(A2uiError.UNKNOWN_COMPONENT_TYPE).size)
    }

    @Test
    fun anErrorComponentHookDrawsACycleAndTheSameErrorIsSent() = runComposeUiTest {
        val f =
            fixture(
                listOf(
                    obj("root", "Box", "children" to listOf("a")),
                    obj("a", "Box", "children" to listOf("root")),
                )
            )
        show(f, errorComponent = { node, _ -> BasicText("hook:${node.id}") })
        onNodeWithText("hook:root").assertExists()
        assertEquals(1, f.sent(A2uiError.CYCLIC_REFERENCE).size)
    }

    @Test
    fun aHugeIdIsCutInTheError() = runComposeUiTest {
        val id = "i".repeat(100_000)
        val f = fixture(listOf(obj("root", "Box", "children" to listOf(id)), obj(id, "Mystery")))
        show(f)
        val sent = f.sent(A2uiError.UNKNOWN_COMPONENT_TYPE).single()
        assertTrue(sent.message.length < 400, "message is ${sent.message.length} characters")
    }

    @Test
    fun aFloodOfUnknownComponentsIsBoundedAndNeverSilencesAnEvaluationFailure() = runComposeUiTest {
        val ids = (0 until 200).map { "u$it" }
        val f =
            fixture(
                listOf(obj("root", "Box", "children" to ids)) + ids.map { obj(it, "Mystery$it") }
            )
        show(f)
        val unknown = f.sent(A2uiError.UNKNOWN_COMPONENT_TYPE).size
        val notices = f.sent(A2uiError.EXPRESSION_ERROR).size
        assertEquals(64, unknown)
        assertEquals(1, notices)
        f.host.reportEvaluationFailure(
            "s",
            EvaluationFailure(EvaluationFailureKind.EXPRESSION, "later failure"),
        )
        assertTrue(f.sent(A2uiError.EXPRESSION_ERROR).any { it.message == "later failure" })
    }

    @Test
    fun aFloodsNoticeNamesRenderReportsAndItsLogLinesShareTheSendBound() {
        val lines = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            runComposeUiTest {
                val ids = (0 until 200).map { "v$it" }
                val f =
                    fixture(
                        listOf(obj("root", "Box", "children" to ids)) +
                            ids.map { obj(it, "Mystery$it") }
                    )
                show(f)
                val notice = f.sent(A2uiError.EXPRESSION_ERROR).single()
                assertTrue("distinct render reports" in notice.message, notice.message)
            }
        } finally {
            SduiDiagnostics.handler = previous
        }
        assertEquals(65, lines.count { "[UNKNOWN_COMPONENT_TYPE]" in it }, "$lines")
    }

    @Test
    fun aCycleLogsExactlyOneTaggedLine() {
        val lines = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            runComposeUiTest {
                val f =
                    fixture(
                        listOf(
                            obj("root", "Box", "children" to listOf("a")),
                            obj("a", "Box", "children" to listOf("root")),
                        )
                    )
                show(f)
            }
        } finally {
            SduiDiagnostics.handler = previous
        }
        assertEquals(1, lines.count { "[CYCLIC_REFERENCE]" in it }, "$lines")
        assertEquals(1, lines.count { "Reference cycle" in it }, "$lines")
    }
}
