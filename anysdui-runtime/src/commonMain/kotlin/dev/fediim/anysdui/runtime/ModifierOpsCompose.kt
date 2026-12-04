package dev.fediim.anysdui.runtime

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDecodeException
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.parseHexArgbOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

// The Compose-typed side of the modifier model: what a renderer needs and a validator does not.

/** The literal as a Compose colour: [ColorSpec.Literal.argb] read as sRGB `0xAARRGGBB`. */
public val ColorSpec.Literal.color: Color
    get() = Color(argb)

/**
 * Parses a `#RRGGBB` or `#AARRGGBB` literal, returning null rather than throwing.
 *
 * The grammar is [parseHexArgbOrNull]'s.
 *
 * [Invariant] The 8-digit form is alpha first: `#80FF0000` is half-transparent red. CSS puts alpha
 * last; this does not.
 *
 * [Invariant] A correct-length value containing a non-hex character gives null, not an exception.
 */
public fun parseHexColorOrNull(hex: String): Color? = parseHexArgbOrNull(hex)?.let { Color(it) }

/**
 * [weight] as a Compose font weight; null outside 1..1000, where the `FontWeight` constructor
 * throws.
 */
internal fun fontWeightOrNull(weight: Int): FontWeight? =
    if (weight in 1..1000) FontWeight(weight) else null

/**
 * The largest `size` or `sizeIn` dimension, padding side and literal corner radius, in dp, that the
 * renderer draws. Compose packs a width and a height into one `Constraints` and throws while
 * measuring when both are 32 767 px or more; at density 4 this bound is 32 000 px, and
 * [MAX_LAYOUT_SIZE_PX] bounds a size's pixels on a display denser than that. Two opposite padding
 * sides are added in an `Int`, which overflows from 2^30 px a side. [Invariant] The renderer's
 * bound only: no validator refuses a value above it (operator decision).
 */
internal const val MAX_LAYOUT_SIZE_DP = 8000f

/** [value] when it is zero or above, else 0: null, a negative number and NaN are 0. */
internal fun nonNegativeOrZero(value: Float?): Float = value?.takeIf { it >= 0f } ?: 0f

/**
 * A padding side or a corner radius in dp that Compose can lay out: [nonNegativeOrZero], at most
 * [MAX_LAYOUT_SIZE_DP]. `padding()` throws on a negative side, a negative corner throws while
 * drawing, and measuring throws once two opposite padding sides of 2^30 px or more overflow the
 * `Int` they are added in. The bound needs no density: 8000 dp reaches 2^30 px only past a density
 * of 134 000.
 */
internal fun boundedLengthDp(value: Float?): Float =
    minOf(nonNegativeOrZero(value), MAX_LAYOUT_SIZE_DP)

/**
 * The most pixels a `size` or `sizeIn` dimension is given: [MAX_LAYOUT_SIZE_DP] at density 4, under
 * Compose's 32 767.
 */
internal const val MAX_LAYOUT_SIZE_PX = 32_000f

/**
 * [value] dp, at most [MAX_LAYOUT_SIZE_DP] and at most [MAX_LAYOUT_SIZE_PX] at [density]: Compose
 * throws while measuring a size it cannot hold in a `Constraints`. NaN (`Dp.Unspecified`) and a
 * negative value are returned as they are; neither throws.
 */
internal fun boundedSizeDp(value: Float, density: Float): Float =
    minOf(value, MAX_LAYOUT_SIZE_DP, MAX_LAYOUT_SIZE_PX / density)

/**
 * The largest `aspectRatio` the renderer draws, and with 1 / 8 the smallest. When no size of the
 * ratio fits its constraints, Compose's `aspectRatio` takes one bound times or divided by the ratio
 * and throws while measuring if a `Constraints` cannot hold the two. With each bound at most
 * [MAX_ASPECT_RATIO_SIDE_PX] that side is at most 65 520 px, which a `Constraints` holds beside any
 * side under 32 767 px: beside the bound itself, and beside the [MAX_LAYOUT_SIZE_PX] a `size` or
 * `sizeIn` op after this one may set. A power of two, so that both ends are exact.
 */
internal const val MAX_ASPECT_RATIO = 8f

/** The most pixels a finite bound of a component with an `aspectRatio` op is given. */
internal const val MAX_ASPECT_RATIO_SIDE_PX = 8190

