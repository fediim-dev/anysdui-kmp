package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.SduiState
import dev.fediim.anysdui.validation.validation.THEME_STATE_NAMES
import dev.fediim.anysdui.validation.validation.childPath
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Decoding and encoding of ThemeSpec.motion (RFC-0006 §6.7 decode bounds). Wire shapes: §6.1 token
// entries, §6.2 transitions, §6.5 enter and exit (flat `duration`/`easing`/`spring` next to
// `presets`).

private val MOTION_NAME = Regex("^[a-zA-Z0-9_-]{1,64}$")

/** Counts what a decode changed and where the first change was, never the values. */
private class MotionDecodeLog {
    var count = 0
        private set

    var first: String? = null
        private set

    fun note(path: String) {
        if (count++ == 0) first = path
    }
}

/**
 * Decodes the `motion` section of a theme, clamping every value to its MD-7 bound.
 *
 * [Invariant] Never throws; null for an absent or non-object section. [Invariant] A value that is
 * out of range is clamped, a wrong type becomes the kind default, and a bad name, an unknown state
 * or preset and entries beyond the caps are skipped. [Invariant] Unknown keys inside `motion` are
 * ignored here; validation is what drops a host-less theme's motion for them. [Invariant] One
 * [SduiDiagnostics] report per decode that changed anything, giving a count and the first path,
 * never a value.
 */
internal fun decodeThemeMotion(e: JsonElement?): ThemeMotion? {
    if (e == null || e is JsonNull) return null
    if (e !is JsonObject) {
        SduiDiagnostics.report("ThemeSpec.motion must be an object; the section is ignored")
        return null
    }
    val log = MotionDecodeLog()
    val motion =
        ThemeMotion(
            durations = decodeTokens(e["durations"], "durations", log, ::decodeDuration),
            easings = decodeTokens(e["easings"], "easings", log, ::decodeEasing),
            springs = decodeTokens(e["springs"], "springs", log, ::decodeSpring),
            defaultTransition =
                (e["defaultTransition"] as? JsonObject)?.let { decodeTransition(it) },
            components = decodeMotionComponents(e["components"], log),
        )
    log.first?.let {
        SduiDiagnostics.report(
            "ThemeSpec.motion: ${log.count} value(s) were out of range, unknown or malformed and " +
                "were clamped or dropped; the first is at '$it'"
        )
    }
    return motion
}

private fun <T> decodeTokens(
    element: JsonElement?,
    kind: String,
    log: MotionDecodeLog,
    decode: (JsonElement, String, MotionDecodeLog) -> T,
): Map<String, T> {
    if (element == null) return emptyMap()
    if (element !is JsonObject) {
        log.note(childPath("/motion", kind))
        return emptyMap()
    }
    val out = LinkedHashMap<String, T>()
    for ((name, value) in element) {
        val path = childPath(childPath("/motion", kind), name)
        if (out.size >= MAX_MOTION_TOKENS_PER_KIND || !MOTION_NAME.matches(name)) {
            log.note(path)
            continue
        }
        out[name] = decode(value, path, log)
    }
    return out
}

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.decimalOrNull()

private fun decodeDuration(
    e: JsonElement,
    path: String,
    log: MotionDecodeLog,
): MotionDurationToken {
    val o = e as? JsonObject
    if (o == null) {
        log.note(path)
        return MotionDurationToken(millis = 0)
    }
    o.text("ref")?.let {
        return MotionDurationToken(ref = it)
    }
    val d = o.number("value")
    if (d == null || d < 0.0 || d > MOTION_DURATION_MAX_MS || d % 1.0 != 0.0) log.note(path)
    return MotionDurationToken(millis = (d ?: 0.0).coerceIn(0.0, MOTION_DURATION_MAX_MS).toInt())
}

