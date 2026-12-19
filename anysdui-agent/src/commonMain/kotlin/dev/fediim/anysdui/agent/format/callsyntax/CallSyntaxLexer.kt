package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.sanitizeEchoed

internal object CallSyntaxLexer {

    fun tokenize(source: String, limits: AgentLimits = AgentLimits()): List<CallToken> {
        if (source.length > limits.maxBlockChars) {
            throw A2uiParseException(
                "Call syntax block exceeds maxBlockChars (${limits.maxBlockChars})."
            )
        }
        val tokens = ArrayList<CallToken>(minOf(source.length / 2 + 4, 4096))
        var i = 0
        val n = source.length

        while (i < n) {
            val ch = source[i]
            when {
                ch == '\r' -> {
                    if (i + 1 < n && source[i + 1] == '\n') i++
                    tokens.add(CallToken(CallTokenKind.NEWLINE, "\n", i))
                    i++
                }
                ch == '\n' -> {
                    tokens.add(CallToken(CallTokenKind.NEWLINE, "\n", i))
                    i++
                }
                ch == ' ' || ch == '\t' -> i++
                ch == '/' && i + 1 < n && source[i + 1] == '/' -> {
                    i += 2
                    while (i < n && source[i] != '\n' && source[i] != '\r') i++
                }
                ch == '/' && i + 1 < n && source[i + 1] == '*' -> {
                    i += 2
                    var closed = false
                    while (i + 1 < n) {
                        if (source[i] == '*' && source[i + 1] == '/') {
                            i += 2
                            closed = true
                            break
                        }
                        i++
                    }
                    if (!closed) {
                        throw A2uiParseException("Unterminated block comment in call syntax.")
                    }
                }
                ch == '(' -> {
                    tokens.add(CallToken(CallTokenKind.LPAREN, "(", i))
                    i++
                }
                ch == ')' -> {
                    tokens.add(CallToken(CallTokenKind.RPAREN, ")", i))
                    i++
                }
                ch == '{' -> {
                    tokens.add(CallToken(CallTokenKind.LBRACE, "{", i))
                    i++
                }
                ch == '}' -> {
                    tokens.add(CallToken(CallTokenKind.RBRACE, "}", i))
                    i++
                }
                ch == '[' -> {
                    tokens.add(CallToken(CallTokenKind.LBRACKET, "[", i))
                    i++
                }
                ch == ']' -> {
                    tokens.add(CallToken(CallTokenKind.RBRACKET, "]", i))
                    i++
                }
                ch == ',' -> {
                    tokens.add(CallToken(CallTokenKind.COMMA, ",", i))
                    i++
                }
                ch == ':' -> {
                    tokens.add(CallToken(CallTokenKind.COLON, ":", i))
                    i++
                }
                ch == '=' -> {
                    tokens.add(CallToken(CallTokenKind.EQ, "=", i))
                    i++
                }
                ch == '.' -> {
                    tokens.add(CallToken(CallTokenKind.DOT, ".", i))
                    i++
                }
                ch == '+' -> {
                    tokens.add(CallToken(CallTokenKind.PLUS, "+", i))
                    i++
                }
                ch == ';' -> {
                    tokens.add(CallToken(CallTokenKind.SEMI, ";", i))
                    i++
                }
                ch == '"' -> {
                    if (i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                        val (value, nextIdx) = readTripleString(source, i, limits)
                        tokens.add(CallToken(CallTokenKind.STRING, value, i))
                        i = nextIdx
                    } else {
                        val (value, nextIdx) = readQuotedString(source, i, limits)
                        tokens.add(CallToken(CallTokenKind.STRING, value, i))
                        i = nextIdx
                    }
                }
                ch in '0'..'9' || (ch == '-' && i + 1 < n && source[i + 1] in '0'..'9') -> {
                    val (lexeme, nextIdx) = readNumber(source, i)
                    tokens.add(CallToken(CallTokenKind.NUMBER, lexeme, i))
                    i = nextIdx
                }
                isIdentStart(ch) -> {
                    val start = i
                    i++
                    while (i < n && isIdentPart(source[i])) i++
                    tokens.add(CallToken(CallTokenKind.IDENT, source.substring(start, i), start))
                }
                else -> {
                    val safeCh = sanitizeEchoed(ch.toString(), limits.maxEchoedValueChars)
                    val near = sanitizeEchoed(source.substring(i), limits.maxEchoedValueChars)
                    throw A2uiParseException(
                        "Unexpected character '$safeCh' in call syntax at offset $i near '$near'."
                    )
                }
            }
        }
        tokens.add(CallToken(CallTokenKind.EOF, "", n))
        return tokens
    }

