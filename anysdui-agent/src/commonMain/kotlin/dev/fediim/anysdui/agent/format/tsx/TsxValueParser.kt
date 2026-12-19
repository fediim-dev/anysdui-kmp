package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.compileError
import dev.fediim.anysdui.agent.sanitizeEchoed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private sealed interface ValFrame {
    class Arr(
        val items: MutableList<TsxValue>,
        var maxChildDepth: Int = 0,
        var nodeWeight: Int = 1,
    ) : ValFrame

    class Obj(
        val entries: LinkedHashMap<String, TsxValue>,
        var key: String?,
        var maxChildDepth: Int = 0,
        var nodeWeight: Int = 1,
    ) : ValFrame
}

private fun extraValueDepth(v: TsxValue): Int =
    when (v) {
        is TsxValue.Arr -> v.maxDepth
        is TsxValue.Obj -> v.maxDepth
        else -> 0
    }

private fun valueNodeCount(v: TsxValue): Int =
    when (v) {
        is TsxValue.Arr -> v.nodeCount
        is TsxValue.Obj -> v.nodeCount
        else -> 1
    }

internal fun parseStaticTsxValue(
    tok: TsxTokenizer,
    startPos: Int,
    consts: Map<String, TsxValue>,
    itemParam: String?,
    indexParam: String?,
    baseDepth: Int,
    limits: AgentLimits,
): Pair<TsxValue, Int> {
    val frames = ArrayDeque<ValFrame>()
    var result: TsxValue? = null
    var pos = startPos
    var wantKeyOrEnd = false
    var wantValOrEnd = true

    fun attach(initialVal: TsxValue, initialAfterPos: Int): Boolean {
        var curVal = initialVal
        var curAfter = initialAfterPos
        while (true) {
            val valExtraDepth = extraValueDepth(curVal)
            if (baseDepth + frames.size + valExtraDepth > limits.maxJsonDepth) {
                compileError(
                    "/",
                    "value depth exceeds maxJsonDepth (${limits.maxJsonDepth})",
                    limits,
                )
            }
            if (frames.isEmpty()) {
                if (valueNodeCount(curVal) > limits.maxBlockChars) {
                    compileError(
                        "/",
                        "static value expansion exceeds maxBlockChars (${limits.maxBlockChars})",
                        limits,
                    )
                }
                result = curVal
                pos = curAfter
                return true
            }
            val next = tok.nextToken(curAfter)
            val valWeight = valueNodeCount(curVal)
            when (val top = frames.last()) {
                is ValFrame.Arr -> {
                    top.items += curVal
                    if (valExtraDepth > top.maxChildDepth) top.maxChildDepth = valExtraDepth
                    top.nodeWeight += valWeight
                    if (top.nodeWeight > limits.maxBlockChars) {
                        compileError(
                            "/",
                            "static value expansion exceeds maxBlockChars (${limits.maxBlockChars})",
                            limits,
                        )
                    }
                    when (next.kind) {
                        TsxTokenKind.COMMA -> {
                            pos = next.end
                            wantValOrEnd = true
                            return false
                        }
                        TsxTokenKind.RBRACK -> {
                            frames.removeLast()
                            curVal = TsxValue.Arr(top.items, 1 + top.maxChildDepth, top.nodeWeight)
                            curAfter = next.end
                        }
                        else -> compileError("/", "expected ',' or ']' in array literal", limits)
                    }
                }
                is ValFrame.Obj -> {
                    top.entries[top.key ?: compileError("/", "missing object key", limits)] = curVal
                    top.key = null
                    if (valExtraDepth > top.maxChildDepth) top.maxChildDepth = valExtraDepth
                    top.nodeWeight += valWeight
                    if (top.nodeWeight > limits.maxBlockChars) {
                        compileError(
                            "/",
                            "static value expansion exceeds maxBlockChars (${limits.maxBlockChars})",
                            limits,
                        )
                    }
                    when (next.kind) {
                        TsxTokenKind.COMMA -> {
                            pos = next.end
                            wantKeyOrEnd = true
                            return false
                        }
                        TsxTokenKind.RBRACE -> {
                            frames.removeLast()
                            curVal =
                                TsxValue.Obj(top.entries, 1 + top.maxChildDepth, top.nodeWeight)
                            curAfter = next.end
                        }
                        else -> compileError("/", "expected ',' or '}' in object literal", limits)
                    }
                }
            }
        }
    }

    while (true) {
        val t = tok.nextToken(pos)
        val top = frames.lastOrNull()
        if (top is ValFrame.Obj && wantKeyOrEnd) {
            if (t.kind == TsxTokenKind.RBRACE) {
                frames.removeLast()
                wantKeyOrEnd = false
                if (attach(TsxValue.Obj(top.entries, 1 + top.maxChildDepth, top.nodeWeight), t.end))
                    break
                continue
            }
            if (t.kind != TsxTokenKind.IDENT && t.kind != TsxTokenKind.STRING) {
                compileError("/", "invalid or spread object key in static TSX", limits)
            }
            top.key = t.lexeme
            pos =
                expectTsxToken(tok, t.end, TsxTokenKind.COLON, "expected ':' after key", limits).end
            wantKeyOrEnd = false
            wantValOrEnd = true
            continue
        }
        if (top is ValFrame.Arr && wantValOrEnd && t.kind == TsxTokenKind.RBRACK) {
            frames.removeLast()
            wantValOrEnd = false
            if (attach(TsxValue.Arr(top.items, 1 + top.maxChildDepth, top.nodeWeight), t.end)) break
            continue
        }
        wantValOrEnd = false
        val (atom, afterAtom) =
            when (t.kind) {
                TsxTokenKind.LBRACK -> {
                    if (baseDepth + frames.size + 1 > limits.maxJsonDepth) {
                        compileError("/", "value depth exceeds maxJsonDepth", limits)
                    }
                    frames.addLast(ValFrame.Arr(ArrayList()))
                    pos = t.end
                    wantValOrEnd = true
                    continue
                }
                TsxTokenKind.LBRACE -> {
                    if (baseDepth + frames.size + 1 > limits.maxJsonDepth) {
                        compileError("/", "value depth exceeds maxJsonDepth", limits)
                    }
                    frames.addLast(ValFrame.Obj(LinkedHashMap(), null))
                    pos = t.end
                    wantKeyOrEnd = true
                    continue
                }
                TsxTokenKind.STRING -> TsxValue.Str(t.lexeme) to t.end
                TsxTokenKind.NUMBER ->
                    (t.lexeme.toDoubleOrNull()?.let { TsxValue.Num(it, t.lexeme) }
                        ?: compileError("/", "invalid numeric literal", limits)) to t.end
                TsxTokenKind.IDENT -> parseTsxIdent(tok, t, consts, itemParam, indexParam, limits)
                else ->
                    compileError(
                        "/",
                        "dynamic expression '${sanitizeEchoed(t.lexeme, limits.maxEchoedValueChars)}' is not permitted in static TSX",
                        limits,
                    )
            }
        val peek = tok.nextToken(afterAtom)
        if (
            peek.kind == TsxTokenKind.OPERATOR ||
                peek.kind == TsxTokenKind.ARROW ||
                peek.kind == TsxTokenKind.LPAREN
        ) {
            compileError("/", "operators and dynamic calls are not permitted in static TSX", limits)
        }
        if (attach(atom, afterAtom)) break
    }
    return (result ?: compileError("/", "missing expression value", limits)) to pos
}