private fun decodeEasing(e: JsonElement, path: String, log: MotionDecodeLog): MotionEasingToken {
    val o = e as? JsonObject
    if (o == null) {
        log.note(path)
        return MotionEasingToken(cubic = LINEAR_CUBIC)
    }
    o.text("ref")?.let {
        return MotionEasingToken(ref = it)
    }
    val numbers = (o["cubic"] as? JsonArray)?.map { (it as? JsonPrimitive)?.decimalOrNull() }
    if (numbers == null || numbers.size != 4 || numbers.any { it == null }) {
        log.note(path)
        return MotionEasingToken(cubic = LINEAR_CUBIC)
    }
    val raw = numbers.map { it!!.toFloat() }
    val clamped = clampCubic(raw)
    if (clamped != raw) log.note(path)
    return MotionEasingToken(cubic = clamped)
}

private fun decodeSpring(e: JsonElement, path: String, log: MotionDecodeLog): MotionSpringToken {
    val o = e as? JsonObject
    if (o == null) {
        log.note(path)
        return MotionSpringToken(DEFAULT_SPRING_DAMPING, DEFAULT_SPRING_STIFFNESS)
    }
    o.text("ref")?.let {
        return MotionSpringToken(ref = it)
    }
    val damping = o.number("dampingRatio")?.toFloat()
    val stiffness = o.number("stiffness")?.toFloat()
    val dampingOk = clampSpringDamping(damping)
    val stiffnessOk = clampSpringStiffness(stiffness)
    if (damping != dampingOk || stiffness != stiffnessOk) log.note(path)
    return MotionSpringToken(dampingOk, stiffnessOk)
}

private fun decodeTransition(o: JsonObject): MotionTransition =
    MotionTransition(
        duration = o.text("duration"),
        easing = o.text("easing"),
        spring = o.text("spring"),
    )

private fun decodeMotionComponents(
    element: JsonElement?,
    log: MotionDecodeLog,
): Map<String, MotionComponentSpec> {
    if (element == null) return emptyMap()
    if (element !is JsonObject) {
        log.note("/motion/components")
        return emptyMap()
    }
    val out = LinkedHashMap<String, MotionComponentSpec>()
    for ((name, value) in element) {
        val path = childPath("/motion/components", name)
        if (
            out.size >= MAX_MOTION_COMPONENTS || !MOTION_NAME.matches(name) || value !is JsonObject
        ) {
            log.note(path)
            continue
        }
        val states = LinkedHashMap<SduiState, MotionTransition>()
        val statesObj = value["states"]
        if (statesObj != null && statesObj !is JsonObject) log.note("$path/states")
        (statesObj as? JsonObject)?.forEach { (stateName, spec) ->
            val state =
                if (stateName in THEME_STATE_NAMES) SduiState.fromWireName(stateName) else null
            if (state == null || spec !is JsonObject)
                log.note(childPath(childPath(path, "states"), stateName))
            else states[state] = decodeTransition(spec)
        }
        out[name] =
            MotionComponentSpec(
                transition = (value["transition"] as? JsonObject)?.let { decodeTransition(it) },
                states = states,
                enter = decodeEnterExit(value["enter"], true, "$path/enter", log),
                exit = decodeEnterExit(value["exit"], false, "$path/exit", log),
            )
    }
    return out
}

private fun decodeEnterExit(
    element: JsonElement?,
    enter: Boolean,
    path: String,
    log: MotionDecodeLog,
): MotionEnterExit? {
    if (element == null) return null
    val o = element as? JsonObject
    val presets = ArrayList<MotionPreset>()
    (o?.get("presets") as? JsonArray)?.forEach { raw ->
        val preset = decodePreset(raw, enter, "$path/presets", log)
        if (
            preset == null ||
                presets.any { it::class == preset::class } ||
                presets.size >= MAX_MOTION_PRESETS
        ) {
            log.note("$path/presets")
        } else {
            presets += preset
        }
    }
    if (o == null || presets.isEmpty()) {
        log.note(path)
        return null
    }
    return MotionEnterExit(presets, decodeTransition(o))
}