    private fun readQuotedString(
        source: String,
        start: Int,
        limits: AgentLimits,
    ): Pair<String, Int> {
        val sb = StringBuilder()
        var i = start + 1
        val n = source.length
        while (i < n) {
            val ch = source[i]
            when (ch) {
                '"' -> return sb.toString() to (i + 1)
                '\n',
                '\r' -> throw A2uiParseException("Unterminated string literal at offset $start.")
                '\\' -> {
                    i++
                    if (i >= n)
                        throw A2uiParseException("Unterminated string escape at offset $start.")
                    val esc = source[i]
                    when (esc) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        '$' -> sb.append('$')
                        'u' -> {
                            if (i + 4 >= n) {
                                throw A2uiParseException(
                                    "Incomplete \\u escape in call syntax at offset $i."
                                )
                            }
                            val hex = source.substring(i + 1, i + 5)
                            val code =
                                hex.toIntOrNull(16)
                                    ?: throw A2uiParseException(
                                        "Invalid \\u escape '${sanitizeEchoed(hex, limits.maxEchoedValueChars)}' at offset $i."
                                    )
                            sb.append(code.toChar())
                            i += 4
                        }
                        else ->
                            throw A2uiParseException(
                                "Unsupported string escape '\\$esc' in call syntax at offset $i."
                            )
                    }
                    i++
                }
                else -> {
                    if (ch.code < 0x20) {
                        throw A2uiParseException(
                            "Unescaped control character in call syntax string at offset $i."
                        )
                    }
                    sb.append(ch)
                    i++
                }
            }
        }
        throw A2uiParseException("Unterminated string literal at offset $start.")
    }

    private fun readTripleString(
        source: String,
        start: Int,
        @Suppress("UNUSED_PARAMETER") limits: AgentLimits,
    ): Pair<String, Int> {
        var i = start + 3
        val n = source.length
        while (i + 2 < n) {
            if (source[i] == '"' && source[i + 1] == '"' && source[i + 2] == '"') {
                return source.substring(start + 3, i) to (i + 3)
            }
            i++
        }
        throw A2uiParseException("Unterminated multiline string literal at offset $start.")
    }

    private fun readNumber(source: String, start: Int): Pair<String, Int> {
        var i = start
        val n = source.length
        if (source[i] == '-') i++
        while (i < n && source[i] in '0'..'9') i++
        if (i + 1 < n && source[i] == '.' && source[i + 1] in '0'..'9') {
            i++
            while (i < n && source[i] in '0'..'9') i++
        }
        if (i < n && (source[i] == 'e' || source[i] == 'E')) {
            val expStart = i
            i++
            if (i < n && (source[i] == '+' || source[i] == '-')) i++
            val digitStart = i
            while (i < n && source[i] in '0'..'9') i++
            if (digitStart == i) i = expStart
        }
        if (i < n && (source[i] == 'f' || source[i] == 'F' || source[i] == 'L')) i++
        return source.substring(start, i) to i
    }

    private fun isIdentStart(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch == '_' || ch == '$'

    private fun isIdentPart(ch: Char): Boolean = isIdentStart(ch) || ch in '0'..'9'
}
