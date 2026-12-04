package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.MAX_MOTION_COMPONENTS
import dev.fediim.anysdui.validation.MAX_MOTION_PRESETS
import dev.fediim.anysdui.validation.MAX_MOTION_TOKENS_PER_KIND
import dev.fediim.anysdui.validation.SlideDirection
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// ThemeSpec.motion validation (RFC-0006 §6.1, §6.2, §6.5, §6.7). It has its own error cap and
// summary, at `$basePath/motion`, so a motion flood never hides the theme's other errors and the
// caller can drop `motion` alone.

private val NAME_RULE = Regex("^[a-zA-Z0-9_-]+$")
private val COMPONENT_KEYS = setOf("transition", "states", "enter", "exit")
private val TRANSITION_KEYS = setOf("duration", "easing", "spring")
private val PRESET_NAMES = setOf("fade", "expand", "shrink", "slide", "scale")

/**
 * Errors of the `motion` section of [themeObj], paths prefixed with `$basePath/motion`.
 *
 * [Invariant] Never throws; empty when `motion` is absent or `null`. [Invariant] At most 100 errors
 * plus one at `$basePath/motion` that counts the rest, independent of the theme's other errors.
 * [Invariant] Unknown keys anywhere inside `motion` are errors, unlike unknown top-level theme keys
 * (RFC-0006 MD-8).
 */
internal fun validateThemeMotion(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
): List<A2uiError.Validation> {
    val motion = themeObj["motion"] ?: return emptyList()
    if (motion is JsonNull) return emptyList()
    val errors = CappedThemeErrors()
    MotionValidator(errors, surfaceId).validateMotion(motion, "$basePath/motion")
    return errors.withSummary(surfaceId, "$basePath/motion")
}

private class MotionValidator(val errors: CappedThemeErrors, val surfaceId: String) {
    fun err(path: String, message: String) {
        errors.add(
            A2uiError.Validation(
                message = message,
                surfaceId = surfaceId,
                path = path,
            )
        )
    }

