package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.format.directjson.BlockJudge
import dev.fediim.anysdui.agent.format.directjson.DirectJsonFormatFactory
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.format.directjson.JudgeKind
import dev.fediim.anysdui.agent.format.directjson.MarkedPart
import dev.fediim.anysdui.agent.format.structureir.StructureIrFormat
import dev.fediim.anysdui.agent.format.structureir.StructureIrFormatFactory
import dev.fediim.anysdui.agent.format.tsx.TsxFormat
import dev.fediim.anysdui.agent.format.tsx.TsxFormatFactory
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ErrorPart
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.StreamPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.agent.validation.ModelReadableError
import dev.fediim.anysdui.agent.validation.VALIDATOR_FAULT
import dev.fediim.anysdui.agent.validation.toPromptText
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * One renderer session: the prompt snippet for its active catalogs, and the model's responses read
 * into text and A2UI messages checked as a STRICT renderer holding those catalogs would check them.
 *
 * It remembers the surfaces its accepted responses created, so later responses are checked against
 * them. An update to a surface it does not hold passes on its own merits (see
 * [AgentMessageValidator]); a renderer that does not hold it either refuses it. [Invariant] An A2UI
 * part is returned only after validation, never a non-final one, and nothing of a call that fails:
 * surfaces are remembered only when [parseResponse], [A2uiResponseStream.accept] or
 * [A2uiResponseStream.finish] returns. [Invariant] Session-scoped and not thread-safe. A stream and
 * [parseResponse] on one processor see the same remembered surfaces; each call is all or nothing on
 * its own.
 *
 * @param catalogs the active catalogs, as [resolveCatalogs] returns them.
 * @param examples each checked on its own, against no surface; they leave none behind.
 * @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException without a catalog, for two with one
 *   id, for a catalog whose `$ref`s form a cycle or too long a chain, or when the prompt would pass
 *   `maxPromptChars`.
 * @throws A2uiValidationException when an example does not fit the catalogs.
 */
