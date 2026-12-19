package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.sanitizeEchoed

/**
 * Iterative explicit-stack AST parser for Compose-style call syntax, bounded by
 * [AgentLimits.maxBlockChars] and [AgentLimits.maxJsonDepth].
 */
internal class CallSyntaxAstParser(private val limits: AgentLimits = AgentLimits()) {

    private sealed interface Frame {
        val depth: Int
    }

    private class RootFrame(override val depth: Int = 0) : Frame {
        val statements: MutableList<CallStatement> = ArrayList()
    }

    private class BlockFrame(override val depth: Int) : Frame {
        val statements: MutableList<CallStatement> = ArrayList()
    }

    private class CallArgsFrame(val name: String, val offset: Int, override val depth: Int) :
        Frame {
        val args: MutableList<CallArg> = ArrayList()
        var seenNamed: Boolean = false
        var expectArgOrEnd: Boolean = true
        var pendingArgName: String? = null
    }

    private class ListFrame(val isParenList: Boolean, val offset: Int, override val depth: Int) :
        Frame {
        val items: MutableList<CallValue> = ArrayList()
        var expectItemOrEnd: Boolean = true
    }

    private class MapFrame(val closeKind: CallTokenKind, val offset: Int, override val depth: Int) :
        Frame {
        val entries: MutableList<Pair<String, CallValue>> = ArrayList()
        var expectKeyOrEnd: Boolean = true
        var pendingKey: String? = null
    }

    private class ModifierFrame(override val depth: Int) : Frame {
        val ops: MutableList<ModifierOpCall> = ArrayList()
    }

    private class ModArgsFrame(
        val modFrame: ModifierFrame,
        val opName: String,
        val offset: Int,
        override val depth: Int,
    ) : Frame {
        val args: MutableList<CallArg> = ArrayList()
        var expectArgOrEnd: Boolean = true
        var pendingArgName: String? = null
    }

    private class PendingTrailingCall(
        val name: String,
        val args: List<CallArg>,
        val offset: Int,
        override val depth: Int,
    ) : Frame

    private class ConcatFrame(override val depth: Int) : Frame {
        val parts: MutableList<CallValue> = ArrayList(2)
    }

