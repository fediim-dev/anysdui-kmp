package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.PartialJsonSnapshot
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val SEMANTIC_OPEN_TAG: String = "<a2ui-semantic>"
internal const val SEMANTIC_CLOSE_TAG: String = "</a2ui-semantic>"

/**
 * Streaming-capable [Parser] for Semantic Screen Ontology (`ScreenSpec`) JSON blocks
 * (`<a2ui-semantic>` or unwrapped raw JSON) backed by [PartialJsonSnapshot] and
 * [SemanticLayoutSynthesizer].
 *
 * reversible · confirm at the tag gate
 */
class SemanticSpecParser(
    catalogs: List<RcCatalog>,
    overlay: OntologyOverlay = OntologyOverlay.EMPTY,
    private val options: SemanticSpecOptions = SemanticSpecOptions(),
    private val limits: AgentLimits = AgentLimits(),
) : Parser {

    private val catalogList: List<RcCatalog> = catalogs.toList()
    private val synthesizer: SemanticLayoutSynthesizer =
        SemanticLayoutSynthesizer(catalogList, overlay, limits)
    private val validator: AgentMessageValidator = AgentMessageValidator(catalogList, limits)

    private val streamBuffer = StringBuilder()
    private var totalStreamChars = 0
    private var streamWrapped: Boolean? = null
    private var streamInBlock = false
    private var streamFinished = false
    private var streamRefused = false
    private var lastPartialMessages: List<A2uiMessage>? = null

    override val supportsStreaming: Boolean
        get() = true

    override val isInBlock: Boolean
        get() = streamInBlock && !streamFinished && !streamRefused

    override fun hasFormatContent(content: String, complete: Boolean): Boolean {
        val openIdx = content.indexOf(SEMANTIC_OPEN_TAG, ignoreCase = true)
        if (openIdx < 0) return false
        return if (!complete) true
        else
            content.indexOf(
                SEMANTIC_CLOSE_TAG,
                openIdx + SEMANTIC_OPEN_TAG.length,
                ignoreCase = true,
            ) >= 0
    }

    override fun wrap(blocks: List<RawResponsePart>): String = buildString {
        for (raw in blocks) {
            when (val p = raw.part) {
                is TextPart -> append(p.text)
                is RawA2uiPart ->
                    append(SEMANTIC_OPEN_TAG).append(p.a2uiRaw).append(SEMANTIC_CLOSE_TAG)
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
            val openIdx = content.indexOf(SEMANTIC_OPEN_TAG, startIndex = cursor, ignoreCase = true)
            if (openIdx < 0) {
                val tail = content.substring(cursor)
                if (tail.isNotEmpty()) parts.add(RawResponsePart(TextPart(tail)))
                break
            }
            if (openIdx > cursor)
                parts.add(RawResponsePart(TextPart(content.substring(cursor, openIdx))))
            val bodyStart = openIdx + SEMANTIC_OPEN_TAG.length
            val closeIdx =
                content.indexOf(SEMANTIC_CLOSE_TAG, startIndex = bodyStart, ignoreCase = true)
            if (closeIdx < 0) {
                throw A2uiParseException("Unclosed <a2ui-semantic> block at offset $openIdx.")
            }
            parts.add(RawResponsePart(RawA2uiPart(content.substring(bodyStart, closeIdx))))
            cursor = closeIdx + SEMANTIC_CLOSE_TAG.length
        }
        return parts
    }

    override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart> {
        if (content.length > limits.maxResponseChars) {
            throw A2uiParseException(
                "Response exceeds maxResponseChars (${limits.maxResponseChars})."
            )
        }
        if (!wrapped) return listOf(A2uiPart(compile(content), isFinal = true))
        return unwrap(content).map { raw ->
            when (val p = raw.part) {
                is TextPart -> TextPart(p.text)
                is RawA2uiPart -> A2uiPart(compile(p.a2uiRaw), isFinal = true)
            }
        }
    }

    override fun compile(formatContent: String): List<A2uiMessage> {
        val stripped = stripJsonFence(formatContent).trim()
        if (stripped.length > limits.maxBlockChars) {
            throw A2uiParseException(
                "Semantic payload exceeds maxBlockChars (${limits.maxBlockChars})."
            )
        }
        if (exceedsJsonDepth(stripped, limits.maxJsonDepth)) {
            throw A2uiParseException(
                "Semantic payload exceeds maxJsonDepth (${limits.maxJsonDepth})."
            )
        }
        val obj =
            try {
                A2uiJson.parseToJsonElement(stripped) as? JsonObject
                    ?: throw A2uiParseException("Semantic payload root must be a JSON object.")
            } catch (e: A2uiParseException) {
                throw e
            } catch (_: Exception) {
                val near = sanitizeEchoed(stripped, limits.maxEchoedValueChars)
                throw A2uiParseException("Invalid JSON in semantic payload near '$near'.")
            }
        return compileObject(obj)
    }

    /**
     * Compiles a pre-parsed `ScreenSpec` JSON object directly via [SemanticLayoutSynthesizer].
     *
     * reversible · confirm at the tag gate
     */
    fun compileObject(obj: JsonObject): List<A2uiMessage> {
        if (exceedsJsonDepth(obj, limits.maxJsonDepth)) {
            throw A2uiParseException(
                "Semantic payload exceeds maxJsonDepth (${limits.maxJsonDepth})."
            )
        }
        return try {
            synthesizer.synthesize(obj, options).compileResult.messages
        } catch (e: SemanticDecodeException) {
            val safeDetail =
                sanitizeEchoed(
                    "${e.error.path} [${e.error.kind}]: ${e.error.expected}",
                    limits.maxEchoedValueChars * 4,
                )
            throw A2uiParseException(safeDetail)
        } catch (e: StructureCompileException) {
            val detail = e.errors.joinToString("; ") { "${it.path} [${it.kind}]: ${it.expected}" }
            throw A2uiParseException(detail.ifBlank { e.message.orEmpty() })
        }
    }

    override fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart> {
        if (streamRefused || streamFinished) {
            throw A2uiParseException("SemanticSpecParser stream is already closed or refused.")
        }
        val expectedWrap = streamWrapped ?: wrapped.also { streamWrapped = it }
        if (expectedWrap != wrapped) {
            streamRefused = true
            throw A2uiParseException("Cannot change wrapped mode mid-stream in SemanticSpecParser.")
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
                    "Semantic block exceeds maxBlockChars (${limits.maxBlockChars})."
                )
            }
            emitPartial(streamBuffer.toString(), out)
            return out
        }

        while (true) {
            val buf = streamBuffer.toString()
            if (!streamInBlock) {
                val openIdx = buf.indexOf(SEMANTIC_OPEN_TAG, ignoreCase = true)
                if (openIdx < 0) {
                    val holdLen = trailingTagPrefixLength(buf, SEMANTIC_OPEN_TAG)
                    val emitLen = buf.length - holdLen
                    if (emitLen > 0) {
                        out.add(TextPart(buf.substring(0, emitLen)))
                        streamBuffer.deleteRange(0, emitLen)
                    }
                    break
                }
                if (openIdx > 0) out.add(TextPart(buf.substring(0, openIdx)))
                streamBuffer.deleteRange(0, openIdx + SEMANTIC_OPEN_TAG.length)
                streamInBlock = true
                lastPartialMessages = null
            } else {
                val closeIdx = buf.indexOf(SEMANTIC_CLOSE_TAG, ignoreCase = true)
                if (closeIdx >= 0) {
                    val rawBlock = buf.substring(0, closeIdx)
                    streamBuffer.deleteRange(0, closeIdx + SEMANTIC_CLOSE_TAG.length)
                    streamInBlock = false
                    lastPartialMessages = null
                    val finalMsgs =
                        try {
                            compile(rawBlock)
                        } catch (e: A2uiParseException) {
                            streamRefused = true
                            throw e
                        }
                    out.add(A2uiPart(finalMsgs, isFinal = true))
                } else {
                    if (buf.length > limits.maxBlockChars) {
                        streamRefused = true
                        throw A2uiParseException(
                            "Semantic block exceeds maxBlockChars (${limits.maxBlockChars})."
                        )
                    }
                    val holdLen = trailingTagPrefixLength(buf, SEMANTIC_CLOSE_TAG)
                    emitPartial(buf.substring(0, buf.length - holdLen), out)
                    break
                }
            }
        }
        return out
    }

    override fun finishChunks(): List<ResponsePart> {
        if (streamRefused || streamFinished) {
            throw A2uiParseException("SemanticSpecParser stream is already closed or refused.")
        }
        streamFinished = true
        val rem = streamBuffer.toString()
        streamBuffer.clear()
        val wrapped = streamWrapped ?: true
        if (!wrapped) {
            streamInBlock = false
            return if (rem.isBlank()) emptyList()
            else listOf(A2uiPart(compile(rem), isFinal = true))
        }
        if (streamInBlock) {
            streamRefused = true
            throw A2uiParseException("Unclosed <a2ui-semantic> block at end of stream.")
        }
        return if (rem.isNotEmpty()) listOf(TextPart(rem)) else emptyList()
    }

    override fun decompile(a2uiPayload: List<A2uiMessage>): String {
        val comps = a2uiPayload.filterIsInstance<UpdateComponents>().flatMap { it.components }
        val textSnippets = comps.mapNotNull { c ->
            val txt = stringOf(c["text"]) ?: stringOf(c["title"]) ?: stringOf(c["label"])
            txt?.takeIf { it.isNotBlank() }
        }
        val title = textSnippets.firstOrNull() ?: "Screen"
        val body = textSnippets.drop(1).joinToString("\n").ifBlank { title }
        val json = buildJsonObject {
            put("title", title)
            put("kind", "detail")
            put(
                "sections",
                JsonArray(
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", title)
                        },
                        buildJsonObject {
                            put("type", "content")
                            put("body", body)
                        },
                    )
                ),
            )
        }
        return json.toString()
    }

    private fun emitPartial(prefix: String, out: MutableList<ResponsePart>) {
        val cleaned = stripJsonFence(prefix).trimStart()
        if (!cleaned.startsWith("{")) return
        val closedObj = PartialJsonSnapshot.parse(cleaned, limits) ?: return
        if ("sections" !in closedObj) return
        val candidate =
            try {
                compileObject(closedObj)
            } catch (_: Exception) {
                return
            }
        if (candidate.isEmpty()) return
        if (validator.freshSession().validate(candidate).isNotEmpty()) return
        if (candidate != lastPartialMessages) {
            lastPartialMessages = candidate
            out.add(A2uiPart(candidate, isFinal = false))
        }
    }

    private fun trailingTagPrefixLength(text: String, tag: String): Int {
        val maxCheck = minOf(text.length, tag.length)
        val tailStart = text.length - maxCheck
        val lt = text.lastIndexOf('<')
        return if (lt >= tailStart && lt >= 0) text.length - lt else 0
    }

    private fun stripJsonFence(raw: String): String {
        val t = raw.trim()
        if (!t.startsWith("```")) return t
        val nl = t.indexOf('\n')
        if (nl < 0) return t
        val body = t.substring(nl + 1).trimEnd()
        return (if (body.endsWith("```")) body.dropLast(3) else body).trim()
    }
}
