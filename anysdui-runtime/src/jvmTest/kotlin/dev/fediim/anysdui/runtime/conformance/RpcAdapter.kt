package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.undecodableFrameError
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * Runs `handle_rpc` cases: builds a [SurfaceHost] from the case, applies `args.message` and the
 * outbound calls to it, and compares what the host sent and raised with the case's expectations.
 * `expectError` and `expect.error` are both error expectations, matched by [ErrorExpectation].
 *
 * [Invariant] (I1) Only these keys can be expressed; any other key fails the case. `args`:
 * `message`, `functionMetadata`, `userActivationPresent`, `catalogId`, `catalogVersion`,
 * `outboundCall`, `secondOutboundCall`, `inboundResponse`, `lateInboundResponse`, `afterCall`,
 * `outboundListener`, `surfaceId`, `dataModel`, `uiBindingScenario`, `uiActionFallbackScenario`. A
 * `functionMetadata` entry: `allowedCallers`, `requiresUserActivation`, `parameters`. An outbound
 * call: `surfaceId`, `functionCallId`, `callFunction`, `timeoutMs`. `expect`: `response`, `error`,
 * `correlatedCallId`, `result`, `inFlightError`, `lateResponseIgnored`; a scenario case has the
 * keys [RpcUiScenarios] lists. [Invariant] Each `functionMetadata` entry is one registered function
 * whose handler is a stub (I2): it returns `expect.response.rendererFunctionResponse.value` when
 * the key is present (`null` included) and otherwise throws [STUB_MESSAGE]; `echoArgs` instead
 * returns the arguments it received (`#1582/L16`). A pass therefore verifies dispatch, the caller
 * boundary, correlation and the envelope, not the function's behaviour (ledger `#377/L4`). An
 * absent `allowedCallers` is `rendererOnly` and an absent `requiresUserActivation` is false
 * (`#377/L6`). [Invariant] (I3) An expected `error.message` passes when the sent message contains
 * it, case-insensitively and literally; every other key is compared with [JsonCompare.equal].
 * `response: null` means nothing was sent. [Invariant] (I4) A local `Failure` that completes an
 * outbound call is an observed error `StateError(code)`. [Invariant] The host holds the catalogs
 * [validatorOf] chooses, as upstream's reference harness does; a case with `args.catalogId`
 * and a `parameters` entry fails (`#377/L9`). [Invariant] `userActivationPresent` is validated and
 * recorded only: the runtime has no input for it (`#377/L7`). [Invariant] An outbound call creates
 * its surface first and passes the case's `functionCallId` to the host, so `correlatedCallId` must
 * be one of the ids the host sent; `secondOutboundCall` is made on the same host and is expected to
 * fail with `DUPLICATE` when it reuses a held id. `afterCall: cancel` cancels the surface's calls,
 * `afterCall: dispose` cancels the host's scope and calls again (the in-flight call is then
 * `expect.inFlightError`, the later one `expectError`); `outboundListener: false` gives the host no
 * transport. A `lateInboundResponse` is applied once every call has settled and must send nothing,
 * raise nothing and leave nothing pending. `surfaceId` and `dataModel` create that surface first,
 * sharing its data model. The harness waits for an answer only when `timeoutMs` is set, for at most
 * `timeoutMs + 5 s`. Every pass carries evidence.
 */
object RpcAdapter {

    /** The text of the stub's exception; it contains none of the upstream expected messages. */
    internal const val STUB_MESSAGE = "conformance stub has no value"

