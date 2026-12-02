package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.A2uiDecodeException
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CallAgentFunction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Result of running one applicable conformance case. */
sealed interface CaseOutcome {
    /** [evidence] names the raised errors that satisfied the case's error expectations, if any. */
    data class Pass(val evidence: String = "") : CaseOutcome

    data class Fail(val detail: String) : CaseOutcome
}

/** Thrown inside an adapter to fail the current case with [detail]. */
class CaseFailure(val detail: String) : RuntimeException(detail)

/** Fails the current case unless [condition] holds. */
fun ensure(condition: Boolean, detail: () -> String) {
    if (!condition) throw CaseFailure(detail())
}

/**
 * An error AnySDUI produced while handling a case: a rejected decode, or an error the host emitted.
 *
 * [category] is the upstream error category this maps to (see [ErrorExpectation]). [details] holds
 * what the runtime knows in process about where and why it failed: the path and detail code of a
 * validation error or of a refused envelope field, and nothing for any other error. [emitted] is
 * the [A2uiError] the agent would receive, when there is one: the keys `surfaceId`, `path`,
 * `functionCallId` and `rendererError` are compared with it as [A2uiMessageSerializer] encodes it.
 */
data class ObservedError(
    val category: String,
    val code: String?,
    val message: String,
    val details: List<Detail> = emptyList(),
    val emitted: A2uiError? = null,
) {

    /**
     * One structured failure: a JSON Pointer [path] and a lower-case [code] such as
     * `missing_field`.
     */
    data class Detail(val path: String, val code: String)

    companion object {
        /**
         * Maps an emitted [A2uiError] to its upstream category: the circular,
         * self-reference and recursion-limit codes are a `RecursionError`; `EXPRESSION_ERROR` an
         * `ExpressionError`; `CATALOG_ERROR` and a Validation tagged [A2uiError.CATALOG_UNRESOLVED]
         * a `CatalogError`; a Validation tagged [A2uiError.RECURSION_LIMIT] a `RecursionError`
         *; a Validation tagged [A2uiError.DATA_WRITE_REJECTED] a `DataError`; any other
         * Validation a `ValidationError` and any other Surface error an `IntegrityError`.
         */
        fun of(error: A2uiError): ObservedError =
            when (error) {
                is A2uiError.Validation ->
                    ObservedError(
                        when (error.detailCode) {
                            A2uiError.CATALOG_UNRESOLVED -> "CatalogError"
                            A2uiError.DATA_WRITE_REJECTED -> "DataError"
                            A2uiError.RECURSION_LIMIT -> "RecursionError"
                            else -> "ValidationError"
                        },
                        error.code,
                        error.message,
                        listOfNotNull(error.detailCode?.let { Detail(error.path, it) }),
                        error,
                    )
                is A2uiError.Surface ->
                    ObservedError(
                        when (error.code) {
                            A2uiError.CIRCULAR_REFERENCE,
                            A2uiError.SELF_REFERENCE,
                            A2uiError.RECURSION_LIMIT_EXCEEDED -> "RecursionError"
                            A2uiError.EXPRESSION_ERROR -> "ExpressionError"
                            A2uiError.CATALOG_ERROR -> "CatalogError"
                            else -> "IntegrityError"
                        },
                        error.code,
                        error.message,
                        emitted = error,
                    )
                else -> ObservedError("StateError", error.code, error.message, emitted = error)
            }

        /**
         * The message at [index] of its step, which the protocol serializer refused to decode;
         * [emitted] is the error the transport would answer it with (`undecodableFrameError`).
         */
        fun decode(e: Throwable, index: Int, emitted: A2uiError? = null): ObservedError =
            ObservedError(
                "ValidationError",
                emitted?.code,
                "decode failed: ${e.message ?: e::class.simpleName}",
                listOfNotNull(
                    (e as? A2uiDecodeException)?.let {
                        Detail("/messages/$index${it.path}", it.detailCode)
                    }
                ),
                emitted,
            )
    }
}