private fun parseTsxIdent(
    tok: TsxTokenizer,
    ident: TsxToken,
    consts: Map<String, TsxValue>,
    itemParam: String?,
    indexParam: String?,
    limits: AgentLimits,
): Pair<TsxValue, Int> {
    val name = ident.lexeme
    if (name in TSX_FORBIDDEN_NAMES) {
        compileError("/", "forbidden JS call '$name' in static TSX", limits)
    }
    val after = tok.nextToken(ident.end)
    if (name == "data" && after.kind == TsxTokenKind.LPAREN) {
        val path =
            expectTsxToken(
                tok,
                after.end,
                TsxTokenKind.STRING,
                "data(...) requires string path",
                limits,
            )
        val closeP =
            expectTsxToken(tok, path.end, TsxTokenKind.RPAREN, "data(...) expects one arg", limits)
        return TsxValue.DataRef(path.lexeme) to closeP.end
    }
    if (after.kind == TsxTokenKind.LPAREN) {
        compileError("/", "function call '$name(...)' is not permitted in static TSX", limits)
    }
    return when {
        name == "true" -> TsxValue.Bool(true) to ident.end
        name == "false" -> TsxValue.Bool(false) to ident.end
        name == "null" -> TsxValue.NullVal to ident.end
        itemParam != null && name == itemParam -> {
            val segs = ArrayList<String>()
            var p = ident.end
            while (true) {
                val dot = tok.nextToken(p)
                if (dot.kind != TsxTokenKind.DOT) break
                val seg =
                    expectTsxToken(
                        tok,
                        dot.end,
                        TsxTokenKind.IDENT,
                        "expected property after '.'",
                        limits,
                    )
                segs += seg.lexeme
                p = seg.end
            }
            TsxValue.ItemFieldRef(name, segs) to p
        }
        indexParam != null && name == indexParam -> TsxValue.IndexRef(name) to ident.end
        name in consts -> consts.getValue(name) to ident.end
        else ->
            compileError(
                "/",
                "unknown identifier '${sanitizeEchoed(name, limits.maxEchoedValueChars)}'",
                limits,
            )
    }
}

