package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.compileError
import dev.fediim.anysdui.agent.sanitizeEchoed

private sealed interface JsxFrame {
    val children: MutableList<TsxNode>

    class Element(val element: TsxElement) : JsxFrame {
        override val children
            get() = element.children
    }

    class Fragment(val fragment: TsxFragment) : JsxFrame {
        override val children
            get() = fragment.children
    }

    class MapBody(
        val path: String,
        val itemParam: String,
        val indexParam: String?,
        val parentWrapped: Boolean,
        val prevItem: String?,
        val prevIndex: String?,
    ) : JsxFrame {
        override val children: MutableList<TsxNode> = ArrayList(1)
    }
}

/**
 * Iterative, stack-based TSX AST parser (zero Kotlin recursion) enforcing [AgentLimits].
 *
 * [Invariant] Refuses JS function calls outside `data("/path")` and `.map(...)`, arrows outside
 * `.map(...)`, binary operators, spreads, `import`, `<script>`, and mismatched tags with cause-free
 * [dev.fediim.anysdui.agent.compile.StructureCompileException].
 */
internal class TsxAstParser(private val limits: AgentLimits) {

    fun parse(source: String): TsxDocument {
        val tok = TsxTokenizer(source, limits)
        val consts = LinkedHashMap<String, TsxValue>()
        var pos = tok.skipWsAndComments(0)
        while (pos < tok.length) {
            val t = tok.nextToken(pos)
            when (t.kind) {
                TsxTokenKind.IDENT ->
                    when (t.lexeme) {
                        "import" ->
                            compileError(
                                "/",
                                "import statements are not permitted in static TSX",
                                limits,
                            )
                        "const" -> {
                            val name =
                                expectTsxToken(
                                    tok,
                                    t.end,
                                    TsxTokenKind.IDENT,
                                    "const requires an identifier",
                                    limits,
                                )
                            if (name.lexeme in TSX_FORBIDDEN_NAMES) {
                                compileError("/", "reserved identifier '${name.lexeme}'", limits)
                            }
                            val eq =
                                expectTsxToken(
                                    tok,
                                    name.end,
                                    TsxTokenKind.EQ,
                                    "const requires '='",
                                    limits,
                                )
                            val (value, after) =
                                parseStaticTsxValue(tok, eq.end, consts, null, null, 1, limits)
                            consts[name.lexeme] = value
                            val semi = tok.nextToken(after)
                            pos = if (semi.kind == TsxTokenKind.SEMI) semi.end else after
                        }
                        else ->
                            compileError(
                                "/",
                                "unexpected statement '${sanitizeEchoed(t.lexeme, limits.maxEchoedValueChars)}'",
                                limits,
                            )
                    }
                TsxTokenKind.LT,
                TsxTokenKind.FRAG_OPEN -> {
                    val (root, afterRoot) = parseJsxTree(tok, t.start, consts)
                    var tail = tok.nextToken(afterRoot)
                    if (tail.kind == TsxTokenKind.SEMI) tail = tok.nextToken(tail.end)
                    if (tail.kind != TsxTokenKind.EOF) {
                        compileError(
                            "/",
                            "unexpected trailing tokens after root TSX element",
                            limits,
                        )
                    }
                    return TsxDocument(consts, root)
                }
                TsxTokenKind.EOF -> break
                else -> compileError("/", "expected const declaration or root TSX element", limits)
            }
        }
        compileError("/", "TSX input contains no root element", limits)
    }

