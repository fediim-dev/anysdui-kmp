package dev.fediim.anysdui.themeimport

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One DTCG token as declared: [path] is its dotted group path, [aliasOf] the path it references
 * when its whole value is an alias (`{a.b}` or `$ref: "#/a/b/$value"`), else null and [value] holds
 * the literal.
 */
internal data class DtcgToken(
    val path: String,
    val declaredType: String?,
    val groupType: String?,
    val value: JsonElement?,
    val aliasOf: String?,
)

/**
 * A parsed DTCG Format Module 2025.10 document, flattened to its tokens.
 *
 * Supports nested groups, `$type` inheritance, `{path}` aliases and whole-token JSON Pointer
 * `$ref`s. `$extends` and `$ref`s into sub-values are reported as unsupported; `$description`,
 * `$extensions` and `$deprecated` are ignored. [Invariant] Every token on an alias cycle, and every
 * alias to a missing path, gets an error in the report passed to [parse], prefixed with the
 * document's [label].
 */
internal class DtcgDocument
private constructor(
    val label: String,
    val tokens: Map<String, DtcgToken>,
    private val brokenAliases: Set<String>,
) {
    /**
     * The token's type: its own `$type`, else its alias target's type, else the closest group's
     * `$type` (2025.10 order).
     */
    fun typeOf(path: String): String? = typeOf(path, mutableSetOf())

    private fun typeOf(path: String, visited: MutableSet<String>): String? {
        val token = tokens[path] ?: return null
        if (!visited.add(path)) return null
        return token.declaredType ?: token.aliasOf?.let { typeOf(it, visited) } ?: token.groupType
    }

    /**
     * True when [path]'s alias chain is cyclic or ends at a missing path; the broken link in the
     * chain is already reported as an error.
     */
    fun isBroken(path: String): Boolean = path in brokenAliases

    /**
     * The first non-alias token reached from [path] by following aliases, or null when the chain is
     * broken.
     */
    fun resolve(path: String): DtcgToken? {
        var current = tokens[path] ?: return null
        val visited = mutableSetOf(path)
        while (true) {
            val next = current.aliasOf ?: return current
            if (!visited.add(next)) return null
            current = tokens[next] ?: return null
        }
    }

    /**
     * Resolves a value that may itself be an alias string (as composite fields can be): an alias
     * yields the target's literal value; anything else is returned as is. Null when the alias is
     * broken.
     */
    fun resolveValue(element: JsonElement?): JsonElement? {
        val alias = aliasPath(element) ?: return element
        return resolve(alias)?.value
    }

    companion object {
        private val ALIAS = Regex("^\\{([^{}]+)}$")

        /** The dotted path an alias string `{a.b}` refers to, or null when [element] is not one. */
        fun aliasPath(element: JsonElement?): String? {
            val primitive = element as? JsonPrimitive ?: return null
            if (!primitive.isString) return null
            return ALIAS.matchEntire(primitive.content)?.groupValues?.get(1)
        }

        /**
         * Parses [root], reporting structural problems to [report] with [label] (e.g. `light`) as
         * prefix.
         */
        fun parse(root: JsonElement, label: String, report: ImportReport): DtcgDocument {
            val tokens = LinkedHashMap<String, DtcgToken>()
            if (root !is JsonObject) {
                report.errors += "$label: a DTCG document must be a JSON object"
                return DtcgDocument(label, tokens, emptySet())
            }
            walkGroup(
                root,
                emptyList(),
                (root["\$type"] as? JsonPrimitive)?.content,
                label,
                tokens,
                report,
            )
            val broken = findBrokenAliases(tokens, label, report)
            return DtcgDocument(label, tokens, broken)
        }

        private fun walkGroup(
            group: JsonObject,
            segments: List<String>,
            inheritedType: String?,
            label: String,
            out: MutableMap<String, DtcgToken>,
            report: ImportReport,
        ) {
            if (group.containsKey("\$extends")) {
                report.errors +=
                    "$label: ${segments.joinToString(".").ifEmpty { "(root)" }}: \$extends is not supported"
            }
            for ((key, child) in group) {
                if (key.startsWith("$") && key != "\$root") continue
                if (child !is JsonObject) {
                    report.warnings +=
                        "$label: ${(segments + key).joinToString(".")}: ignored, not a token or group"
                    continue
                }
                val childSegments = segments + key
                if (child.containsKey("\$value") || child.containsKey("\$ref")) {
                    val path = childSegments.joinToString(".")
                    if (child.keys.any { !it.startsWith("$") }) {
                        report.errors +=
                            "$label: $path: a token must not also contain child tokens or groups"
                        continue
                    }
                    out[path] = readToken(path, child, inheritedType, label, report) ?: continue
                } else {
                    val groupType = (child["\$type"] as? JsonPrimitive)?.content ?: inheritedType
                    walkGroup(child, childSegments, groupType, label, out, report)
                }
            }
        }

        private fun readToken(
            path: String,
            obj: JsonObject,
            groupType: String?,
            label: String,
            report: ImportReport,
        ): DtcgToken? {
            val declaredType = (obj["\$type"] as? JsonPrimitive)?.content
            val ref = (obj["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (ref != null) {
                val target = pointerToPath(ref)
                if (target == null) {
                    report.unmapped(
                        "$label: $path",
                        "\$ref '$ref' does not point at a whole token's \$value",
                    )
                    return null
                }
                return DtcgToken(path, declaredType, groupType, null, target)
            }
            val value = obj["\$value"]
            return DtcgToken(path, declaredType, groupType, value, aliasPath(value))
        }

        /**
         * `#/a/b/$value` becomes `a.b` (RFC 6901 unescaping); any other pointer is unsupported and
         * yields null.
         */
        private fun pointerToPath(pointer: String): String? {
            if (!pointer.startsWith("#/") || !pointer.endsWith("/\$value")) return null
            val segments = pointer.removePrefix("#/").removeSuffix("/\$value").split('/')
            if (segments.any { it.isEmpty() }) return null
            return segments.joinToString(".") { it.replace("~1", "/").replace("~0", "~") }
        }

        private fun findBrokenAliases(
            tokens: Map<String, DtcgToken>,
            label: String,
            report: ImportReport,
        ): Set<String> {
            val broken = LinkedHashSet<String>()
            val cycleMembers = LinkedHashSet<String>()
            for (start in tokens.keys) {
                val chain = mutableListOf(start)
                var current = tokens.getValue(start)
                while (true) {
                    val next = current.aliasOf ?: break
                    val loopAt = chain.indexOf(next)
                    if (loopAt >= 0) {
                        cycleMembers += chain.subList(loopAt, chain.size)
                        broken += start
                        break
                    }
                    val target = tokens[next]
                    if (target == null) {
                        if (current.path == start) {
                            report.errors += "$label: $start: alias target '$next' does not exist"
                        }
                        broken += start
                        break
                    }
                    chain += next
                    current = target
                }
            }
            for (member in cycleMembers) {
                report.errors += "$label: $member: alias cycle"
            }
            return broken
        }
    }
}
