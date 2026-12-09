package dev.fediim.anysdui.validation

import dev.fediim.anysdui.validation.catalog.codePointAt
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import dev.fediim.anysdui.validation.catalog.isXidContinue
import dev.fediim.anysdui.validation.catalog.isXidStart
import kotlinx.serialization.json.JsonPrimitive

/**
 * One parsed part of an A2UI expression template: a literal, a data-model binding, or a function
 * call.
 */
@AnysduiInternalApi
sealed interface ExpressionPart {
    data class Literal(val value: JsonPrimitive) : ExpressionPart

    data class Path(val path: String) : ExpressionPart

    /** Arguments are named; each argument value is itself an expression. */
    data class Call(val name: String, val args: Map<String, ExpressionPart>) : ExpressionPart
}

/**
 * A template that does not parse; the message carries upstream's wording, e.g. "Unclosed
 * interpolation".
 */
@AnysduiInternalApi class ExpressionParseException(message: String) : Exception(message)

/**
 * Parses A2UI v1.0 `formatString` templates (`${expression}`) into [ExpressionPart]s, as upstream's
 * `core/expressions.yaml` defines them.
 *
 * Grammar: text outside `${…}` is literal and `\${` is a literal `${`. An expression is a nested
 * `${…}`, a quoted string (`'…'` or `"…"`; `\n \t \r` are escapes, any other `\x` yields x), a
 * number (`[+-]?(digits[.[digits]] | .digits)[e±digits]`; a sign or a dot starts a number only when
 * a digit follows, so `-.` and `.foo` stay paths), `true`/`false`/`null` (an empty string) when the
 * next code point is not `XID_Continue`, a call `name(arg: expression, …)` with named arguments
 * only and an optional trailing comma (the function name and each argument name are UAX #31
 * identifiers: `_` or `XID_Start`, then `XID_Continue*`; else "Invalid function name" or "after
 * argument name"), or else a path of `XID_Continue` code points and `/ . -`. A name after `@` is
 * ASCII `[A-Za-z_][A-Za-z0-9_]*` and needs `(`, so a bare `@index` is refused: write `@index()`.
 * Text is read by code point.
 *
 * A number outside the double range throws "out of range"; a letter or digit right after a number
 * throws "Unexpected characters"; a second `.` or an exponent without digits throws "Invalid number
 * literal".
 *
 * [Invariant] Adjacent string literals are joined; numbers and booleans stay separate parts.
 * [Invariant] Nested interpolations and call arguments both count towards [maxDepth]; going deeper
 * throws "Max recursion depth". Linear in the template length. Pure common Kotlin: the parts are
 * the same on every target (a whole number with an exponent, such as `1e5`, is a Double whose text
 * form differs by platform).
 */
@AnysduiInternalApi
object ExpressionTemplateParser {

    /**
     * Deepest nesting of interpolations and call arguments in one template accepted: upstream's
     * recursion limit at the pin (C6). Not the limit on nested function calls, which is
     * [ExpressionEvaluator.MAX_CALL_DEPTH].
     *
     * The parser recurses once per interpolation and three times per call argument, so a template
     * at the bound is about 300 frames deep.
     */
    const val MAX_DEPTH = 100

    /** Parses [template]; throws [ExpressionParseException] when it does not parse. */
    fun parse(template: String, maxDepth: Int = MAX_DEPTH): List<ExpressionPart> =
        Parser(template, maxDepth).template()

    private class Parser(private val s: String, private val maxDepth: Int) {
        private var i = 0

        fun template(): List<ExpressionPart> {
            val parts = mutableListOf<ExpressionPart>()
            val text = StringBuilder()
            fun flushText() {
                if (text.isNotEmpty()) {
                    parts += ExpressionPart.Literal(JsonPrimitive(text.toString()))
                    text.clear()
                }
            }
            while (i < s.length) {
                when {
                    s.startsWith("\\\${", i) -> {
                        text.append("\${")
                        i += 3
                    }
                    s.startsWith("\${", i) -> {
                        i += 2
                        val part = expression(depth = 1)
                        skipWhitespace()
                        closeInterpolation()
                        if (part is ExpressionPart.Literal && part.value.isString) {
                            text.append(part.value.content)
                        } else {
                            flushText()
                            parts += part
                        }
                    }
                    else -> {
                        text.append(s[i])
                        i++
                    }
                }
            }
            flushText()
            return parts
        }

        private fun closeInterpolation() {
            when {
                i >= s.length ->
                    throw ExpressionParseException("Unclosed interpolation: expected '}'")
                s[i] == '}' -> i++
                else ->
                    throw ExpressionParseException(
                        "Unexpected characters '${s.substring(i).take(20)}' in interpolation"
                    )
            }
        }

        private fun expression(depth: Int): ExpressionPart {
            if (depth > maxDepth)
                throw ExpressionParseException("Max recursion depth of $maxDepth exceeded")
            skipWhitespace()
            if (i >= s.length)
                throw ExpressionParseException("Unclosed interpolation: expected an expression")
            val c = s[i]
            return when {
                s.startsWith("\${", i) -> {
                    i += 2
                    val inner = expression(depth + 1)
                    skipWhitespace()
                    closeInterpolation()
                    inner
                }
                c == '\'' || c == '"' -> ExpressionPart.Literal(JsonPrimitive(string(c)))
                startsNumber() -> number()
                else -> tokenExpression(depth)
            }
        }

        private fun startsNumber(): Boolean {
            var j = i
            if (s[j] == '-' || s[j] == '+') j++
            if (j < s.length && s[j] == '.') j++
            return j < s.length && s[j] in '0'..'9'
        }

