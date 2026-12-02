package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.reservedKeyFault
import dev.fediim.anysdui.protocol.unescapeReservedKeys
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Thrown inside an evaluation when a C6 bound is exceeded; [ExpressionEvaluator.evaluate] turns it
 * into null.
 */
internal class ExpressionBoundException(message: String) : Exception(message)

/**
 * Evaluates A2UI dynamic values synchronously, so it is safe inside composition: literals,
 * `{@path}` bindings and `{@call, args}` function calls, with call arguments evaluated recursively.
 *
 * [Invariant] A function the renderer does not implement is offered to [EvalContext.agentCall],
 * unless it is a `@` name or a template part; when that routes it to the agent the result is the
 * call site's current value, `JsonNull` while it has none, and [EvalContext.unsettled] is raised. A
 * function the renderer implements is not run when evaluating its arguments raised
 * [EvalContext.unsettled]: its result is `JsonNull`. A `@` name the renderer does not implement
 * stops the evaluation with an [EvaluationFailureKind.EXPRESSION] failure. A template part that
 * calls an unimplemented function tells [EvalContext.onFailure] once and renders as empty text; the
 * rest of the evaluation goes on. [Invariant] Never throws and never suspends. Past a bound —
 * [MAX_EXPRESSION_LENGTH] characters of template parsed, [MAX_OUTPUT_CHARS] characters of template
 * output, nesting deeper than [MAX_CALL_DEPTH] calls, a template nested deeper than
 * [ExpressionTemplateParser.MAX_DEPTH], arrays nested more than [MAX_ARRAY_DEPTH], or [MAX_STEPS]
 * steps — or on an unknown function, a template that does not parse or an unexpected error, the
 * result is `JsonNull` plus one sanitized diagnostic through [SduiDiagnostics]. [Invariant] A call
 * that resolves to no catalog ([EvalContext.catalogFailure]), that [EvalContext.callerRefusal]
 * refuses or that a function refuses ([EvaluationFailure]) also gives `JsonNull`, and tells
 * [EvalContext.onFailure] once. [Invariant] `formatString` of an object or array stops writing its
 * text once past [MAX_OUTPUT_CHARS]. A text cut this way is returned only as the result of the
 * whole evaluation, where the reader's string bound drops it; as an argument or an array entry it
 * stops the evaluation like any other bound, so it never stands in for the value. [Invariant] Call
 * depth counts each nested call once, exactly as ingress validation counts it, so a value STRICT
 * accepts is never cut off at render. [Invariant] Only a *literal* `formatString` template is
 * interpolated; a template value read from the data model or computed by a call is rendered as
 * plain text, so user-entered `${…}` never reads other data; a string literal sent under an
 * argument name the function's registration declares as a template argument ([TemplatedExpression])
 * is interpolated the same way. [Anti-Pattern] Not the suspend, agent-callable `FunctionRegistry`:
 * that one runs agent requests, this one computes values during rendering.
 */
@AnysduiInternalApi
object ExpressionEvaluator {

    /** Most template characters parsed in one top-level [evaluate] (C6; ledger `fn01-bounds`). */
    const val MAX_EXPRESSION_LENGTH = 10_000

    /**
     * Deepest nesting of function calls (C6), template calls included: more than a JSON chain can
     * carry, a call and its `args` taking two of the [MAX_COMPONENT_NESTING_DEPTH] levels. Ingress
     * validation and evaluation both count it, so evaluation never refuses a chain validation
     * accepts. Calls in a template take no JSON depth, so there it is a limit (DEVIATIONS §17 L3).
     */
    const val MAX_CALL_DEPTH = MAX_COMPONENT_NESTING_DEPTH / 2

    /** Deepest nesting of arrays in a value one evaluation handles. */
    const val MAX_ARRAY_DEPTH = 32

    /** Longest string one `formatString` evaluation may produce (C6; ledger `fn01-bounds`). */
    const val MAX_OUTPUT_CHARS = 64_000

