package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ErrorPart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.StreamPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.protocol.A2uiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Upstream `direct_json/response_streaming.yaml` against `DirectJsonParser.parseChunk`.
 *
 * A case with a ValidationError step (`expect_error`, or an `expect[].error`) runs every step
 * through the processor's stream instead, which validates (parseChunk never does, RFC-0008 §4.3),
 * and compares the error's `message`. A case with `args.after_rejected_block: continue` runs
 * through the processor's continuing stream, where a rejected block is an error part. Such a case
 * that states `progressive_keys` or `wrapped` fails, since the processor takes neither; any value
 * of `after_rejected_block` other than `continue` or `end` fails.
 *
 * A ParseError step compares `expect_partial_results` with the exception's partial results when it
 * states them; every step compares `expect_in_block` when it states it. A case with `expect_close`
 * compares it with the parts closing the stream returns.
 *
 * A case with `expect_matches_single_shot` also closes the stream and compares the parts it yielded
 * and the ones closing returned with a single parse, adjacent text joined, since chunk boundaries
 * may split a text run and change nothing else.
 *
 * All 118 cases run. The parser returns a message in the call where it closes, as upstream's stream
 * does. The cases that heal what RFC-0008's stream does not (the closed components of a message
 * still open, an `updateDataModel` with no path), the processor-routed case that states
 * `progressive_keys`, and the cases for protocol 0.8 and 0.9 fail and are listed. No
 * `expect_matches_single_shot` case splits one block's messages over calls, so the single-shot
 * comparison does not join adjacent message lists.
 */
class DirectJsonResponseStreamingConformanceTest {
    /** A rejected block, by the category of its error. */
    private data class Rejected(val category: String)