    /** The number [el] is written as; a quoted number is not one. */
    fun num(el: JsonElement?): Double? =
        (el as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()

    /** [key] escaped as one JSON pointer segment under [base]. */
    fun at(base: String, key: String) = childPath(base, echoedId(key)!!)

    fun validateMotion(motion: JsonElement, path: String) {
        if (motion !is JsonObject) return err(path, "motion must be an object")
        for ((key, value) in motion) {
            when (key) {
                "durations" -> validateTokens("durations", value, path, ::validateDuration)
                "easings" -> validateTokens("easings", value, path, ::validateEasing)
                "springs" -> validateTokens("springs", value, path, ::validateSpring)
                "defaultTransition" -> validateTransition(value, "$path/defaultTransition", false)
                "components" -> validateComponents(value, "$path/components")
                else -> err(at(path, key), "Unknown motion key '${echoedId(key)}'")
            }
        }
    }

    fun validateTokens(
        kind: String,
        element: JsonElement,
        motionPath: String,
        validateEntry: (JsonObject, String) -> Unit,
    ) {
        val kindPath = at(motionPath, kind)
        if (element !is JsonObject) return err(kindPath, "$kind must be an object")
        if (element.size > MAX_MOTION_TOKENS_PER_KIND) {
            err(
                kindPath,
                "$kind exceeds $MAX_MOTION_TOKENS_PER_KIND entries limit (${element.size})",
            )
        }
        val aliases = mutableMapOf<String, String>()
        for ((name, entry) in element) {
            val nameOk = validateTokenName(name, kindPath, errors, surfaceId, NAME_RULE)
            val itemPath = at(kindPath, name)
            if (entry !is JsonObject) {
                err(itemPath, "A $kind token must be an object")
                continue
            }
            val ref = entry["ref"]
            if (ref == null) {
                validateEntry(entry, itemPath)
                continue
            }
            if (entry.size > 1) err(itemPath, "A token with 'ref' must not declare values")
            if (ref !is JsonPrimitive || !ref.isString) {
                err("$itemPath/ref", "ref must be a token name")
            } else if (
                validateTokenName(ref.content, itemPath, errors, surfaceId, NAME_RULE) && nameOk
            ) {
                aliases[name] = ref.content
            }
        }
        checkAliasChains("motion $kind", aliases, kindPath, errors, surfaceId)
    }

    fun unknownKeys(entry: JsonObject, allowed: Set<String>, path: String) {
        for (key in entry.keys) {
            if (key !in allowed) err(at(path, key), "Unknown key '${echoedId(key)}'")
        }
    }

    fun requireRange(entry: JsonObject, key: String, lo: Double, hi: Double, path: String) {
        val v = entry[key]
        val n = num(v)
        when {
            v == null -> err(at(path, key), "$key is required")
            n == null -> err(at(path, key), "$key must be a number")
            n < lo || n > hi -> err(at(path, key), "$key must be between $lo and $hi")
        }
    }

    fun validateDuration(entry: JsonObject, path: String) {
        unknownKeys(entry, setOf("value", "ref"), path)
        val n = num(entry["value"])
        when {
            entry["value"] == null -> err(path, "A duration must declare 'value' or 'ref'")
            n == null || n % 1.0 != 0.0 -> err("$path/value", "value must be an integer")
            n < 0 || n > 1000 -> err("$path/value", "value must be between 0 and 1000 ms")
        }
    }

    fun validateEasing(entry: JsonObject, path: String) {
        unknownKeys(entry, setOf("cubic", "ref"), path)
        val cubic = entry["cubic"]
        if (cubic == null) return err(path, "An easing must declare 'cubic' or 'ref'")
        if (cubic !is JsonArray || cubic.size != 4) {
            return err("$path/cubic", "cubic must be an array of exactly 4 numbers")
        }
        cubic.forEachIndexed { i, el ->
            val n = num(el)
            val x = i % 2 == 0
            val lo = if (x) 0.0 else -0.5
            val hi = if (x) 1.0 else 1.5
            when {
                n == null -> err("$path/cubic/$i", "cubic entries must be numbers")
                n < lo || n > hi ->
                    err(
                        "$path/cubic/$i",
                        "cubic ${if (x) "x" else "y"} must be between $lo and $hi",
                    )
            }
        }
    }

    fun validateSpring(entry: JsonObject, path: String) {
        unknownKeys(entry, setOf("dampingRatio", "stiffness", "ref"), path)
        requireRange(entry, "dampingRatio", 0.5, 1.0, path)
        requireRange(entry, "stiffness", 200.0, 10000.0, path)
    }

    /** [flat] is an enter or exit, whose `presets` sit next to the transition keys. */
    fun validateTransition(element: JsonElement, path: String, flat: Boolean) {
        if (element !is JsonObject) return err(path, "A transition must be an object")
        unknownKeys(element, if (flat) TRANSITION_KEYS + "presets" else TRANSITION_KEYS, path)
        for (key in TRANSITION_KEYS) {
            val v = element[key] ?: continue
            if (v !is JsonPrimitive || !v.isString) {
                err(at(path, key), "$key must be a token name")
            } else {
                validateTokenName(v.content, path, errors, surfaceId, NAME_RULE)
            }
        }
        val hasSpring = element["spring"] != null
        if (element["duration"] == null && !hasSpring) {
            err(path, "A transition must declare 'duration' or 'spring'")
        }
        if (hasSpring && (element["duration"] != null || element["easing"] != null)) {
            err(path, "A transition with 'spring' must not declare 'duration' or 'easing'")
        }
    }

    fun validateComponents(element: JsonElement, path: String) {
        if (element !is JsonObject) return err(path, "components must be an object")
        if (element.size > MAX_MOTION_COMPONENTS) {
            err(path, "components exceeds $MAX_MOTION_COMPONENTS entries limit (${element.size})")
        }
        for ((name, spec) in element) {
            validateTokenName(name, path, errors, surfaceId, NAME_RULE)
            val cPath = at(path, name)
            if (spec !is JsonObject) {
                err(cPath, "A motion component must be an object")
                continue
            }
            unknownKeys(spec, COMPONENT_KEYS, cPath)
            spec["transition"]?.let { validateTransition(it, "$cPath/transition", false) }
            spec["states"]?.let { validateStates(it, "$cPath/states") }
            spec["enter"]?.let { validateEnterExit(it, true, "$cPath/enter") }
            spec["exit"]?.let { validateEnterExit(it, false, "$cPath/exit") }
        }
    }

    fun validateStates(element: JsonElement, path: String) {
        if (element !is JsonObject) return err(path, "states must be an object")
        for ((state, spec) in element) {
            if (state !in THEME_STATE_NAMES) {
                err(
                    at(path, state),
                    "Invalid state name '${echoedId(state)}'. Permitted states: ${THEME_STATE_NAMES.joinToString()}",
                )
            }
            validateTransition(spec, at(path, state), false)
        }
    }

    fun validateEnterExit(element: JsonElement, enter: Boolean, path: String) {
        validateTransition(element, path, true)
        if (element !is JsonObject) return
        val presets = element["presets"]
        if (presets !is JsonArray) return err("$path/presets", "presets must be an array")
        if (presets.isEmpty() || presets.size > MAX_MOTION_PRESETS) {
            err("$path/presets", "presets must hold 1 to $MAX_MOTION_PRESETS entries")
        }
        val seen = mutableSetOf<String>()
        presets.forEachIndexed { i, p ->
            val type = validatePreset(p, enter, "$path/presets/$i")
            if (type != null && !seen.add(type))
                err("$path/presets/$i", "Duplicate preset '${echoedId(type)}'")
        }
    }

    /** The preset's name when it is a known one, else null after reporting. */
    fun validatePreset(p: JsonElement, enter: Boolean, path: String): String? {
        val o = p as? JsonObject
        val type =
            if (o != null) (o["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            else (p as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (type == null || type !in PRESET_NAMES) {
            err(path, "A preset must be one of ${PRESET_NAMES.joinToString()}")
            return null
        }
        if (type == "expand" && !enter) err(path, "'expand' is an enter preset")
        if (type == "shrink" && enter) err(path, "'shrink' is an exit preset")
        if (o == null) {
            if (type == "slide") err(path, "'slide' needs a direction; use an object")
            return type
        }
        val scaleKey = if (enter) "from" else "to"
        unknownKeys(
            o,
            when (type) {
                "slide" -> setOf("type", "direction", "distance")
                "scale" -> setOf("type", scaleKey)
                else -> setOf("type")
            },
            path,
        )
        if (type == "slide") {
            val dir = (o["direction"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (SlideDirection.fromWireName(dir) == null) {
                err("$path/direction", "direction must be one of up, down, start, end")
            }
            if (o["distance"] != null) requireRange(o, "distance", 0.0, 1.0, path)
        }
        if (type == "scale" && o[scaleKey] != null) requireRange(o, scaleKey, 0.5, 1.0, path)
        return type
    }
}
