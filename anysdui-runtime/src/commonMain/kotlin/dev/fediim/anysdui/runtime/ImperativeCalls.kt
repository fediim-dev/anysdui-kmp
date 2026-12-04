@file:OptIn(ExperimentalAtomicApi::class)

package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.reservedKeyFault
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.ExpressionFunction
import dev.fediim.anysdui.validation.ExpressionFunctions
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedText
import dev.fediim.anysdui.validation.validation.FunctionDefinition
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What an imperative run produced: the value of its expression, or nothing, having stopped. */
internal sealed interface ImperativeResult {
    data class Value(val value: JsonElement) : ImperativeResult

    /** The run reported what stopped it, or was cancelled; nothing more is sent or run. */
    data object Stopped : ImperativeResult
}

/**
 * Evaluates [value], the `functionCall` of an action, as a user's gesture ([userActivated]) on
 * [surface], waiting for every call it routes to the agent; see [ImperativeRun].
 */
internal suspend fun SurfaceHost.runImperative(
    surface: SurfaceState,
    scope: RenderScope,
    value: JsonElement,
    userActivated: Boolean,
): ImperativeResult =
    ImperativeRun(this, surface, scope, userActivated, outbound = false).evaluate(value)

/**
 * One invocation of an action or event: evaluates dynamic values that call functions, suspending on
 * a call routed to the agent, which the synchronous evaluator never does (RFC-0004 A.5, blueprint
 * "Imperative calls").
 *
 * [Invariant] Each call is decided by [routingOf] before its arguments are resolved, so a call that
 * runs nothing starts no call nested in its arguments: an `agentOnly` function is refused whether
 * or not the renderer implements it; a function a registry holds runs only for a [userActivated]
 * invocation, only where its result stays local: never in the arguments of a call routed to the
 * agent, nor anywhere in a run whose value is sent ([outbound], an event's `context` and
 * `userMessage`), where it is refused with a fixed text and nothing runs; at most
 * [MAX_HANDLER_RUNS] per run; only when it is not `agentOnly` and, on a host that holds function
 * metadata, only when the catalog the call resolves to declares it; a function that requires a user
 * activation neither runs nor is routed without one, which sends the agent one `EXPRESSION_ERROR`
 * naming the function, once per surface and function name ([SurfaceHost.reportOnce]). A function
 * the renderer implements as an expression (`formatString`, `regex`, `not`...) is evaluated here,
 * its failure reported. Any other name goes to the agent with `share = false`: it never joins a
 * call in flight and never reads the cache. [Invariant] The sibling arguments of one call, whether
 * keys of its `args` or entries of a list, resolve concurrently, so all their routed calls are sent
 * before any is answered; the first failure cancels the rest and later ones are silent. The value
 * of a call that failed is never passed on: the run stops. [Invariant] A failure is reported once
 * per run, outside the ledger of [SurfaceHost.reportEvaluationFailure], because only user input or
 * compiled code starts a run: a routed call that failed as `FunctionCall(EXPRESSION_ERROR)`
 * ([SurfaceHost.reportRoutedFailure]); a function that refused its arguments, a refused call, a
 * limit or a catalog fault as `Surface(EXPRESSION_ERROR)` or `Surface(CATALOG_ERROR)`; a registered
 * handler that throws, whatever the throw, as `Surface(EXECUTION_ERROR)` with the fixed text
 * "Action function '<name>' failed." and nothing of the throw (the handler's message, cut at 64
 * characters, is only in the local diagnostic line). A cancelled call, a call on a deleted surface
 * and a call after the host ended report and send nothing. [Invariant] A run is bounded by
 * [ExpressionEvaluator.MAX_CALL_DEPTH] nested calls and [ExpressionEvaluator.MAX_STEPS] values, as
 * the synchronous evaluator is. [Invariant] A run may resume on any thread of the host's scope, so
 * it reads the data model only through [RenderScope.resolvePublished] and touches no
 * composition-only state of [scope]; its step count and stop flag are atomic. [Invariant] With no
 * host (a bare `SurfaceState`) a call is evaluated by [RenderScope.resolveValue], which routes
 * nothing.
 */