class A2uiRequestProcessor(
    catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>> = emptyList(),
    formatFactory: InferenceFormatFactory = DirectJsonFormatFactory(),
    private val limits: AgentLimits = AgentLimits(),
) {
    val activeCatalogs: List<RcCatalog> = catalogs.toList()
    val examples: List<List<A2uiMessage>> = examples.map { it.toList() }

    // First: its constructor checks the catalogs' references before anything walks them.
    private val validator = AgentMessageValidator(activeCatalogs, limits)
    private val format: InferenceFormat =
        formatFactory.createFormat(activeCatalogs, this.examples, limits)

    /**
     * The format's instructions, the active catalogs and the examples; the caller adds its own text
     * around it.
     */
    val promptSnippet: String = format.promptGenerator.generate()

    init {
        for (example in this.examples) {
            val refusal = validator.checked(example)
            validator.discard()
            if (refusal != null) throw A2uiValidationException(refusal.errors, refusal.readable)
        }
        val baseMessages =
            (format as? StructureIrFormat)?.baseMessages
                ?: (formatFactory as? StructureIrFormatFactory)?.baseMessages
                ?: (format as? TsxFormat)?.baseMessages
                ?: (formatFactory as? TsxFormatFactory)?.baseMessages
                ?: emptyList()
        if (baseMessages.isNotEmpty()) {
            val refusal = validator.checked(baseMessages)
            if (refusal != null) {
                validator.discard()
                throw A2uiValidationException(refusal.errors, refusal.readable)
            }
            validator.commit()
        }
    }

    /**
     * Reads one whole response.
     *
     * @throws A2uiParseException when the response cannot be read or passes a limit.
     * @throws A2uiValidationException when a message would be refused by the renderer; nothing of
     *   the response is remembered then.
     */
    fun parseResponse(content: String): List<ResponsePart> = validator.atomically {
        withoutPartialResults { format.createParser().parseResponse(content) }
            .onEach { part ->
                if (part is A2uiPart) {
                    if (!part.isFinal)
                        throw A2uiParseException(
                            "The parser returned an unfinished block for a whole response"
                        )
                    validator.accept(part)
                }
            }
    }

    /**
     * Reads one whole response, retrying up to [maxRepairRounds] (`0..MAX_REPAIR_ROUNDS`) via
     * [repair] when [parseResponse] throws [A2uiValidationException] (excluding `validator_fault`)
     * or [A2uiParseException].
     *
     * [Invariant] Delegates every attempt to [parseResponse] (`validator.atomically`), so failed
     * attempts and exhausted retries leave previously committed surfaces untouched and commit
     * nothing of the failed turn. Never mutates or weakens `STRICT` validation.
     *
     * reversible · confirm at the tag gate
     *
     * @param content initial raw model response to validate.
     * @param maxRepairRounds maximum repair rounds (`0..2`, default [MAX_REPAIR_ROUNDS]).
     * @param repair caller-supplied callback receiving the sanitized [A2uiRepairAttempt] feedback
     *   and returning the model's repaired response string.
     * @throws IllegalArgumentException if [maxRepairRounds] is outside `0..MAX_REPAIR_ROUNDS`.
     * @throws A2uiParseException when parsing still fails after [maxRepairRounds].
     * @throws A2uiValidationException when validation still fails after [maxRepairRounds] or hits a
     *   `validator_fault`.
     */
    suspend fun parseResponseWithRepair(
        content: String,
        maxRepairRounds: Int = MAX_REPAIR_ROUNDS,
        repair: suspend (A2uiRepairAttempt) -> String,
    ): List<ResponsePart> {
        require(maxRepairRounds in 0..MAX_REPAIR_ROUNDS) {
            "maxRepairRounds must be in 0..$MAX_REPAIR_ROUNDS, got $maxRepairRounds"
        }
        var current = content
        var round = 0
        while (true) {
            try {
                return parseResponse(current)
            } catch (e: A2uiValidationException) {
                val isValidatorFault =
                    e.errors.any { (it as? A2uiError.Validation)?.detailCode == VALIDATOR_FAULT }
                if (round >= maxRepairRounds || isValidatorFault) throw e
                val promptText =
                    if (e.readable.isNotEmpty()) {
                        e.readable.toPromptText(limits)
                    } else {
                        sanitizeForPrompt(
                            e.message ?: "Validation failed.",
                            minOf(limits.maxPromptChars, limits.maxRepairHintChars),
                        )
                    }
                round++
                current =
                    repair(
                        A2uiRepairAttempt(
                            round = round,
                            maxRepairRounds = maxRepairRounds,
                            failedResponse = current,
                            readableErrors = e.readable,
                            promptText = promptText,
                            failure = e,
                        )
                    )
            } catch (e: A2uiParseException) {
                if (round >= maxRepairRounds) throw e
                val promptText =
                    sanitizeForPrompt(
                        "The previous response could not be parsed: ${e.message ?: "invalid syntax"}. Return a complete, valid response.",
                        minOf(limits.maxPromptChars, limits.maxRepairHintChars),
                    )
                round++
                current =
                    repair(
                        A2uiRepairAttempt(
                            round = round,
                            maxRepairRounds = maxRepairRounds,
                            failedResponse = current,
                            readableErrors = emptyList(),
                            promptText = promptText,
                            failure = e,
                        )
                    )
            }
        }
    }

    /**
     * A reader for one response that arrives in chunks.
     *
     * @throws UnsupportedOperationException when the format's parser cannot read chunks.
     */
    fun createStream(): A2uiResponseStream {
        val parser = format.createParser()
        if (!parser.supportsStreaming)
            throw UnsupportedOperationException(
                "This format cannot read a response in chunks; use parseResponse."
            )
        return A2uiResponseStream(parser, validator)
    }

    /**
     * A reader for one response that arrives in chunks and goes on after a block it rejects: the
     * block comes back as an [ErrorPart] in its place. Only a wrapped Direct JSON response can be
     * read this way.
     *
     * @throws UnsupportedOperationException when the format's parser is not a streaming Direct JSON
     *   parser.
     */
    fun createContinuingStream(): A2uiContinuingResponseStream {
        val parser = format.createParser()
        if (parser !is DirectJsonParser)
            throw UnsupportedOperationException(
                "This format cannot continue past a rejected block; use createStream."
            )
        return A2uiContinuingResponseStream(parser, validator)
    }

    companion object {
        /** Upper bound on opt-in self-healing rounds accepted by [parseResponseWithRepair]. */
        const val MAX_REPAIR_ROUNDS: Int = 2
    }
}