/**
 * Matches an upstream `expectError` / `expect_error` value against [ObservedError]s.
 *
 * Mirrors upstream's renderer harness (`dart/a2ui_core/test/conformance`): the category must match,
 * with `ValidationError` also accepting `IntegrityError` and `RecursionError` and every other
 * category accepting only itself (the wire carries no category), and `message` is a
 * case-insensitive regex that must be found in the error message. `code` must equal the code on the
 * wire. `surfaceId`, `path` and `functionCallId` must equal the key of the error as
 * [A2uiMessageSerializer] encodes it (what the agent receives; a key the encoding drops is absent).
 * `rendererError` is `{version, error}` with an equal version, the same key set as the encoded
 * `error`, an exact `code`, `surfaceId`, `path` and `functionCallId`, a `message` matched like
 * `message`, and the encoded envelope must pass `renderer_to_agent.json`. Every `details` item must
 * match a detail of that same error: an equal `code`, an equal `surfaceId` when given, and a `path`
 * whose segments (split on `.` or `/`) end the observed path's; upstream's own comparison is not
 * vendored (ledger `#375/L10`).
 *
 * [Invariant] A key the harness cannot verify never matches, here or inside a `details` or
 * `rendererError` item, so an unverifiable expectation fails the case instead of passing it. A
 * wrong-shaped value or an observed error with no `emitted` error fails naming the key. [Invariant]
 * An expected `surfaceId` on an error whose encoding carries a `functionCallId` and no `surfaceId`
 * is compared with the `surfaceId` of the `callAgentFunction` in `outbound` that has that id
 *; with no such message it fails, naming the key.
 */
object ErrorExpectation {

    private val SUPPORTED_KEYS =
        setOf(
            "category",
            "message",
            "code",
            "details",
            "surfaceId",
            "path",
            "functionCallId",
            "rendererError",
        )
    private val DETAIL_KEYS = setOf("path", "code", "surfaceId")
    private val ENCODED_KEYS = listOf("surfaceId", "path", "functionCallId")
    private val RENDERER_ERROR_KEYS = setOf("version", "error")
    private val RENDERER_ERROR_BODY_KEYS =
        setOf("code", "message", "surfaceId", "path", "functionCallId")

    /** Null when some error in [observed] satisfies [expected]; otherwise why none does. */
    fun mismatch(
        expected: JsonElement,
        observed: List<ObservedError>,
        outbound: List<CallAgentFunction> = emptyList(),
    ): String? {
        if (observed.isEmpty()) return "expected an error ($expected) but none was raised"
        val spec =
            when (expected) {
                is JsonPrimitive -> JsonObject(mapOf("message" to expected))
                is JsonObject -> expected
                else -> return "unsupported expectError shape: $expected"
            }
        val unsupported = spec.keys - SUPPORTED_KEYS
        if (unsupported.isNotEmpty())
            return "expectError keys $unsupported cannot be verified by this harness"
        shapeFault(spec)?.let {
            return it
        }
        val reasons = observed.map { failure(spec, it, outbound) ?: return null }
        return "no raised error matches $spec; " +
            observed.zip(reasons).joinToString {
                "${it.first.category}(${it.first.code}): ${it.first.message} [${it.second}]"
            }
    }

    /** Why [spec] is wrongly shaped, naming the key, or null. */
    private fun shapeFault(spec: JsonObject): String? {
        for (key in listOf("category", "message", "code") + ENCODED_KEYS) {
            val value = spec[key] ?: continue
            if (value !is JsonPrimitive || !value.isString)
                return "expectError $key must be a string"
        }
        val details = spec["details"]
        if (details != null) {
            if (details !is JsonArray) return "expectError details must be a list"
            for (item in details) {
                if (item !is JsonObject) return "expectError details items must be objects"
                for (key in listOf("path", "code", "surfaceId")) {
                    val value = item[key] ?: continue
                    if (value !is JsonPrimitive || !value.isString)
                        return "expectError details.$key must be a string"
                }
            }
        }
        val renderer = spec["rendererError"] ?: return null
        if (renderer !is JsonObject) return "expectError rendererError must be an object"
        val unknown = renderer.keys - RENDERER_ERROR_KEYS
        if (unknown.isNotEmpty()) return "rendererError keys $unknown cannot be verified"
        val body =
            renderer["error"] as? JsonObject ?: return "rendererError.error must be an object"
        val unknownBody = body.keys - RENDERER_ERROR_BODY_KEYS
        if (unknownBody.isNotEmpty())
            return "rendererError.error keys $unknownBody cannot be verified"
        for ((key, value) in body) {
            if (value !is JsonPrimitive || !value.isString)
                return "rendererError.error.$key must be a string"
        }
        return null
    }