internal class ImperativeRun(
    private val host: SurfaceHost?,
    private val surface: SurfaceState,
    private val scope: RenderScope,
    private val userActivated: Boolean,
    private val outbound: Boolean,
) {
    private class Halt : Exception()

    companion object {
        /**
         * The registry functions one run may run: a pipeline runs a few, and one gesture never
         * turns into a flood of effects (`openUrl`, prompts) an agent wrote.
         */
        const val MAX_HANDLER_RUNS = 16
    }

    private val steps = AtomicInt(0)
    private val handlerRuns = AtomicInt(0)
    private val stopped = AtomicBoolean(false)
    private val halted: Boolean
        get() = stopped.load()

    /** Evaluates [element]; [ImperativeResult.Stopped] once this run has stopped. */
    suspend fun evaluate(element: JsonElement): ImperativeResult =
        if (halted) ImperativeResult.Stopped
        else
            try {
                ImperativeResult.Value(eval(element, 0, outbound))
            } catch (e: Halt) {
                ImperativeResult.Stopped
            }

    /**
     * Stops this run having reported [message] as [code] for the surface; false, reporting nothing,
     * when it had already stopped. Use it for a fault of the invocation itself, such as a malformed
     * event entry.
     */
    fun refuse(message: String, code: String = A2uiError.EXPRESSION_ERROR): Boolean {
        if (!stopped.compareAndSet(false, true)) return false
        val error = A2uiError.Surface(code, message, surface.surfaceId)
        if (host != null) host.emitError(error)
        else SduiDiagnostics.report("AnySDUI: [$code] ${diagnosticText(message)}")
        return true
    }

    private fun stop(): Nothing {
        stopped.store(true)
        throw Halt()
    }

    /** Reports [message] as [code] unless the run already stopped, and stops it. */
    private fun fail(message: String, code: String = A2uiError.EXPRESSION_ERROR): Nothing {
        refuse(message, code)
        throw Halt()
    }

    private suspend fun eval(element: JsonElement, depth: Int, outbound: Boolean): JsonElement =
        evalOrNull(element, depth, outbound) ?: JsonNull

    /** [eval], but null where a binding or value resolves to no value instead of JSON null. */
    private suspend fun evalOrNull(
        element: JsonElement,
        depth: Int,
        outbound: Boolean,
    ): JsonElement? {
        if (halted) throw Halt()
        if (steps.incrementAndFetch() > ExpressionEvaluator.MAX_STEPS) {
            fail("Action evaluation stopped: more than ${ExpressionEvaluator.MAX_STEPS} steps.")
        }
        return when {
            element is JsonArray -> JsonArray(all(element.toList(), depth, outbound))
            element is JsonObject && callName(element) != null -> call(element, depth + 1, outbound)
            else -> scope.resolvePublished(element)
        }
    }

    /** The function a well-formed call object names, or null for any other value. */
    private fun callName(element: JsonObject): String? =
        if (reservedKeyFault(element) != null) null
        else
            (element[A2uiMessageSerializer.KEY_CALL] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content

    /** Resolves [items] concurrently, all started before any is awaited. */
    private suspend fun all(
        items: List<JsonElement>,
        depth: Int,
        outbound: Boolean,
    ): List<JsonElement> =
        if (items.size < 2) items.map { eval(it, depth, outbound) }
        else
            coroutineScope {
                items
                    .map {
                        async(start = CoroutineStart.UNDISPATCHED) { eval(it, depth, outbound) }
                    }
                    .awaitAll()
            }

    private suspend fun arguments(args: JsonObject, depth: Int, outbound: Boolean): JsonObject {
        val keys = args.keys.toList()
        val values = all(args.values.toList(), depth, outbound)
        return JsonObject(keys.zip(values).toMap())
    }

    private suspend fun call(element: JsonObject, level: Int, outbound: Boolean): JsonElement {
        val name = callName(element) ?: stop()
        val host = host ?: return scope.resolveValue(element) ?: JsonNull
        if (level > ExpressionEvaluator.MAX_CALL_DEPTH) {
            fail("Action calls are nested more than ${ExpressionEvaluator.MAX_CALL_DEPTH} deep.")
        }
        val callCatalog = (element["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val args = element["args"] as? JsonObject ?: JsonObject(emptyMap())
        host.catalogFailure(surface, callCatalog)?.let { fail(it, A2uiError.CATALOG_ERROR) }
        val catalogId = callCatalog ?: surface.catalogId
        val registered = host.functionRegistry.get(name)
        val held = host.heldFunctions(catalogId)
        val printable = ExpressionEvaluator.sanitize(name, 32)
        if (
            !userActivated &&
                (registered?.requiresUserActivation == true ||
                    held?.get(name)?.requiresUserActivation == true)
        ) {
            SduiDiagnostics.report(
                "AnySDUI: action function '$printable' requires a user activation; nothing ran."
            )
            host.reportOnce(
                surface.surfaceId,
                A2uiError.EXPRESSION_ERROR,
                "Function '${echoedId(name)}' requires a user activation; nothing ran.",
            )
            stop()
        }
        return when (val routing = host.routingOf(name, catalogId, userActivated)) {
            is Routing.Refused -> fail(routing.message)
            Routing.Local ->
                if (registered != null && !isExpressionFunction(host, name))
                    runRegistered(host, registered, name, held, args, level, outbound)
                else expression(host, element, name, args, held?.get(name), level, outbound)
            is Routing.Agent -> routed(host, name, routing, args, level)
        }
    }

    /**
     * Whether the renderer evaluates [name] as an expression, even when the registry also holds a
     * handler under that name (`formatString`).
     */
    private fun isExpressionFunction(host: SurfaceHost, name: String): Boolean =
        name == "formatString" ||
            (name in ExpressionFunctions.DEFAULT && name != "openUrl") ||
            name in ChecksEvaluator.FUNCTION_NAMES ||
            host.functionRegistry.expression(name) != null

    /** Runs the registry function [function] for a user-activated invocation. */
    private suspend fun runRegistered(
        host: SurfaceHost,
        function: RegisteredFunction<SurfaceHost>,
        name: String,
        held: Map<String, FunctionDefinition>?,
        args: JsonObject,
        level: Int,
        outbound: Boolean,
    ): JsonElement {
        val declared =
            if (host.holdsFunctionMetadata())
                held?.get(name)?.let { it.allowedCallers != CallableFrom.AGENT_ONLY } == true
            else true
        if (outbound) {
            fail("Function '${echoedId(name)}' cannot run where its result goes to the agent.")
        }
        if (!userActivated || !declared) {
            SduiDiagnostics.report(
                "AnySDUI: action function '${ExpressionEvaluator.sanitize(name, 32)}' is not routed to the agent and is not a local function a user-activated action may run; nothing ran."
            )
            stop()
        }
        val templated = host.functionRegistry.templateArgs(name)
        val resolved =
            arguments(args, level, false).let { evaluated ->
                if (templated.isEmpty()) evaluated
                else
                // A string literal the registry declared a template is interpolated under the
                // renderer's caller checks; a bound or returned value stays plain text.
                JsonObject(
                        evaluated.mapValues { (key, value) ->
                            val raw = args[key]
                            if (key in templated && raw is JsonPrimitive && raw.isString) {
                                template(
                                    host,
                                    JsonObject(
                                        mapOf(
                                            A2uiMessageSerializer.KEY_CALL to
                                                JsonPrimitive("formatString"),
                                            "args" to JsonObject(mapOf("value" to raw)),
                                        )
                                    ),
                                )
                            } else value
                        }
                    )
            }
        if (handlerRuns.incrementAndFetch() > MAX_HANDLER_RUNS) {
            fail("Action stopped: more than $MAX_HANDLER_RUNS functions ran.")
        }
        try {
            // Only a member the action wrote inline is an expression; a member of a bound or
            // returned object is data and is never evaluated again.
            val literal =
                args.entries.flatMap { (key, raw) ->
                    val inline =
                        raw is JsonObject &&
                            callName(raw) == null &&
                            raw[A2uiMessageSerializer.KEY_BINDING_PATH] == null
                    if (inline) (resolved[key] as? JsonObject)?.values.orEmpty() else emptyList()
                }
            val evaluate: suspend (JsonElement) -> JsonElement? = { value ->
                if (halted) {
                    null
                } else if (literal.none { it === value }) {
                    value
                } else {
                    try {
                        evalOrNull(value, level, false)
                    } catch (e: Halt) {
                        null
                    }
                }
            }
            return withContext(UserActivation(surface, scope, evaluate)) {
                function.handler.invoke(resolved, host)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (stopped.compareAndSet(false, true)) {
                host.emitError(
                    A2uiError.Surface(
                        A2uiError.EXECUTION_ERROR,
                        "Action function '${echoedId(name)}' failed.",
                        surface.surfaceId,
                    ),
                    "Action function '${echoedId(name)}' failed: ${echoedText(e.message.orEmpty(), 64)}",
                )
            }
            throw Halt()
        }
    }

    /** Evaluates a function the renderer implements as an expression, on its resolved arguments. */
    private suspend fun expression(
        host: SurfaceHost,
        element: JsonObject,
        name: String,
        args: JsonObject,
        definition: FunctionDefinition?,
        level: Int,
        outbound: Boolean,
    ): JsonElement {
        if (name == "formatString") {
            val raw = args["value"] ?: args["format"] ?: args["template"]
            // A literal template is interpolated by the evaluator; any other value is plain text.
            if (raw == null || (raw is JsonPrimitive && raw.isString)) {
                return template(host, element)
            }
            return when (val value = eval(raw, level, outbound)) {
                JsonNull -> JsonNull
                is JsonPrimitive -> if (value.isString) value else JsonPrimitive(value.content)
                else -> JsonPrimitive(value.toString())
            }
        }
        val function =
            host.expressionFunctions[name] ?: fail("Function '${echoedId(name)}' cannot be run.")
        val resolved =
            arguments(args, level, outbound).let { evaluated ->
                // The held catalog's declaration refuses what the function would run on.
                if (definition == null) evaluated
                else
                    when (val one = parseDeclaredArgs(definition.argsSchema, evaluated, name)) {
                        is ParsedArgs.Invalid -> fail(one.message)
                        is ParsedArgs.Valid -> one.args
                    }
            }
        val context =
            EvalContext(
                resolvePath = scope::readPublished,
                index = scope.index,
                regexBudget = scope.regexBudget,
                functions = host.expressionFunctions,
            )
        try {
            return function.invoke(resolved, context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: EvaluationFailure) {
            fail(
                e.message,
                if (e.kind == EvaluationFailureKind.CATALOG) A2uiError.CATALOG_ERROR
                else A2uiError.EXPRESSION_ERROR,
            )
        } catch (e: Exception) {
            fail("Function '${echoedId(name)}' failed.")
        }
    }

    /**
     * Interpolates the literal template of the `formatString` call [element] over the published
     * tree; a failure stops the run. A template part never routes to the agent.
     */
    private fun template(host: SurfaceHost, element: JsonObject): JsonElement {
        var failure: EvaluationFailure? = null
        val context =
            EvalContext(
                resolvePath = scope::readPublished,
                index = scope.index,
                catalogFailure = { id -> host.catalogFailure(surface, id) },
                onFailure = { failure = it },
                regexBudget = scope.regexBudget,
                functions = host.expressionFunctions,
                callerRefusal = { name, id ->
                    host.rendererCallRefusal(name, id ?: surface.catalogId)
                },
            )
        val result = ExpressionEvaluator.evaluate(element, context)
        failure?.let {
            fail(
                it.message,
                if (it.kind == EvaluationFailureKind.CATALOG) A2uiError.CATALOG_ERROR
                else A2uiError.EXPRESSION_ERROR,
            )
        }
        return surface.boundedString(result) ?: JsonNull
    }

    /** Sends the call to the agent without sharing, and waits for its answer. */
    private suspend fun routed(
        host: SurfaceHost,
        name: String,
        routing: Routing.Agent,
        args: JsonObject,
        level: Int,
    ): JsonElement {
        // What a routed call's arguments resolve to is sent to the agent.
        val resolved = arguments(args, level, true)
        val parsed =
            when (
                val one =
                    parseDeclaredArgs(
                        routing.definition?.argsSchema ?: JsonObject(emptyMap()),
                        resolved,
                        name,
                    )
            ) {
                is ParsedArgs.Invalid -> fail(one.message)
                is ParsedArgs.Valid -> one.args
            }
        if (halted) throw Halt()
        var callId: String? = null
        val answer =
            host.startAgentCall(
                surface.surfaceId,
                name,
                parsed,
                routing.catalogId,
                SurfaceHost.DEFAULT_AGENT_CALL_TIMEOUT_MS,
                null,
                false,
            ) { id, _ ->
                callId = id
            }
        return when (val result = answer.await()) {
            is FunctionResult.Value -> result.value
            is FunctionResult.Failure -> {
                if (!halted) host.reportRoutedFailure(surface.surfaceId, name, callId, result)
                stop()
            }
        }
    }
}

/** The expression functions this host evaluates: the built-ins plus the registry's. */
internal val SurfaceHost.expressionFunctions: Map<String, ExpressionFunction>
    get() = functionRegistry.expressionFunctions()
