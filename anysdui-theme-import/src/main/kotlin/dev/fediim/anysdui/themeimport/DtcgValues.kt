package dev.fediim.anysdui.themeimport

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * A converted value, or the [reason] it could not be converted. [warning] is set when it converted
 * from a legacy form or was clamped.
 */
internal data class Converted<out T>(
    val value: T?,
    val reason: String? = null,
    val warning: String? = null,
) {
    companion object {
        fun <T> ok(value: T, warning: String? = null) = Converted(value, warning = warning)

        fun <T> fail(reason: String) = Converted<T>(null, reason = reason)
    }
}

/**
 * Converts DTCG 2025.10 values, and the colour strings AGenUI uses, into `ThemeSpec` units.
 *
 * [Invariant] Colours come out as `ThemeSpec` hex: `#RRGGBB` when opaque, else `#AARRGGBB` (alpha
 * first, as `parseHexColorOrNull` reads 8 digits). Dimensions come out in dp/sp: px 1:1, 1rem = 16.
 * Durations come out in whole ms.
 */
internal object DtcgValues {
    const val REM_IN_PX = 16f
    private const val MAX_DURATION_MS = 1000

    /**
     * Generic families the ThemeSpec validator allows in `fontFamilies`, compared
     * case-insensitively.
     */
    val GENERIC_FAMILIES =
        setOf("sansserif", "sans-serif", "sans", "serif", "monospace", "mono", "cursive", "default")

    /** DTCG 2025.10 named font weights. */
    private val NAMED_WEIGHTS =
        mapOf(
            "thin" to 100,
            "hairline" to 100,
            "extra-light" to 200,
            "ultra-light" to 200,
            "light" to 300,
            "normal" to 400,
            "regular" to 400,
            "book" to 400,
            "medium" to 500,
            "semi-bold" to 600,
            "demi-bold" to 600,
            "bold" to 700,
            "extra-bold" to 800,
            "ultra-bold" to 800,
            "black" to 900,
            "heavy" to 900,
            "extra-black" to 950,
            "ultra-black" to 950,
        )

