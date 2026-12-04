package dev.fediim.anysdui.compose.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.FixtureTransport
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.ResourceResolver
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceHostLimits
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Drives one surface of catalog components in a UI test: creates it from catalog registrations,
 * updates its components and data, replaces components with stubs, and collects what the surface
 * sends.
 *
 * Draw the surface with [SduiTestSurface] inside `runComposeUiTest`.
 *
 * [Invariant] One surface, [surfaceId]; every message the controller applies targets it.
 * [Invariant] The controller renders through production code: [host] is a [SurfaceHost] built from
 * the registrations, each renderer wrapped only to look up stubs, so catalog routing, resource
 * resolution and readiness behave as without the kit. [Invariant] The host validates in LENIENT
 * mode, with no limits, set explicitly: a component that fails validation is replaced by an error
 * text node and reported in [errors], never thrown. [SideEffects] Messages the surface sends are
 * recorded and go nowhere: there is no agent.
 *
 * Threading: call the mutating members ([createSurface], [updateComponents], [updateDataModel],
 * [stubById], [stubByComponent]) on the test thread, then call `waitForIdle()` before asserting.
 * The UI test environment applies pending snapshot changes and recomposes in `waitForIdle()`.
 *
 * [functionRegistry] is the host's function registry; pass one with the MCP data functions
 * registered to run them locally.
 *
 * @throws IllegalArgumentException if `registrations` is empty.
 */
class SduiTestController(
    private val registrations: List<CatalogRegistration<CatalogRenderer>>,
    val surfaceId: String = "test",
    private val functionRegistry: FunctionRegistry<SurfaceHost> = FunctionRegistry.default(),
) : AutoCloseable {

    private val stubsById = mutableStateMapOf<String, @Composable (ComponentNode) -> Unit>()
    private val stubsByComponent = mutableStateMapOf<String, @Composable (ComponentNode) -> Unit>()
    private val transport = FixtureTransport(emptyList())

    /** The host the surface lives in; its renderers are the stubbing wrappers. */
    val host: SurfaceHost

    init {
        require(registrations.isNotEmpty()) { "registrations must not be empty" }
        host =
            SurfaceHost(
                registrations.map { CatalogRegistration(stubbing(it.renderer), it.validator) },
                transport = transport,
                functionRegistry = functionRegistry,
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
            )
    }

    /**
     * Creates the surface with [components] and [dataModel]; [catalogId] is the surface's default
     * catalog, the first registration's unless given.
     *
     * [Invariant] Only the component with id `root` is drawn, as the root; the host never falls
     * back to the first component. [Invariant] Ingress faults land in [errors] and are never
     * thrown. LENIENT replaces an invalid component with an error text node. Assert that [errors]
     * is empty.
     */
    fun createSurface(
        components: List<JsonObject>,
        dataModel: JsonObject? = null,
        catalogId: String = registrations.first().catalogId,
    ) {
        host.apply(
            CreateSurface(surfaceId, catalogId, components = components, dataModel = dataModel)
        )
    }

    /**
     * Applies one `updateComponents` message to the surface, on the calling thread; call
     * `waitForIdle()` afterwards.
     */
    fun updateComponents(components: List<JsonObject>) {
        host.apply(UpdateComponents(surfaceId, components))
    }

    /**
     * Applies one `updateDataModel` write of [value] at the JSON Pointer [path], on the calling
     * thread; call `waitForIdle()` afterwards.
     */
    fun updateDataModel(path: String, value: JsonElement) {
        host.apply(UpdateDataModel(surfaceId, path, value))
    }

    /**
     * The data model value at the JSON Pointer [path]; null when the surface or the path is absent.
     */
    fun value(path: String): JsonElement? = host.getSurface(surfaceId)?.resolvePointer(path)

    /**
     * The `Action` messages among the newest 256 messages the surface sent, in send order; a copy.
     * Other messages, such as errors, are not in it.
     */
    val actions: List<Action>
        get() = transport.sentMessages.filterIsInstance<Action>()

    /**
     * The errors the host emitted, in send order; a copy of the newest 256 of
     * [SurfaceHost.emittedErrors].
     */
    val errors: List<A2uiError>
        get() = host.emittedErrors.toList()

    /**
     * Draws [content] in place of the component with id [id].
     *
     * [Invariant] An id stub wins over a [stubByComponent] stub. [Invariant] A stubbed node is
     * always ready, and its children are not rendered. [Invariant] The stub applies in every
     * registered catalog, to a node that catalog draws. [Invariant] A stub added later applies at
     * that node's next recomposition: call `waitForIdle()` after adding it.
     */
    fun stubById(id: String, content: @Composable (ComponentNode) -> Unit) {
        stubsById[id] = content
    }

    /**
     * Draws [content] in place of every component named [name] that has no [stubById] stub; the
     * same rules as [stubById] apply.
     */
    fun stubByComponent(name: String, content: @Composable (ComponentNode) -> Unit) {
        stubsByComponent[name] = content
    }

    /** Cancels the host's coroutine scope. */
    override fun close() {
        host.coroutineScope.cancel()
    }

    private fun stubbing(inner: CatalogRenderer): CatalogRenderer =
        if (inner is ResourceResolver) ResolvingStubRenderer(inner, inner, ::stubFor)
        else StubRenderer(inner, ::stubFor)

    private fun stubFor(node: ComponentNode): (@Composable (ComponentNode) -> Unit)? =
        stubsById[node.id] ?: stubsByComponent[node.component]
}

/**
 * Wraps [inner]: a node with a stub draws the stub, any other goes to [inner]. Forwards the
 * identity members, so routing and validation see the same catalog.
 */
private open class StubRenderer(
    private val inner: CatalogRenderer,
    private val stubFor: (ComponentNode) -> (@Composable (ComponentNode) -> Unit)?,
) : CatalogRenderer {
    override val catalogId: String
        get() = inner.catalogId

    override val supportedCatalogIds: List<String>
        get() = inner.supportedCatalogIds

    override val supportedComponentNames: Set<String>
        get() = inner.supportedComponentNames

    override fun canRender(componentName: String): Boolean = inner.canRender(componentName)

    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
        stubFor(node) != null || inner.isReady(node, scope)

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        val stub = stubFor(node)
        if (stub != null) stub(node) else inner.Render(node, scope)
    }
}

/**
 * A [StubRenderer] that is a [ResourceResolver], delegating all of its members to [resolver] (the
 * wrapped renderer itself), so the runtime finds the same resolvers as without the kit.
 */
private class ResolvingStubRenderer(
    inner: CatalogRenderer,
    resolver: ResourceResolver,
    stubFor: (ComponentNode) -> (@Composable (ComponentNode) -> Unit)?,
) : StubRenderer(inner, stubFor), ResourceResolver by resolver
