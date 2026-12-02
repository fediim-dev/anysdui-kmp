package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.ReservedKeyFault
import dev.fediim.anysdui.protocol.isUnknownReservedKey
import dev.fediim.anysdui.protocol.reservedKeyFault
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val CALL_KEY = A2uiMessageSerializer.KEY_CALL
private const val PATH_KEY = A2uiMessageSerializer.KEY_BINDING_PATH
private const val ARGS_KEY = A2uiMessageSerializer.KEY_ARGS
private const val CATALOG_KEY = A2uiMessageSerializer.KEY_CATALOG_ID

/**
 * The first rule [message] breaks as the renderer that receives it would apply it, or null when the
 * renderer accepts it: the surface exists when the call runs, the catalog is held and declares the
 * function, the agent may call it and needs no user activation, the arguments name no undeclared
 * argument, and every binding and call nested in the arguments is well formed and callable by the
 * agent.
 *
 * A nested call runs under the agent caller boundary, like the call itself: a `rendererOnly`
 * function (absent or unknown `allowedCallers` included) and one requiring a user activation are
 * refused, an `agentOnly` one is allowed.
 *
 * [surfaces] are the surfaces held; [missingInCall] are the surfaces this call's block deletes
 * before the call or creates anywhere, so an unheld surface outside it may exist from an earlier
 * turn. [Invariant] At most one error, at `/callFunction` or `/callFunction/args`. [Invariant] The
 * arguments are walked once with a work list, never recursion, so their depth costs no stack.
 * [Invariant] Required arguments and value kinds are not checked; the renderer does.
 */
internal fun rendererFunctionCallError(
    message: CallRendererFunction,
    catalogs: Map<String, RcCatalog>,
    surfaces: Map<String, HeldSurface>,
    missingInCall: Set<String>,
    limits: AgentLimits,
): A2uiError.Validation? {
    val call = message.callFunction
    val surfaceId = message.surfaceId
    val checker = CallChecker(message, catalogs, surfaces, limits)
    if (surfaceId != null && surfaceId !in surfaces && surfaceId in missingInCall)
        return checker.error(
            "Surface '${checker.echo(surfaceId)}' does not exist when this call runs"
        )
    val catalogId = call.catalogId.orEmpty()
    val catalog = catalogs[catalogId] ?: return checker.notHeld(catalogId)
    checker.declared(catalog, call.call)?.let {
        return it
    }
    val definition = catalog.functions.getValue(call.call)
    val name = checker.echo(call.call)
    if (allowedCallers(definition) == "rendererOnly")
        return checker.error(
            "Function '$name' cannot be called by the agent (allowedCallers is rendererOnly)"
        )
    checker.activation(definition, name)?.let {
        return it
    }
    checker.undeclaredArgument(definition, call.args.keys, name)?.let {
        return it
    }
    return checker.walk(call.args.values)
}

