package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.FunctionRegistry
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/** #1585: a registry expression function is local; `writeFromAction` needs its own activation. */
@OptIn(AnysduiInternalApi::class)
class RegistryExpressionRoutingTest {

    private class Sink : SduiTransport {
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {}
    }

    private val catalogId = "urn:test:registry-expr:1.0.0"
    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = this@RegistryExpressionRoutingTest.catalogId
            override val supportedComponentNames: Set<String> = setOf("Label")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private val registry =
        FunctionRegistry.default<SurfaceHost>().apply {
            registerExpression("shout") { _, _ -> JsonPrimitive("HEY") }
        }

    private val host =
        SurfaceHost(
            transport = Sink(),
            validator =
                ModelSourceGuard(
                    delegate = null,
                    policy = ModelSourcePolicy(),
                    declaredCatalogIds = listOf(catalogId),
                ),
            functionRegistry = registry,
            coroutineScope = coroutineScope,
        )

    @AfterTest
    fun tearDown() {
        coroutineScope.cancel()
    }

    private fun surface(id: String): SurfaceState {
        host.apply(CreateSurface(id, catalogId))
        host.apply(UpdateDataModel(id, "/x", JsonPrimitive("old")))
        return assertNotNull(host.surfaces[id])
    }

    @Test
    fun aRegistryExpressionIsLocalAndAnUnregisteredNameGoesToTheAgent() {
        assertEquals(Routing.Local, host.routingOf("shout", null, userActivated = false))
        assertIs<Routing.Agent>(host.routingOf("unknownFn", null, userActivated = false))
        val shout = host.expressionFunctions.getValue("shout")
        assertEquals(
            JsonPrimitive("HEY"),
            shout.invoke(emptyMap(), EvalContext(resolvePath = { null })),
        )
    }

    @Test
    fun aBuiltInNameCannotBeRegisteredAsAnExpression() {
        assertFailsWith<IllegalArgumentException> {
            registry.registerExpression("regex") { _, _ -> JsonPrimitive("x") }
        }
    }

    @Test
    fun writeFromActionOutsideAnActionWritesNothing() = runBlocking {
        val state = surface("main")
        assertFalse(host.writeFromAction("/x", JsonPrimitive("new")))
        assertEquals(JsonPrimitive("old"), state.resolvePointer("/x"))
    }

    @Test
    fun writeFromActionWithAnotherSurfacesActivationWritesNothing() = runBlocking {
        val main = surface("main")
        val other = surface("other")
        val foreign =
            SurfaceHost(
                transport = Sink(),
                functionRegistry = registry,
                coroutineScope = coroutineScope,
            )
        foreign.apply(CreateSurface("main", catalogId))
        val foreignState = assertNotNull(foreign.surfaces["main"])
        val written =
            withContext(UserActivation(foreignState, RenderScope(foreignState, renderer)) { it }) {
                host.writeFromAction("/x", JsonPrimitive("new"))
            }
        assertFalse(written)
        assertEquals(JsonPrimitive("old"), main.resolvePointer("/x"))
        assertEquals(JsonPrimitive("old"), other.resolvePointer("/x"))
        val own =
            withContext(UserActivation(main, RenderScope(main, renderer)) { it }) {
                host.writeFromAction("/x", JsonPrimitive("new"))
            }
        assertTrue(own)
        assertEquals(JsonPrimitive("new"), main.resolvePointer("/x"))
        assertEquals(JsonPrimitive("old"), other.resolvePointer("/x"))
    }

    @Test
    fun writeFromActionPastMaxDataModelBytesIsRefused() = runBlocking {
        val small =
            SurfaceHost(
                transport = Sink(),
                functionRegistry = registry,
                coroutineScope = coroutineScope,
                limits = SurfaceHostLimits(maxDataModelBytes = 64),
            )
        small.apply(CreateSurface("main", catalogId))
        val state = assertNotNull(small.surfaces["main"])
        val written =
            withContext(UserActivation(state, RenderScope(state, renderer)) { it }) {
                small.writeFromAction("/big", JsonPrimitive("x".repeat(500)))
            }
        assertFalse(written)
        assertEquals(null, state.resolvePointer("/big"))
    }
}