    @Test
    fun directJsonResponseStreamingSuite() =
        CatalogConformance.runSuite(
            "direct_json/response_streaming",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect_close",
                        "expect_matches_single_shot",
                        "name",
                        "steps",
                    ),
                "args" to
                    setOf(
                        "after_rejected_block",
                        "catalog",
                        "catalogs",
                        "format",
                        "progressive_keys",
                        "wrapped",
                    ),
                "steps[]" to
                    setOf(
                        "expect",
                        "expect_error",
                        "expect_in_block",
                        "expect_partial_results",
                        "input",
                    ),
                "steps[].expect[]" to setOf("a2ui", "error", "text"),
                "steps[].expect[].error" to setOf("category"),
                "steps[].expect_error" to setOf("category"),
                "steps[].expect_partial_results[]" to setOf("a2ui", "text"),
                "expect_close[]" to setOf("a2ui", "error", "text"),
                "expect_close[].error" to setOf("category"),
            ),
        ) { case ->
            assertEquals("parse_chunk", case.action)
            val steps = case.raw["steps"] as JsonArray
            val args = CatalogConformance.args(case)
            val after = (args["after_rejected_block"] as? JsonPrimitive)?.content
            if (after != null && after != "continue" && after != "end")
                fail("after_rejected_block $after is neither continue nor end")
            val continuing = after == "continue"
            val validates = steps.any { validatesAt(it as JsonObject) }
            if (validates || continuing) {
                // The processor's streams validate; they take neither key, so none is dropped.
                for (key in listOf("progressive_keys", "wrapped")) if (key in args)
                    fail(
                        "a case run through the processor states $key, which its streams do not take"
                    )
            }
            val wrapped = (args["wrapped"] as? JsonPrimitive)?.booleanOrNull
            val parser = DirectJsonConformance.parser(case)
            val accept: (String) -> List<StreamPart>
            val finish: () -> List<StreamPart>
            val inBlock: () -> Boolean
            if (continuing) {
                val stream =
                    A2uiRequestProcessor(DirectJsonConformance.catalogs(case))
                        .createContinuingStream()
                accept = stream::accept
                finish = stream::finish
                inBlock = { stream.isInBlock }
            } else if (validates) {
                val stream =
                    A2uiRequestProcessor(DirectJsonConformance.catalogs(case)).createStream()
                accept = { chunk -> stream.accept(chunk).map(::ReadPart) }
                finish = { stream.finish().map(::ReadPart) }
                inBlock = { stream.isInBlock }
            } else {
                accept = { chunk ->
                    val parts =
                        if (wrapped == null) parser.parseChunk(chunk)
                        else parser.parseChunk(chunk, wrapped)
                    parts.map(::ReadPart)
                }
                finish = { parser.finishChunks().map(::ReadPart) }
                inBlock = { parser.isInBlock }
            }
            val yielded = ArrayList<Any>()
            val joined = StringBuilder()
            for (step in steps) {
                step as JsonObject
                val input = CatalogConformance.text(step, "input")!!
                joined.append(input)
                val error = step["expect_error"] as? JsonObject
                if (error != null) {
                    when (val category = CatalogConformance.text(error, "category")) {
                        "ParseError" -> {
                            val failure = assertFailsWith<A2uiParseException> { accept(input) }
                            val partial = step["expect_partial_results"]
                            if (partial != null)
                                assertEquals(
                                    expected(partial),
                                    failure.partialResults.map(::content),
                                )
                        }
                        "ValidationError" -> {
                            if ("expect_partial_results" in step)
                                fail("a ValidationError step does not carry partial results")
                            DirectJsonConformance.assertRefused(error) { accept(input) }
                        }
                        else -> fail("error category $category is not raised by a parser")
                    }
                } else {
                    if ("expect_partial_results" in step)
                        fail("expect_partial_results is stated on a step that does not raise")
                    val parts = accept(input).map(::streamContent)
                    assertEquals(expected(step["expect"]), parts)
                    yielded.addAll(parts)
                }
                step["expect_in_block"]?.let { stated ->
                    val expectedInBlock =
                        (stated as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
                            ?: fail("expect_in_block is not a boolean: $stated")
                    assertEquals(expectedInBlock, inBlock(), "expect_in_block after $input")
                }
            }
            val single = (case.raw["expect_matches_single_shot"] as? JsonPrimitive)?.booleanOrNull
            val expectClose = case.raw["expect_close"]
            if (expectClose != null || single == true) {
                // Closing the stream returns what it held back (a trailing backtick, say).
                val closing = finish().map(::streamContent)
                if (expectClose != null) assertEquals(expected(expectClose), closing)
                if (single == true) {
                    val whole = DirectJsonConformance.parser(case)
                    val once =
                        if (wrapped == null) whole.parseResponse(joined.toString())
                        else whole.parseResponse(joined.toString(), wrapped)
                    assertEquals(
                        DirectJsonConformance.joinedTextRuns(once.map(::content)),
                        DirectJsonConformance.joinedTextRuns(yielded + closing),
                    )
                }
            }
        }

    /** Whether [step] expects a validation error, as `expect_error` or as an `expect[]` element. */
    private fun validatesAt(step: JsonObject): Boolean {
        val error = step["expect_error"] as? JsonObject
        if (error != null && CatalogConformance.text(error, "category") == "ValidationError")
            return true
        return (step["expect"] as? JsonArray).orEmpty().any {
            val rejected = (it as? JsonObject)?.get("error") as? JsonObject
            rejected != null && CatalogConformance.text(rejected, "category") == "ValidationError"
        }
    }

    private fun streamContent(part: StreamPart): Any =
        when (part) {
            is ReadPart -> content(part.part)
            is ErrorPart ->
                Rejected(
                    when (part.error) {
                        is A2uiParseException -> "ParseError"
                        is A2uiValidationException -> "ValidationError"
                        else -> fail("an error part holds ${part.error::class.simpleName}")
                    }
                )
        }

    /** A part by what it carries. `isFinal` is not compared: the suite's parts do not have it. */
    private fun content(part: ResponsePart): Any =
        when (part) {
            is TextPart -> part.text
            is A2uiPart -> part.a2ui
        }

    private fun expected(expect: JsonElement?): List<Any> =
        (expect as JsonArray).map { part ->
            part as JsonObject
            val rejected = part["error"] as? JsonObject
            if (rejected != null) Rejected(CatalogConformance.text(rejected, "category")!!)
            else
                CatalogConformance.text(part, "text")
                    ?: DirectJsonConformance.messages(part["a2ui"]) as List<A2uiMessage>
        }
}
