@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ComponentNode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * One key per item of [items], for the first [limit] items: the JSON text of the item's `id` (a
 * string or a number), else `"@<index>"`.
 *
 * [Invariant] Keys never collide: JSON text never starts with `@`, and a repeated id falls back to
 * the index while its first occurrence keeps the id. A `null` or boolean id, and an item that is
 * not an object, take the index.
 */
internal fun templateItemKeys(items: JsonArray, limit: Int): List<String> {
    val seen = HashSet<String>()
    return List(minOf(items.size, limit)) { i ->
        // The data item's `id` field, not a component id, so `componentIdOf` does not apply;
        // `ComponentIdReadGuardTest` allow-lists this one read by count.
        val id =
            ((items[i] as? JsonObject)?.get("id") as? JsonPrimitive)
                ?.takeIf { it !is JsonNull && (it.isString || it.booleanOrNull == null) }
                ?.toString()
        if (id != null && seen.add(id)) id else "@$i"
    }
}

/**
 * The row keys of the template list at [scopedPath] (already resolved in this scope), or null when
 * it is not an array.
 *
 * [Invariant] Reads at most [SurfaceHost.MAX_RENDERED_COMPONENTS] + 1 items, and recomposes its
 * reader only when the keys change, not on a write that leaves them as they are.
 */
@Composable
internal fun RenderScope.rememberTemplateKeys(scopedPath: String): List<String>? {
    // ponytail: keys are recomputed O(n <= 5,001) per write under the path; incremental keys if
    // profiling shows it.
    val keys by
        remember(state, scopedPath) {
            derivedStateOf(structuralEqualityPolicy()) {
                (observe(scopedPath) as? JsonArray)?.let { templateItemKeys(it, budget.limit + 1) }
            }
        }
    return keys
}

/** The template list [rememberTemplateRows] resolved; draw it with [templateRows]. */
@AnysduiInternalApi
public class TemplateRows
internal constructor(
    internal val scope: RenderScope,
    internal val templateComponentId: String,
    internal val template: ComponentNode,
    internal val scopedPath: String,
    internal val keys: List<String>,
    internal val ancestors: Set<String>,
)

/**
 * The template list of the slot [prop] of [node], for a container that draws it in a lazy list;
 * null when the container must draw it eagerly through [RenderScope.RenderChildren].
 *
 * [Invariant] Null for every case in which [RenderScope.RenderChildren] draws a placeholder or
 * nothing: the slot is not a template, its path is unreadable or over the read bound or not an
 * array, the template is missing, a cycle, deeper than [SurfaceHost.MAX_NESTING_DEPTH], or the
 * scope is a leaving copy.
 */
@AnysduiInternalApi
@Composable
public fun RenderScope.rememberTemplateRows(node: ComponentNode, prop: String): TemplateRows? {
    val slot = (callerScope ?: this).resolveEffectiveNode(node)[prop] as? JsonObject
    val templateId = (slot?.get("componentId") as? JsonPrimitive)?.content
    val scopedPath = (slot?.get("path") as? JsonPrimitive)?.content?.let(::readPath)
    val template = if (templateId != null) observeComponent(state, templateId) else null
    val keys = if (scopedPath != null) rememberTemplateKeys(scopedPath) else null
    val ancestors = LocalRenderAncestors.current
    if (
        templateId == null ||
            scopedPath == null ||
            template == null ||
            keys == null ||
            leavingData != null ||
            templateId in ancestors ||
            ancestors.size > SurfaceHost.MAX_NESTING_DEPTH
    ) {
        return null
    }
    return remember(this, templateId, template, scopedPath, keys, ancestors) {
        TemplateRows(this, templateId, template, scopedPath, keys, ancestors)
    }
}

/**
 * Adds the rows of [rows] to a lazy list, keyed by item id else index.
 *
 * [Invariant] A row takes its render-budget placement while composed and gives it back when it
 * leaves; a refused row draws the budget placeholder and the rows after it are still listed. At
 * most [SurfaceHost.MAX_RENDERED_COMPONENTS] rows are listed.
 */
@AnysduiInternalApi
public fun LazyListScope.templateRows(rows: TemplateRows) {
    val scope = rows.scope
    items(minOf(rows.keys.size, scope.budget.limit), key = { rows.keys[it] }) { idx ->
        CompositionLocalProvider(
            LocalRenderAncestors provides rows.ancestors + rows.templateComponentId
        ) {
            if (scope.budget.placementGranted()) {
                TemplateRow(scope, rows.template, idx, "${rows.scopedPath}/$idx")
            } else {
                scope.RenderBudgetError(rows.templateComponentId)
            }
        }
    }
}