    /** Most values and parts evaluated in one top-level [evaluate] (C6). */
    const val MAX_STEPS = 1_000

    /**
     * Evaluates [value] under [ctx]; returns `JsonNull`, with a diagnostic, when evaluation stops
     * (bound, parse or unexpected error).
     */
    fun evaluate(value: JsonElement?, ctx: EvalContext): JsonElement =
        guarded(ctx) { evaluateNested(value, ctx) }

    /**
     * Evaluates the top-level arguments [args] of a call the handler runs, in one budget, as
     * [evaluate] does one array: returns them keyed as sent, or null when the evaluation stopped.
     * [Invariant] An argument named in [templates] whose sent value is a string literal is
     * interpolated as a literal `formatString` template is; any other value, a path or a call
     * result included, is evaluated and never re-parsed. This does not require `formatString` to be
     * callable: the registry asked for the interpolation, not the sender.
     */
    @AnysduiInternalApi
    fun evaluateArgs(
        args: Map<String, JsonElement>,
        templates: Set<String>,
        ctx: EvalContext,
    ): JsonObject? =
        guarded(ctx) {
            step(ctx)
            nestedArray(ctx) {
                JsonObject(args.mapValues { (key, arg) -> evaluateArg(key, arg, templates, ctx) })
            }
        }
            as? JsonObject

    private inline fun guarded(ctx: EvalContext, block: () -> JsonElement): JsonElement =
        try {
            ctx.steps = 0
            ctx.depth = 0
            ctx.arrayDepth = 0
            ctx.parsedChars = 0
            block()
        } catch (e: ExpressionBoundException) {
            SduiDiagnostics.reportOnce(
                "AnySDUI: expression evaluation stopped: ${sanitize(e.message ?: "", 200)}"
            )
            ctx.stopped = true
            JsonNull
        } catch (e: EvaluationFailure) {
            SduiDiagnostics.reportOnce(
                "AnySDUI: expression evaluation failed: ${sanitize(e.message, 200)}"
            )
            ctx.onFailure?.invoke(e)
            ctx.stopped = true
            JsonNull
        } catch (e: Throwable) {
            // Last line of the never-throws contract (JVM and JS): a defect in a function, or a
            // platform error such as a
            // StackOverflowError, must not reach composition. Kotlin/Native cannot catch a stack
            // overflow, which is
            // why every recursion here is bounded first.
            SduiDiagnostics.reportOnce(
                "AnySDUI: expression evaluation failed: ${e::class.simpleName}"
            )
            ctx.stopped = true
            JsonNull
        }