/**
 * Feedback from one refused attempt inside [A2uiRequestProcessor.parseResponseWithRepair].
 *
 * [Invariant] [promptText] is sanitized against control characters and `<a2ui` tags, but still
 * quotes model-chosen values; send it to the model in a user or tool turn, never in the system
 * prompt.
 *
 * reversible · confirm at the tag gate
 */
data class A2uiRepairAttempt(
    val round: Int,
    val maxRepairRounds: Int,
    val failedResponse: String,
    val readableErrors: List<ModelReadableError>,
    val promptText: String,
    val failure: IllegalArgumentException,
)

/**
 * One streamed response of an [A2uiRequestProcessor]: text as it arrives, and each A2UI message
 * once it has closed and been validated. A message still open is never returned; a caller that
 * wants it uses a `Parser` and owns the consequence.
 *
 * The messages of one block may come over several calls, each message in the call where it closes
 * and the others at the block's closing tag. Each group is validated when it is returned, without
 * the lint; at the block's close the lint checks all of its messages against the surfaces held
 * then, as for [A2uiRequestProcessor.parseResponse]. That lint is not a gate on messages already
 * returned, and a block that is cut or cannot be read at its close is never linted. A call that
 * returns is final: its messages' surfaces are remembered even when a later call throws, also the
 * messages of a block whose closing tag then throws, so send the renderer what each call returned,
 * or drop the processor with the response. [Invariant] After [finish], or after any call that
 * threw, the stream is closed: both functions throw `IllegalStateException`. A call that throws
 * returns nothing and the surfaces of its messages are not remembered, and the exception carries no
 * partial results, since the parser's are unvalidated. [Invariant] Not thread-safe.
 */
class A2uiResponseStream
internal constructor(private val parser: Parser, private val validator: AgentMessageValidator) {
    private var closed = false
    private val blockMessages = ArrayList<A2uiMessage>()

    /**
     * Whether the stream is inside a block now (as `Parser.isInBlock`); false once the stream is
     * closed.
     */
    val isInBlock: Boolean
        get() = !closed && parser.isInBlock

    /**
     * @throws A2uiParseException when a block cannot be read or a limit is passed; it carries no
     *   partial results.
     * @throws A2uiValidationException when a message or a block would be refused by the renderer.
     */
    fun accept(chunk: String): List<ResponsePart> = step {
        if (parser is DirectJsonParser) parser.parseChunkMarked(chunk)
        else parser.parseChunk(chunk).map { MarkedPart(it, blockOpen = false) }
    }

    /**
     * Call once after the last chunk: returns the text held back until then.
     *
     * @throws A2uiParseException when the response ends inside a block.
     */
    fun finish(): List<ResponsePart> = step {
        parser.finishChunks().map { MarkedPart(it, blockOpen = false) }
    }
        .also { closed = true }

    private fun step(read: () -> List<MarkedPart>): List<ResponsePart> {
        check(!closed) { "The stream has ended and takes no more input." }
        try {
            return validator.atomically {
                val kept = ArrayList<ResponsePart>()
                for (marked in withoutPartialResults(read)) {
                    val part = marked.part
                    when (part) {
                        is TextPart -> kept += part
                        is A2uiPart ->
                            if (part.isFinal) {
                                val refusal =
                                    if (marked.blockOpen) validator.checked(part.a2ui, lint = false)
                                    else validator.checked(part.a2ui, earlier = blockMessages)
                                if (refusal != null)
                                    throw A2uiValidationException(refusal.errors, refusal.readable)
                                if (marked.blockOpen) {
                                    blockMessages += part.a2ui
                                    kept += part
                                } else {
                                    // An empty part that ends a block whose messages came earlier
                                    // is not the block's own.
                                    if (part.a2ui.isNotEmpty() || blockMessages.isEmpty())
                                        kept += part
                                    blockMessages.clear()
                                }
                            }
                    }
                }
                kept
            }
        } catch (failure: Throwable) {
            closed = true
            throw failure
        }
    }
}

