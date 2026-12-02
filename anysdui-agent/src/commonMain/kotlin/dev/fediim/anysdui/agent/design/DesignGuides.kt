package dev.fediim.anysdui.agent.design

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.AnysduiPlatform

/**
 * One set of design guide texts: a core text for every platform and, optionally, one overlay per
 * platform.
 *
 * [Invariant] Each text is at most `limits.maxDesignGuideChars` characters; the set is built only
 * when that holds, and the texts are copied. A text may start with a `---` front-matter block; it
 * is dropped when the text is written into a prompt.
 *
 * @throws IllegalArgumentException naming `core` or the platform's wire value, when a text is
 *   longer than `maxDesignGuideChars`; the text is not echoed.
 */
class DesignGuideSet(
    val core: String,
    overlays: Map<AnysduiPlatform, String> = emptyMap(),
    limits: AgentLimits = AgentLimits(),
) {
    val overlays: Map<AnysduiPlatform, String> = overlays.toMap()

    init {
        val cap = limits.maxDesignGuideChars
        require(core.length <= cap) {
            "Design guide core is longer than maxDesignGuideChars ($cap)."
        }
        for ((platform, text) in this.overlays) {
            require(text.length <= cap) {
                "Design guide ${platform.wireValue} is longer than maxDesignGuideChars ($cap)."
            }
        }
    }
}

/** How a custom set and the built-in set combine in a prompt. */
enum class DesignGuideCombine {
    /** The custom set is used when there is one, else the built-in set. */
    REPLACE,
    /** The built-in text comes first, then the custom text; the prompt says later rules win. */
    LAYER,
}

/**
 * The design guides a prompt generator may write, chosen by the platform it is given.
 *
 * [Invariant] For a null platform nothing is written. For a platform, each set used contributes its
 * core text and then its overlay for that platform, when it has one; a platform without an overlay
 * gets the core only. [Recipe] `DesignGuides(builtIn = builtInDesignGuides())`
 *
 * @throws IllegalArgumentException when neither [builtIn] nor [custom] is given.
 */
class DesignGuides(
    val builtIn: DesignGuideSet? = null,
    val custom: DesignGuideSet? = null,
    val combine: DesignGuideCombine = DesignGuideCombine.REPLACE,
) {
    init {
        require(builtIn != null || custom != null) {
            "DesignGuides needs a built-in or custom set."
        }
    }
}

/**
 * The design-guide text a prompt writes for [platform]: a leading blank line, `Design guides:`,
 * then each text without its front matter and trimmed, separated by blank lines, ending in one
 * newline. Empty for a null platform.
 *
 * [Invariant] The sets used are the custom set, else the built-in set, under REPLACE, and the
 * built-in then the custom set under LAYER; each gives its core and then its overlay for
 * [platform], when it has one. With two sets a line says that where two rules conflict the later
 * one wins.
 */
fun DesignGuides.section(platform: AnysduiPlatform?): String {
    if (platform == null) return ""
    val sets =
        when (combine) {
            DesignGuideCombine.REPLACE -> listOfNotNull(custom ?: builtIn)
            DesignGuideCombine.LAYER -> listOfNotNull(builtIn, custom)
        }
    val texts =
        sets
            .flatMap { listOfNotNull(it.core, it.overlays[platform]) }
            .map { withoutFrontMatter(it).trim() }
    val rule = if (sets.size > 1) "Where two rules conflict, the later one wins.\n" else ""
    return "\nDesign guides:\n" + rule + texts.joinToString("\n\n") + "\n"
}

/**
 * [text] without a leading front-matter block: when it starts with a `---` line and a later `---`
 * line ends in a newline, everything up to and including that line is removed; otherwise [text] as
 * it is.
 */
fun withoutFrontMatter(text: String): String {
    if (!text.startsWith("---\n")) return text
    val end = text.indexOf("\n---\n", 3)
    return if (end < 0) text else text.substring(end + 5)
}