    /** Null when [error] satisfies [spec]; otherwise the first reason it does not. */
    private fun failure(
        spec: JsonObject,
        error: ObservedError,
        outbound: List<CallAgentFunction>,
    ): String? {
        val category = (spec["category"] as? JsonPrimitive)?.content
        if (category != null) {
            val accepted =
                if (category == "ValidationError")
                    setOf("ValidationError", "IntegrityError", "RecursionError")
                else setOf(category)
            if (error.category !in accepted) return "category ${error.category}"
        }
        val message = (spec["message"] as? JsonPrimitive)?.content
        if (message != null && !messageMatches(message, error.message)) return "message"
        val encodedKey = spec.keys.firstOrNull { it in ENCODED_KEYS || it == "rendererError" }
        val wire: JsonObject? = error.emitted?.let(::encodedError)
        if (encodedKey != null && wire == null) {
            return "$encodedKey cannot be verified: no emitted error to encode"
        }
        // The code on the wire when there is an error to encode, else the observed code.
        val code = (spec["code"] as? JsonPrimitive)?.content
        if (code != null && (wire?.get("code")?.jsonPrimitive?.content ?: error.code) != code)
            return "code"
        for (key in ENCODED_KEYS) {
            val want = (spec[key] as? JsonPrimitive)?.content ?: continue
            val encoded = (wire?.get(key) as? JsonPrimitive)?.content
            if (key == "surfaceId" && encoded == null) {
                // A function-call error names the call, not the surface: the surface is the one the
                // call was sent for.
                val callId = (wire?.get("functionCallId") as? JsonPrimitive)?.content
                if (callId != null) {
                    val sent =
                        outbound.firstOrNull { it.functionCallId == callId }
                            ?: return "surfaceId cannot be verified: no callAgentFunction with " +
                                "functionCallId '$callId' was sent"
                    if (sent.surfaceId != want) return key
                    continue
                }
            }
            if (encoded != want) return key
        }
        (spec["rendererError"] as? JsonObject)?.let { renderer ->
            rendererErrorFault(renderer, error.emitted!!, wire!!)?.let {
                return it
            }
        }
        val details = spec["details"] ?: return null
        if (details !is JsonArray) return "details"
        for (item in details) {
            if (item !is JsonObject) return "details"
            if (error.details.none { detailMatches(item, it, wire) }) return "details $item"
        }
        return null
    }

    private fun messageMatches(expected: String, actual: String): Boolean =
        actual.contains(expected, ignoreCase = true) ||
            Regex(expected, RegexOption.IGNORE_CASE).containsMatchIn(actual)

    private fun encodedError(error: A2uiError): JsonObject =
        Json.parseToJsonElement(A2uiJson.encodeToString(A2uiMessageSerializer, error))
            .jsonObject["error"]!!
            .jsonObject

    private fun rendererErrorFault(
        renderer: JsonObject,
        emitted: A2uiError,
        wire: JsonObject,
    ): String? {
        val envelope = A2uiJson.encodeToString(A2uiMessageSerializer, emitted)
        val version = (renderer["version"] as? JsonPrimitive)?.content
        if (version != emitted.version) return "rendererError.version"
        val body = renderer["error"] as JsonObject
        if (body.keys != wire.keys) return "rendererError.error keys ${body.keys} != ${wire.keys}"
        for ((key, want) in body) {
            val expected = (want as JsonPrimitive).content
            val actual = wire.getValue(key).jsonPrimitive.content
            if (key == "message") {
                if (!messageMatches(expected, actual)) return "rendererError.error.message"
            } else if (expected != actual) return "rendererError.error.$key"
        }
        // Unreachable end to end today: the encoder never writes an envelope that breaks
        // renderer_to_agent.json. [schemaFault] is tested directly so the check stays honest.
        return schemaFault(envelope)
    }

    /**
     * Why [envelope] breaks `renderer_to_agent.json`, or null. Separate so a test can hand it an
     * envelope the encoder never writes: no [A2uiError] encodes to a violation.
     */
    internal fun schemaFault(envelope: String): String? {
        val violations = A2uiSchemas.validateEnvelope(envelope)
        if (violations.isNotEmpty()) return "renderer_to_agent.json: ${violations.joinToString()}"
        return null
    }

    private fun detailMatches(
        expected: JsonObject,
        detail: ObservedError.Detail,
        wire: JsonObject?,
    ): Boolean {
        if ((expected.keys - DETAIL_KEYS).isNotEmpty()) return false
        val code = (expected["code"] as? JsonPrimitive)?.content
        if (code != null && code != detail.code) return false
        val surfaceId = (expected["surfaceId"] as? JsonPrimitive)?.content
        if (surfaceId != null && (wire?.get("surfaceId") as? JsonPrimitive)?.content != surfaceId)
            return false
        val path = (expected["path"] as? JsonPrimitive)?.content ?: return true
        return segments(detail.path).takeLast(segments(path).size) == segments(path)
    }

    private fun segments(path: String): List<String> =
        path.split('.', '/').filter { it.isNotEmpty() }
}