    /**
     * A DTCG `color` value: `{colorSpace, components, alpha?, hex?}`, using `hex` when present,
     * else `srgb` components (`"none"` counts as 0). Legacy strings `#RGB`, `#RGBA`, `#RRGGBB` and
     * `#RRGGBBAA` convert with a warning.
     */
    fun color(value: JsonElement?): Converted<String> {
        if (value is JsonPrimitive && value.isString) {
            val hex =
                cssHexToThemeHex(value.content)
                    ?: return Converted.fail(
                        "color '${value.content}' is neither a 2025.10 color object nor a hex string"
                    )
            return Converted.ok(
                hex,
                warning = "legacy string color '${value.content}' (2025.10 uses a color object)",
            )
        }
        if (value !is JsonObject) return Converted.fail("color value must be an object")
        val alpha = (value["alpha"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
        if (!alpha.isFinite() || alpha < 0.0 || alpha > 1.0)
            return Converted.fail("color alpha must be within 0..1")
        val hex = (value["hex"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (hex != null) {
            val rgb =
                cssHexToThemeHex(hex)?.takeIf { hex.length == 7 }
                    ?: return Converted.fail("color hex '$hex' must be #RRGGBB")
            return Converted.ok(withAlpha(rgb.removePrefix("#"), alpha))
        }
        val space = (value["colorSpace"] as? JsonPrimitive)?.content
        if (space != "srgb")
            return Converted.fail("colorSpace '$space' without hex is not converted (only srgb)")
        val components =
            (value["components"] as? JsonArray)?.takeIf { it.size == 3 }
                ?: return Converted.fail("srgb color needs three components")
        val channels = components.map { c ->
            val p = c as? JsonPrimitive
            when {
                p != null && p.isString && p.content == "none" -> 0.0
                else ->
                    p?.doubleOrNull?.takeIf { it.isFinite() && it in 0.0..1.0 }
                        ?: return Converted.fail(
                            "srgb components must be numbers within 0..1 or \"none\""
                        )
            }
        }
        val rgb = channels.joinToString("") { byteHex((it * 255).roundToInt()) }
        return Converted.ok(withAlpha(rgb, alpha))
    }

    /**
     * A CSS-order hex colour (`#RGB`, `#RGBA`, `#RRGGBB`, `#RRGGBBAA`: alpha last) as ThemeSpec
     * hex, or null when [css] is not one of those forms.
     */
    fun cssHexToThemeHex(css: String): String? {
        if (!css.startsWith("#")) return null
        val digits = css.substring(1)
        if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val expanded =
            when (digits.length) {
                3,
                4 -> digits.map { "$it$it" }.joinToString("")
                6,
                8 -> digits
                else -> return null
            }.uppercase()
        if (expanded.length == 6) return "#$expanded"
        val rgb = expanded.substring(0, 6)
        val alpha = expanded.substring(6, 8)
        return if (alpha == "FF") "#$rgb" else "#$alpha$rgb"
    }

    /**
     * A DTCG `dimension` value `{value, unit: px|rem}` in dp/sp, finite after conversion. Legacy
     * strings (`"16px"`, `"1rem"`, `"0"`) convert with a warning.
     */
    fun dimension(value: JsonElement?): Converted<Float> {
        if (value is JsonPrimitive && value.isString) {
            val match =
                Regex("^(-?[0-9]*\\.?[0-9]+)(px|rem)?$").matchEntire(value.content.trim())
                    ?: return Converted.fail(
                        "dimension '${value.content}' is neither a 2025.10 dimension object nor a px/rem string"
                    )
            val number = match.groupValues[1].toFloat()
            val unit = match.groupValues[2]
            if (unit.isEmpty() && number != 0f)
                return Converted.fail("dimension '${value.content}' has no unit")
            val converted =
                finiteOrNull(if (unit == "rem") number * REM_IN_PX else number)
                    ?: return Converted.fail("dimension '${value.content}' is out of range")
            return Converted.ok(
                converted,
                warning = "legacy string dimension '${value.content}' (2025.10 uses {value, unit})",
            )
        }
        if (value !is JsonObject)
            return Converted.fail("dimension value must be an object {value, unit}")
        val number =
            (value["value"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
                ?: return Converted.fail("dimension value must be a finite number")
        val converted =
            when ((value["unit"] as? JsonPrimitive)?.content) {
                "px" -> number.toFloat()
                "rem" -> number.toFloat() * REM_IN_PX
                else -> return Converted.fail("dimension unit must be px or rem")
            }
        return finiteOrNull(converted)?.let { Converted.ok(it) }
            ?: Converted.fail("dimension $number is out of range")
    }

    /**
     * A DTCG `fontWeight` (number or named alias), rounded and clamped to the validator's 100..900
     * with a warning.
     */
    fun fontWeight(value: JsonElement?): Converted<Int> {
        val primitive =
            value as? JsonPrimitive
                ?: return Converted.fail("fontWeight must be a number or a named weight")
        val raw =
            if (primitive.isString) {
                NAMED_WEIGHTS[primitive.content]
                    ?: return Converted.fail("unknown named fontWeight '${primitive.content}'")
            } else {
                primitive.doubleOrNull?.takeIf { it.isFinite() }?.roundToInt()
                    ?: return Converted.fail("fontWeight must be a finite number")
            }
        val clamped = raw.coerceIn(100, 900)
        return if (clamped != raw) {
            Converted.ok(
                clamped,
                warning = "fontWeight $raw clamped to $clamped (ThemeSpec allows 100..900)",
            )
        } else {
            Converted.ok(raw)
        }
    }

    /**
     * A DTCG `fontFamily` (string or array): the first entry that is a generic family the validator
     * allows, or a failure.
     */
    fun genericFamily(value: JsonElement?): Converted<String> {
        val names =
            when (value) {
                is JsonPrimitive -> listOfNotNull(value.takeIf { it.isString }?.content)
                is JsonArray ->
                    value.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                else -> emptyList()
            }
        if (names.isEmpty())
            return Converted.fail("fontFamily must be a string or an array of strings")
        val generic =
            names.firstOrNull { it.lowercase() in GENERIC_FAMILIES }
                ?: return Converted.fail(
                    "named family ${names.joinToString { "'$it'" }} has no generic fallback " +
                        "(ThemeSpec allows only ${GENERIC_FAMILIES.joinToString()})"
                )
        return Converted.ok(generic)
    }

    /**
     * A DTCG `duration` value `{value, unit: "ms"|"s"}` in whole ms, rounded and clamped to the
     * validator's 0..1000 with a warning when either changes it. Legacy strings (`"200ms"`,
     * `"0.2s"`) convert with a warning. The number is read as a decimal, so `{0.123, s}` is
     * exactly 123.
     */
    fun duration(value: JsonElement?): Converted<Int> {
        val warnings = mutableListOf<String>()
        val amount: BigDecimal
        val unit: String
        if (value is JsonPrimitive && value.isString) {
            val match =
                Regex("^(-?[0-9]*\\.?[0-9]+)(ms|s)$").matchEntire(value.content.trim())
                    ?: return Converted.fail(
                        "duration '${value.content}' is neither a 2025.10 duration object nor a ms/s string"
                    )
            amount = match.groupValues[1].toBigDecimal()
            unit = match.groupValues[2]
            warnings += "legacy string duration '${value.content}' (2025.10 uses {value, unit})"
        } else {
            if (value !is JsonObject)
                return Converted.fail("duration value must be an object {value, unit}")
            val number = value["value"] as? JsonPrimitive
            amount =
                number?.takeIf { !it.isString }?.content?.toBigDecimalOrNull()
                    ?: return Converted.fail("duration value must be a number")
            unit =
                (value["unit"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return Converted.fail("duration unit must be ms or s")
            if (unit != "ms" && unit != "s") return Converted.fail("duration unit must be ms or s")
        }
        val millis = if (unit == "s") amount.multiply(BigDecimal(1000)) else amount
        // Clamp before rounding: setScale on 1e999999999 would build every digit.
        val clamped = millis.max(BigDecimal.ZERO).min(BigDecimal(MAX_DURATION_MS))
        if (clamped.compareTo(millis) != 0) {
            warnings +=
                "duration $millis ms clamped to ${clamped.toInt()} (RFC-0006 allows 0..$MAX_DURATION_MS)"
        }
        // Below 0.5 the result is 0; skipping setScale keeps 1e-999999999 cheap.
        val rounded =
            if (clamped < BigDecimal("0.5")) BigDecimal.ZERO
            else clamped.setScale(0, RoundingMode.HALF_UP)
        if (rounded.compareTo(clamped) != 0) warnings += "duration $clamped ms rounded to $rounded"
        return Converted.ok(
            rounded.toInt(),
            warning = warnings.joinToString("; ").ifEmpty { null },
        )
    }

    /**
     * A DTCG `cubicBezier` value: exactly four finite JSON numbers `[x1, y1, x2, y2]` (never
     * strings), x clamped to 0..1 and y to -0.5..1.5 with a warning.
     */
    fun cubicBezier(value: JsonElement?): Converted<List<Float>> {
        val entries =
            (value as? JsonArray)?.takeIf { it.size == 4 }
                ?: return Converted.fail("cubicBezier must be an array of exactly 4 numbers")
        val raw = entries.map { entry ->
            (entry as? JsonPrimitive)
                ?.takeIf { !it.isString }
                ?.doubleOrNull
                ?.let { finiteOrNull(it.toFloat()) }
                ?: return Converted.fail(
                    "cubicBezier entries must be finite numbers within Float range"
                )
        }
        val clamped = raw.mapIndexed { i, n ->
            if (i % 2 == 0) n.coerceIn(0f, 1f) else n.coerceIn(-0.5f, 1.5f)
        }
        return Converted.ok(
            clamped,
            warning =
                if (clamped == raw) null
                else
                    "cubicBezier $raw clamped to $clamped (RFC-0006 allows x 0..1 and y -0.5..1.5)",
        )
    }

    /** A JSON number (never a string), finite. */
    fun number(value: JsonElement?): Converted<Float> {
        val number =
            (value as? JsonPrimitive)
                ?.takeIf { !it.isString }
                ?.doubleOrNull
                ?.let { finiteOrNull(it.toFloat()) }
                ?: return Converted.fail("value must be a finite number within Float range")
        return Converted.ok(number)
    }

    /**
     * [value] when finite; a finite Double beyond Float range becomes Infinity after `toFloat()`,
     * so check after converting.
     */
    fun finiteOrNull(value: Float): Float? = value.takeIf { it.isFinite() }

    private fun withAlpha(rgb: String, alpha: Double): String {
        val a = (alpha * 255).roundToInt()
        return if (a == 255) "#${rgb.uppercase()}" else "#${byteHex(a)}${rgb.uppercase()}"
    }

    private fun byteHex(value: Int): String =
        value.coerceIn(0, 255).toString(16).padStart(2, '0').uppercase()
}
