package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Deepest JSON nesting counted from the message (the message is level 1, a component level 4) and
 * the most levels a chain of component references (any value naming another component) runs below
 * the root that a surface accepts, on every host: 50 levels is a chain of 51 components. A message
 * past either is dropped with `RECURSION_LIMIT_EXCEEDED`. Also the deepest a surface renders: the
 * error component is drawn for a child past it.
 */
const val MAX_COMPONENT_NESTING_DEPTH: Int = 50

/**
 * Maximum number of a reference cycle's path ids listed in its diagnostic; the rest are counted.
 */
@AnysduiInternalApi const val MAX_ECHOED_CYCLE_IDS = 8

/** Most UTF-16 characters of custom shader source a `shader` brush may carry. */
@AnysduiInternalApi const val MAX_SHADER_SOURCE_LENGTH: Int = 8192

/** Most uniforms (floats and colours together) a custom shader brush may carry. */
@AnysduiInternalApi const val MAX_SHADER_UNIFORMS: Int = 32

/**
 * Whether the renderer applies [weight]: finite and above zero. Compose's `weight()` throws on
 * zero, a negative number and NaN; an infinite weight is skipped by choice, since it is never a
 * layout an agent meant.
 *
 * [Invariant] Every agent-supplied weight passes through here before `weight()` is called;
 * validation rejects the same values, except that a top-level `weight` for which [isZeroWeight]
 * holds is legal and means no weight; but a host may run without a validator. [Invariant] [weight]
 * is judged as a 32-bit float on every target: on Kotlin/JS a Float is a JS number that
 * `Double.toFloat()` does not narrow, so `1e39` would be finite and `1e-50` above zero there only.
 */
@AnysduiInternalApi
fun isUsableWeight(weight: Float): Boolean {
    val narrowed = narrowToFloat32(weight)
    return narrowed.isFinite() && narrowed > 0f
}

/**
 * Whether [weight] is zero once judged as a 32-bit float, as [isUsableWeight] judges it: `0`, `-0`
 * and any value that narrows to a zero float (`1e-50`, `-1e-50`). A top-level `weight` of zero is
 * CSS flex-grow 0: legal, and drawn as no weight.
 */
@AnysduiInternalApi fun isZeroWeight(weight: Float): Boolean = narrowToFloat32(weight) == 0f

/**
 * [value] as a 32-bit float on every target. The identity except on Kotlin/JS, where a Float is a
 * JS number that `Double.toFloat()` does not narrow and the round trip through the bits is the IEEE
 * 32-bit rounding.
 */
internal fun narrowToFloat32(value: Float): Float = Float.fromBits(value.toRawBits())

/** Whether this number is finite once it is a 32-bit float: `1e39` is not, on any target. */
internal fun Double.fitsFloat32(): Boolean = narrowToFloat32(toFloat()).isFinite()

/**
 * This JSON number as a Float, read by [JsonPrimitive.decimalOrNull]; null when it is no number or
 * is not finite as a 32-bit float, so that a decoder treats `1e39` as it treats a missing value and
 * no infinite size, padding or font size reaches a renderer. The value itself is as `toFloat()`
 * gives it: only the verdict is narrowed, so Kotlin/JS keeps its JS number.
 */
internal fun JsonPrimitive.float32OrNull(): Float? =
    decimalOrNull()?.toFloat()?.takeIf { narrowToFloat32(it).isFinite() }

/**
 * True for a value that is there (not JSON `null`) and is not written as a JSON number: a text that
 * is none, a boolean, and an object or an array. STRICT refuses it where a number is optional: such
 * a value was judged whenever the platform parser read a number from it, so `"NaN"` and `" -5"`
 * were refused, and no STRICT verdict loosens (operator decision).
 */
internal fun JsonElement.isPresentAndNoNumber(): Boolean =
    this !is JsonNull && (this as? JsonPrimitive)?.decimalOrNull() == null

private val STRICT_DECIMAL = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")

/**
 * The number [text] holds when it is written as a JSON number (an optional minus, digits with no
 * leading zero, an optional fraction, an optional exponent with an optional sign), else null: `8`
 * is 8, and `8f`, `0x10`, ` 8`, `+8`, `.5`, `NaN` and the empty text are null, on every target. The
 * platform's `String.toDoubleOrNull` read the first of those on JVM only, the second on Kotlin/JS
 * only and the next three on all of them.
 *
 * [Invariant] Every number AnySDUI reads from untrusted JSON as a floating-point value is read
 * through this function or [checkBoundOrNull], so that no platform parser decides what a payload
 * means. [Invariant] A text of the grammar that is out of a Double's range (`1e999`) is returned as
 * an infinity; the caller judges the range.
 */
@AnysduiInternalApi
fun decimalOrNull(text: String): Double? =
    if (STRICT_DECIMAL.matches(text)) text.toDoubleOrNull() else null

/**
 * The number this primitive holds, by [decimalOrNull] on its text, whether the payload quoted it or
 * not: a JSON string is a number only when its text is written as one, and so is an unquoted token,
 * which kotlinx-serialization keeps as a literal even when it is no JSON number (`+8`, `010`,
 * `8f`). Whether a string may stand for a number at all is the caller's rule.
 */
@AnysduiInternalApi fun JsonPrimitive.decimalOrNull(): Double? = decimalOrNull(content)

/**
 * The longest text, in characters, read as a check's bound or `numeric` value; longer text is no
 * number at ingress and at evaluation, so no evaluation scans unbounded text.
 */
@AnysduiInternalApi const val MAX_CHECK_NUMBER_CHARS: Int = 64

/**
 * The bound [primitive] holds for a `length` or `numeric` check, read by one grammar on every
 * target: a JSON number, or text that is written as one (an optional minus, digits with no leading
 * zero, an optional fraction, an optional exponent with an optional sign). Null for anything else,
 * so no platform parser decides what `"3d"`, `" 3 "`, `"0x10"` or `"+3"` mean; null too for a
 * number that is not finite and, with [whole], for a fraction. Ingress and evaluation both read a
 * bound with this function, as do the `numeric` value under test and the `length` and `numeric`
 * expression functions. Text longer than [MAX_CHECK_NUMBER_CHARS] is no number.
 */
@AnysduiInternalApi
fun checkBoundOrNull(primitive: JsonPrimitive, whole: Boolean): Double? {
    if (primitive.content.length > MAX_CHECK_NUMBER_CHARS) return null
    if (!STRICT_DECIMAL.matches(primitive.content)) return null
    val number = primitive.content.toDoubleOrNull() ?: return null
    return number.takeIf { it.isFinite() && (!whole || it % 1.0 == 0.0) }
}
