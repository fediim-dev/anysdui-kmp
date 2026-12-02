package dev.fediim.anysdui.runtime.conformance

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.ResourceResolver
import dev.fediim.anysdui.runtime.resolverFor
import dev.fediim.anysdui.validation.ComponentNode

/** The test tag of the placement of the component [id]. */
internal fun placementTag(id: String): String = "a2ui:$id"

/** The [PlacementInstance] a rendered placement carries as semantics. */
internal val A2uiPlacementKey = SemanticsPropertyKey<PlacementInstance>("A2uiPlacement")

/** The id of a component the surface drew as a pending slot (a child it does not hold yet). */
internal val A2uiPendingKey = SemanticsPropertyKey<String>("A2uiPending")

/**
 * One placement of a component: the remembered instance a view keeps while its type stays the same
 * (ledger #1578/L5).
 *
 * [Invariant] [live] is true from the moment the composition remembers it until it forgets it.
 */
internal class PlacementInstance(
    val parent: PlacementInstance?,
    node: ComponentNode,
    var scope: RenderScope,
) : RememberObserver {
    /** The component this placement draws now; a placement keeps its instance across ids. */
    var node: ComponentNode = node
        set(value) {
            field = value
            ids.add(value.id)
        }

    /** Every component id this instance has drawn. */
    val ids = linkedSetOf(node.id)

    val id: String
        get() = node.id

    var live: Boolean = false
        private set

    override fun onRemembered() {
        live = true
    }

    override fun onForgotten() {
        live = false
    }

    override fun onAbandoned() {
        live = false
    }
}

/** Every placement a [RecordingRenderer] created, in creation order. */
internal class PlacementLog {
    val instances = mutableListOf<PlacementInstance>()
}

private val LocalParentPlacement = compositionLocalOf<PlacementInstance?> { null }

/**
 * Wraps [inner] and records each placement as `(node, scope, parent)`, and draws it in a box tagged
 * [placementTag] that carries the [PlacementInstance].
 *
 * [Invariant] The instance is remembered under the component type, as the generated renderers
 * dispatch by type, so a node that changes type under the same id gets a new instance. The parent
 * is the placement whose `Render` composed this one, also inside a dialog.
 */
internal open class RecordingRenderer(
    private val inner: CatalogRenderer,
    private val log: PlacementLog,
) : CatalogRenderer {
    override val catalogId: String
        get() = inner.catalogId

    override val supportedCatalogIds: List<String>
        get() = inner.supportedCatalogIds

    override val supportedComponentNames: Set<String>
        get() = inner.supportedComponentNames

    override fun canRender(componentName: String): Boolean = inner.canRender(componentName)

    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
        inner.isReady(node, scope)

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        val parent = LocalParentPlacement.current
        key(node.component) {
            val instance = remember {
                PlacementInstance(parent, node, scope).also(log.instances::add)
            }
            SideEffect {
                instance.node = node
                instance.scope = scope
            }
            CompositionLocalProvider(LocalParentPlacement provides instance) {
                Box(
                    Modifier.testTag(placementTag(node.id)).semantics {
                        this[A2uiPlacementKey] = instance
                    }
                ) {
                    inner.Render(node, scope)
                }
            }
        }
    }

    companion object {
        /**
         * Wraps [inner], keeping its [ResourceResolver] so themes resolve as without the wrapper.
         */
        fun wrap(inner: CatalogRenderer, log: PlacementLog): CatalogRenderer {
            val resolver = resolverFor(inner)
            return if (resolver == null) RecordingRenderer(inner, log)
            else ResolvingRecordingRenderer(inner, log, resolver)
        }
    }
}

private class ResolvingRecordingRenderer(
    inner: CatalogRenderer,
    log: PlacementLog,
    resolver: ResourceResolver,
) : RecordingRenderer(inner, log), ResourceResolver by resolver