/**
 * The most modifier ops the renderer applies along one path from the root, over every component on
 * it. Each applied op is a node the frame's measure, place and draw calls go through, nested inside
 * the nodes of every component above, so the stack a frame takes grows with the total along a path
 * and not with one component's list. Measured with 50 nested components, the most STRICT accepts,
 * and the heaviest catalog container: 64 ops along the path are drawn on JVM (1 MB stack), JS and
 * Wasm; the first failure is at 88, on Wasm. [Invariant] The renderer's bound only: STRICT accepts
 * 32 ops on each of 50 nested components. [Anti-Pattern] Reading it as a bound on the stack: the
 * nesting itself, with no op, takes most of a 1 MB stack for some containers, and a host that
 * composes the surface deep inside its own tree starts with less.
 */
internal const val MAX_PATH_MODIFIER_OPS = 64

/**
 * [constraints] with each finite bound at most [MAX_ASPECT_RATIO_SIDE_PX]; a maximum that is
 * infinite stays so.
 */
internal fun aspectRatioConstraints(constraints: Constraints): Constraints {
    fun bounded(px: Int): Int =
        if (px == Constraints.Infinity) px else minOf(px, MAX_ASPECT_RATIO_SIDE_PX)
    return Constraints(
        minWidth = bounded(constraints.minWidth),
        maxWidth = bounded(constraints.maxWidth),
        minHeight = bounded(constraints.minHeight),
        maxHeight = bounded(constraints.maxHeight),
    )
}

/**
 * Measures what follows it with [aspectRatioConstraints]; the renderer puts it in front of every
 * `aspectRatio` op. One instance, so that two modifier chains holding it are equal.
 */
internal val AspectRatioBounds: Modifier = Modifier.layout { measurable, constraints ->
    val placeable = measurable.measure(aspectRatioConstraints(constraints))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * Decodes font weight from an integer in range 100..900 or standard named weight string.
 *
 * [Invariant] A number that is not an integer literal is rounded to a 32-bit float and then
 * truncated, on every target. [Invariant] Read in this order, alike on every target: an integer as
 * kotlinx-serialization reads one (`"400"`, `" 400"`, `"0400"`, `"4e2"`), a text written as a JSON
 * number (`"399.9"`), a weight name. Any other text throws: `"400."`, `"400f"`, `"0x190"`, and
 * `"+400"` and digits that are not ASCII, which Kotlin's `toIntOrNull` read as 400. Throws
 * [SduiDecodeException] on out-of-range or unrecognized weight values.
 */
public fun decodeFontWeight(element: JsonElement?): FontWeight? {
    if (element == null) return null
    return when (element) {
        is JsonPrimitive -> {
            // Truncated from the 32-bit float, as decodeTextStyleSpec does: 399.99999999 is 400 on
            // every target (#1067).
            val num =
                element.intOrNull
                    ?: element
                        .decimalOrNull()
                        ?.toFloat()
                        ?.let { Float.fromBits(it.toRawBits()) }
                        ?.toInt()
            if (num != null) {
                if (num in 100..900) FontWeight(num)
                else
                    throw SduiDecodeException("fontWeight", "fontWeight must be 100..900, got $num")
            } else {
                when (element.content.lowercase()) {
                    "thin",
                    "w100" -> FontWeight.W100
                    "extralight",
                    "w200" -> FontWeight.W200
                    "light",
                    "w300" -> FontWeight.W300
                    "normal",
                    "regular",
                    "w400" -> FontWeight.W400
                    "medium",
                    "w500" -> FontWeight.W500
                    "semibold",
                    "w600" -> FontWeight.W600
                    "bold",
                    "w700" -> FontWeight.W700
                    "extrabold",
                    "w800" -> FontWeight.W800
                    "black",
                    "w900" -> FontWeight.W900
                    else ->
                        throw SduiDecodeException(
                            "fontWeight",
                            "unknown font weight '${element.content}'",
                        )
                }
            }
        }
        else -> throw SduiDecodeException("fontWeight", "expected integer or weight string")
    }
}

/**
 * Decodes font weight at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
public fun decodeFontWeight(node: ComponentNode, prop: String): FontWeight? =
    node[prop]?.let { decodeFontWeight(it) }