        private fun tokenExpression(depth: Int): ExpressionPart {
            keyword("true")?.let {
                return ExpressionPart.Literal(JsonPrimitive(true))
            }
            keyword("false")?.let {
                return ExpressionPart.Literal(JsonPrimitive(false))
            }
            keyword("null")?.let {
                return ExpressionPart.Literal(JsonPrimitive(""))
            }
            val start = i
            if (s[i] == '@') {
                if (
                    i + 1 >= s.length ||
                        !(s[i + 1] in 'A'..'Z' || s[i + 1] in 'a'..'z' || s[i + 1] == '_')
                )
                    throw ExpressionParseException(
                        "Invalid identifier starting with '@' in expression"
                    )
                i++
                while (i < s.length && (s[i].isAsciiLetterOrDigit() || s[i] == '_')) i++
                if (i >= s.length || s[i] != '(')
                    throw ExpressionParseException(
                        "Expected '(' after function name '${s.substring(start, i)}'"
                    )
            } else {
                while (i < s.length && isPathCharAt(i)) i += width(i)
            }
            val token = s.substring(start, i)
            if (i < s.length && s[i] == '(') {
                if (token.isEmpty())
                    throw ExpressionParseException(
                        "Unexpected characters: '(' without a function name"
                    )
                if (s[start] != '@' && !isUax31Identifier(token))
                    throw ExpressionParseException("Invalid function name '${token.take(20)}'")
                i++
                return ExpressionPart.Call(token, arguments(depth))
            }
            if (token.isEmpty())
                throw ExpressionParseException(
                    "Unexpected characters '${s.substring(i).take(20)}': expected an expression"
                )
            return ExpressionPart.Path(token)
        }

        /**
         * Consumes [word] and returns it when the next code point does not continue an identifier.
         */
        private fun keyword(word: String): String? {
            if (!s.startsWith(word, i)) return null
            val next = i + word.length
            if (next < s.length && isXidContinue(codePointAt(s, next))) return null
            i = next
            return word
        }

        private fun Char.isAsciiLetterOrDigit() =
            this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

        private fun width(index: Int) = if (codePointAt(s, index) > 0xFFFF) 2 else 1

        private fun isPathCharAt(index: Int): Boolean =
            s[index] == '/' ||
                s[index] == '.' ||
                s[index] == '-' ||
                isXidContinue(codePointAt(s, index))

        private fun arguments(depth: Int): Map<String, ExpressionPart> {
            val args = LinkedHashMap<String, ExpressionPart>()
            skipWhitespace()
            if (i < s.length && s[i] == ')') {
                i++
                return args
            }
            while (true) {
                skipWhitespace()
                val start = i
                if (i < s.length && (s[i] == '_' || isXidStart(codePointAt(s, i)))) {
                    i += width(i)
                    while (i < s.length && isXidContinue(codePointAt(s, i))) i += width(i)
                }
                val name = s.substring(start, i)
                skipWhitespace()
                if (name.isEmpty() && i < s.length && s[i] == ':')
                    throw ExpressionParseException("Expected argument name before ':'")
                if (i >= s.length || s[i] != ':')
                    throw ExpressionParseException("Expected ':' after argument name '$name'")
                i++
                args[name] = expression(depth + 1)
                skipWhitespace()
                when {
                    i < s.length && s[i] == ',' -> {
                        i++
                        skipWhitespace()
                        if (i < s.length && s[i] == ')') {
                            i++
                            return args
                        }
                    }
                    i < s.length && s[i] == ')' -> {
                        i++
                        return args
                    }
                    else ->
                        throw ExpressionParseException(
                            "Expected ',' or ')' after function arguments"
                        )
                }
            }
        }

        private fun string(quote: Char): String {
            i++
            val out = StringBuilder()
            while (true) {
                if (i >= s.length) throw ExpressionParseException("Unclosed string literal")
                val c = s[i]
                when {
                    c == '\\' && i + 1 < s.length -> {
                        out.append(
                            when (val e = s[i + 1]) {
                                'n' -> '\n'
                                't' -> '\t'
                                'r' -> '\r'
                                else -> e
                            }
                        )
                        i += 2
                    }
                    c == quote -> {
                        i++
                        return out.toString()
                    }
                    else -> {
                        out.append(c)
                        i++
                    }
                }
            }
        }

        private fun number(): ExpressionPart {
            val start = i
            if (s[i] == '-' || s[i] == '+') i++
            while (i < s.length && s[i].isDigit()) i++
            var isInteger = true
            if (i < s.length && s[i] == '.') {
                isInteger = false
                i++
                while (i < s.length && s[i].isDigit()) i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                isInteger = false
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                val expStart = i
                while (i < s.length && s[i].isDigit()) i++
                if (expStart == i)
                    throw ExpressionParseException(
                        "Invalid number literal '${s.substring(start, i)}'"
                    )
            }
            if (i < s.length && s[i] == '.') {
                throw ExpressionParseException(
                    "Invalid number literal '${s.substring(start, i + 1)}'"
                )
            }
            if (i < s.length && s[i].isLetterOrDigit()) {
                throw ExpressionParseException(
                    "Unexpected characters '${s.substring(i).take(20)}' after number literal"
                )
            }
            val text = s.substring(start, i).removePrefix("+")
            val value =
                text.toDoubleOrNull()
                    ?: throw ExpressionParseException("Invalid number literal '$text'")
            if (!value.isFinite())
                throw ExpressionParseException("Number literal out of range: '${text.take(20)}'")
            val asLong = if (isInteger) text.toLongOrNull() else null
            return ExpressionPart.Literal(
                if (asLong != null) JsonPrimitive(asLong) else JsonPrimitive(value)
            )
        }

        private fun skipWhitespace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }
    }
}
