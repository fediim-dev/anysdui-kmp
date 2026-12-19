package dev.fediim.anysdui.agent.format.structureir

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.compile.StructureCompileMode
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.directjson.stripFence
import dev.fediim.anysdui.agent.format.structureir.StructureIrPromptGenerator.Companion.IR_CLOSE_TAG
import dev.fediim.anysdui.agent.format.structureir.StructureIrPromptGenerator.Companion.IR_OPEN_TAG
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
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Streaming atomic [Parser] reading `<a2ui-ir>` blocks and lowering them via [StructureCompiler].
 *
 * On [parseChunk] and [finishChunks], incomplete IR prefixes are closed via
 * [dev.fediim.anysdui.agent.parser.PartialJsonSnapshot] into non-final `isFinal = false` parts,
 * while closing `</a2ui-ir>` (or `finishChunks()` for unwrapped mode) compiles the full block
 * atomically.
 *
 * [Invariant] Refuses invalid JSON, limit breaches, and compile/validation failures with a
 * cause-free [A2uiParseException] carrying sanitized diagnostics. Once a streaming call throws,
 * every later streaming call on the same instance refuses.
 *
 * reversible · confirm at the tag gate
 */
class StructureIrParser(
    catalogs: List<RcCatalog>,
    compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val preserveExplicitIds: Boolean = true,
    baseMessages: List<A2uiMessage> = emptyList(),
    private val limits: AgentLimits = AgentLimits(),
) : Parser {
    private val baseList: List<A2uiMessage> = baseMessages.toList()
    private val compiler = StructureCompiler(catalogs, compositeRegistry, limits)
    private val streamingSupport =
        StructureIrStreamingSupport(
            limits = limits,
            preserveExplicitIds = preserveExplicitIds,
            baseList = baseList,
            compiler = compiler,
            compileFinal = ::compile,
        )

    override val supportsStreaming: Boolean
        get() = true

    override val isInBlock: Boolean
        get() = streamingSupport.isActiveBlock

    override fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart> =
        streamingSupport.parseChunk(chunk, wrapped)

    override fun finishChunks(): List<ResponsePart> = streamingSupport.finishChunks()

    override fun hasFormatContent(content: String, complete: Boolean): Boolean {
        val openIdx = content.indexOf(IR_OPEN_TAG)
        if (openIdx < 0) return false
        return if (complete) content.indexOf(IR_CLOSE_TAG, openIdx + IR_OPEN_TAG.length) >= 0
        else true
    }

    override fun wrap(blocks: List<RawResponsePart>): String =
        blocks.joinToString("\n") { raw ->
            when (val part = raw.part) {
                is TextPart -> part.text
                is RawA2uiPart -> "$IR_OPEN_TAG\n${part.a2uiRaw}\n$IR_CLOSE_TAG"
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
            val openIdx = content.indexOf(IR_OPEN_TAG, cursor)
            if (openIdx < 0) {
                val tail = content.substring(cursor).trim()
                if (tail.isNotEmpty()) parts += RawResponsePart(TextPart(tail))
                break
            }
            val before = content.substring(cursor, openIdx).trim()
            if (before.isNotEmpty()) parts += RawResponsePart(TextPart(before))
            val bodyStart = openIdx + IR_OPEN_TAG.length
            val closeIdx = findCloseTagOutsideString(content, bodyStart)
            if (closeIdx < 0) {
                throw A2uiParseException("Unclosed $IR_OPEN_TAG block")
            }
            val rawBody = content.substring(bodyStart, closeIdx)
            if (rawBody.length > limits.maxBlockChars) {
                throw A2uiParseException("IR block exceeds maxBlockChars (${limits.maxBlockChars})")
            }
            val body = stripFence(rawBody)
            parts += RawResponsePart(RawA2uiPart(body), isFinal = true)
            cursor = closeIdx + IR_CLOSE_TAG.length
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
            throw A2uiParseException(
                "Structure IR block exceeds maxBlockChars (${limits.maxBlockChars})"
            )
        }
        val trimmed = stripFence(formatContent)
        if (exceedsJsonDepth(trimmed, limits.maxJsonDepth)) {
            throw A2uiParseException(
                "Structure IR block exceeds maxJsonDepth (${limits.maxJsonDepth})"
            )
        }
        val rootObj =
            try {
                Json.parseToJsonElement(trimmed) as? JsonObject
                    ?: throw A2uiParseException("Structure IR payload must be a JSON object")
            } catch (_: SerializationException) {
                throw A2uiParseException("Structure IR payload is not valid JSON")
            } catch (_: IllegalArgumentException) {
                throw A2uiParseException("Structure IR payload is not valid JSON")
            }

        val isEdit = baseList.isNotEmpty() && ("upsert" in rootObj || "root" !in rootObj)
        val options =
            StructureCompileOptions(
                mode = if (isEdit) StructureCompileMode.EDIT else StructureCompileMode.CREATE,
                preserveExplicitIds = preserveExplicitIds,
                baseMessages = if (isEdit) baseList else emptyList(),
            )
        return try {
            compiler.compile(rootObj, options).messages
        } catch (ex: StructureCompileException) {
            throw A2uiParseException(
                sanitizeEchoed(ex.message ?: "Structure IR compilation failed", 200)
            )
        }
    }

    override fun decompile(a2uiPayload: List<A2uiMessage>): String =
        A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), a2uiPayload)

    private fun findCloseTagOutsideString(content: String, from: Int): Int {
        var inString = false
        var i = from
        while (i < content.length) {
            val c = content[i]
            when {
                inString && c == '\\' -> i++
                c == '"' -> inString = !inString
                !inString && c == '<' && content.startsWith(IR_CLOSE_TAG, i) -> return i
            }
            i++
        }
        return -1
    }
}
