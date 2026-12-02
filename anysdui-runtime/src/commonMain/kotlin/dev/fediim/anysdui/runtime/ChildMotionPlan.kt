package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.MotionPreset

// The pure part of enter and exit for children (RFC-0006 §6.5, MD-5): which entries a child list
// shows and how a preset looks at a point of its progress. Nothing here composes; the list is in
// ChildMotion.kt.

/**
 * One placement of a static child id in its list: the [occurrence]th time [id] is listed.
 *
 * [Invariant] Equal for the same id at the same repeat, so a list that repeats an id keeps one key
 * per placement and a key never stands for two.
 */
internal data class ChildKey(val id: String, val occurrence: Int)

/** The keys of [ids] in order: the repeats of an id count up from 0. */
internal fun childKeys(ids: List<String>): List<ChildKey> {
    val seen = HashMap<String, Int>()
    return ids.map { id ->
        val occurrence = seen.getOrElse(id) { 0 }
        seen[id] = occurrence + 1
        ChildKey(id, occurrence)
    }
}

/**
 * The keys a list shows: the [live] ones in order, with each key of [leaving] that is in [previous]
 * and not live kept at the place it had there.
 *
 * [Invariant] Linear in the sizes of [previous] and [live]: hash sets, no search. A key that is
 * both live and leaving is live. [previous] is the list as it was last shown, leaving keys
 * included. [visit] is called once per key looked at, so a test can count the work.
 */
internal fun displayOrder(
    previous: List<ChildKey>,
    live: List<ChildKey>,
    leaving: Set<ChildKey>,
    visit: () -> Unit = {},
): List<ChildKey> {
    val liveSet = live.toHashSet()
    val shown = HashSet<ChildKey>()
    val out = ArrayList<ChildKey>(live.size + leaving.size)
    var next = 0
    for (key in previous) {
        visit()
        if (key in liveSet) {
            if (key in shown) continue
            // Live keys up to this one, so a key that entered before it is placed before it.
            while (next < live.size) {
                val liveKey = live[next++]
                visit()
                if (shown.add(liveKey)) out.add(liveKey)
                if (liveKey == key) break
            }
        } else if (key in leaving && shown.add(key)) {
            out.add(key)
        }
    }
    while (next < live.size) {
        val liveKey = live[next++]
        visit()
        if (shown.add(liveKey)) out.add(liveKey)
    }
    return out
}

/**
 * How a child looks at one point of its enter or exit.
 *
 * [Invariant] Built only by [presetFrame]: [alpha] is in 0..1, [scale] in the scale preset's bound
 * (0.5..1) and 1 without one, [offsetFraction] in 0..the slide's distance (a fraction of the
 * child's size, towards the slide's direction), [sizeFraction] in 0..1 (the fraction of its
 * main-axis size an expand or shrink shows).
 */
internal class PresetFrame(
    val alpha: Float,
    val scale: Float,
    val offsetFraction: Float,
    val sizeFraction: Float,
)

/**
 * The frame [presets] draw when the child is [visible] of the way in: 0 is fully out, 1 is fully
 * shown, so an enter runs 0..1 and an exit runs 1..0.
 *
 * [Invariant] [visible] outside 0..1, or not a number (taken as 1), is clamped, and each preset
 * value is clamped to its bound, so no field leaves its range. `Expand` and `Shrink` are the same
 * size preset in an enter and an exit. Of several slides the first decides. Never throws.
 */
internal fun presetFrame(presets: List<MotionPreset>, visible: Float): PresetFrame {
    val v = if (visible.isNaN()) 1f else visible.coerceIn(0f, 1f)
    var alpha = 1f
    var scale = 1f
    var offset = 0f
    var size = 1f
    var slid = false
    for (preset in presets) {
        when (preset) {
            MotionPreset.Fade -> alpha = v
            MotionPreset.Expand,
            MotionPreset.Shrink -> size = v
            is MotionPreset.Slide ->
                if (!slid) {
                    slid = true
                    offset = nanOr(preset.distance, 0.5f).coerceIn(0f, 1f) * (1f - v)
                }
            is MotionPreset.Scale -> {
                val from = nanOr(preset.value, 0.5f).coerceIn(0.5f, 1f)
                scale = from + (1f - from) * v
            }
        }
    }
    return PresetFrame(alpha, scale, offset, size)
}

private fun nanOr(value: Float, fallback: Float): Float = if (value.isNaN()) fallback else value
