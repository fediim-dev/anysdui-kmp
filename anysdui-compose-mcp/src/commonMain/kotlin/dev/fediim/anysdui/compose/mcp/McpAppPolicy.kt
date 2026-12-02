package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.validation.ExpressionEvaluator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The `data.paths` keys that carry the MCP Apps notifications and requests (spec §3.2.B). */
internal const val KEY_TOOL_INPUT = "toolInput"
internal const val KEY_TOOL_RESULT = "toolResult"
internal const val KEY_MODEL_CONTEXT = "modelContext"

/**
 * What an `McpApp` placement lets its app do, read once from the agent's properties.
 *
 * [allowedTools] are the tool names the app may call; [allowedFunctions] maps each client function
 * the app may run to its (empty) argument schema; [paths] maps each `data.paths` key to a JSON
 * Pointer in the surface's data model.
 *
 * [Invariant] Built only through [from], which bounds every collection (plan I6) and fails closed:
 * a property over a bound refuses the whole component instead of running the app under a policy the
 * agent did not send.
 */
internal class McpAppPolicy(
    val allowedTools: Set<String>,
    val allowedFunctions: Map<String, JsonObject>,
    val paths: Map<String, String>,
) {
    companion object {
        /**
         * Builds the policy from the raw `allowedTools`, `allowedFunctions`, `data` and `csp`
         * properties. Returns null after calling [refuse] once with the property and the bound that
         * failed, so the caller can name them in a placeholder.
         *
         * [Invariant] Reads at most the bound plus one entry of any collection; never throws.
         * [Invariant] A bound path starts with `/`, so a path in a template row stays inside the
         * row, as `RenderScope.writeScoped` resolves it.
         */
        fun from(
            allowedTools: JsonArray?,
            allowedFunctions: JsonObject?,
            data: JsonObject?,
            csp: JsonObject?,
            refuse: (String) -> Unit,
        ): McpAppPolicy? {
            val tools = LinkedHashSet<String>()
            if (allowedTools != null) {
                if (allowedTools.size > MAX_ALLOWED_TOOLS) {
                    refuse("allowedTools has more than $MAX_ALLOWED_TOOLS names")
                    return null
                }
                for (entry in allowedTools) {
                    val name = (entry as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (name == null || name.length > MAX_TOOL_NAME_CHARS) {
                        refuse(
                            "allowedTools has an entry that is not a string of at most $MAX_TOOL_NAME_CHARS characters"
                        )
                        return null
                    }
                    tools += name
                }
            }
            val functions = LinkedHashMap<String, JsonObject>()
            if (allowedFunctions != null) {
                if (allowedFunctions.size > MAX_ALLOWED_FUNCTIONS) {
                    refuse("allowedFunctions has more than $MAX_ALLOWED_FUNCTIONS entries")
                    return null
                }
                for ((name, schema) in allowedFunctions) {
                    if (name.length > MAX_TOOL_NAME_CHARS || schema !is JsonObject) {
                        refuse(
                            "allowedFunctions has an entry that is not a schema object named by at most $MAX_TOOL_NAME_CHARS characters"
                        )
                        return null
                    }
                    functions[name] = schema
                }
            }
            val paths = LinkedHashMap<String, String>()
            val rawPaths = data?.get("paths")
            if (rawPaths != null) {
                if (rawPaths !is JsonObject) {
                    refuse("data.paths is not an object")
                    return null
                }
                if (rawPaths.size > MAX_BOUND_PATHS) {
                    refuse("data.paths has more than $MAX_BOUND_PATHS entries")
                    return null
                }
                for ((key, value) in rawPaths) {
                    val path = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (path == null || path.length > MAX_PATH_CHARS || !path.startsWith("/")) {
                        refuse(
                            "data.paths has a path that is not a pointer of at most $MAX_PATH_CHARS characters starting with /"
                        )
                        return null
                    }
                    paths[key] = path
                }
            }
            if (csp != null) {
                for ((directive, list) in csp) {
                    if (list is JsonArray && list.size > MAX_CSP_ENTRIES) {
                        refuse(
                            "csp.${ExpressionEvaluator.sanitize(directive, 64)} has more than $MAX_CSP_ENTRIES entries"
                        )
                        return null
                    }
                }
            }
            return McpAppPolicy(tools, functions, paths)
        }
    }
}

/** The entries of [element] that are strings, in order; an element that is no array has none. */
internal fun stringEntries(element: JsonElement?): List<String> =
    (element as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        .orEmpty()