    private fun parseJsxTree(
        tok: TsxTokenizer,
        startPos: Int,
        consts: Map<String, TsxValue>,
    ): Pair<TsxNode, Int> {
        val stack = ArrayDeque<JsxFrame>()
        var root: TsxNode? = null
        var componentCount = 0
        var activeItem: String? = null
        var activeIndex: String? = null

        fun attach(node: TsxNode) {
            if (stack.isEmpty()) root = node else stack.last().children += node
        }

        fun checkDepth(d: Int) {
            if (d > limits.maxJsonDepth) {
                compileError(
                    "/",
                    "TSX nesting exceeds maxJsonDepth (${limits.maxJsonDepth})",
                    limits,
                )
            }
        }

        fun openTag(openTok: TsxToken): Int {
            if (openTok.kind == TsxTokenKind.FRAG_OPEN) {
                checkDepth(stack.size + 1)
                stack.addLast(JsxFrame.Fragment(TsxFragment()))
                return openTok.end
            }
            val tagTok =
                expectTsxToken(
                    tok,
                    openTok.end,
                    TsxTokenKind.IDENT,
                    "expected JSX tag name after '<'",
                    limits,
                )
            val tag = tagTok.lexeme
            if (tag.equals("script", ignoreCase = true)) {
                compileError("/", "<script> tags are forbidden in static TSX", limits)
            }
            if (
                tag != "Surface" &&
                    tag != "Edit" &&
                    ++componentCount > limits.maxComponentsPerSurface
            ) {
                compileError(
                    "/",
                    "TSX element count exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface})",
                    limits,
                )
            }
            checkDepth(stack.size + 1)
            val attrs = LinkedHashMap<String, TsxValue>()
            var p = tagTok.end
            while (true) {
                val t = tok.nextToken(p)
                when (t.kind) {
                    TsxTokenKind.SLASH_GT -> {
                        attach(TsxElement(tag, attrs))
                        return t.end
                    }
                    TsxTokenKind.GT -> {
                        stack.addLast(JsxFrame.Element(TsxElement(tag, attrs)))
                        return t.end
                    }
                    TsxTokenKind.IDENT -> {
                        val next = tok.nextToken(t.end)
                        if (next.kind == TsxTokenKind.EQ) {
                            val vTok = tok.nextToken(next.end)
                            p =
                                when (vTok.kind) {
                                    TsxTokenKind.STRING -> {
                                        attrs[t.lexeme] = TsxValue.Str(vTok.lexeme)
                                        vTok.end
                                    }
                                    TsxTokenKind.LBRACE -> {
                                        val (v, afterV) =
                                            parseStaticTsxValue(
                                                tok,
                                                vTok.end,
                                                consts,
                                                activeItem,
                                                activeIndex,
                                                stack.size + 1,
                                                limits,
                                            )
                                        attrs[t.lexeme] = v
                                        expectTsxToken(
                                                tok,
                                                afterV,
                                                TsxTokenKind.RBRACE,
                                                "expected '}' after attr",
                                                limits,
                                            )
                                            .end
                                    }
                                    else ->
                                        compileError(
                                            "/",
                                            "attribute '${t.lexeme}' must be string or '{...}'",
                                            limits,
                                        )
                                }
                        } else {
                            attrs[t.lexeme] = TsxValue.Bool(true)
                            p = t.end
                        }
                    }
                    else -> compileError("/", "unexpected token in <$tag> attributes", limits)
                }
            }
        }

        fun closeMapBodies(afterPos: Int): Int {
            var p = afterPos
            while (stack.isNotEmpty() && stack.last() is JsxFrame.MapBody) {
                val f = stack.removeLast() as JsxFrame.MapBody
                activeItem = f.prevItem
                activeIndex = f.prevIndex
                val body =
                    f.children.singleOrNull() as? TsxElement
                        ?: compileError("/", ".map(...) body must be a single JSX element", limits)
                if (f.parentWrapped) {
                    p =
                        expectTsxToken(
                                tok,
                                p,
                                TsxTokenKind.RPAREN,
                                "expected ')' closing .map body",
                                limits,
                            )
                            .end
                }
                p =
                    expectTsxToken(
                            tok,
                            p,
                            TsxTokenKind.RPAREN,
                            "expected ')' closing .map(...)",
                            limits,
                        )
                        .end
                p =
                    expectTsxToken(
                            tok,
                            p,
                            TsxTokenKind.RBRACE,
                            "expected '}' closing .map expr",
                            limits,
                        )
                        .end
                attach(TsxExprChild(TsxValue.MapTemplate(f.path, f.itemParam, f.indexParam, body)))
            }
            return p
        }

        var pos = openTag(tok.nextToken(startPos))
        while (stack.isNotEmpty()) {
            val scan = tok.scanJsxBody(pos)
            when (scan.kind) {
                JsxBodyKind.TEXT -> {
                    stack.last().children += TsxText(scan.text)
                    pos = scan.nextPos
                }
                JsxBodyKind.EXPR_OPEN -> {
                    val map = tryParseTsxMapHeader(tok, tok.nextToken(scan.nextPos), limits)
                    if (map != null) {
                        checkDepth(stack.size + 1)
                        stack.addLast(
                            JsxFrame.MapBody(
                                map.path,
                                map.itemParam,
                                map.indexParam,
                                map.parentWrapped,
                                activeItem,
                                activeIndex,
                            )
                        )
                        activeItem = map.itemParam
                        activeIndex = map.indexParam
                        val open =
                            expectTsxToken(
                                tok,
                                map.bodyStart,
                                TsxTokenKind.LT,
                                ".map(...) must return JSX",
                                limits,
                            )
                        pos = closeMapBodies(openTag(open))
                    } else {
                        val (v, afterV) =
                            parseStaticTsxValue(
                                tok,
                                scan.nextPos,
                                consts,
                                activeItem,
                                activeIndex,
                                stack.size + 1,
                                limits,
                            )
                        pos =
                            expectTsxToken(
                                    tok,
                                    afterV,
                                    TsxTokenKind.RBRACE,
                                    "expected '}' closing JSX expr",
                                    limits,
                                )
                                .end
                        stack.last().children += TsxExprChild(v)
                    }
                }
                JsxBodyKind.TAG_OR_EOF -> {
                    val t = tok.nextToken(scan.nextPos)
                    when (t.kind) {
                        TsxTokenKind.LT,
                        TsxTokenKind.FRAG_OPEN -> pos = closeMapBodies(openTag(t))
                        TsxTokenKind.LT_SLASH -> {
                            val name =
                                expectTsxToken(
                                    tok,
                                    t.end,
                                    TsxTokenKind.IDENT,
                                    "malformed closing tag",
                                    limits,
                                )
                            val gt =
                                expectTsxToken(
                                    tok,
                                    name.end,
                                    TsxTokenKind.GT,
                                    "malformed closing tag",
                                    limits,
                                )
                            val frame =
                                stack.removeLast() as? JsxFrame.Element
                                    ?: compileError(
                                        "/",
                                        "unexpected closing tag </${name.lexeme}>",
                                        limits,
                                    )
                            if (frame.element.tag != name.lexeme) {
                                compileError(
                                    "/",
                                    "mismatched closing tag </${name.lexeme}> for <${frame.element.tag}>",
                                    limits,
                                )
                            }
                            attach(frame.element)
                            pos = closeMapBodies(gt.end)
                        }
                        TsxTokenKind.FRAG_CLOSE -> {
                            val frame =
                                stack.removeLast() as? JsxFrame.Fragment
                                    ?: compileError("/", "unexpected closing fragment </>", limits)
                            attach(frame.fragment)
                            pos = closeMapBodies(t.end)
                        }
                        TsxTokenKind.EOF ->
                            compileError("/", "unclosed TSX element before end of input", limits)
                        else -> compileError("/", "unexpected token in TSX body", limits)
                    }
                }
            }
        }
        return (root ?: compileError("/", "TSX input produced no root node", limits)) to pos
    }
}
