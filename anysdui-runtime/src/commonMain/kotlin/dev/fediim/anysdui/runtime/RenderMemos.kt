package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.fediim.anysdui.validation.ExpressionFunction
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.decodeModifierOps
import dev.fediim.anysdui.validation.echoedId
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.serialization.json.JsonElement

private val PURE_CALLS =
    setOf("required", "regex", "length", "numeric", "email", "and", "or", "not")

private const val MAX_MEMO_ENTRIES = 64

/**
 * Remembers the results of the pure renderer functions, keyed on name and evaluated arguments.
 *
 * [Invariant] Locale formatters, `@index`, `openUrl` and host-registered functions are never
 * wrapped. Only normal returns are stored; a throw (a spent regex budget) is not. A hit skips the
 * regex budget charge for an identical pattern and value. Holds at most 64 entries, cleared when
 * full.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class PureCallMemo {
    private data class Key(val name: String, val args: Map<String, JsonElement>)

    private val results = AtomicReference<Map<Key, JsonElement>>(emptyMap())
    private val wrapped =
        AtomicReference<Pair<Map<String, ExpressionFunction>, Map<String, ExpressionFunction>>?>(
            null
        )

    fun wrap(functions: Map<String, ExpressionFunction>): Map<String, ExpressionFunction> {
        wrapped.load()?.let { if (it.first === functions) return it.second }
        val result = functions.mapValues { (name, function) ->
            if (name !in PURE_CALLS) function
            else
                ExpressionFunction { args, ctx ->
                    val key = Key(name, args)
                    results.load()[key]
                        ?: function.invoke(args, ctx).also { store(Key(name, args.toMap()), it) }
                }
        }
        wrapped.store(functions to result)
        return result
    }

    private fun store(key: Key, value: JsonElement) {
        while (true) {
            val current = results.load()
            val next =
                if (current.size >= MAX_MEMO_ENTRIES) mapOf(key to value)
                else current + (key to value)
            if (results.compareAndSet(current, next)) return
        }
    }
}

/**
 * Decodes [value] as modifier ops, reporting a malformed one through [SduiDiagnostics] once per
 * (component id, value) rather than on every recomposition.
 */
@Composable
internal fun rememberModifierOps(componentId: String, value: JsonElement?): List<ModifierOp> =
    remember(componentId, value) {
        decodeModifierOps(value).getOrElse { failure ->
            SduiDiagnostics.report(
                "AnySDUI: dropping malformed modifier ops on component '${echoedId(componentId)}': ${diagnosticText(failure.message.orEmpty())}"
            )
            emptyList()
        }
    }
