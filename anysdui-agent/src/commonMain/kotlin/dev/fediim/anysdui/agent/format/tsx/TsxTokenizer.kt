package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.compileError
import dev.fediim.anysdui.agent.validation.ModelErrorKind

internal enum class TsxTokenKind {
    IDENT,
    STRING,
    NUMBER,
    LT,
    GT,
    LT_SLASH,
    SLASH_GT,
    FRAG_OPEN,
    FRAG_CLOSE,
    EQ,
    LBRACE,
    RBRACE,
    LPAREN,
    RPAREN,
    LBRACK,
    RBRACK,
    COLON,
    COMMA,
    DOT,
    SEMI,
    ARROW,
    SPREAD,
    OPERATOR,
    EOF,
}

internal class TsxToken(
    val kind: TsxTokenKind,
    val lexeme: String,
    val start: Int,
    val end: Int,
)

internal enum class JsxBodyKind {
    TAG_OR_EOF,
    EXPR_OPEN,
    TEXT,
}

internal class JsxBodyScan(val kind: JsxBodyKind, val text: String, val nextPos: Int)

/**
 * Iterative, zero-dependency TSX character lexer bounded by [AgentLimits.maxBlockChars].
 *
 * [Invariant] Tracks quotes, escapes, and comments so embedded `</Tag>` or `</a2ui-tsx>` inside
 * string literals never corrupt tokenization, and rejects template interpolation `${...}` upfront.
 */
internal class TsxTokenizer(private val source: String, private val limits: AgentLimits) {

    init {
        if (source.length > limits.maxBlockChars) {
            compileError(
                "/",
                "TSX input exceeds maxBlockChars (${limits.maxBlockChars})",
                limits,
                ModelErrorKind.INVALID_VALUE,
            )
        }
    }

    val length: Int
        get() = source.length

    fun skipWsAndComments(startPos: Int): Int {
        var i = startPos
        val n = source.length
        while (i < n) {
            val c = source[i]
            when {
                c.isWhitespace() -> i++
                c == '/' && i + 1 < n && source[i + 1] == '/' -> {
                    i += 2
                    while (i < n && source[i] != '\n') i++
                }
                c == '/' && i + 1 < n && source[i + 1] == '*' -> {
                    val close = source.indexOf("*/", i + 2)
                    if (close < 0) {
                        compileError("/", "unterminated block comment in TSX", limits)
                    }
                    i = close + 2
                }
                else -> return i
            }
        }
        return i
    }

    fun nextToken(from: Int): TsxToken {
        val i = skipWsAndComments(from)
        val n = source.length
        if (i >= n) return TsxToken(TsxTokenKind.EOF, "", n, n)
        val c = source[i]

        if (c == '"' || c == '\'' || c == '`') {
            return readString(i, c)
        }
        if (c.isDigit() || (c == '-' && i + 1 < n && source[i + 1].isDigit())) {
            return readNumber(i)
        }
        if (isIdentStart(c)) {
            var j = i + 1
            while (j < n && isIdentPart(source[j])) j++
            return TsxToken(TsxTokenKind.IDENT, source.substring(i, j), i, j)
        }

        // Multi-char punctuation / operators
        if (c == '.' && i + 2 < n && source[i + 1] == '.' && source[i + 2] == '.') {
            return TsxToken(TsxTokenKind.SPREAD, "...", i, i + 3)
        }
        if (c == '=' && i + 1 < n && source[i + 1] == '>') {
            return TsxToken(TsxTokenKind.ARROW, "=>", i, i + 2)
        }
        if (c == '<') {
            return when {
                i + 2 < n && source[i + 1] == '/' && source[i + 2] == '>' ->
                    TsxToken(TsxTokenKind.FRAG_CLOSE, "</>", i, i + 3)
                i + 1 < n && source[i + 1] == '>' ->
                    TsxToken(TsxTokenKind.FRAG_OPEN, "<>", i, i + 2)
                i + 1 < n && source[i + 1] == '/' -> TsxToken(TsxTokenKind.LT_SLASH, "</", i, i + 2)
                i + 1 < n && source[i + 1] == '=' -> TsxToken(TsxTokenKind.OPERATOR, "<=", i, i + 2)
                else -> TsxToken(TsxTokenKind.LT, "<", i, i + 1)
            }
        }
        if (c == '/' && i + 1 < n && source[i + 1] == '>') {
            return TsxToken(TsxTokenKind.SLASH_GT, "/>", i, i + 2)
        }
        if (c == '=' && i + 1 < n && source[i + 1] == '=') {
            val end = if (i + 2 < n && source[i + 2] == '=') i + 3 else i + 2
            return TsxToken(TsxTokenKind.OPERATOR, source.substring(i, end), i, end)
        }
        if (c == '!' && i + 1 < n && source[i + 1] == '=') {
            val end = if (i + 2 < n && source[i + 2] == '=') i + 3 else i + 2
            return TsxToken(TsxTokenKind.OPERATOR, source.substring(i, end), i, end)
        }
        if (
            (c == '&' && i + 1 < n && source[i + 1] == '&') ||
                (c == '|' && i + 1 < n && source[i + 1] == '|') ||
                (c == '>' && i + 1 < n && source[i + 1] == '=')
        ) {
            return TsxToken(TsxTokenKind.OPERATOR, source.substring(i, i + 2), i, i + 2)
        }

        return when (c) {
            '>' -> TsxToken(TsxTokenKind.GT, ">", i, i + 1)
            '=' -> TsxToken(TsxTokenKind.EQ, "=", i, i + 1)
            '{' -> TsxToken(TsxTokenKind.LBRACE, "{", i, i + 1)
            '}' -> TsxToken(TsxTokenKind.RBRACE, "}", i, i + 1)
            '(' -> TsxToken(TsxTokenKind.LPAREN, "(", i, i + 1)
            ')' -> TsxToken(TsxTokenKind.RPAREN, ")", i, i + 1)
            '[' -> TsxToken(TsxTokenKind.LBRACK, "[", i, i + 1)
            ']' -> TsxToken(TsxTokenKind.RBRACK, "]", i, i + 1)
            ':' -> TsxToken(TsxTokenKind.COLON, ":", i, i + 1)
            ',' -> TsxToken(TsxTokenKind.COMMA, ",", i, i + 1)
            '.' -> TsxToken(TsxTokenKind.DOT, ".", i, i + 1)
            ';' -> TsxToken(TsxTokenKind.SEMI, ";", i, i + 1)
            '+',
            '-',
            '*',
            '/',
            '%',
            '!',
            '?',
            '&',
            '|',
            '^',
            '~' -> TsxToken(TsxTokenKind.OPERATOR, c.toString(), i, i + 1)
            else ->
                compileError(
                    "/",
                    "unexpected character '$c' in TSX",
                    limits,
                    ModelErrorKind.INVALID_VALUE,
                )
        }
    }

