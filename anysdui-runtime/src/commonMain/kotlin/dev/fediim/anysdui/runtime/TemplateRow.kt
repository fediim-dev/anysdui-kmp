package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.fediim.anysdui.validation.ComponentNode

/**
 * Renders one row of a template list: [child], the template node as stored, in a scope for item
 * [index], whose resolved data path is [itemPrefix].
 *
 * [Invariant] The row resolves [child] in its own item scope ([RenderScope.resolveEffectiveNode]),
 * so the node's state bindings and checks are evaluated per row, against the row's item, and never
 * in the list's scope.
 *
 * [Invariant] Skippable: when the list re-runs for a size change, a row whose arguments are the
 * same objects (`listScope`, `child`) and equal values (`index`, `itemPrefix`) is skipped. The
 * row's own reads still recompose it through per-path invalidation. [Invariant] The item scope is
 * created once per row and argument set, so the renderer's composables see the same scope instance
 * across passes. [Invariant] The row provides that same instance as [LocalRenderScope], so a
 * component that reads its scope from the local (one with no `Modifier` parameter) resolves and
 * writes against its own item. [Invariant] The row is one reader of agent-call bindings: those read
 * through its item scope, at any time, are claimed by the row's current reader. That reader is
 * released when the row leaves the composition or gets a template node object (the surface keeps
 * the object of a component sent again with equal properties, so the row compares none), another
 * index or another item path; the bindings no other reader claims, the row's next reader included,
 * are then given back. A child placed in the row reads through a scope of its own
 * ([RenderScope.placedFor]). [Invariant] A row whose renderer reports [child] not ready for its
 * item ([CatalogRenderer.isReady]) draws the loading slot for that row only. [Invariant] The row
 * provides [enter], the enter it plays, as [LocalEnterMotion], or none: its content never inherits
 * the enter of a placement above. [Invariant] A row moved under its key keeps its composition
 * (plain `remember` survives), but its item scope and reader are replaced because the index and
 * item path change, so state remembered on the scope resets, including [RenderScope.placedFor].
 */
@Composable
internal fun TemplateRow(
    listScope: RenderScope,
    child: ComponentNode,
    index: Int,
    itemPrefix: String,
    enter: EnterMotion? = null,
) {
    val itemScope =
        remember(listScope, index, itemPrefix) {
            listScope.withItem(index, itemPrefix, ReaderSlot())
        }
    itemScope.readerSlot.reader =
        remember(listScope.state, child, index, itemPrefix) {
            AgentCallReader(listScope.state.agentCallValues)
        }
    CompositionLocalProvider(
        LocalComponentId provides child.id,
        LocalRenderScope provides itemScope,
        LocalEnterMotion provides enter,
    ) {
        itemScope.RenderWhenReady(itemScope.resolveEffectiveNode(child))
    }
}
