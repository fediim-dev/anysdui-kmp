package dev.fediim.anysdui.themeimport

/**
 * Name normalisation of RFC-0007 section 4.3, the Kotlin twin of `tools/figma-plugin/src/names.ts`;
 * both read `tools/figma-plugin/test/name-vectors.json`. [Invariant] A name is split at spaces and
 * hyphens and each part's first letter is capitalised; the catalog name is the identifier for a
 * component and `toLowerCamel(identifier)` for a property or variant option. A name is refused,
 * never repaired, for a character outside ASCII letters, digits, space, `-` and `_`; an identifier
 * that fails `^[a-zA-Z_][a-zA-Z0-9_]*$` or an empty catalog name ([Result.Rejected.reason]
 * `identifier`); or a Kotlin hard keyword (a property is checked after `toLowerCamel`).
 */
internal object FigmaNames {
    enum class Kind {
        COMPONENT,
        PROPERTY,
        VARIANT_OPTION,
    }

    sealed interface Result {
        data class Ok(val identifier: String, val catalogName: String) : Result

        /** [reason] is `character`, `identifier` or `keyword`. */
        data class Rejected(val reason: String) : Result
    }

    private val HARD_KEYWORDS =
        setOf(
            "as",
            "break",
            "class",
            "continue",
            "do",
            "else",
            "false",
            "for",
            "fun",
            "if",
            "in",
            "interface",
            "is",
            "null",
            "object",
            "package",
            "return",
            "super",
            "this",
            "throw",
            "true",
            "try",
            "typealias",
            "typeof",
            "val",
            "var",
            "when",
            "while",
        )
    private val ALLOWED_CHARACTERS = Regex("^[A-Za-z0-9 _-]*$")
    private val IDENTIFIER = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")

    fun normalise(raw: String, kind: Kind): Result {
        if (!ALLOWED_CHARACTERS.matches(raw)) return Result.Rejected("character")
        val identifier =
            raw.split(' ', '-')
                .filter { it.isNotEmpty() }
                .joinToString("") {
                    it.replaceFirstChar { c -> c.uppercase() }
                }
        if (!IDENTIFIER.matches(identifier)) return Result.Rejected("identifier")
        val catalogName = if (kind == Kind.COMPONENT) identifier else identifier.toLowerCamel()
        if (catalogName.isEmpty()) return Result.Rejected("identifier")
        val checked = if (kind == Kind.PROPERTY) catalogName else identifier
        if (checked in HARD_KEYWORDS) return Result.Rejected("keyword")
        return Result.Ok(identifier, catalogName)
    }

    /**
     * Groups of two or more names of [kind] in one scope with the same catalog name; refused names
     * are not grouped. Groups and members keep the input order.
     */
    fun collisions(raws: List<String>, kind: Kind): List<List<String>> {
        val byCatalog = LinkedHashMap<String, MutableList<String>>()
        for (raw in raws) {
            val result = normalise(raw, kind) as? Result.Ok ?: continue
            byCatalog.getOrPut(result.catalogName) { mutableListOf() } += raw
        }
        return byCatalog.values.filter { it.size > 1 }
    }

    /**
     * A copy of the processor's `String.toLowerCamel()`; `FigmaNameVectorsTest` keeps them equal.
     */
    private fun String.toLowerCamel(): String {
        if (isEmpty()) return this
        if (contains("_")) {
            val parts = split("_")
            return parts.first().lowercase() +
                parts.drop(1).joinToString("") {
                    it.lowercase().replaceFirstChar { c -> c.uppercase() }
                }
        }
        if (all { it.isUpperCase() }) return lowercase()
        return replaceFirstChar { it.lowercase() }
    }
}