internal fun expectTsxToken(
    tok: TsxTokenizer,
    pos: Int,
    kind: TsxTokenKind,
    msg: String,
    limits: AgentLimits,
): TsxToken {
    val t = tok.nextToken(pos)
    if (t.kind != kind) compileError("/", msg, limits)
    return t
}

internal val TSX_FORBIDDEN_NAMES =
    setOf("eval", "Function", "import", "require", "window", "document", "globalThis")

internal class TsxMapHeader(
    val path: String,
    val itemParam: String,
    val indexParam: String?,
    val parentWrapped: Boolean,
    val bodyStart: Int,
)

internal fun tryParseTsxMapHeader(
    tok: TsxTokenizer,
    first: TsxToken,
    limits: AgentLimits,
): TsxMapHeader? {
    if (first.kind != TsxTokenKind.IDENT || first.lexeme != "data") return null
    val lp = tok.nextToken(first.end).takeIf { it.kind == TsxTokenKind.LPAREN } ?: return null
    val pathTok = tok.nextToken(lp.end).takeIf { it.kind == TsxTokenKind.STRING } ?: return null
    val rp = tok.nextToken(pathTok.end).takeIf { it.kind == TsxTokenKind.RPAREN } ?: return null
    val dot = tok.nextToken(rp.end).takeIf { it.kind == TsxTokenKind.DOT } ?: return null
    val mapTok =
        expectTsxToken(tok, dot.end, TsxTokenKind.IDENT, "expected .map on data(...)", limits)
    if (mapTok.lexeme != "map")
        compileError("/", "only .map(...) is permitted on data(\"...\")", limits)
    val mapLp = expectTsxToken(tok, mapTok.end, TsxTokenKind.LPAREN, ".map requires '('", limits)
    val pStart = tok.nextToken(mapLp.end)
    val itemParam: String
    var indexParam: String? = null
    val afterParams: Int
    if (pStart.kind == TsxTokenKind.LPAREN) {
        val iTok =
            expectTsxToken(
                tok,
                pStart.end,
                TsxTokenKind.IDENT,
                ".map item param must be ident",
                limits,
            )
        itemParam = iTok.lexeme
        val next = tok.nextToken(iTok.end)
        afterParams =
            when (next.kind) {
                TsxTokenKind.COMMA -> {
                    val idx =
                        expectTsxToken(
                            tok,
                            next.end,
                            TsxTokenKind.IDENT,
                            ".map index param must be ident",
                            limits,
                        )
                    indexParam = idx.lexeme
                    expectTsxToken(
                            tok,
                            idx.end,
                            TsxTokenKind.RPAREN,
                            "expected ')' after .map params",
                            limits,
                        )
                        .end
                }
                TsxTokenKind.RPAREN -> next.end
                else -> compileError("/", "malformed .map parameter list", limits)
            }
    } else if (pStart.kind == TsxTokenKind.IDENT) {
        itemParam = pStart.lexeme
        afterParams = pStart.end
    } else {
        compileError("/", "malformed .map callback", limits)
    }
    val arrow =
        expectTsxToken(tok, afterParams, TsxTokenKind.ARROW, ".map callback must use '=>'", limits)
    val probe = tok.nextToken(arrow.end)
    val wrapped = probe.kind == TsxTokenKind.LPAREN
    return TsxMapHeader(
        pathTok.lexeme,
        itemParam,
        indexParam,
        wrapped,
        if (wrapped) probe.end else arrow.end,
    )
}