    private const val WAIT_SLACK_MS = 5_000L

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "catalog",
            "args",
            "expect",
            "expectError",
        )
    private val ARGS_KEYS =
        setOf(
            "message",
            "functionMetadata",
            "userActivationPresent",
            "catalogId",
            "catalogVersion",
            "outboundCall",
            "secondOutboundCall",
            "inboundResponse",
            "lateInboundResponse",
            "afterCall",
            "outboundListener",
            "surfaceId",
            "dataModel",
            "uiBindingScenario",
            "uiActionFallbackScenario",
        )
    private val METADATA_KEYS =
        setOf("allowedCallers", "requiresUserActivation", "parameters", "catalogId")
    private val OUTBOUND_KEYS = setOf("surfaceId", "functionCallId", "callFunction", "timeoutMs")
    private val EXPECT_KEYS =
        setOf(
            "response",
            "error",
            "correlatedCallId",
            "result",
            "inFlightError",
            "lateResponseIgnored",
        )

    internal class Declared(
        val name: String,
        val catalogId: String?,
        val allowedCallers: String?,
        val requiresUserActivation: Boolean,
        val parameters: JsonObject?,
    ) {
        val callableFrom: CallableFrom
            get() =
                when (allowedCallers) {
                    "rendererOrAgent" -> CallableFrom.RENDERER_OR_AGENT
                    "agentOnly" -> CallableFrom.AGENT_ONLY
                    else -> CallableFrom.RENDERER_ONLY
                }
    }

    private const val BASIC_ID = "basic"
    private const val BASIC_CATALOG = "catalogs/basic/v1/catalog.json"

    private class Outbound(
        val surfaceId: String,
        val functionCallId: String?,
        val call: FunctionInvocation,
        val timeoutMs: Long?,
    )

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknownKeys = raw.keys - CASE_KEYS
        ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
        val args = raw["args"] as? JsonObject ?: throw CaseFailure("case declares no args")
        val unsupported = args.keys - ARGS_KEYS
        ensure(unsupported.isEmpty()) { "args $unsupported cannot be verified" }
        if ("uiBindingScenario" in args || "uiActionFallbackScenario" in args) {
            ensure(raw["expectError"] == null) {
                "a scenario case cannot be combined with expectError"
            }
            return RpcUiScenarios.run(args, raw["expect"] as? JsonObject)
        }
        val functions = functionsOf(args["functionMetadata"])
        val userActivation = booleanOf(args["userActivationPresent"], "userActivationPresent")
        val catalogId = stringOf(args["catalogId"], "catalogId")
        val catalogVersion = stringOf(args["catalogVersion"], "catalogVersion")
        ensure((catalogId == null) == (catalogVersion == null)) {
            "args.catalogId and args.catalogVersion go together"
        }
        ensure(catalogId == null || functions.none { it.parameters != null }) {
            "functionMetadata.parameters cannot be combined with args.catalogId"
        }
        val outbound = args["outboundCall"]?.let { outboundOf(it, "outboundCall") }
        val secondOutbound =
            args["secondOutboundCall"]?.let { outboundOf(it, "secondOutboundCall") }
        val afterCall = stringOf(args["afterCall"], "afterCall")
        ensure(afterCall == null || afterCall == "cancel" || afterCall == "dispose") {
            "args.afterCall '$afterCall' cannot be verified"
        }
        val listener = booleanOf(args["outboundListener"], "outboundListener") ?: true
        val surfaceId = stringOf(args["surfaceId"], "surfaceId")
        val dataModel =
            args["dataModel"]?.let {
                it as? JsonObject ?: throw CaseFailure("dataModel is no object")
            }
        val expect = raw["expect"] as? JsonObject
        if (expect != null) {
            val unknown = expect.keys - EXPECT_KEYS
            ensure(unknown.isEmpty()) { "expectation keys $unknown cannot be verified" }
        }
        ensure(raw["expectError"] != null || expect != null) { "case declares no expect" }
        val message = args["message"]
        val stub = stubOf(expect)

        val registry = FunctionRegistry<SurfaceHost>()
        for (function in functions) {
            registry.register(
                RegisteredFunction(
                    name = function.name,
                    callableFrom = function.callableFrom,
                    requiresUserActivation = function.requiresUserActivation,
                    handler =
                        if (function.name == "echoArgs") { callArgs, _ -> callArgs }
                        else { _, _ -> stub() },
                ),
                templateArgs =
                    if (function.name == "renderTemplate") setOf("value") else emptySet(),
            )
            RpcMockFunctions.expressionOf(function.name)?.let {
                registry.registerExpression(function.name, it)
            }
        }
        val evidence = mutableListOf<String>()
        val validator = validatorOf(catalogId, catalogVersion, functions, message, expect, evidence)
        userActivation?.let {
            evidence += "userActivationPresent=$it (recorded only: the runtime has no input for it)"
        }
        for (function in functions) {
            evidence +=
                "${function.name}: ${function.callableFrom}" +
                    (if (function.requiresUserActivation) ", requiresUserActivation" else "") +
                    ", handler is a harness stub"
        }

        callOf(message)?.let { evidence += "applied callRendererFunction $it" }
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val transport = if (listener) RecordingTransport() else null
            val host =
                SurfaceHost(
                    transport = transport,
                    validator = validator,
                    validationMode = ValidationMode.STRICT,
                    functionRegistry = registry,
                    coroutineScope = scope,
                )
            val observed = mutableListOf<ObservedError>()
            val pending = mutableListOf<Pair<Outbound, Deferred<FunctionResult>>>()
            val created = mutableSetOf<String>()
            surfaceId?.let {
                created += it
                host.apply(CreateSurface(it, sendDataModel = true, dataModel = dataModel))
            }
            fun callOutbound(call: Outbound) {
                if (created.add(call.surfaceId)) host.apply(CreateSurface(call.surfaceId))
                pending +=
                    call to
                        host.callAgentFunction(
                            call.surfaceId,
                            call.call.call,
                            call.call.args,
                            call.call.catalogId,
                            call.timeoutMs ?: SurfaceHost.DEFAULT_AGENT_CALL_TIMEOUT_MS,
                            call.functionCallId,
                        )
            }
            for (call in listOfNotNull(outbound, secondOutbound)) callOutbound(call)
            val inFlight = pending.size
            when (afterCall) {
                "cancel" -> outbound?.let { host.cancelSurfaceCalls(it.surfaceId) }
                "dispose" -> {
                    scope.cancel()
                    runBlocking { scope.coroutineContext.job.join() }
                    outbound?.let { callOutbound(it) }
                }
            }
            if (message != null) {
                try {
                    host.apply(A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, message))
                } catch (e: Exception) {
                    observed.add(
                        ObservedError.decode(e, 0, undecodableFrameError(message.toString(), e))
                    )
                }
            }
            args["inboundResponse"]?.let {
                host.apply(A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, it))
            }
            for ((call, answer) in pending) {
                val timeoutMs = call.timeoutMs ?: continue
                runBlocking { withTimeoutOrNull(timeoutMs + WAIT_SLACK_MS) { answer.await() } }
            }
            val lateResponse = args["lateInboundResponse"]
            if (lateResponse != null) {
                ensure(pending.all { it.second.isCompleted }) {
                    "lateInboundResponse needs every outbound call to have settled"
                }
                val sentBefore = transport?.sent?.size ?: 0
                val errorsBefore = host.emittedErrors.size
                host.apply(A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, lateResponse))
                ensure((transport?.sent?.size ?: 0) == sentBefore) {
                    "a late response sent ${transport?.sent?.drop(sentBefore)}"
                }
                ensure(host.emittedErrors.size == errorsBefore) {
                    "a late response raised an error"
                }
                ensure(host.pendingAgentCallCount == 0) {
                    "${host.pendingAgentCallCount} call(s) pending after a late response"
                }
                val answered = pending.map {
                    (it.second.getCompleted() as? FunctionResult.Value)?.value
                }
                ensure(answered.none { it != null }) { "a late response changed a settled call" }
                evidence += "a late response was ignored: nothing sent, raised or pending"
            }
            host.emittedErrors.mapTo(observed) { ObservedError.of(it) }
            val results = mutableListOf<FunctionResult?>()
            for ((_, answer) in pending) {
                val result = if (answer.isCompleted) answer.getCompleted() else null
                results += result
                (result as? FunctionResult.Failure)?.let {
                    observed += ObservedError("StateError", it.code, it.message)
                }
            }
            val sentMessages = transport?.sent ?: emptyList()
            val sentIds =
                sentMessages.filterIsInstance<CallAgentFunction>().map { it.functionCallId }
            if (pending.isNotEmpty()) evidence += "sent callAgentFunction ids: $sentIds"
            if (observed.isNotEmpty()) {
                evidence +=
                    "raised ${observed.joinToString { "${it.category}(${it.code}): ${it.message}" }}"
            }

            val expectedError = raw["expectError"]
            if (expectedError != null) {
                ErrorExpectation.mismatch(expectedError, observed)?.let { throw CaseFailure(it) }
                // The `expect` block is still checked below.
                if (expect == null) return CaseOutcome.Pass(evidence.joinToString("; "))
            }
            val expected = expect ?: throw CaseFailure("case declares no expect")
            ensure(expected.isNotEmpty()) { "expect asserts nothing" }
            val expectedResultError = expected["error"]
            if (expectedResultError != null) {
                ErrorExpectation.mismatch(expectedResultError, observed)?.let {
                    throw CaseFailure("expect.error: $it")
                }
            } else if (expectedError == null) {
                ensure(observed.isEmpty()) {
                    "unexpected error(s): ${observed.joinToString { "${it.category}: ${it.message}" }}"
                }
            }
            expected["correlatedCallId"]?.let { id ->
                val wanted = (id as? JsonPrimitive)?.content
                ensure(wanted != null && wanted in sentIds) {
                    "correlatedCallId $id is not an id the host sent: $sentIds"
                }
            }
            expected["inFlightError"]?.let { wanted ->
                val failures =
                    results.take(inFlight).mapNotNull {
                        (it as? FunctionResult.Failure)?.let { f ->
                            ObservedError("StateError", f.code, f.message)
                        }
                    }
                ErrorExpectation.mismatch(wanted, failures)?.let {
                    throw CaseFailure("expect.inFlightError: $it")
                }
            }
            expected["lateResponseIgnored"]?.let {
                ensure(
                    args["lateInboundResponse"] != null && (it as? JsonPrimitive)?.content == "true"
                ) {
                    "lateResponseIgnored needs a lateInboundResponse and the value true"
                }
            }
            expected["result"]?.let { wanted ->
                val value =
                    (results.firstOrNull() as? FunctionResult.Value)?.value
                        ?: throw CaseFailure("outbound call has no result, expected $wanted")
                ensure(JsonCompare.equal(value, wanted)) { "result is $value, expected $wanted" }
            }
            if ("response" in expected) {
                val sent = sentMessages.map {
                    A2uiJson.encodeToJsonElement(A2uiMessageSerializer, it)
                }
                when (val expectedResponse = expected.getValue("response")) {
                    is JsonNull -> {
                        ensure(sent.isEmpty()) { "sent $sent, expected no response" }
                        evidence += "nothing was sent"
                    }
                    else -> {
                        val matched = sent.firstOrNull { responseMatches(it, expectedResponse) }
                        ensure(matched != null) {
                            "sent $sent, expected response $expectedResponse"
                        }
                        evidence += "host sent $matched"
                    }
                }
            }
            if (stub.hasValue) evidence += "value from harness stub: ${stub.value}"
            return CaseOutcome.Pass(evidence.joinToString("; "))
        } finally {
            scope.cancel()
        }
    }

    /** The stub of I2; [hasValue] says whether the case supplied the value it returns. */
    private class Stub(val hasValue: Boolean, val value: JsonElement) {
        operator fun invoke(): JsonElement =
            if (hasValue) value else throw IllegalStateException(STUB_MESSAGE)
    }

    private fun stubOf(expect: JsonObject?): Stub {
        val body = (expect?.get("response") as? JsonObject)?.get("rendererFunctionResponse")
        val has = body is JsonObject && "value" in body
        return Stub(has, if (has) (body as JsonObject).getValue("value") else JsonNull)
    }

    /**
     * Whether [actual] is [expected] by I3: equal, except that an expected
     * `rendererFunctionResponse.error.message` only has to be contained, ignoring case.
     */
    private fun responseMatches(actual: JsonElement, expected: JsonElement): Boolean {
        val wanted = messageOf(expected) ?: return JsonCompare.equal(actual, expected)
        val sent = messageOf(actual) ?: return false
        return sent.contains(wanted, ignoreCase = true) &&
            JsonCompare.equal(withoutMessage(actual), withoutMessage(expected))
    }

    private fun callOf(message: JsonElement?): String? {
        val body = (message as? JsonObject)?.get("callRendererFunction") as? JsonObject
        val call = body?.get("callFunction") as? JsonObject
        return call?.let {
            "'${(it["@call"] as? JsonPrimitive)?.content}' in catalog '${(it["catalogId"] as? JsonPrimitive)?.content}'"
        }
    }

    private fun errorOf(response: JsonElement): JsonObject? =
        ((response as? JsonObject)?.get("rendererFunctionResponse") as? JsonObject)?.get("error")
            as? JsonObject

    private fun messageOf(response: JsonElement): String? =
        (errorOf(response)?.get("message") as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun withoutMessage(response: JsonElement): JsonElement {
        val root = response as JsonObject
        val body = root.getValue("rendererFunctionResponse") as JsonObject
        val error = body.getValue("error") as JsonObject
        return JsonObject(
            root +
                ("rendererFunctionResponse" to
                    JsonObject(body + ("error" to JsonObject(error - "message"))))
        )
    }

    private fun functionsOf(element: JsonElement?): List<Declared> {
        if (element == null) return emptyList()
        val metadata = element as? JsonObject ?: throw CaseFailure("functionMetadata is no object")
        return metadata.map { (name, entry) ->
            val body =
                entry as? JsonObject ?: throw CaseFailure("functionMetadata.$name is no object")
            val unknown = body.keys - METADATA_KEYS
            ensure(unknown.isEmpty()) { "functionMetadata.$name keys $unknown cannot be verified" }
            val callers = stringOf(body["allowedCallers"], "functionMetadata.$name.allowedCallers")
            ensure(
                callers == null || callers in setOf("rendererOnly", "rendererOrAgent", "agentOnly")
            ) {
                "functionMetadata.$name.allowedCallers '$callers' is not a v1.0 value"
            }
            val parameters = body["parameters"]
            ensure(parameters == null || parameters is JsonObject) {
                "functionMetadata.$name.parameters is no object"
            }
            Declared(
                name,
                stringOf(body["catalogId"], "functionMetadata.$name.catalogId"),
                callers,
                booleanOf(
                    body["requiresUserActivation"],
                    "functionMetadata.$name.requiresUserActivation",
                ) ?: false,
                parameters as JsonObject?,
            )
        }
    }

    private fun outboundOf(element: JsonElement, label: String): Outbound {
        val body = element as? JsonObject ?: throw CaseFailure("$label is no object")
        val unknown = body.keys - OUTBOUND_KEYS
        ensure(unknown.isEmpty()) { "$label keys $unknown cannot be verified" }
        val surfaceId =
            stringOf(body["surfaceId"], "$label.surfaceId")
                ?: throw CaseFailure("$label has no surfaceId")
        val call =
            body["callFunction"] as? JsonObject ?: throw CaseFailure("$label has no callFunction")
        val timeout =
            body["timeoutMs"]?.let {
                (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.longOrNull
                    ?: throw CaseFailure("$label.timeoutMs is no integer")
            }
        return Outbound(
            surfaceId,
            stringOf(body["functionCallId"], "$label.functionCallId"),
            FunctionInvocation(
                stringOf(call["@call"], "$label.callFunction.@call")
                    ?: throw CaseFailure("$label.callFunction has no @call"),
                stringOf(call["catalogId"], "$label.callFunction.catalogId"),
                call["args"] as? JsonObject ?: JsonObject(emptyMap()),
            ),
            timeout,
        )
    }

    /**
     * The host's catalogs, as upstream's reference harness holds them (`_resolve_rpc_catalog_info`,
     * `_build_rpc_catalogs`): `args.catalogId` if given, else the message's
     * `callFunction.catalogId` unless the expected response error says "Catalog not found", and
     * always `basic` (the vendored basic catalog under that id), except that an explicit
     * `args.catalogId` is held alone. The `functionMetadata` functions are declared in the first
     * catalog. Each catalog's `protocolVersion` is `args.catalogVersion`, else its document's, else
     * "1.0". The expectation is read only to choose which catalog is held, never to write an
     * answer.
     */
    private fun validatorOf(
        catalogId: String?,
        catalogVersion: String?,
        functions: List<Declared>,
        message: JsonElement?,
        expect: JsonObject?,
        evidence: MutableList<String>,
    ): SduiValidator {
        val callCatalogId =
            (((message as? JsonObject)?.get("callRendererFunction") as? JsonObject)?.get(
                    "callFunction"
                ) as? JsonObject)
                ?.get("catalogId")
                ?.let { (it as? JsonPrimitive)?.content }
        val refusesCatalog =
            expect?.get("response")?.let(::messageOf)?.contains("Catalog not found") == true
        val primary = catalogId ?: callCatalogId?.takeUnless { refusesCatalog }
        if (catalogId != null && catalogVersion != null) {
            evidence += "held catalog '$catalogId' declares protocolVersion '$catalogVersion'"
        }
        if (catalogId == null && functions.any { it.parameters != null }) {
            if (callCatalogId == null)
                throw CaseFailure(
                    "functionMetadata.parameters needs a callRendererFunction message with a catalogId"
                )
            evidence +=
                "synthesised catalog '$callCatalogId' declaring ${functions.map { it.name }}"
        }
        val ids = listOfNotNull(primary).filter { it != BASIC_ID } + BASIC_ID
        // An explicit `args.catalogId` is the only catalog held: a composite hides a catalog of
        // another version from the host's version check, which `catalogVersion` exists to reach.
        val ordered = if (catalogId != null || primary == BASIC_ID) listOf(primary!!) else ids
        val validators = ordered.mapIndexed { index, id ->
            val base =
                if (id == BASIC_ID) ConformanceSuite.readUpstreamJson(BASIC_CATALOG).jsonObject
                else JsonObject(emptyMap())
            val version =
                catalogVersion ?: (base["protocolVersion"] as? JsonPrimitive)?.content ?: "1.0"
            val declared =
                if (index == 0) declaredFunctions(functions.filter { it.catalogId == null })
                else emptyMap()
            val own = (base["functions"] as? JsonObject).orEmpty()
            CatalogValidator.fromJsonObject(
                JsonObject(
                    base +
                        mapOf(
                            "catalogId" to JsonPrimitive(id),
                            "protocolVersion" to JsonPrimitive(version),
                        ) +
                        (if (own.isEmpty() && declared.isEmpty()) emptyMap()
                        else mapOf("functions" to JsonObject(own + declared)))
                )
            )
        }
        val all = validators + functionCatalogs(functions.filter { it.catalogId != null })
        return all.singleOrNull() ?: CompositeCatalogValidator(all)
    }

    private fun stringOf(element: JsonElement?, label: String): String? {
        if (element == null) return null
        return (element as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw CaseFailure("$label is no string")
    }

    private fun booleanOf(element: JsonElement?, label: String): Boolean? {
        if (element == null) return null
        val primitive = element as? JsonPrimitive
        return primitive?.takeUnless { it.isString }?.content?.toBooleanStrictOrNull()
            ?: throw CaseFailure("$label is no boolean")
    }
}