    private fun evaluateNested(value: JsonElement?, ctx: EvalContext): JsonElement {
        step(ctx)
        return when (value) {
            null,
            JsonNull -> JsonNull
            is JsonPrimitive -> value
            is JsonArray -> nestedArray(ctx) { JsonArray(value.map { evaluateNested(it, ctx) }) }
            is JsonObject -> {
                val path = value[A2uiMessageSerializer.KEY_BINDING_PATH]
                val call = value[A2uiMessageSerializer.KEY_CALL]
                when {
                    // An object that breaks the reserved-key grammar is a literal, never a binding
                    // or a call (#1205 L4).
                    reservedKeyFault(value) != null -> unescapeReservedKeys(value)
                    path is JsonPrimitive && path.isString ->
                        ctx.resolvePath(path.content) ?: JsonNull
                    call is JsonPrimitive && call.isString -> {
                        val args = (value["args"] as? JsonObject) ?: JsonObject(emptyMap())
                        val catalogId =
                            (value["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        requireCallable(ctx, call.content, catalogId)
                        if (call.content == "formatString") {
                            nested(ctx) {
                                formatStringCall(
                                    args.mapValues { it.value },
                                    isLiteral = { it is JsonPrimitive && it.isString },
                                    ctx,
                                ) {
                                    evaluateNested(it, ctx)
                                }
                            }
                        } else {
                            // Looked up before the arguments are evaluated: they are still raw
                            // JSON.
                            val templates =
                                (ctx.functions[call.content] as? TemplatedExpression)
                                    ?.templateArgs
                                    .orEmpty()
                            callFunction(call.content, ctx, value, catalogId) {
                                args.mapValues { (key, arg) ->
                                    evaluateArg(key, arg, templates, ctx)
                                }
                            }
                        }
                    }
                    else -> unescapeReservedKeys(value)
                }
            }
        }
    }

    private fun evaluateArg(
        key: String,
        arg: JsonElement,
        templates: Set<String>,
        ctx: EvalContext,
    ): JsonElement =
        if (key in templates && arg is JsonPrimitive && arg.isString) {
            nested(ctx) {
                step(ctx)
                formatTemplate(arg.content, ctx)
            }
        } else evaluateNested(arg, ctx)

    /**
     * `formatString`: a literal template is parsed and interpolated; any other value (a binding or
     * a call) is evaluated and rendered as plain text, never re-parsed as a template.
     */
    private fun <A> formatStringCall(
        args: Map<String, A>,
        isLiteral: (A) -> Boolean,
        ctx: EvalContext,
        evaluate: (A) -> JsonElement,
    ): JsonElement {
        val raw = args["value"] ?: args["format"] ?: args["template"] ?: return JsonNull
        if (isLiteral(raw)) {
            val template = evaluate(raw) as JsonPrimitive
            return formatTemplate(template.content, ctx)
        }
        return when (val resolved = evaluate(raw)) {
            JsonNull -> JsonNull
            else -> {
                val text = boundedText(resolved)
                // At the top of an evaluation the reader's string bound drops a text over the
                // limit. An argument or
                // an array entry has no such reader, and a text cut short must never stand in for
                // the value (#806).
                if (resolved !is JsonPrimitive && (ctx.depth > 1 || ctx.arrayDepth > 0))
                    checkOutput(text.length)
                JsonPrimitive(text)
            }
        }
    }

    /**
     * [stringify] of [value], except that an object or array is written entry by entry and no
     * further once the text has passed [MAX_OUTPUT_CHARS]: the result is then cut short and still
     * over the limit, which is all its callers ask of it, so a value far over the limit is not
     * turned into text first. A single key, string or number longer than the limit is cut the same
     * way: only enough of it is written to pass the limit.
     *
     * [Invariant] The bound is checked before each entry and again after each key, so a key never
     * leads on to its value. The text is then at most 7 * [MAX_OUTPUT_CHARS] + 4 characters (a key
     * or a leaf of [MAX_OUTPUT_CHARS] characters, escaped to six each, plus its quotes, written
     * from a text at the limit), plus one closing bracket per open level: under 448,100.
     */
    private fun boundedText(value: JsonElement): String {
        if (value is JsonPrimitive) return stringify(value)
        return StringBuilder().also { appendJson(value, it) }.toString()
    }

    // Recursion as deep as the value: a data-model write is refused past DataModel.MAX_TREE_DEPTH
    // levels, and a literal in a component is bounded by the frame cap, MAX_JSON_DEPTH.
    private fun appendJson(value: JsonElement, out: StringBuilder) {
        when (value) {
            is JsonObject -> {
                out.append('{')
                var first = true
                for ((key, child) in value) {
                    if (out.length > MAX_OUTPUT_CHARS) return
                    if (!first) out.append(',')
                    first = false
                    appendLeaf(JsonPrimitive(key), out)
                    if (out.length > MAX_OUTPUT_CHARS) return
                    out.append(':')
                    appendJson(child, out)
                }
                out.append('}')
            }
            is JsonArray -> {
                out.append('[')
                for (index in value.indices) {
                    if (out.length > MAX_OUTPUT_CHARS) return
                    if (index > 0) out.append(',')
                    appendJson(value[index], out)
                }
                out.append(']')
            }
            is JsonPrimitive -> appendLeaf(value, out)
        }
    }

    private fun appendLeaf(leaf: JsonPrimitive, out: StringBuilder) {
        // A leaf over the limit is not quoted and escaped whole: its first characters already take
        // the text past it.
        if (leaf.content.length > MAX_OUTPUT_CHARS)
            out.append(leaf.content, 0, MAX_OUTPUT_CHARS + 1)
        else out.append(leaf.toString())
    }

    private fun checkOutput(length: Int) {
        if (length > MAX_OUTPUT_CHARS) {
            throw ExpressionBoundException(
                "formatString output exceeds the limit of $MAX_OUTPUT_CHARS characters"
            )
        }
    }

    /**
     * Parses and renders a literal `formatString` template, evaluating each part under [ctx].
     *
     * [Anti-Pattern] Throws [ExpressionBoundException]; call it only from inside [evaluate].
     */
    private fun formatTemplate(template: String, ctx: EvalContext): JsonElement {
        ctx.parsedChars += template.length
        if (template.length > MAX_EXPRESSION_LENGTH || ctx.parsedChars > MAX_EXPRESSION_LENGTH) {
            throw ExpressionBoundException(
                "expression length exceeds the limit of $MAX_EXPRESSION_LENGTH characters"
            )
        }
        val parts =
            try {
                ExpressionTemplateParser.parse(template)
            } catch (e: ExpressionParseException) {
                throw ExpressionBoundException("template does not parse: ${e.message}")
            }
        val out = StringBuilder()
        for (part in parts) {
            val piece = boundedText(evaluatePart(part, ctx))
            checkOutput(out.length + piece.length)
            out.append(piece)
        }
        return JsonPrimitive(out.toString())
    }

    private fun evaluatePart(part: ExpressionPart, ctx: EvalContext): JsonElement {
        step(ctx)
        return when (part) {
            is ExpressionPart.Literal -> part.value
            is ExpressionPart.Path -> ctx.resolvePath(part.path) ?: JsonNull
            is ExpressionPart.Call -> {
                requireCallable(ctx, part.name, null)
                if (part.name == "formatString") {
                    nested(ctx) {
                        formatStringCall(
                            part.args,
                            isLiteral = { it is ExpressionPart.Literal && it.value.isString },
                            ctx,
                        ) {
                            evaluatePart(it, ctx)
                        }
                    }
                } else {
                    callFunction(part.name, ctx, part, null, inTemplate = true) {
                        part.args.mapValues { (_, arg) -> evaluatePart(arg, ctx) }
                    }
                }
            }
        }
    }

    private fun requireCatalog(ctx: EvalContext, catalogId: String?) {
        ctx.catalogFailure?.invoke(catalogId)?.let {
            throw EvaluationFailure(EvaluationFailureKind.CATALOG, it)
        }
    }

    private fun requireCallable(ctx: EvalContext, name: String, catalogId: String?) {
        requireCatalog(ctx, catalogId)
        ctx.callerRefusal?.invoke(name, catalogId)?.let {
            throw EvaluationFailure(EvaluationFailureKind.EXPRESSION, it)
        }
    }

    /**
     * Calls [name] with the arguments [args] computes, one depth level deeper; the arguments are
     * evaluated inside that level. A name with no local function is offered to
     * [EvalContext.agentCall] with its call [site]; an unroutable one keeps its arguments
     * unevaluated. A call in a template part ([inTemplate]) is never offered: it tells
     * [EvalContext.onFailure] once and is empty.
     */
    private fun callFunction(
        name: String,
        ctx: EvalContext,
        site: Any,
        catalogId: String?,
        inTemplate: Boolean = false,
        args: () -> Map<String, JsonElement>,
    ): JsonElement {
        val function = ctx.functions[name]
        if (function == null) {
            if (name.startsWith("@")) {
                throw EvaluationFailure(
                    EvaluationFailureKind.EXPRESSION,
                    "Unknown system function '${sanitize(name, 32)}'.",
                )
            }
            if (inTemplate) {
                ctx.onFailure?.invoke(
                    EvaluationFailure(
                        EvaluationFailureKind.EXPRESSION,
                        "Function '${sanitize(name, 32)}' is not implemented by the renderer and cannot be called from a template.",
                    )
                )
                return JsonNull
            }
            ctx.agentCall
                ?.invoke(site, name, catalogId, ctx) { nested(ctx) { args() } }
                ?.let {
                    return it
                }
            SduiDiagnostics.reportOnce(
                "AnySDUI: unknown function '${sanitize(name, 32)}' in a dynamic value; it evaluates to null."
            )
            return JsonNull
        }
        return nested(ctx) {
            val before = ctx.unsettled
            val evaluated = args()
            if (ctx.unsettled > before) JsonNull else function.invoke(evaluated, ctx)
        }
    }

    private inline fun <T> nested(ctx: EvalContext, block: () -> T): T {
        ctx.depth++
        if (ctx.depth > MAX_CALL_DEPTH) {
            throw ExpressionBoundException("Max recursion depth of $MAX_CALL_DEPTH exceeded")
        }
        try {
            return block()
        } finally {
            ctx.depth--
        }
    }

    /**
     * Array nesting has its own limit, so it cannot recurse past [MAX_ARRAY_DEPTH] and never shifts
     * call depth.
     */
    private inline fun <T> nestedArray(ctx: EvalContext, block: () -> T): T {
        ctx.arrayDepth++
        if (ctx.arrayDepth > MAX_ARRAY_DEPTH) {
            throw ExpressionBoundException("Max array nesting depth of $MAX_ARRAY_DEPTH exceeded")
        }
        try {
            return block()
        } finally {
            ctx.arrayDepth--
        }
    }

    private fun step(ctx: EvalContext) {
        ctx.steps++
        if (ctx.steps > MAX_STEPS)
            throw ExpressionBoundException("more than $MAX_STEPS evaluation steps")
    }

    /**
     * The boolean a DynamicBoolean reader sees (A2UI rule 3). [Invariant] A non-string primitive
     * whose content is exactly `true` or `false` is that boolean; any other non-string primitive is
     * true when its number is not zero, else false. A string of at most 5 characters is true when
     * it equals `true` ignoring case; any other string is false. An object is its boolean `valid`
     * member, else false. An array, null, JsonNull and no value are false.
     */
    fun coerceDynamicBoolean(value: JsonElement?): Boolean =
        when (value) {
            is JsonPrimitive ->
                when {
                    value is JsonNull -> false
                    value.isString ->
                        value.content.length <= 5 && value.content.lowercase() == "true"
                    value.content == "true" -> true
                    value.content == "false" -> false
                    else -> value.decimalOrNull()?.let { it != 0.0 && !it.isNaN() } ?: false
                }
            is JsonObject ->
                (value["valid"] as? JsonPrimitive)
                    ?.takeIf {
                        !it.isString && (it.content == "true" || it.content == "false")
                    }
                    ?.content == "true"
            else -> false
        }

    /**
     * Renders an evaluated value into template text: strings as-is, whole numbers without a
     * fraction, booleans as `true`/`false`, null or missing as empty, and objects or arrays as
     * JSON.
     */
    internal fun stringify(value: JsonElement): String =
        when (value) {
            JsonNull -> ""
            is JsonPrimitive ->
                if (value.isString) value.content else canonicalNumber(value) ?: value.content
            else -> value.toString()
        }

    /**
     * Diagnostic-safe text: [echoedText] of [text] at [max] characters, under its rules (unsafe
     * characters become U+FFFD, a longer text is cut and ends in `…`).
     */
    fun sanitize(text: String, max: Int): String = echoedText(text, max)

    private fun canonicalNumber(value: JsonPrimitive): String? {
        val d = value.decimalOrNull() ?: return null
        if (!d.isFinite()) return null
        return if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString()
        else value.content
    }
}
