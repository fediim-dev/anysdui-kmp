package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * [Parser] for Compose-style call syntax blocks wrapped in `<a2ui-call>...</a2ui-call>` (with
 * dedicated Kotlin/Compose fence stripping and `STRICT` streaming support via
 * [PartialCallSyntaxSnapshot]).
 *
 * reversible · confirm at the tag gate
 */
class CallSyntaxParser(
    catalogs: List<RcCatalog>,
    compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val limits: AgentLimits = AgentLimits(),
    ontologyOverlays: List<OntologyOverlay> = emptyList(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
    private val options: CallSyntaxOptions = CallSyntaxOptions(),
) : Parser {

    private val compiler =
        CallSyntaxToIrCompiler(
            catalogs = catalogs.toList(),
            compositeRegistry = compositeRegistry,
            limits = limits,
            ontologyOverlays = ontologyOverlays,
            referencedDocuments = referencedDocuments,
        )
    private val partialSnapshot = PartialCallSyntaxSnapshot(catalogs.toList(), compiler, limits)

    private val streamBuffer = StringBuilder()
    private var totalStreamChars = 0
    private var streamWrapped: Boolean? = null
    private var streamInBlock = false
    private var streamFinished = false
    private var streamRefused = false
    private var lastPartialMessages: List<A2uiMessage>? = null
    private var currentHeaderOptions: CallSyntaxOptions = options

    override val supportsStreaming: Boolean
        get() = true

    override val isInBlock: Boolean
        get() = streamInBlock && !streamFinished && !streamRefused

    override fun hasFormatContent(content: String, complete: Boolean): Boolean {
        val openMatch = OPEN_CALL_TAG_REGEX.find(content) ?: return false
        if (!complete) return true
        return findCloseTagOutsideStrings(content, openMatch.range.last + 1) >= 0
    }

    override fun wrap(blocks: List<RawResponsePart>): String = buildString {
        for (raw in blocks) {
            when (val part = raw.part) {
                is TextPart -> append(part.text)
                is RawA2uiPart ->
                    append(CALL_SYNTAX_OPEN_TAG).append(part.a2uiRaw).append(CALL_SYNTAX_CLOSE_TAG)
            }
        }
    }

    override fun unwrap(content: String): List<RawResponsePart> {
        if (content.length > limits.maxResponseChars) {
            throw A2uiParseException(
                "Response exceeds maxResponseChars (${limits.maxResponseChars})."
            )
        }
        val parts = ArrayList<RawResponsePart>()
        var cursor = 0
        while (cursor < content.length) {
            val openMatch = OPEN_CALL_TAG_REGEX.find(content, startIndex = cursor)
            if (openMatch == null) {
                val tail = content.substring(cursor)
                if (tail.isNotEmpty()) parts.add(RawResponsePart(TextPart(tail)))
                break
            }
            if (openMatch.range.first > cursor) {
                parts.add(
                    RawResponsePart(TextPart(content.substring(cursor, openMatch.range.first)))
                )
            }
            val bodyStart = openMatch.range.last + 1
            val closeIdx = findCloseTagOutsideStrings(content, bodyStart)
            if (closeIdx < 0) {
                throw A2uiParseException(
                    "Unclosed <a2ui-call> block at offset ${openMatch.range.first}."
                )
            }
            parts.add(RawResponsePart(RawA2uiPart(content.substring(bodyStart, closeIdx))))
            cursor = closeIdx + CALL_SYNTAX_CLOSE_TAG.length
        }
        return parts
    }

    override fun compile(formatContent: String): List<A2uiMessage> =
        compileWithOptions(formatContent, options)

    override fun decompile(a2uiPayload: List<A2uiMessage>): String =
        CallSyntaxDecompiler(compiler.schemaIndex, limits).decompile(a2uiPayload)

    override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart> {
        if (content.length > limits.maxResponseChars) {
            throw A2uiParseException(
                "Response exceeds maxResponseChars (${limits.maxResponseChars})."
            )
        }
        if (!wrapped) return listOf(A2uiPart(compileWithOptions(content, options)))
        val out = ArrayList<ResponsePart>()
        var cursor = 0
        while (cursor < content.length) {
            val openMatch = OPEN_CALL_TAG_REGEX.find(content, startIndex = cursor)
            if (openMatch == null) {
                val tail = content.substring(cursor)
                if (tail.isNotEmpty()) out.add(TextPart(tail))
                break
            }
            if (openMatch.range.first > cursor) {
                out.add(TextPart(content.substring(cursor, openMatch.range.first)))
            }
            val headerOpts = mergeHeaderOptions(options, openMatch.value)
            val bodyStart = openMatch.range.last + 1
            val closeIdx = findCloseTagOutsideStrings(content, bodyStart)
            if (closeIdx < 0) {
                throw A2uiParseException(
                    "Unclosed <a2ui-call> block at offset ${openMatch.range.first}."
                )
            }
            out.add(
                A2uiPart(compileWithOptions(content.substring(bodyStart, closeIdx), headerOpts))
            )
            cursor = closeIdx + CALL_SYNTAX_CLOSE_TAG.length
        }
        return out
    }

    override fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart> {
        if (streamRefused || streamFinished) {
            throw A2uiParseException("CallSyntaxParser stream is already closed or refused.")
        }
        val expectedWrap = streamWrapped ?: wrapped.also { streamWrapped = it }
        if (expectedWrap != wrapped) {
            streamRefused = true
            throw A2uiParseException("Cannot change wrapped mode mid-stream in CallSyntaxParser.")
        }
        totalStreamChars += chunk.length
        if (totalStreamChars > limits.maxResponseChars) {
            streamRefused = true
            throw A2uiParseException(
                "Stream exceeds maxResponseChars (${limits.maxResponseChars})."
            )
        }
        streamBuffer.append(chunk)
        val out = ArrayList<ResponsePart>()
        if (!wrapped) {
            streamInBlock = true
            if (streamBuffer.length > limits.maxBlockChars) {
                streamRefused = true
                throw A2uiParseException(
                    "Call syntax block exceeds maxBlockChars (${limits.maxBlockChars})."
                )
            }
            emitPartialIfChanged(streamBuffer.toString(), options, out)
            return out
        }

        while (true) {
            val bufStr = streamBuffer.toString()
            if (!streamInBlock) {
                val openMatch = OPEN_CALL_TAG_REGEX.find(bufStr)
                if (openMatch == null) {
                    val holdLen = trailingTagPrefixLength(bufStr, "<a2ui-call")
                    val emitLen = bufStr.length - holdLen
                    if (emitLen > 0) {
                        out.add(TextPart(bufStr.substring(0, emitLen)))
                        streamBuffer.deleteRange(0, emitLen)
                    }
                    break
                }
                if (openMatch.range.first > 0)
                    out.add(TextPart(bufStr.substring(0, openMatch.range.first)))
                currentHeaderOptions = mergeHeaderOptions(options, openMatch.value)
                streamBuffer.deleteRange(0, openMatch.range.last + 1)
                streamInBlock = true
                lastPartialMessages = null
            } else {
                val closeIdx = findCloseTagOutsideStrings(bufStr, 0)
                if (closeIdx >= 0) {
                    val rawBlock = bufStr.substring(0, closeIdx)
                    streamBuffer.deleteRange(0, closeIdx + CALL_SYNTAX_CLOSE_TAG.length)
                    streamInBlock = false
                    lastPartialMessages = null
                    val compiled =
                        try {
                            compileWithOptions(rawBlock, currentHeaderOptions)
                        } catch (e: A2uiParseException) {
                            streamRefused = true
                            throw e
                        }
                    out.add(A2uiPart(compiled, isFinal = true))
                } else {
                    if (bufStr.length > limits.maxBlockChars) {
                        streamRefused = true
                        throw A2uiParseException(
                            "Call syntax block exceeds maxBlockChars (${limits.maxBlockChars})."
                        )
                    }
                    val holdLen = trailingTagPrefixLength(bufStr, CALL_SYNTAX_CLOSE_TAG)
                    val safePrefix = bufStr.substring(0, bufStr.length - holdLen)
                    emitPartialIfChanged(safePrefix, currentHeaderOptions, out)
                    break
                }
            }
        }
        return out
    }

    override fun finishChunks(): List<ResponsePart> {
        if (streamRefused || streamFinished) {
            throw A2uiParseException("CallSyntaxParser stream is already closed or refused.")
        }
        streamFinished = true
        val rem = streamBuffer.toString()
        streamBuffer.clear()
        val wrapped = streamWrapped ?: true
        if (!wrapped) {
            streamInBlock = false
            return if (rem.isBlank()) emptyList()
            else listOf(A2uiPart(compileWithOptions(rem, options), isFinal = true))
        }
        if (streamInBlock) {
            streamRefused = true
            throw A2uiParseException("Unclosed <a2ui-call> block at end of stream.")
        }
        return if (rem.isNotEmpty()) listOf(TextPart(rem)) else emptyList()
    }

    private fun compileWithOptions(
        formatContent: String,
        opts: CallSyntaxOptions,
    ): List<A2uiMessage> {
        val stripped = stripCallSyntaxFence(formatContent).trim()
        if (stripped.length > limits.maxBlockChars) {
            throw A2uiParseException(
                "Call syntax block exceeds maxBlockChars (${limits.maxBlockChars})."
            )
        }
        return try {
            compiler.compile(stripped, opts).messages
        } catch (e: StructureCompileException) {
            val detail =
                e.errors
                    .joinToString("; ") { "${it.path} [${it.kind}]: ${it.expected}" }
                    .ifBlank { e.message.orEmpty() }
            throw A2uiParseException(detail)
        }
    }

    private fun findCloseTagOutsideStrings(text: String, startIndex: Int): Int {
        var i = startIndex
        var inString = false
        var stringDelim = '"'
        var inLineComment = false
        var inBlockComment = false
        val tagLen = CALL_SYNTAX_CLOSE_TAG.length
        while (i < text.length) {
            val ch = text[i]
            val next = text.getOrNull(i + 1)
            when {
                inLineComment -> if (ch == '\n') inLineComment = false
                inBlockComment ->
                    if (ch == '*' && next == '/') {
                        inBlockComment = false
                        i++
                    }
                inString -> {
                    if (ch == '\\' && i + 1 < text.length) i++
                    else if (ch == stringDelim) inString = false
                }
                ch == '"' || ch == '\'' -> {
                    inString = true
                    stringDelim = ch
                }
                ch == '/' && next == '/' -> {
                    inLineComment = true
                    i++
                }
                ch == '/' && next == '*' -> {
                    inBlockComment = true
                    i++
                }
                text.regionMatches(i, CALL_SYNTAX_CLOSE_TAG, 0, tagLen, ignoreCase = true) ->
                    return i
            }
            i++
        }
        return -1
    }

    private fun emitPartialIfChanged(
        prefix: String,
        opts: CallSyntaxOptions,
        out: MutableList<ResponsePart>,
    ) {
        val candidate = partialSnapshot.parsePartial(prefix, opts) ?: return
        if (candidate != lastPartialMessages) {
            lastPartialMessages = candidate
            out.add(A2uiPart(candidate, isFinal = false))
        }
    }

    private fun mergeHeaderOptions(base: CallSyntaxOptions, openTag: String): CallSyntaxOptions {
        val sid = base.surfaceId ?: ATTR_SURFACE_REGEX.find(openTag)?.groupValues?.getOrNull(1)
        val cid = base.catalogId ?: ATTR_CATALOG_REGEX.find(openTag)?.groupValues?.getOrNull(1)
        return CallSyntaxOptions(sid, cid)
    }

    private fun trailingTagPrefixLength(text: String, tagPrefix: String): Int {
        val maxCheck = minOf(text.length, tagPrefix.length + 32)
        val tailStart = text.length - maxCheck
        val lt = text.lastIndexOf('<')
        return if (lt >= tailStart && lt >= 0) text.length - lt else 0
    }

    internal companion object {
        private val OPEN_CALL_TAG_REGEX = Regex("(?i)<a2ui-call(?:\\s+[^>]*)?>")
        private val ATTR_SURFACE_REGEX = Regex("""(?i)\bsurface(?:Id)?\s*=\s*"([^"]+)"""")
        private val ATTR_CATALOG_REGEX = Regex("""(?i)\bcatalog(?:Id)?\s*=\s*"([^"]+)"""")
        private val FENCE_HEADER_REGEX =
            Regex("""^```(?:kotlin|compose|kt)?\s*\r?\n""", RegexOption.IGNORE_CASE)

        fun stripCallSyntaxFence(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val match = FENCE_HEADER_REGEX.find(trimmed) ?: return trimmed
            val body = trimmed.substring(match.range.last + 1).trimEnd()
            return (if (body.endsWith("```")) body.substring(0, body.length - 3) else body).trim()
        }
    }
}
