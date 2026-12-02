package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EffectiveComponentNode
import kotlinx.serialization.json.JsonPrimitive

/**
 * Aggregates multiple [CatalogRenderer] instances, enabling a single SDUI surface to mix components
 * from multiple catalogs simultaneously.
 *
 * Thread-safe and immutable. Renders each node through the catalog it resolves to (RFC-0004 A.4):
 * the raw node's `catalogId`, else the surface's [SurfaceState.catalogId]; a node that resolves to
 * no held catalog, or to one lacking its component, renders [RenderScope.UnknownComponent].
 * [Invariant] Never routes by component name, so the same name can render differently per catalog.
 * [Invariant] Resolution reads the raw node, so a theme default can never reroute a node to another
 * catalog. [Anti-Pattern] Do not mutate the underlying renderer list after construction; the
 * constructor makes a defensive copy. [Recipe] Compose two catalogs
 *
 * ```
 * val composite = CompositeCatalogRenderer.of(foundationRenderer, designsystemRenderer)
 * ```
 *
 * @throws IllegalArgumentException if two renderers share a `catalogId`.
 */
@Stable
public class CompositeCatalogRenderer(renderers: List<CatalogRenderer>) : CatalogRenderer {

    public val renderers: List<CatalogRenderer> = renderers.toList()

    private val renderersById: Map<String, CatalogRenderer> =
        this.renderers.associateBy { it.catalogId }

    init {
        require(renderersById.size == this.renderers.size) {
            "CompositeCatalogRenderer requires distinct catalogIds, got ${this.renderers.map { it.catalogId }}"
        }
    }

    /** The primary catalog URN (matches the first registered catalog). */
    override val catalogId: String =
        this.renderers.firstOrNull()?.catalogId ?: "urn:anysdui:composite:1.0.0"

    /** List of all distinct catalog IDs supported by this composite renderer. */
    override val supportedCatalogIds: List<String> = this.renderers.map { it.catalogId }

    /** The combined set of all component names supported across all constituent catalogs. */
    override val supportedComponentNames: Set<String> =
        this.renderers.flatMap { it.supportedComponentNames }.toSet()

    /**
     * The renderer that draws [node]: the one of the catalog the node names, else of the surface's
     * catalog, when that catalog has the node's component; null when it has not, whatever the other
     * catalogs hold.
     */
    internal fun rendererFor(node: ComponentNode, scope: RenderScope): CatalogRenderer? {
        val rawNode = (node as? EffectiveComponentNode)?.rawNode ?: node
        val catalogId =
            when (val explicit = rawNode.props["@catalogId"]) {
                null -> scope.state.catalogId
                else -> (explicit as? JsonPrimitive)?.takeIf { it.isString }?.content
            }
        return catalogId
            ?.let { renderersById[it] }
            ?.takeIf { it.canRender(scope.resolveEffectiveNode(node).component) }
    }

    /**
     * [Invariant] Asks the renderer that draws [node]; a node no catalog here draws is ready, and
     * draws as unknown.
     */
    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
        rendererFor(node, scope)?.isReady(scope.resolveEffectiveNode(node), scope) ?: true

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        val effectiveNode = scope.resolveEffectiveNode(node)
        val targetRenderer = rendererFor(node, scope)
        if (targetRenderer != null) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalComponentId provides effectiveNode.id
            ) {
                targetRenderer.Render(effectiveNode, scope)
            }
        } else {
            scope.UnknownComponent(effectiveNode)
        }
    }

    public companion object {
        public fun of(vararg renderers: CatalogRenderer): CompositeCatalogRenderer =
            CompositeCatalogRenderer(renderers.toList())
    }
}