private sealed interface StaticLowerFrame {
    class Arr(val items: List<TsxValue>, var idx: Int, val out: ArrayList<JsonElement>) :
        StaticLowerFrame

    class Obj(
        val entries: List<Map.Entry<String, TsxValue>>,
        var idx: Int,
        val out: LinkedHashMap<String, JsonElement>,
    ) : StaticLowerFrame
}

internal fun lowerTsxStaticValue(
    rootValue: TsxValue,
    limits: AgentLimits,
    budgetUsed: IntArray,
): JsonElement {
    val stack = ArrayDeque<StaticLowerFrame>()

    fun scalarOrPush(v: TsxValue): JsonElement? {
        if (++budgetUsed[0] > limits.maxBlockChars) {
            compileError(
                "/",
                "static value expansion exceeds maxBlockChars (${limits.maxBlockChars})",
                limits,
            )
        }
        return when (v) {
            is TsxValue.Str -> JsonPrimitive(v.value)
            is TsxValue.Num ->
                if ('.' !in v.raw)
                    v.raw.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(v.value)
                else JsonPrimitive(v.value)
            is TsxValue.Bool -> JsonPrimitive(v.value)
            TsxValue.NullVal -> JsonNull
            is TsxValue.DataRef -> JsonObject(mapOf("@path" to JsonPrimitive(v.path)))
            is TsxValue.ItemFieldRef ->
                JsonObject(mapOf("@path" to JsonPrimitive(v.pathSegments.joinToString("/"))))
            is TsxValue.IndexRef -> JsonObject(mapOf("@path" to JsonPrimitive("@index")))
            is TsxValue.MapTemplate ->
                compileError("/", ".map(...) template is only valid as a container child", limits)
            is TsxValue.Arr -> {
                if (stack.size + 1 > limits.maxJsonDepth) {
                    compileError(
                        "/",
                        "value depth exceeds maxJsonDepth (${limits.maxJsonDepth})",
                        limits,
                    )
                }
                stack.addLast(StaticLowerFrame.Arr(v.items, 0, ArrayList(v.items.size)))
                null
            }
            is TsxValue.Obj -> {
                if (stack.size + 1 > limits.maxJsonDepth) {
                    compileError(
                        "/",
                        "value depth exceeds maxJsonDepth (${limits.maxJsonDepth})",
                        limits,
                    )
                }
                stack.addLast(
                    StaticLowerFrame.Obj(
                        v.entries.entries.toList(),
                        0,
                        LinkedHashMap(v.entries.size),
                    )
                )
                null
            }
        }
    }

    val immediate = scalarOrPush(rootValue)
    if (immediate != null) return immediate
    var completed: JsonElement? = null
    while (stack.isNotEmpty()) {
        when (val top = stack.last()) {
            is StaticLowerFrame.Arr -> {
                if (top.idx < top.items.size) {
                    val next = scalarOrPush(top.items[top.idx++]) ?: continue
                    top.out.add(next)
                } else {
                    stack.removeLast()
                    val finished = JsonArray(top.out)
                    when (val parent = stack.lastOrNull()) {
                        is StaticLowerFrame.Arr -> parent.out.add(finished)
                        is StaticLowerFrame.Obj ->
                            parent.out[parent.entries[parent.idx - 1].key] = finished
                        null -> completed = finished
                    }
                }
            }
            is StaticLowerFrame.Obj -> {
                if (top.idx < top.entries.size) {
                    val entry = top.entries[top.idx++]
                    val next = scalarOrPush(entry.value) ?: continue
                    top.out[entry.key] = next
                } else {
                    stack.removeLast()
                    val finished = JsonObject(top.out)
                    when (val parent = stack.lastOrNull()) {
                        is StaticLowerFrame.Arr -> parent.out.add(finished)
                        is StaticLowerFrame.Obj ->
                            parent.out[parent.entries[parent.idx - 1].key] = finished
                        null -> completed = finished
                    }
                }
            }
        }
    }
    return completed ?: JsonNull
}