/** `agentOnly`, `rendererOrAgent`, or `rendererOnly` for an absent or unknown value. */
private fun allowedCallers(definition: JsonObject): String =
    (definition["allowedCallers"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        .let {
            if (it == "agentOnly" || it == "rendererOrAgent") it else "rendererOnly"
        }

private class CallChecker(
    private val message: CallRendererFunction,
    private val catalogs: Map<String, RcCatalog>,
    private val surfaces: Map<String, HeldSurface>,
    private val limits: AgentLimits,
) {
    fun echo(text: String): String = sanitizeForPrompt(text, limits.maxEchoedValueChars)

    fun error(text: String, path: String = "/callFunction"): A2uiError.Validation =
        A2uiError.Validation(text, message.surfaceId.orEmpty(), path)

    fun notHeld(catalogId: String, path: String = "/callFunction") =
        error("catalogId '${echo(catalogId)}' is not one of the active catalogs", path)

    /** The error for a function [catalog] does not declare, else null. */
    fun declared(catalog: RcCatalog, name: String, path: String = "/callFunction") =
        if (name in catalog.functions) null
        else
            error(
                "Function '${echo(name)}' is not declared by catalog '${echo(catalog.catalogId)}'",
                path,
            )

    fun activation(definition: JsonObject, name: String, path: String = "/callFunction") =
        if (
            (definition["requiresUserActivation"] as? JsonPrimitive)?.let {
                !it.isString && it.content == "true"
            } == true
        )
            error(
                "Function '$name' requires a user activation, which a call from the agent does not have",
                path,
            )
        else null

    /** R6: a key the function's closed args schema does not declare. */
    fun undeclaredArgument(
        definition: JsonObject,
        keys: Set<String>,
        name: String,
        path: String = "/callFunction",
    ): A2uiError.Validation? {
        val schema =
            (definition["properties"] as? JsonObject)?.get(ARGS_KEY) as? JsonObject ?: return null
        val closed =
            listOf("unevaluatedProperties", "additionalProperties").any {
                val flag = schema[it] as? JsonPrimitive
                flag != null && !flag.isString && flag.content == "false"
            }
        if (!closed) return null
        val declared = (schema["properties"] as? JsonObject)?.keys.orEmpty()
        val key = keys.firstOrNull { it !in declared } ?: return null
        return error("Undeclared argument '${echo(key)}' for function '$name'", path)
    }

    /** Walks [roots] and what they hold; the first error, or null. */
    fun walk(roots: Collection<JsonElement>): A2uiError.Validation? {
        val path = "/callFunction/args"
        val pending = ArrayDeque<JsonElement>(roots)
        while (pending.isNotEmpty()) {
            when (val node = pending.removeLast()) {
                is JsonArray -> pending.addAll(node)
                is JsonObject -> {
                    objectFault(node, path)?.let {
                        return it
                    }
                    val callName = (node[CALL_KEY] as? JsonPrimitive)?.takeIf { it.isString }
                    if (callName != null) {
                        callFault(node, callName.content, path)?.let {
                            return it
                        }
                        (node[ARGS_KEY] as? JsonObject)?.let { pending.addAll(it.values) }
                    } else if (PATH_KEY !in node) {
                        pending.addAll(node.values)
                    }
                }
                else -> Unit
            }
        }
        return null
    }

    private fun objectFault(node: JsonObject, path: String): A2uiError.Validation? {
        val fault = reservedKeyFault(node)
        if (fault != null) {
            val text =
                when (fault) {
                    ReservedKeyFault.BOTH_RESERVED_KEYS ->
                        "A value cannot hold both '@path' and '@call'"
                    ReservedKeyFault.UNKNOWN_KEY ->
                        "Unknown reserved key '${echo(node.keys.first(::isUnknownReservedKey))}'"
                    ReservedKeyFault.PATH_WITH_OTHER_KEYS ->
                        "A '@path' binding takes no other key, not '${echo(node.keys.first { it != PATH_KEY })}'"
                    ReservedKeyFault.CALL_WITH_OTHER_KEYS ->
                        "A '@call' call takes only 'args' and 'catalogId', not '${
                            echo(node.keys.first { it != CALL_KEY && it != ARGS_KEY && it != CATALOG_KEY })
                        }'"
                }
            return error(text, path)
        }
        val binding = node[PATH_KEY]
        if (binding != null && !(binding is JsonPrimitive && binding.isString))
            return error("'@path' must be a string", path)
        return null
    }

    private fun callFault(node: JsonObject, rawName: String, path: String): A2uiError.Validation? {
        val name = echo(rawName)
        val explicit = node[CATALOG_KEY]
        if (explicit != null && !(explicit is JsonPrimitive && explicit.isString))
            return error("Function call '$name' has a catalogId that is not a string", path)
        val args = node[ARGS_KEY]
        if (args != null && args !is JsonObject)
            return error("Function call '$name' has args that are not an object", path)
        if (rawName == "@index")
            return error("Function '@index' runs only inside a list template", path)
        val catalog = resolve(explicit as? JsonPrimitive, name, path)
        if (catalog is Resolution.Failed) return catalog.error
        val held = (catalog as Resolution.Found).catalog ?: return null
        declared(held, rawName, path)?.let {
            return it
        }
        val definition = held.functions.getValue(rawName)
        if (allowedCallers(definition) == "rendererOnly")
            return error(
                "Function '$name' cannot be called by the agent (allowedCallers is rendererOnly)",
                path,
            )
        activation(definition, name, path)?.let {
            return it
        }
        return undeclaredArgument(definition, (args as? JsonObject)?.keys.orEmpty(), name, path)
    }

    private sealed interface Resolution {
        class Found(val catalog: RcCatalog?) : Resolution

        class Failed(val error: A2uiError.Validation) : Resolution
    }

    /** L4: the nested call's own catalog, else the named surface's default, else the call's. */
    private fun resolve(explicit: JsonPrimitive?, name: String, path: String): Resolution {
        if (explicit != null) {
            val id = explicit.content
            return catalogs[id]?.let { Resolution.Found(it) }
                ?: Resolution.Failed(notHeld(id, path))
        }
        val surfaceId = message.surfaceId
        if (surfaceId == null) return Resolution.Found(catalogs[message.callFunction.catalogId])
        val held = surfaces[surfaceId] ?: return Resolution.Found(null)
        val defaultId =
            held.catalogId
                ?: return Resolution.Failed(
                    error(
                        "Function call '$name' names no catalogId and surface '${echo(surfaceId)}' has no default catalog",
                        path,
                    )
                )
        return Resolution.Found(catalogs[defaultId])
    }
}
