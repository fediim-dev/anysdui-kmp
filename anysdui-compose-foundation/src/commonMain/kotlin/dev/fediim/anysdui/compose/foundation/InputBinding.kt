package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.ValueBinding
import dev.fediim.anysdui.runtime.bindValue
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.decimalOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

// How the basic catalog's inputs read their `value` and write it back. Upstream's schemas declare
// no
// `onValueChange`, so the generated renderer binds nothing: each input takes `value` raw and binds
// here.

/**
 * Two-way binding of an input's raw `value`: [RenderScope.bindValue] in the scope
 * [LocalRenderScope] provides, with a codec made of [decode] and [encode].
 *
 * [Invariant] `update` is null, and the input must be drawn read-only or disabled, unless [raw] is
 * a `{"@path": ...}` binding: a literal, a function call and a missing value are shown and take no
 * input. So does any value outside a surface (no scope). [Invariant] A path binding is written on
 * every edit where it reads: inside a template row a relative path is under the row's item and an
 * absolute path (including `/global/...`) is the data-model root. A binding to the empty path, `/`
 * or `@index` takes input on screen and stores nothing. [Anti-Pattern] Never call `update` during
 * composition; only from a user event.
 */
@Composable
internal fun <T> rememberInputValue(
    raw: JsonElement?,
    decode: (JsonElement?) -> T,
    encode: (T) -> JsonElement,
): ValueBinding<T> {
    val scope = LocalRenderScope.current ?: return ValueBinding(decode(raw), null)
    return scope.bindValue(raw, TwoWayCodec(decode, encode))
}

internal fun textOf(e: JsonElement?): String =
    (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

/** A boolean by [ExpressionEvaluator.coerceDynamicBoolean]; `"true"` in any case is true. */
@OptIn(AnysduiInternalApi::class)
internal fun checkedOf(e: JsonElement?): Boolean = ExpressionEvaluator.coerceDynamicBoolean(e)

/**
 * A JSON number that is finite as a 32-bit float, else null; on Kotlin/JS a Float is not narrowed
 * by itself. An unquoted token that is not written as a JSON number (`+2`, `.5`, `2f`) is null on
 * every target.
 */
@OptIn(AnysduiInternalApi::class)
internal fun numberOf(e: JsonElement?): Float? =
    (e as? JsonPrimitive)
        ?.takeIf { !it.isString }
        ?.decimalOrNull()
        ?.toFloat()
        ?.takeIf { Float.fromBits(it.toRawBits()).isFinite() }

/** The string items of an array; a single non-empty string counts as one item. */
internal fun selectedChoices(e: JsonElement?): List<String> =
    when {
        e is JsonArray ->
            e.mapNotNull { (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content }
        e is JsonPrimitive && e.isString && e.content.isNotEmpty() -> listOf(e.content)
        else -> emptyList()
    }
