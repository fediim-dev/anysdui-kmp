package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.fediim.anysdui.validation.CatalogIdentity
import dev.fediim.anysdui.validation.ComponentNode

/** Service Provider Interface (SPI) for rendering SDUI components mapped to a specific Catalog. */
@Stable
public interface CatalogRenderer : CatalogIdentity {
    /**
     * The unique catalog ID this renderer supports (e.g.
     * "urn:anysdui:compose-material3:1.12.0-alpha03").
     */
    override val catalogId: String

    /**
     * Ordered list of catalog IDs supported by this renderer; defaults to a single-element list of
     * [catalogId].
     */
    override val supportedCatalogIds: List<String>
        get() = listOf(catalogId)

    /** The set of component names this renderer can render. */
    public val supportedComponentNames: Set<String>

    /** Checks if this renderer can render the specified component name. */
    public fun canRender(componentName: String): Boolean = componentName in supportedComponentNames

    /**
     * Whether [node] has what it needs to be drawn; a component that is not ready draws the
     * surface's loading slot in its place.
     *
     * [Invariant] Called in composition before each [Render] that [RenderScope] or `SduiSurface`
     * places; when it returns false, [Render] is not called for that pass. [Invariant] Reads made
     * through [scope] ([RenderScope.isResolved], [RenderScope.resolveValue]) subscribe the caller,
     * so it is asked again when those values change. [SideEffects] Must not write to the data
     * model. Resolving a binding can send one `callAgentFunction`, as any read through [scope] can.
     * [Anti-Pattern] A renderer that hands [Render] on to another renderer and keeps this default:
     * the gate of the renderer it wraps is lost. Hand this on too.
     */
    public fun isReady(node: ComponentNode, scope: RenderScope): Boolean = true

    /** Renders the specified component node. */
    @Composable public fun Render(node: ComponentNode, scope: RenderScope)
}