    /**
     * Reads the next JSX child segment: `<` tag boundary, `{` expression start, or decoded text.
     */
    fun scanJsxBody(from: Int): JsxBodyScan {
        var i = from
        val n = source.length
        while (i < n) {
            val c = source[i]
            if (c == '<') {
                return JsxBodyScan(JsxBodyKind.TAG_OR_EOF, "", i)
            }
            if (c == '{') {
                // Skip JSX comments {/* ... */}
                if (i + 2 < n && source[i + 1] == '/' && source[i + 2] == '*') {
                    val close = source.indexOf("*/", i + 3)
                    if (close < 0) compileError("/", "unterminated JSX comment", limits)
                    var after = close + 2
                    while (after < n && source[after].isWhitespace()) after++
                    if (after >= n || source[after] != '}') {
                        compileError("/", "JSX block comment must close with '*/}'", limits)
                    }
                    i = after + 1
                    continue
                }
                return JsxBodyScan(JsxBodyKind.EXPR_OPEN, "", i + 1)
            }
            if (c.isWhitespace()) {
                i++
                continue
            }
            val start = i
            while (i < n && source[i] != '<' && source[i] != '{') i++
            val normalized = normalizeJsxText(source.substring(start, i))
            if (normalized.isNotEmpty()) {
                return JsxBodyScan(JsxBodyKind.TEXT, normalized, i)
            }
        }
        return JsxBodyScan(JsxBodyKind.TAG_OR_EOF, "", n)
    }

    private fun readString(start: Int, quote: Char): TsxToken {
        val sb = StringBuilder()
        var i = start + 1
        val n = source.length
        while (i < n) {
            val c = source[i]
            if (quote == '`' && c == '$' && i + 1 < n && source[i + 1] == '{') {
                compileError(
                    "/",
                    "template interpolation '\${...}' is not supported in static TSX",
                    limits,
                )
            }
            if (c == quote) {
                return TsxToken(TsxTokenKind.STRING, sb.toString(), start, i + 1)
            }
            if (c == '\\') {
                i++
                if (i >= n) compileError("/", "unterminated escape sequence in TSX string", limits)
                val esc = source[i]
                when (esc) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '\\',
                    '"',
                    '\'',
                    '`' -> sb.append(esc)
                    'u' -> {
                        if (i + 4 >= n) compileError("/", "invalid unicode escape in TSX", limits)
                        val hex = source.substring(i + 1, i + 5)
                        val code =
                            hex.toIntOrNull(16)
                                ?: compileError("/", "invalid unicode escape in TSX", limits)
                        sb.append(code.toChar())
                        i += 4
                    }
                    else -> sb.append(esc)
                }
                i++
                continue
            }
            sb.append(c)
            i++
        }
        compileError("/", "unterminated string literal in TSX", limits)
    }

    private fun readNumber(start: Int): TsxToken {
        var i = start
        val n = source.length
        if (source[i] == '-') i++
        while (i < n && source[i].isDigit()) i++
        if (i < n && source[i] == '.' && i + 1 < n && source[i + 1].isDigit()) {
            i++
            while (i < n && source[i].isDigit()) i++
        }
        return TsxToken(TsxTokenKind.NUMBER, source.substring(start, i), start, i)
    }

    private fun normalizeJsxText(raw: String): String {
        val decoded = decodeEntities(raw)
        val sb = StringBuilder(decoded.length)
        var inSpace = false
        for (ch in decoded) {
            if (ch.isWhitespace()) {
                if (sb.isNotEmpty() && !inSpace) {
                    sb.append(' ')
                    inSpace = true
                }
            } else {
                sb.append(ch)
                inSpace = false
            }
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') sb.setLength(sb.length - 1)
        return sb.toString()
    }

    private fun decodeEntities(raw: String): String {
        if ('&' !in raw) return raw
        return raw.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
    }

    private fun isIdentStart(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c == '_' || c == '$'

    private fun isIdentPart(c: Char): Boolean = isIdentStart(c) || c in '0'..'9'
}
