package dev.fediim.anysdui.compose.mcp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.RegexStepBudget
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The [McpBridgeHost] of one `McpApp` placement: it acts through the placement's [scope] and
 * [node].
 *
 * [Invariant] [dispatch] goes through `RenderScope.sendEvent`, so the context is never evaluated;
 * [write] through `RenderScope.writeScopedBounded`, which refuses the paths a component may not
 * store to, a write that pads a list and one that takes the data model over the host's limit;
 * [read] resolves a `{"@path"}` binding built here, never one the app sent. [width] and [height]
 * are the sizes the app asked for, observable state; null until it asks.
 */
internal class ScopeBridgeHost(private val scope: RenderScope, private val node: ComponentNode) :
    McpBridgeHost {
    var width: Int? by mutableStateOf(null)
        private set

    var height: Int? by mutableStateOf(null)
        private set

    override val regexBudget: RegexStepBudget
        get() = scope.regexBudget

    override fun dispatch(name: String, context: JsonObject) = scope.sendEvent(node, name, context)

    override fun write(path: String, value: JsonElement): Boolean =
        scope.writeScopedBounded(path, value)

    override fun read(path: String): JsonElement? =
        scope.resolveValue(buildJsonObject { put("@path", path) })

    override fun resize(width: Int?, height: Int?) {
        if (width != null) this.width = width
        if (height != null) this.height = height
    }
}
