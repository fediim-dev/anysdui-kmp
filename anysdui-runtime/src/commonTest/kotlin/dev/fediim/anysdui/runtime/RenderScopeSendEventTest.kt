package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * #1209: `RenderScope.sendEvent` sends an event with the context it is given, evaluating nothing,
 * through the same interceptors as `action`.
 */
class RenderScopeSendEventTest {

    private class FakeTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }

        override val incoming = kotlinx.coroutines.flow.emptyFlow<A2uiMessage>()
    }

    private val node =
        ComponentNode(
            "app",
            "McpApp",
            buildJsonObject {
                put("id", "app")
                put("component", "McpApp")
            },
        )

    private fun scope(
        transport: FakeTransport,
        interceptors: List<ActionInterceptor> = emptyList(),
    ): RenderScope {
        val host = SurfaceHost(transport = transport, actionInterceptors = interceptors)
        val state =
            SurfaceState("surf_event", "urn:catalog:test", transport = transport, host = host)
        state.dataModel["/secret"] = JsonPrimitive("hidden")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        return RenderScope(state, renderer)
    }

    private val literalContext: JsonObject = buildJsonObject {
        putJsonObject("at") { put("@path", "/secret") }
        putJsonObject("call") {
            put("@call", "openUrl")
            putJsonObject("args") { put("url", "https://example.com") }
        }
    }

    @Test
    fun anAtPathAndAnAtCallContextAreSentLiterally() {
        val transport = FakeTransport()
        scope(transport).sendEvent(node, "greet", literalContext)
        val action = transport.sent.single() as Action
        assertEquals("greet", action.name)
        assertEquals("surf_event", action.surfaceId)
        assertEquals("app", action.sourceComponentId)
        assertEquals(literalContext, action.context)
    }

    @Test
    fun interceptorsRunAndANullResultSendsNothing() {
        val transport = FakeTransport()
        val changed = buildJsonObject { put("screen", "checkout") }
        scope(transport, listOf(ActionInterceptor { it.copy(context = changed) }))
            .sendEvent(node, "greet", literalContext)
        assertEquals(changed, (transport.sent.single() as Action).context)

        val consumed = FakeTransport()
        scope(consumed, listOf(ActionInterceptor { null })).sendEvent(node, "greet", literalContext)
        assertTrue(consumed.sent.isEmpty())
    }

    @Test
    fun aScopedInterceptorRunsBeforeTheHostOne() {
        val transport = FakeTransport()
        val order = mutableListOf<String>()
        scope(
                transport,
                listOf(
                    ActionInterceptor {
                        order += "host"
                        it
                    }
                ),
            )
            .withActionInterceptor {
                order += "scoped"
                it
            }
            .sendEvent(node, "greet", literalContext)
        assertEquals(listOf("scoped", "host"), order)
    }

    @Test
    fun aLeavingChildSendsNothing() {
        val transport = FakeTransport()
        scope(transport)
            .withLeaving(JsonObject(emptyMap()))
            .sendEvent(node, "greet", literalContext)
        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun aBoundedWriteIsRefusedOverTheHostsDataModelLimit() {
        val transport = FakeTransport()
        val host =
            SurfaceHost(transport = transport, limits = SurfaceHostLimits(maxDataModelBytes = 200))
        val state = SurfaceState("surf_w", "urn:catalog:test", transport = transport, host = host)
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val scope = RenderScope(state, renderer)
        assertTrue(scope.writeScopedBounded("/small", JsonPrimitive("ok")))
        assertEquals(false, scope.writeScopedBounded("/big", JsonPrimitive("x".repeat(300))))
        assertEquals(null, state.dataModel["/big"])
        // The unbounded entry has no such limit.
        assertTrue(scope.writeScoped("/big", JsonPrimitive("x".repeat(300))))
    }
}
