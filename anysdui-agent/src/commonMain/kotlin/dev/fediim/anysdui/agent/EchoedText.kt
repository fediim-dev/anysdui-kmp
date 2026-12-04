package dev.fediim.anysdui.agent

/**
 * Makes text taken from untrusted input (model output, a catalog, renderer capabilities, a file
 * path) safe to put into an exception message, an error or a repair hint, and cuts it to [maxChars]
 * plus an ellipsis.
 *
 * Drops control, format, private-use and unassigned characters, line and paragraph separators and
 * the variation selectors U+FE00..U+FE0F; turns every other space separator into a plain space;
 * replaces every surrogate unit with `?`, which also removes the invisible supplementary-plane
 * characters a per-unit category test lets through (RFC-0008 §10.2 rows 10 and 12). Stops after
 * [maxChars] + 1 kept characters; dropped characters are read through, so the cost is linear in
 * [text].
 */
internal fun sanitizeEchoed(text: String, maxChars: Int): String {
    val kept = StringBuilder()
    for (char in text) {
        if (kept.length > maxChars) break
        when {
            char.isSurrogate() -> kept.append('?')
            char in '\uFE00'..'\uFE0F' -> Unit
            else ->
                when (char.category) {
                    CharCategory.CONTROL,
                    CharCategory.FORMAT,
                    CharCategory.PRIVATE_USE,
                    CharCategory.UNASSIGNED,
                    CharCategory.LINE_SEPARATOR,
                    CharCategory.PARAGRAPH_SEPARATOR -> Unit
                    CharCategory.SPACE_SEPARATOR -> kept.append(' ')
                    else -> kept.append(char)
                }
        }
    }
    return if (kept.length > maxChars) kept.substring(0, maxChars) + "\u2026" else kept.toString()
}

/**
 * [sanitizeEchoed], then `<a2ui` and `</a2ui` in any case lose their `<` (`&lt;`), then the cut to
 * [maxChars] plus an ellipsis: for text that reaches a model, where it must not open or close a
 * sentinel tag.
 *
 * Neutralising comes after sanitising, which catches a tag that only exists once a dropped
 * character is gone. [sanitizeEchoed] has cut by then, and the ellipsis it appends keeps a tag it
 * cut through from being finished by the text that follows; the second cut only takes back what
 * `&lt;` added.
 */
internal fun sanitizeForPrompt(text: String, maxChars: Int): String {
    val clean = sanitizeEchoed(text, maxChars)
    val safe = StringBuilder()
    for ((index, char) in clean.withIndex()) {
        val tag =
            char == '<' &&
                (clean.regionMatches(index + 1, "a2ui", 0, 4, ignoreCase = true) ||
                    clean.regionMatches(index + 1, "/a2ui", 0, 5, ignoreCase = true))
        if (tag) safe.append("&lt;") else safe.append(char)
    }
    return if (safe.length > maxChars + 1) safe.substring(0, maxChars) + "…" else safe.toString()
}

/**
 * [sanitizeForPrompt] for an RFC 6901 error path: a cut never ends on the `~` that opens an escape.
 */
internal fun sanitizePathForPrompt(path: String, maxChars: Int): String =
    sanitizeForPrompt(path, maxChars).let { if (it.endsWith("~…")) it.dropLast(2) + "…" else it }
