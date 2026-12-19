package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.compile.StructureCompileMode
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.TsxToIrCompiler
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.directjson.stripFence
import dev.fediim.anysdui.agent.format.tsx.TsxPromptGenerator.Companion.TSX_CLOSE_TAG
import dev.fediim.anysdui.agent.format.tsx.TsxPromptGenerator.Companion.TSX_OPEN_TAG
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.builtins.ListSerializer

/**
 * Non-streaming atomic [Parser] scanning `<a2ui-tsx>` blocks outside quoted strings and comments,
 * stripping optional markdown fences, and lowering static TSX via [TsxToIrCompiler].
 *
 * [Invariant] Refuses unclosed blocks, limit breaches, JS-eval constructs, and `STRICT` validation
 * failures with a cause-free [A2uiParseException] carrying sanitized diagnostics.
 */
class TsxParser(
    catalogs: List<RcCatalog>,
    compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val preserveExplicitIds: Boolean = true,
    baseMessages: List<A2uiMessage> = emptyList(),
    private val limits: AgentLimits = AgentLimits(),
) : Parser {
    private val baseList: List<A2uiMessage> = baseMessages.toList()
    private val compiler = TsxToIrCompiler(catalogs, compositeRegistry, limits)

    override val supportsStreaming: Boolean
        get() = false

    override fun hasFormatContent(content: String, complete: Boolean): Boolean {
        val openIdx = content.indexOf(TSX_OPEN_TAG)
        if (openIdx < 0) return false
        return if (complete)
            findCloseTagOutsideStringOrComment(content, openIdx + TSX_OPEN_TAG.length) >= 0
        else true
    }

    override fun wrap(blocks: List<RawResponsePart>): String =
        blocks.joinToString("\n") { raw ->
            when (val part = raw.part) {
                is TextPart -> part.text
                is RawA2uiPart -> "$TSX_OPEN_TAG\n${part.a2uiRaw}\n$TSX_CLOSE_TAG"
            }
        }

    override fun unwrap(content: String): List<RawResponsePart> {
        if (content.length > limits.maxResponseChars) {
            throw A2uiParseException(
                "Response exceeds maxResponseChars (${limits.maxResponseChars})"
            )
        }
        val parts = ArrayList<RawResponsePart>()
        var cursor = 0
        while (cursor < content.length) {
            val openIdx = content.indexOf(TSX_OPEN_TAG, cursor)
            if (openIdx < 0) {
                val tail = content.substring(cursor).trim()
                if (tail.isNotEmpty()) parts += RawResponsePart(TextPart(tail))
                break
            }
            val before = content.substring(cursor, openIdx).trim()
            if (before.isNotEmpty()) parts += RawResponsePart(TextPart(before))
            val bodyStart = openIdx + TSX_OPEN_TAG.length
            val closeIdx = findCloseTagOutsideStringOrComment(content, bodyStart)
            if (closeIdx < 0) {
                throw A2uiParseException("Unclosed $TSX_OPEN_TAG block")
            }
            val rawBody = content.substring(bodyStart, closeIdx)
            if (rawBody.length > limits.maxBlockChars) {
                throw A2uiParseException(
                    "TSX block exceeds maxBlockChars (${limits.maxBlockChars})"
                )
            }
            parts += RawResponsePart(RawA2uiPart(stripFence(rawBody)), isFinal = true)
            cursor = closeIdx + TSX_CLOSE_TAG.length
        }
        return parts
    }

    override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart> {
        if (!wrapped && content.length > limits.maxResponseChars) {
            throw A2uiParseException(
                "Response exceeds maxResponseChars (${limits.maxResponseChars})"
            )
        }
        return super.parseResponse(content, wrapped)
    }

    override fun compile(formatContent: String): List<A2uiMessage> {
        if (formatContent.length > limits.maxBlockChars) {
            throw A2uiParseException("TSX block exceeds maxBlockChars (${limits.maxBlockChars})")
        }
        val trimmed = stripFence(formatContent)
        val isEdit = baseList.isNotEmpty() && !trimmed.lstripStartsWithSurface()
        val options =
            StructureCompileOptions(
                mode = if (isEdit) StructureCompileMode.EDIT else StructureCompileMode.CREATE,
                preserveExplicitIds = preserveExplicitIds,
                baseMessages = if (isEdit) baseList else emptyList(),
            )
        return try {
            compiler.compile(trimmed, options).messages
        } catch (ex: StructureCompileException) {
            throw A2uiParseException(sanitizeEchoed(ex.message ?: "TSX compilation failed", 200))
        }
    }

    override fun decompile(a2uiPayload: List<A2uiMessage>): String =
        A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), a2uiPayload)

    private fun String.lstripStartsWithSurface(): Boolean =
        try {
            val tok = TsxTokenizer(this, limits)
            var pos = 0
            var braceDepth = 0
            var brackDepth = 0
            var parenDepth = 0
            while (pos < length) {
                val t = tok.nextToken(pos)
                pos = t.end
                when (t.kind) {
                    TsxTokenKind.LBRACE -> braceDepth++
                    TsxTokenKind.RBRACE -> if (braceDepth > 0) braceDepth-- else return false
                    TsxTokenKind.LBRACK -> brackDepth++
                    TsxTokenKind.RBRACK -> if (brackDepth > 0) brackDepth-- else return false
                    TsxTokenKind.LPAREN -> parenDepth++
                    TsxTokenKind.RPAREN -> if (parenDepth > 0) parenDepth-- else return false
                    TsxTokenKind.LT ->
                        if (braceDepth == 0 && brackDepth == 0 && parenDepth == 0) {
                            val tag = tok.nextToken(t.end)
                            return tag.kind == TsxTokenKind.IDENT && tag.lexeme == "Surface"
                        }
                    TsxTokenKind.FRAG_OPEN ->
                        if (braceDepth == 0 && brackDepth == 0 && parenDepth == 0) return false
                    TsxTokenKind.EOF -> return false
                    else -> Unit
                }
            }
            false
        } catch (_: StructureCompileException) {
            false
        }

    private fun findCloseTagOutsideStringOrComment(content: String, from: Int): Int {
        var quote = '\u0000'
        var inLineComment = false
        var inBlockComment = false
        var i = from
        val n = content.length
        while (i < n) {
            val c = content[i]
            when {
                inLineComment -> if (c == '\n') inLineComment = false
                inBlockComment ->
                    if (c == '*' && i + 1 < n && content[i + 1] == '/') {
                        inBlockComment = false
                        i++
                    }
                quote != '\u0000' -> {
                    if (c == '\\') i++ else if (c == quote) quote = '\u0000'
                }
                c == '"' || c == '\'' || c == '`' -> quote = c
                c == '/' && i + 1 < n && content[i + 1] == '/' -> {
                    inLineComment = true
                    i++
                }
                c == '/' && i + 1 < n && content[i + 1] == '*' -> {
                    inBlockComment = true
                    i++
                }
                c == '<' && content.startsWith(TSX_CLOSE_TAG, i) -> return i
            }
            i++
        }
        return -1
    }
}