private fun decodePreset(
    element: JsonElement,
    enter: Boolean,
    path: String,
    log: MotionDecodeLog,
): MotionPreset? {
    val o = element as? JsonObject
    val type =
        if (o != null) o.text("type")
        else (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    return when (type) {
        "fade" -> MotionPreset.Fade
        "expand" -> MotionPreset.Expand.takeIf { enter }
        "shrink" -> MotionPreset.Shrink.takeIf { !enter }
        "slide" -> {
            val direction = SlideDirection.fromWireName(o?.text("direction")) ?: return null
            val rawDistance = o?.number("distance")?.toFloat() ?: 0.5f
            val distance = rawDistance.coerceIn(0f, 1f)
            if (distance != rawDistance) log.note(path)
            MotionPreset.Slide(direction, distance)
        }
        "scale" -> {
            val rawValue = o?.number(if (enter) "from" else "to")?.toFloat() ?: 0.5f
            val value = rawValue.coerceIn(0.5f, 1f)
            if (value != rawValue) log.note(path)
            MotionPreset.Scale(value)
        }
        else -> null
    }
}

/**
 * Encodes [m] as the `motion` section.
 *
 * [Invariant] Round-trips through [decodeThemeMotion] for any value that decode produced.
 * [Invariant] Omits empty maps and unset transitions.
 */
internal fun encodeThemeMotion(m: ThemeMotion): JsonObject = buildJsonObject {
    if (m.durations.isNotEmpty()) {
        put(
            "durations",
            buildJsonObject {
                m.durations.forEach { (k, v) ->
                    put(
                        k,
                        buildJsonObject {
                            if (v.ref != null) put("ref", v.ref)
                            else v.millis?.let { put("value", it) }
                        },
                    )
                }
            },
        )
    }
    if (m.easings.isNotEmpty()) {
        put(
            "easings",
            buildJsonObject {
                m.easings.forEach { (k, v) ->
                    put(
                        k,
                        buildJsonObject {
                            if (v.ref != null) put("ref", v.ref)
                            else
                                v.cubic?.let { c ->
                                    put("cubic", JsonArray(c.map { JsonPrimitive(it) }))
                                }
                        },
                    )
                }
            },
        )
    }
    if (m.springs.isNotEmpty()) {
        put(
            "springs",
            buildJsonObject {
                m.springs.forEach { (k, v) ->
                    put(
                        k,
                        buildJsonObject {
                            if (v.ref != null) {
                                put("ref", v.ref)
                            } else {
                                v.dampingRatio?.let { put("dampingRatio", it) }
                                v.stiffness?.let { put("stiffness", it) }
                            }
                        },
                    )
                }
            },
        )
    }
    m.defaultTransition?.let { put("defaultTransition", encodeTransition(it)) }
    if (m.components.isNotEmpty()) {
        put(
            "components",
            buildJsonObject {
                m.components.forEach { (k, v) ->
                    put(
                        k,
                        buildJsonObject {
                            v.transition?.let { put("transition", encodeTransition(it)) }
                            if (v.states.isNotEmpty()) {
                                put(
                                    "states",
                                    buildJsonObject {
                                        v.states.forEach { (s, t) ->
                                            put(s.wireName, encodeTransition(t))
                                        }
                                    },
                                )
                            }
                            v.enter?.let { put("enter", encodeEnterExit(it, true)) }
                            v.exit?.let { put("exit", encodeEnterExit(it, false)) }
                        },
                    )
                }
            },
        )
    }
}

private fun encodeTransition(t: MotionTransition): JsonObject = buildJsonObject {
    t.duration?.let { put("duration", it) }
    t.easing?.let { put("easing", it) }
    t.spring?.let { put("spring", it) }
}

private fun encodeEnterExit(x: MotionEnterExit, enter: Boolean): JsonObject = buildJsonObject {
    put(
        "presets",
        JsonArray(
            x.presets.map { p ->
                when (p) {
                    MotionPreset.Fade -> JsonPrimitive("fade")
                    MotionPreset.Expand -> JsonPrimitive("expand")
                    MotionPreset.Shrink -> JsonPrimitive("shrink")
                    is MotionPreset.Slide ->
                        buildJsonObject {
                            put("type", "slide")
                            put("direction", p.direction.wireName)
                            put("distance", p.distance)
                        }
                    is MotionPreset.Scale ->
                        buildJsonObject {
                            put("type", "scale")
                            put(if (enter) "from" else "to", p.value)
                        }
                }
            }
        ),
    )
    x.transition.duration?.let { put("duration", it) }
    x.transition.easing?.let { put("easing", it) }
    x.transition.spring?.let { put("spring", it) }
}
