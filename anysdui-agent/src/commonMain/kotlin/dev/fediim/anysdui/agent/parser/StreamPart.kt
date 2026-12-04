package dev.fediim.anysdui.agent.parser

/**
 * One result of a continuing stream: a part read from the response, or the refusal of one block.
 *
 * [Invariant] Only a continuing stream (`A2uiRequestProcessor.createContinuingStream`) returns an
 * [ErrorPart]; every other reader throws instead.
 */
sealed interface StreamPart

/**
 * A part of the response, as a [Parser] or the request processor would return it.
 *
 * [Invariant] Validated when it comes from the request processor, unvalidated from a `Parser`.
 */
data class ReadPart(val part: ResponsePart) : StreamPart

/**
 * A block that was refused, in the place the model wrote it; reading goes on after the block.
 *
 * The [error] is an [A2uiParseException] (the block cannot be read, or the response ended inside
 * it) or a `A2uiValidationException` (the renderer would refuse it); the type is [Throwable].
 * [Invariant] It never carries partial results and never a cause. The refused block left nothing in
 * the processor's state.
 */
data class ErrorPart(val error: Throwable) : StreamPart