    fun parse(source: String): CallFile {
        val tokens = CallSyntaxLexer.tokenize(source, limits)
        var pos = 0

        fun peek(delta: Int = 0): CallToken = tokens.getOrElse(pos + delta) { tokens.last() }
        fun skipNewlines() {
            while (pos < tokens.size && tokens[pos].kind == CallTokenKind.NEWLINE) pos++
        }
        fun skipSeps() {
            while (
                pos < tokens.size &&
                    (tokens[pos].kind == CallTokenKind.NEWLINE ||
                        tokens[pos].kind == CallTokenKind.SEMI)
            ) pos++
        }
        fun fail(msg: String, tok: CallToken = peek()): Nothing {
            val s = sanitizeEchoed(tok.lexeme, limits.maxEchoedValueChars)
            throw A2uiParseException(
                "$msg${if (s.isNotEmpty()) " near '$s'" else ""} at offset ${tok.offset}."
            )
        }
        fun checkDepth(d: Int, tok: CallToken) {
            if (d > limits.maxJsonDepth)
                fail("Call syntax nesting exceeds maxJsonDepth (${limits.maxJsonDepth})", tok)
        }

        val stack = ArrayDeque<Frame>(16)
        stack.addLast(RootFrame(0))

        fun deliverFinal(value: CallValue) {
            when (val top = stack.last()) {
                is RootFrame ->
                    top.statements.add(
                        CallStatement.Expr(
                            (value as? CallValue.Call)?.expr
                                ?: fail(
                                    "Top-level statements in call syntax must be component or directive calls"
                                )
                        )
                    )
                is BlockFrame ->
                    top.statements.add(
                        CallStatement.Expr(
                            (value as? CallValue.Call)?.expr
                                ?: fail(
                                    "Child blocks in call syntax must contain component or directive calls"
                                )
                        )
                    )
                is CallArgsFrame -> {
                    top.args.add(CallArg(top.pendingArgName, value))
                    if (top.pendingArgName != null) top.seenNamed = true
                    top.pendingArgName = null
                    top.expectArgOrEnd = false
                }
                is ListFrame -> {
                    top.items.add(value)
                    top.expectItemOrEnd = false
                }
                is MapFrame -> {
                    top.entries.add((top.pendingKey ?: fail("Missing map key")) to value)
                    top.pendingKey = null
                    top.expectKeyOrEnd = false
                }
                is ModArgsFrame -> {
                    top.args.add(CallArg(top.pendingArgName, value))
                    top.pendingArgName = null
                    top.expectArgOrEnd = false
                }
                else -> fail("Unexpected parser state")
            }
        }

        fun consumePlusAfterNewlines(): Boolean {
            val saved = pos
            skipNewlines()
            if (peek().kind == CallTokenKind.PLUS) {
                pos++
                return true
            }
            pos = saved
            return false
        }

        fun deliver(value: CallValue) {
            val top = stack.last()
            if (top is ConcatFrame) {
                top.parts.add(value)
                if (!consumePlusAfterNewlines()) {
                    stack.removeLast()
                    deliverFinal(CallValue.Concat(top.parts))
                }
                return
            }
            val canConcat =
                top is CallArgsFrame || top is ListFrame || top is MapFrame || top is ModArgsFrame
            if (canConcat && consumePlusAfterNewlines()) {
                checkDepth(top.depth + 1, tokens[pos - 1])
                stack.addLast(ConcatFrame(top.depth + 1).apply { parts.add(value) })
                return
            }
            deliverFinal(value)
        }

        fun startExpr(depth: Int) {
            skipNewlines()
            val tok = peek()
            when (tok.kind) {
                CallTokenKind.STRING -> {
                    pos++
                    deliver(CallValue.Str(tok.lexeme))
                }
                CallTokenKind.NUMBER -> {
                    pos++
                    if (
                        peek().kind == CallTokenKind.DOT &&
                            peek(1).kind == CallTokenKind.IDENT &&
                            (peek(1).lexeme == "dp" || peek(1).lexeme == "sp")
                    )
                        pos += 2
                    deliver(parseNumberValue(tok.lexeme))
                }
                CallTokenKind.LBRACKET -> {
                    checkDepth(depth + 1, tok)
                    pos++
                    stack.addLast(ListFrame(false, tok.offset, depth + 1))
                }
                CallTokenKind.LBRACE -> {
                    checkDepth(depth + 1, tok)
                    pos++
                    var look = 0
                    while (peek(look).kind == CallTokenKind.NEWLINE) look++
                    val a = peek(look)
                    val b = peek(look + 1)
                    val isMap =
                        (a.kind == CallTokenKind.STRING && b.kind == CallTokenKind.COLON) ||
                            (a.kind == CallTokenKind.IDENT &&
                                (b.kind == CallTokenKind.COLON || b.kind == CallTokenKind.EQ))
                    stack.addLast(
                        if (isMap) MapFrame(CallTokenKind.RBRACE, tok.offset, depth + 1)
                        else BlockFrame(depth + 1)
                    )
                }
                CallTokenKind.IDENT -> {
                    pos++
                    when (tok.lexeme) {
                        "true" -> deliver(CallValue.Bool(true))
                        "false" -> deliver(CallValue.Bool(false))
                        "null" -> deliver(CallValue.NullVal)
                        "listOf" -> {
                            skipNewlines()
                            if (peek().kind != CallTokenKind.LPAREN)
                                fail("Expected '(' after listOf")
                            checkDepth(depth + 1, peek())
                            pos++
                            stack.addLast(ListFrame(true, tok.offset, depth + 1))
                        }
                        "mapOf" -> {
                            skipNewlines()
                            if (peek().kind != CallTokenKind.LPAREN)
                                fail("Expected '(' after mapOf")
                            checkDepth(depth + 1, peek())
                            pos++
                            stack.addLast(MapFrame(CallTokenKind.RPAREN, tok.offset, depth + 1))
                        }
                        "Modifier" -> {
                            checkDepth(depth + 1, tok)
                            stack.addLast(ModifierFrame(depth + 1))
                        }
                        else ->
                            when (peek().kind) {
                                CallTokenKind.LPAREN -> {
                                    checkDepth(depth + 1, peek())
                                    pos++
                                    stack.addLast(CallArgsFrame(tok.lexeme, tok.offset, depth + 1))
                                }
                                CallTokenKind.LBRACE -> {
                                    checkDepth(depth + 1, peek())
                                    pos++
                                    stack.addLast(
                                        PendingTrailingCall(
                                            tok.lexeme,
                                            emptyList(),
                                            tok.offset,
                                            depth,
                                        )
                                    )
                                    stack.addLast(BlockFrame(depth + 1))
                                }
                                CallTokenKind.DOT -> {
                                    val parts = mutableListOf(tok.lexeme)
                                    while (peek().kind == CallTokenKind.DOT) {
                                        pos++
                                        val seg = peek()
                                        if (seg.kind != CallTokenKind.IDENT)
                                            fail("Expected identifier after '.'", seg)
                                        pos++
                                        parts.add(seg.lexeme)
                                    }
                                    deliver(CallValue.Ident(parts))
                                }
                                else -> deliver(CallValue.Ident(listOf(tok.lexeme)))
                            }
                    }
                }
                else -> fail("Unexpected token in expression", tok)
            }
        }

        while (stack.isNotEmpty()) {
            when (val top = stack.last()) {
                is RootFrame -> {
                    skipSeps()
                    if (peek().kind == CallTokenKind.EOF) return CallFile(top.statements)
                    startExpr(top.depth)
                }
                is BlockFrame -> {
                    skipSeps()
                    val cur = peek()
                    when (cur.kind) {
                        CallTokenKind.RBRACE -> {
                            pos++
                            stack.removeLast()
                            val blk = CallValue.Block(top.statements)
                            val p = stack.lastOrNull()
                            if (p is PendingTrailingCall) {
                                stack.removeLast()
                                deliver(CallValue.Call(CallExpr(p.name, p.args, blk, p.offset)))
                            } else deliver(blk)
                        }
                        CallTokenKind.EOF -> fail("Unclosed '{' block in call syntax", cur)
                        else -> {
                            if (cur.kind == CallTokenKind.COMMA) {
                                pos++
                                skipSeps()
                            }
                            if (peek().kind != CallTokenKind.RBRACE) startExpr(top.depth)
                        }
                    }
                }
                is ModifierFrame -> {
                    val saved = pos
                    skipNewlines()
                    if (peek().kind == CallTokenKind.DOT) {
                        pos++
                        skipNewlines()
                        val opTok =
                            peek().takeIf { it.kind == CallTokenKind.IDENT }
                                ?: fail("Expected modifier op name after '.'")
                        pos++
                        skipNewlines()
                        if (peek().kind != CallTokenKind.LPAREN)
                            fail("Expected '(' after Modifier.${opTok.lexeme}")
                        pos++
                        stack.addLast(ModArgsFrame(top, opTok.lexeme, opTok.offset, top.depth + 1))
                    } else {
                        pos = saved
                        stack.removeLast()
                        deliver(CallValue.ModifierChain(top.ops))
                    }
                }
                is CallArgsFrame -> {
                    skipNewlines()
                    val cur = peek()
                    when {
                        cur.kind == CallTokenKind.RPAREN -> {
                            pos++
                            stack.removeLast()
                            val saved = pos
                            skipNewlines()
                            if (peek().kind == CallTokenKind.LBRACE) {
                                checkDepth(top.depth, peek())
                                pos++
                                stack.addLast(
                                    PendingTrailingCall(
                                        top.name,
                                        top.args,
                                        top.offset,
                                        top.depth - 1,
                                    )
                                )
                                stack.addLast(BlockFrame(top.depth))
                            } else {
                                pos = saved
                                deliver(
                                    CallValue.Call(CallExpr(top.name, top.args, null, top.offset))
                                )
                            }
                        }
                        cur.kind == CallTokenKind.EOF ->
                            fail("Unclosed '(' in call to ${top.name}", cur)
                        !top.expectArgOrEnd -> {
                            if (cur.kind != CallTokenKind.COMMA)
                                fail("Expected ',' or ')' in call to ${top.name}", cur)
                            pos++
                            top.expectArgOrEnd = true
                        }
                        else -> {
                            if (
                                cur.kind == CallTokenKind.IDENT && peek(1).kind == CallTokenKind.EQ
                            ) {
                                pos += 2
                                top.pendingArgName = cur.lexeme
                            } else {
                                if (top.seenNamed)
                                    fail(
                                        "Positional argument cannot follow a named argument in ${top.name}",
                                        cur,
                                    )
                                top.pendingArgName = null
                            }
                            startExpr(top.depth)
                        }
                    }
                }
                is ModArgsFrame -> {
                    skipNewlines()
                    val cur = peek()
                    when {
                        cur.kind == CallTokenKind.RPAREN -> {
                            pos++
                            stack.removeLast()
                            top.modFrame.ops.add(ModifierOpCall(top.opName, top.args))
                        }
                        cur.kind == CallTokenKind.EOF ->
                            fail("Unclosed '(' in Modifier.${top.opName}", cur)
                        !top.expectArgOrEnd -> {
                            if (cur.kind != CallTokenKind.COMMA)
                                fail("Expected ',' or ')' in Modifier.${top.opName}", cur)
                            pos++
                            top.expectArgOrEnd = true
                        }
                        else -> {
                            top.pendingArgName =
                                if (
                                    cur.kind == CallTokenKind.IDENT &&
                                        peek(1).kind == CallTokenKind.EQ
                                ) {
                                    pos += 2
                                    cur.lexeme
                                } else null
                            startExpr(top.depth)
                        }
                    }
                }
                is ListFrame -> {
                    skipNewlines()
                    val cur = peek()
                    val close =
                        if (top.isParenList) CallTokenKind.RPAREN else CallTokenKind.RBRACKET
                    when {
                        cur.kind == close -> {
                            pos++
                            stack.removeLast()
                            deliver(CallValue.ListLit(top.items))
                        }
                        cur.kind == CallTokenKind.EOF -> fail("Unclosed list literal", cur)
                        !top.expectItemOrEnd -> {
                            if (cur.kind != CallTokenKind.COMMA)
                                fail("Expected ',' or list closer", cur)
                            pos++
                            top.expectItemOrEnd = true
                        }
                        else -> startExpr(top.depth)
                    }
                }
                is MapFrame -> {
                    val prevTok = if (pos > 0) tokens[pos - 1] else null
                    val beforeSkip = pos
                    skipNewlines()
                    val skippedNl = prevTok?.kind == CallTokenKind.NEWLINE || pos > beforeSkip
                    val cur = peek()
                    when {
                        cur.kind == top.closeKind -> {
                            pos++
                            stack.removeLast()
                            deliver(CallValue.MapLit(top.entries))
                        }
                        cur.kind == CallTokenKind.EOF -> fail("Unclosed object literal", cur)
                        !top.expectKeyOrEnd -> {
                            if (cur.kind == CallTokenKind.COMMA || cur.kind == CallTokenKind.SEMI) {
                                pos++
                                top.expectKeyOrEnd = true
                            } else if (skippedNl) top.expectKeyOrEnd = true
                            else fail("Expected ',' or '}' in object literal", cur)
                        }
                        else -> {
                            if (cur.kind != CallTokenKind.IDENT && cur.kind != CallTokenKind.STRING)
                                fail("Expected map key", cur)
                            val sep = peek(1)
                            if (sep.kind != CallTokenKind.COLON && sep.kind != CallTokenKind.EQ) {
                                val safeKey = sanitizeEchoed(cur.lexeme, limits.maxEchoedValueChars)
                                fail("Expected ':' or '=' after key '$safeKey'", sep)
                            }
                            pos += 2
                            top.pendingKey = cur.lexeme
                            startExpr(top.depth)
                        }
                    }
                }
                is ConcatFrame -> startExpr(top.depth)
                is PendingTrailingCall -> fail("Unexpected trailing block state")
            }
        }
        return CallFile(emptyList())
    }

    private fun parseNumberValue(raw: String): CallValue.Num {
        val trimmed =
            if (raw.endsWith('f') || raw.endsWith('F') || raw.endsWith('L')) raw.dropLast(1)
            else raw
        val isInt =
            !raw.endsWith('f') &&
                !raw.endsWith('F') &&
                '.' !in trimmed &&
                'e' !in trimmed &&
                'E' !in trimmed
        val longVal = if (isInt) trimmed.toLongOrNull() else null
        return CallValue.Num(raw, isInt && longVal != null, longVal, trimmed.toDoubleOrNull())
    }
}
