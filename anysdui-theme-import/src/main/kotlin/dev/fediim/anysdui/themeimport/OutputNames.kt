package dev.fediim.anysdui.themeimport

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A token dictionary of [dev.fediim.anysdui.validation.ThemeSpec], named by its JSON key.
 *
 * [DURATIONS], [EASINGS] and [TRANSITIONS] live under `motion`; a `transitions` name is a component
 * type or `default`.
 */
internal enum class ThemeSection(val key: String) {
    COLORS("colors"),
    TYPOGRAPHY("typography"),
    FONT_FAMILIES("fontFamilies"),
    SHAPES("shapes"),
    SPACING("spacing"),
    ELEVATION("elevation"),
    DURATIONS("durations"),
    EASINGS("easings"),
    TRANSITIONS("transitions");

    companion object {
        /** The section whose JSON key is [key], or null. */
        fun fromKey(key: String): ThemeSection? = entries.firstOrNull { it.key == key }
    }
}

/** Where a mapping file sends one source token: a [section] and a token [name] in it. */
internal data class MappingTarget(val section: ThemeSection, val name: String)

/**
 * The validator's token-name contract (`validateTokenName`): `^[a-zA-Z0-9_-]+$`, 1..64 characters.
 */
internal object OutputNames {
    const val MAX_LENGTH = 64
    private val NAME_REGEX = Regex("^[a-zA-Z0-9_-]+$")

    fun isValid(name: String): Boolean = name.length in 1..MAX_LENGTH && NAME_REGEX.matches(name)

    /** Replaces every character outside `[A-Za-z0-9_-]` with `_`; length is not changed. */
    fun sanitize(raw: String): String =
        raw.map { c ->
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-') c
                else '_'
            }
            .joinToString("")

    /** Default name for a dotted DTCG path: segments joined with `-`, then [sanitize]d. */
    fun fromDtcgPath(path: String): String = sanitize(path.replace('.', '-'))
}

/**
 * Hands out output names per [ThemeSection] and refuses a second claim on the same name.
 *
 * [Invariant] The first claimant keeps a name. Importers claim in source-document order, which
 * kotlinx `JsonObject` preserves, so which token wins a collision is deterministic.
 */
internal class NameRegistry(private val report: ImportReport) {
    private val owners = mutableMapOf<Pair<ThemeSection, String>, String>()

    /**
     * Claims [name] in [section] for [sourcePath]; on a collision reports an error naming both
     * sources and returns false.
     */
    fun claim(section: ThemeSection, name: String, sourcePath: String): Boolean {
        val key = section to name
        val owner = owners[key]
        if (owner != null) {
            report.errors +=
                "$sourcePath: output name '${section.key}.$name' is already taken by '$owner'; rename one with --mapping"
            return false
        }
        owners[key] = sourcePath
        return true
    }
}

/**
 * A parsed `--mapping` file: `{"<source path or name>": "<section>.<name>"}`.
 *
 * [Invariant] Every target satisfies [OutputNames.isValid]; invalid entries are reported as errors
 * at parse time and dropped.
 */
internal class TokenMapping private constructor(private val targets: Map<String, MappingTarget>) {
    private val used = mutableSetOf<String>()

    /** The target for [source], or null when the file does not map it. Marks the entry as used. */
    fun targetFor(source: String): MappingTarget? = targets[source]?.also { used += source }

    /** Mapping keys that matched no source token; a stale mapping file shows up here. */
    fun unusedKeys(): List<String> = targets.keys.filter { it !in used }

    companion object {
        val EMPTY = TokenMapping(emptyMap())

        /**
         * Parses [element]; a null element is an empty mapping. Malformed entries become errors in
         * [report].
         */
        fun parse(element: JsonElement?, report: ImportReport): TokenMapping {
            if (element == null) return EMPTY
            if (element !is JsonObject) {
                report.errors +=
                    "mapping: must be a JSON object of \"<source>\": \"<section>.<name>\""
                return EMPTY
            }
            val targets = LinkedHashMap<String, MappingTarget>()
            for ((source, value) in element) {
                val raw = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                val dot = raw?.indexOf('.') ?: -1
                val section =
                    if (raw != null && dot > 0) ThemeSection.fromKey(raw.substring(0, dot))
                    else null
                val name = if (raw != null && dot > 0) raw.substring(dot + 1) else ""
                when {
                    raw == null ->
                        report.errors +=
                            "mapping: '$source' must map to a string \"<section>.<name>\""
                    section == null ->
                        report.errors +=
                            "mapping: '$source' -> '$raw' has no known section (${ThemeSection.entries.joinToString { it.key }})"
                    !OutputNames.isValid(name) ->
                        report.errors +=
                            "mapping: '$source' -> '$raw': name must match [A-Za-z0-9_-] and be 1..${OutputNames.MAX_LENGTH} chars"
                    else -> targets[source] = MappingTarget(section, name)
                }
            }
            return TokenMapping(targets)
        }
    }
}
