package dev.fediim.anysdui.runtime.conformance

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.A2uiRenderFallback
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.CompositeCatalogRenderer
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.semanticsAccessibility
import dev.fediim.anysdui.runtime.undecodableFrameError
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One node of the rendered view tree: a placement of a component, a pending slot, or a fallback.
 *
 * [state] is `resolved`, `pending`, `unknown-type` or `cyclic`. [instance] is the remembered
 * placement, null for a pending slot and a cycle.
 */
internal class ViewNode(
    val id: String,
    var type: String?,
    var state: String,
    var occupiesLayout: Boolean,
    val instance: PlacementInstance?,
) {
    val children = mutableListOf<ViewNode>()
}

/**
 * A [SurfaceHost] rendered through `SduiSurface` in a Compose UI test, and read back from the
 * semantics tree (ledger #1578/L5, L6).
 *
 * [Invariant] The host and the rendering are the runtime's own; the only additions are
 * [RecordingRenderer], which tags and records each placement, and a zero-size tagged pending slot.
 * No `errorComponent` is passed, so a render fallback is the one the runtime draws by default.
 * [Invariant] Call [mount] once, inside `runComposeUiTest`; every member that reads the tree needs
 * it. A mutating member waits for the UI test to be idle before it returns.
 */
@OptIn(ExperimentalTestApi::class)
internal class RenderedSurface(
    renderers: List<CatalogRenderer>,
    validator: SduiValidator?,
    mode: ValidationMode,
    functions: FunctionRegistry<SurfaceHost>,
) : AutoCloseable {
    private val transport = RecordingTransport()
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val log = PlacementLog()
    private val renderer: CatalogRenderer =
        RecordingRenderer.wrap(
            renderers.singleOrNull() ?: CompositeCatalogRenderer(renderers),
            log,
        )
    private var mounted by mutableStateOf(true)
    private var uiTest: ComposeUiTest? = null
    private val createdSurfaceIds = mutableListOf<String>()

    val host: SurfaceHost =
        SurfaceHost(
            transport = transport,
            validator = validator,
            validationMode = mode,
            functionRegistry = functions,
            coroutineScope = scope,
        )

    /** The UI test the surface is mounted in. */
    val test: ComposeUiTest
        get() = checkNotNull(uiTest) { "the surface is not mounted" }

    /** Every message the host sent, in send order. */
    val sent: List<A2uiMessage>
        get() = transport.sent

    /** The placements that are in the composition now. */
    val placements: List<PlacementInstance>
        get() = log.instances.filter { it.live }

    /** Every placement of the component [id] ever made, live or forgotten. */
    fun placementsEver(id: String): List<PlacementInstance> = log.instances.filter { id in it.ids }

    /** The ids of the surfaces a `createSurface` of this object created. */
    val createdIds: List<String>
        get() = createdSurfaceIds

    /** Draws the first surface the host holds, once it exists, inside [test]. */
    fun mount(test: ComposeUiTest) {
        uiTest = test
        test.setContent {
            if (mounted) {
                val state = host.surfaces.values.firstOrNull()
                if (state != null) SduiSurface(state, renderer, loadingComponent = PendingSlot)
            }
        }
        test.waitForIdle()
    }

    /** Removes the surface from the composition; the host keeps it. */
    fun unmount() {
        mounted = false
        test.waitForIdle()
    }

    /**
     * Decodes each envelope with [json] and applies it; returns the errors of the envelopes the
     * serializer refused. The errors the host sends are in [sent].
     */
    fun apply(messages: List<JsonElement>, json: Json = A2uiJson): List<ObservedError> {
        val refused = mutableListOf<ObservedError>()
        for ((index, message) in messages.withIndex()) {
            val decoded =
                try {
                    json.decodeFromJsonElement(A2uiMessageSerializer, message)
                } catch (e: Exception) {
                    refused.add(
                        ObservedError.decode(e, index, undecodableFrameError(message.toString(), e))
                    )
                    continue
                }
            if (decoded is CreateSurface) createdSurfaceIds.add(decoded.surfaceId)
            host.apply(decoded)
        }
        test.waitForIdle()
        return refused
    }

    /** The rendered view tree: its roots, in semantics order. */
    fun viewTree(): List<ViewNode> {
        val tops = mutableListOf<ViewNode>()
        val byInstance = HashMap<PlacementInstance, ViewNode>()
        for (root in test.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
            walk(root, null, tops, byInstance)
        }
        val roots = mutableListOf<ViewNode>()
        for (top in tops) {
            val parent = top.instance?.parent?.let(byInstance::get)
            if (parent != null) parent.children.add(top) else roots.add(top)
        }
        return roots
    }

    private fun walk(
        sn: SemanticsNode,
        owner: ViewNode?,
        into: MutableList<ViewNode>,
        byInstance: MutableMap<PlacementInstance, ViewNode>,
    ) {
        val config = sn.config
        val placement = config.getOrNull(A2uiPlacementKey)
        val pending = config.getOrNull(A2uiPendingKey)
        val fallback = config.getOrNull(A2uiRenderFallback)
        val occupies = sn.size != IntSize.Zero
        when {
            placement != null -> {
                val view =
                    ViewNode(
                        placement.id,
                        placement.node.component,
                        "resolved",
                        occupies,
                        placement,
                    )
                byInstance[placement] = view
                into.add(view)
                sn.children.forEach { walk(it, view, view.children, byInstance) }
            }
            pending != null -> into.add(ViewNode(pending, null, "pending", false, null))
            fallback != null ->
                // An unknown type goes through `Render`: the placement and the fallback are one
                // node. A cycle never reaches a renderer, so it is a node of its own.
                if (
                    fallback.state == "unknown-type" &&
                        owner != null &&
                        owner.id == fallback.componentId
                ) {
                    owner.state = fallback.state
                    owner.occupiesLayout = occupies
                } else
                    into.add(ViewNode(fallback.componentId, null, fallback.state, occupies, null))
            else -> sn.children.forEach { walk(it, owner, into, byInstance) }
        }
    }

    /**
     * What an assistive technology reads of the component [id]: `{label?, description?, live?,
     * hidden?, role?, checked?}`, from the first merged child of the component's tagged box
     * (ledger #1578/L6).
     *
     * [Invariant] `role` and `checked` come from the first node, in that child's merged subtree,
     * that sets a `Role`, `SetText` or `EditableText` (a read-only field is still a text box),
     * `SelectableGroup` or `ToggleableState`.
     */
    fun accessibilityOf(id: String): JsonObject {
        val tag =
            test
                .onAllNodes(hasTestTag(placementTag(id)), useUnmergedTree = false)
                .fetchSemanticsNodes()
                .firstOrNull() ?: throw CaseFailure("component '$id' is not rendered")
        val component =
            tag.children.firstOrNull()
                ?: throw CaseFailure("component '$id' draws no semantics node")
        val config = component.config
        return buildJsonObject {
            val keys = semanticsAccessibility(config)
            keys.forEach { (key, value) -> put(key, value) }
            if ("label" !in keys) {
                config
                    .getOrNull(SemanticsProperties.Text)
                    ?.joinToString(" ") { it.text }
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { put("label", it) }
            }
            val stateful = firstStatefulNode(component)
            if (stateful != null) {
                val sc = stateful.config
                val role = roleName(sc)
                if (role != null) put("role", role)
                sc.getOrNull(SemanticsProperties.ToggleableState)?.let {
                    when (it) {
                        ToggleableState.On -> put("checked", true)
                        ToggleableState.Off -> put("checked", false)
                        ToggleableState.Indeterminate -> Unit
                    }
                }
            }
        }
    }

    private fun firstStatefulNode(sn: SemanticsNode): SemanticsNode? {
        val c = sn.config
        if (
            c.getOrNull(SemanticsProperties.Role) != null ||
                c.contains(SemanticsActions.SetText) ||
                c.contains(SemanticsProperties.EditableText) ||
                c.contains(SemanticsProperties.SelectableGroup) ||
                c.getOrNull(SemanticsProperties.ToggleableState) != null
        )
            return sn
        return sn.children.firstNotNullOfOrNull(::firstStatefulNode)
    }

    private fun roleName(c: androidx.compose.ui.semantics.SemanticsConfiguration): String? =
        when {
            c.getOrNull(SemanticsProperties.Role) == Role.Button -> "button"
            c.getOrNull(SemanticsProperties.Role) == Role.Checkbox -> "checkbox"
            c.getOrNull(SemanticsProperties.Role) == Role.RadioButton -> "radio"
            c.getOrNull(SemanticsProperties.Role) == Role.Switch -> "switch"
            c.getOrNull(SemanticsProperties.Role) == Role.Tab -> "tab"
            c.contains(SemanticsActions.SetText) || c.contains(SemanticsProperties.EditableText) ->
                "textbox"
            c.contains(SemanticsProperties.SelectableGroup) -> "radiogroup"
            else -> null
        }

    /** The error messages among [sent] from [from] on, as [ObservedError]s. */
    fun errorsSince(from: Int): List<ObservedError> =
        sent.drop(from).filterIsInstance<A2uiError>().map(ObservedError::of)

    override fun close() {
        scope.cancel()
    }

    private companion object {
        val PendingSlot: @Composable (String) -> Unit = { id ->
            Box(Modifier.size(0.dp).semantics { this[A2uiPendingKey] = id })
        }
    }
}