/**
 * One streamed response of an [A2uiRequestProcessor] that goes on after a rejected block, from
 * [A2uiRequestProcessor.createContinuingStream]: text as it arrives, each valid A2UI message once
 * it has closed, and an [ErrorPart] in place of each group of messages that cannot be read or that
 * the renderer would refuse. A message still open is never returned.
 *
 * The messages of one block may come over several calls, as for [A2uiResponseStream]. A refusal
 * while the block is open, of a group or of the components a message has closed so far, gives an
 * [ErrorPart] in its place, and the rest of the block is read to its closing tag and returns
 * nothing; so does a block that is still open at [finish]. The lint checks the block at its close,
 * and a refusal there gives an [ErrorPart] too, with the messages returned earlier staying.
 *
 * [Invariant] A refused group leaves the processor's state as it was; the messages an earlier call
 * returned stay remembered, and the call commits when it returns and is discarded whole when it
 * throws (all or nothing per call). Every closed block it rejects counts toward
 * `maxMessagesPerResponse`: one the renderer would refuse with its messages, one that cannot be
 * read as one message. A block refused while it is open counts the messages decoded up to the
 * refused group, or one message for a component refusal; the skipped rest is not decoded or
 * counted. A block still open at [finish] ends the stream and is not counted. A limit is not a
 * rejected block: it throws and closes the stream. [Invariant] After [finish], or after a call that
 * threw, both functions throw `IllegalStateException`. A thrown exception carries no partial
 * results. [Invariant] Not thread-safe.
 */
class A2uiContinuingResponseStream
internal constructor(
    private val parser: DirectJsonParser,
    private val validator: AgentMessageValidator,
) {
    private var closed = false
    private val blockMessages = ArrayList<A2uiMessage>()

    private val judge = BlockJudge { messages, kind ->
        val refusal =
            when (kind) {
                JudgeKind.OPEN_GROUP -> validator.checked(messages, lint = false)
                JudgeKind.CLOSING_GROUP -> validator.checked(messages, earlier = blockMessages)
                JudgeKind.CLOSED_COMPONENTS ->
                    (messages.singleOrNull() as? UpdateComponents)?.let {
                        validator.componentRefusal(it)
                    }
            }
        if (refusal != null || kind == JudgeKind.CLOSING_GROUP) blockMessages.clear()
        else if (kind == JudgeKind.OPEN_GROUP) blockMessages += messages
        refusal?.let { A2uiValidationException(it.errors, it.readable) }
    }

    /** Whether the stream is inside a block now; false once the stream is closed. */
    val isInBlock: Boolean
        get() = !closed && parser.isInBlock

    /**
     * @throws A2uiParseException when a limit is passed.
     * @throws IllegalStateException when the stream is closed.
     */
    fun accept(chunk: String): List<StreamPart> = step { parser.parseChunkJudged(chunk, judge) }

    /**
     * Call once after the last chunk: returns the text held back until then, and an [ErrorPart] for
     * a block still open.
     *
     * @throws IllegalStateException when the stream is closed.
     */
    fun finish(): List<StreamPart> = step { parser.finishChunksContinuing() }.also { closed = true }

    private fun step(read: () -> List<StreamPart>): List<StreamPart> {
        check(!closed) { "The stream has ended and takes no more input." }
        try {
            return validator.atomically {
                val kept = ArrayList<StreamPart>()
                for (part in withoutPartialResults(read)) {
                    val block = (part as? ReadPart)?.part
                    if (!(block is A2uiPart && !block.isFinal)) kept += part
                }
                kept
            }
        } catch (failure: Throwable) {
            closed = true
            throw failure
        }
    }
}

/**
 * Runs [read] on a parser and rethrows its [A2uiParseException] without partial results, so that no
 * exception of the processor carries unvalidated parts.
 */
private inline fun <T> withoutPartialResults(read: () -> T): T =
    try {
        read()
    } catch (failure: A2uiParseException) {
        if (failure.partialResults.isEmpty()) throw failure
        throw A2uiParseException(failure.message.orEmpty())
    }

/**
 * Runs [block] against the surfaces remembered so far and remembers what it adds only if it
 * returns; whatever it throws, nothing of it is kept, and nothing an earlier call left unfinished
 * is picked up.
 */
private inline fun <T> AgentMessageValidator.atomically(block: () -> T): T {
    discard()
    try {
        val result = block()
        commit()
        return result
    } catch (failure: Throwable) {
        discard()
        throw failure
    }
}

private fun AgentMessageValidator.accept(part: A2uiPart) {
    val refusal = checked(part.a2ui)
    if (refusal != null) throw A2uiValidationException(refusal.errors, refusal.readable)
}
