package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.decimalOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A two-way bound value for an input component.
 *
 * [Invariant] [update] is null exactly when the property is not a `{"@path": ...}` binding (a
 * literal, a function call, or no value): there is nowhere to store input, so the component must
 * draw read-only or disabled. [Anti-Pattern] Never call [update] during composition; only from a
 * user event.
 */
public class ValueBinding<T>(public val value: T, public val update: ((T) -> Unit)?)

/**
 * How [bindValue] reads a data-model element as [T] and writes a [T] back.
 *
 * [decode] must accept any element, including null and one of the wrong JSON type, and never throw:
 * the agent chose the value.
 */
public class TwoWayCodec<T>(
    public val decode: (JsonElement?) -> T,
    public val encode: (T) -> JsonElement,
) {
    public companion object {
        /** Any primitive's content except JSON null, else `""`. A JSON `true` reads `"true"`. */
        public val Text: TwoWayCodec<String> =
            TwoWayCodec(
                decode = {
                    (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content.orEmpty()
                },
                encode = { JsonPrimitive(it) },
            )

        /**
         * A boolean by [ExpressionEvaluator.coerceDynamicBoolean]: the string `"true"` in any case
         * is true, and a ValidationResult reads its `valid`. A tap writes a JSON boolean.
         */
        public val Bool: TwoWayCodec<Boolean> =
            TwoWayCodec(
                decode = { ExpressionEvaluator.coerceDynamicBoolean(it) },
                encode = { JsonPrimitive(it) },
            )

        /**
         * A finite JSON number, else null; a numeric string is not a number, and neither is an
         * unquoted token that is no JSON number (`+8`, `.5`, `8f`), on any target. Writes a JSON
         * number, so a whole value is stored as `3.0`; null or a non-finite value writes JSON null,
         * which removes an object member and nulls a list slot.
         */
        public val Number: TwoWayCodec<Double?> =
            TwoWayCodec(
                decode = {
                    (it as? JsonPrimitive)
                        ?.takeIf { p -> !p.isString }
                        ?.decimalOrNull()
                        ?.takeIf { d -> d.isFinite() }
                },
                encode = { if (it != null && it.isFinite()) JsonPrimitive(it) else JsonNull },
            )

        /**
         * The string items of an array; a single non-empty string counts as one item. Writes an
         * array of strings.
         */
        public val StringList: TwoWayCodec<List<String>> =
            TwoWayCodec(
                decode = { e ->
                    when {
                        e is JsonArray ->
                            e.mapNotNull {
                                (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content
                            }
                        e is JsonPrimitive && e.isString && e.content.isNotEmpty() ->
                            listOf(e.content)
                        else -> emptyList()
                    }
                },
                encode = { JsonArray(it.map(::JsonPrimitive)) },
            )
    }
}

/**
 * Binds an input's raw property [element] two-way, as a [T] read and written through [codec].
 *
 * A `{"@path": ...}` binding is writable: the value shown is local state seeded from the data model
 * and re-seeded when the stored element changes, so an agent's `updateDataModel` shows up; `update`
 * sets it, as [codec] reads back what it writes, and writes it. The returned object is new on every
 * recomposition. Inside a template row a relative path is under the row's item and an absolute path
 * is the root. Any other [element] is read-only: the value is [element] resolved
 * ([RenderScope.resolveValue]) and decoded, `update` is null, and no state is created.
 *
 * [Invariant] An update the data model refuses ([DataModel.trySet]) keeps the local value, writes
 * nothing, reports one diagnostic and never throws: the agent chose the path. [Invariant] A stored
 * string of more than 64,000 characters, and a path over the read bound, read as no value
 * ([RenderScope.resolveValue]); for such a path `update` is null. An update whose encoded value is
 * a string of more than 64,000 characters keeps the local value and writes nothing, with the
 * diagnostic of that bound: written, it would read back as no value and empty the field.
 * [Invariant] An update on a path [RenderScope.writeScoped] does not write (the empty path, `/`,
 * `@index`) keeps the local value and writes nothing, without a diagnostic; `update` is still
 * non-null for it. [Invariant] The local state is keyed on the path and the stored element, never
 * on [codec]: a codec built inline on each recomposition does not reset it.
 */
@Composable
public fun <T> RenderScope.bindValue(
    element: JsonElement?,
    codec: TwoWayCodec<T>,
): ValueBinding<T> {
    val bound = boundPath(element) ?: return ValueBinding(codec.decode(resolveValue(element)), null)
    val path = readPath(bound) ?: return ValueBinding(codec.decode(null), null)
    val stored = observe(path)
    var local by remember(path, stored) { mutableStateOf(codec.decode(stored)) }
    return ValueBinding(local) { next ->
        val encoded = codec.encode(next)
        // Shown as it will read back: a write that leaves the store unchanged triggers no re-seed.
        local = codec.decode(encoded)
        // A string over the read bound would read back as no value and empty the field: it is kept
        // and not written.
        if (state.boundedString(encoded) == null) return@ValueBinding
        // The agent chose the path: a refused write keeps the user's value and never throws.
        writeScoped(bound, encoded)
    }
}

/**
 * [bindValue] for the property [prop] of [node]. Generated renderers call this one: it names no
 * JSON type, so a catalog module compiles without `kotlinx-serialization-json` on its classpath.
 */
@Composable
public fun <T> RenderScope.bindValue(
    node: ComponentNode,
    prop: String,
    codec: TwoWayCodec<T>,
): ValueBinding<T> = bindValue(node[prop], codec)

/**
 * The path [element] binds, as written, or null when it is not a `{"@path": "..."}` binding, as
 * [RenderScope.resolveValue] reads one.
 */
private fun boundPath(element: JsonElement?): String? =
    ((element as? JsonObject)?.get(A2uiMessageSerializer.KEY_BINDING_PATH) as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
