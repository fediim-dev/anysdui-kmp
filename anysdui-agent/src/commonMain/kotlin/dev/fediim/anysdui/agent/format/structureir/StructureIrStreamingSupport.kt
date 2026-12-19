package dev.fediim.anysdui.agent.format.structureir

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.compile.StructureCompileMode
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.format.directjson.stripFence
import dev.fediim.anysdui.agent.format.structureir.StructureIrPromptGenerator.Companion.IR_CLOSE_TAG
import dev.fediim.anysdui.agent.format.structureir.StructureIrPromptGenerator.Companion.IR_OPEN_TAG
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.A2uiMessage
import kotlinx.serialization.json.JsonObject

/**
 * Turn-scoped bounded streaming scanner for [StructureIrParser].
 *
 * Reads `<a2ui-ir>` wrapped streams and `wrapped = false` unwrapped IR JSON streams chunk by chunk,
 * closing open prefixes via [dev.fediim.anysdui.agent.parser.PartialJsonSnapshot] into non-final
 * [A2uiPart] snapshots (`isFinal = false`) and compiling closed blocks atomically via
 * [compileFinal]. Once [refused] is set by any limit or parse refusal, every later streaming call
 * fails immediately without emitting partial results.
 */
internal class StructureIrStreamingSupport(
    private val limits: AgentLimits,
    private val preserveExplicitIds: Boolean,
    private val baseList: List<A2uiMessage>,
    private val compiler: StructureCompiler,
    private val compileFinal: (String) -> List<A2uiMessage>,
) {
    private var wrappedMode: Boolean? = null
    private var refused = false
    private var finished = false
    private var acceptedChars = 0L
    private var emittedFinalMessages = 0
    private var inString = false
    private var escaped = false
    private val textBuffer = StringBuilder()
    private val blockBuffer = StringBuilder()
    private var lastPartialMessages: List<A2uiMessage>? = null

    var inBlock: Boolean = false
        private set

    val isActiveBlock: Boolean
        get() = !refused && !finished && inBlock

    fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart> {
        requireStreamUsable()
        val prevMode = wrappedMode
        if (prevMode != null && prevMode != wrapped) {
            refuse("Cannot switch wrapped mode mid-stream", emptyList())
        }
        wrappedMode = wrapped

        acceptedChars += chunk.length
        if (acceptedChars > limits.maxResponseChars) {
            refuse("Response exceeds maxResponseChars (${limits.maxResponseChars})", emptyList())
        }

        val out = ArrayList<ResponsePart>()
        if (!wrapped) {
            if (chunk.isNotEmpty()) inBlock = true
            blockBuffer.append(chunk)
            if (blockBuffer.length > limits.maxBlockChars) {
                refuse("Structure IR block exceeds maxBlockChars (${limits.maxBlockChars})", out)
            }
            maybeEmitPartial(out)
            return out
        }

        scanWrappedChunk(chunk, out)
        if (inBlock) {
            maybeEmitPartial(out)
        }
        return out
    }

    fun finishChunks(): List<ResponsePart> {
        requireStreamUsable()
        finished = true
        val out = ArrayList<ResponsePart>()
        if (wrappedMode == false) {
            val raw = blockBuffer.toString()
            blockBuffer.clear()
            inBlock = false
            if (raw.isNotBlank()) {
                val compiled = compileOrRefuse(raw, out)
                countFinalMessagesOrRefuse(compiled.size, out)
                out += A2uiPart(compiled, isFinal = true)
            }
            return out
        }

        if (inBlock) {
            inBlock = false
            refuse("Unclosed $IR_OPEN_TAG block", out)
        }
        val remainingText = textBuffer.toString().trim()
        textBuffer.clear()
        if (remainingText.isNotEmpty()) {
            out += TextPart(remainingText)
        }
        return out
    }

    private fun scanWrappedChunk(chunk: String, out: MutableList<ResponsePart>) {
        var i = 0
        while (i < chunk.length) {
            if (!inBlock) {
                textBuffer.append(chunk[i++])
                if (textBuffer.length >= IR_OPEN_TAG.length) {
                    val idx = textBuffer.length - IR_OPEN_TAG.length
                    if (textBuffer.substring(idx) == IR_OPEN_TAG) {
                        val before = textBuffer.substring(0, idx).trim()
                        if (before.isNotEmpty()) out += TextPart(before)
                        textBuffer.clear()
                        resetBlockState()
                        inBlock = true
                    }
                }
            } else {
                val c = chunk[i++]
                blockBuffer.append(c)
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else if (c == '"') {
                    inString = true
                } else if (
                    c == '>' &&
                        blockBuffer.length >= IR_CLOSE_TAG.length &&
                        blockBuffer.substring(blockBuffer.length - IR_CLOSE_TAG.length) ==
                            IR_CLOSE_TAG
                ) {
                    val bodyEnd = blockBuffer.length - IR_CLOSE_TAG.length
                    if (bodyEnd > limits.maxBlockChars) {
                        refuse(
                            "IR block exceeds maxBlockChars (${limits.maxBlockChars})",
                            out,
                        )
                    }
                    val body = blockBuffer.substring(0, bodyEnd)
                    inBlock = false
                    resetBlockState()
                    val compiled = compileOrRefuse(body, out)
                    countFinalMessagesOrRefuse(compiled.size, out)
                    out += A2uiPart(compiled, isFinal = true)
                    continue
                }
                if (blockBuffer.length > limits.maxBlockChars + IR_CLOSE_TAG.length) {
                    refuse("IR block exceeds maxBlockChars (${limits.maxBlockChars})", out)
                }
            }
        }
    }

    private fun maybeEmitPartial(out: MutableList<ResponsePart>) {
        val stripped = stripFence(blockBuffer.toString())
        if (stripped.isEmpty()) return
        val snapshot =
            dev.fediim.anysdui.agent.parser.PartialJsonSnapshot.parse(stripped, limits) ?: return
        val messages = tryCompileSnapshot(snapshot) ?: return
        if (messages.isEmpty() || messages == lastPartialMessages) return
        lastPartialMessages = messages
        out += A2uiPart(messages, isFinal = false)
    }

    private fun tryCompileSnapshot(rootObj: JsonObject): List<A2uiMessage>? {
        val isEdit = baseList.isNotEmpty() && ("upsert" in rootObj || "root" !in rootObj)
        val options =
            StructureCompileOptions(
                mode = if (isEdit) StructureCompileMode.EDIT else StructureCompileMode.CREATE,
                preserveExplicitIds = preserveExplicitIds,
                baseMessages = if (isEdit) baseList else emptyList(),
            )
        return try {
            compiler.compile(rootObj, options).messages
        } catch (_: StructureCompileException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun compileOrRefuse(
        body: String,
        partialResults: List<ResponsePart>,
    ): List<A2uiMessage> =
        try {
            compileFinal(body)
        } catch (ex: A2uiParseException) {
            refused = true
            inBlock = false
            ex.partialResults = partialResults
            throw ex
        }

    private fun countFinalMessagesOrRefuse(count: Int, partialResults: List<ResponsePart>) {
        val total = emittedFinalMessages.toLong() + count
        if (total > limits.maxMessagesPerResponse) {
            refuse(
                "Response exceeds maxMessagesPerResponse (${limits.maxMessagesPerResponse})",
                partialResults,
            )
        }
        emittedFinalMessages = total.toInt()
    }

    private fun resetBlockState() {
        blockBuffer.clear()
        inString = false
        escaped = false
        lastPartialMessages = null
    }

    private fun requireStreamUsable() {
        if (refused) {
            throw A2uiParseException(
                "Parser has failed on an earlier chunk and refuses further calls"
            )
        }
        if (finished) {
            throw A2uiParseException("Parser stream has already finished")
        }
    }

    private fun refuse(message: String, partialResults: List<ResponsePart>): Nothing {
        refused = true
        inBlock = false
        throw A2uiParseException(message).also { it.partialResults = partialResults }
    }
}
