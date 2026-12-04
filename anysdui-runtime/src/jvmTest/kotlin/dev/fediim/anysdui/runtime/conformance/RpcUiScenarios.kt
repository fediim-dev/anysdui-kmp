package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.runtime.AgentCallReader
import dev.fediim.anysdui.runtime.ImperativeResult
import dev.fediim.anysdui.runtime.ReaderSlot
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.runImperative
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Runs the `uiBindingScenario` and `uiActionFallbackScenario` cases of `handle_rpc`: the
 * components or the action of the scenario are placed directly on a surface of a host with no
 * validator and no catalog (`#1582/L15`), the host's one `callAgentFunction` is answered with the
 * scenario's value or error, and what a reader sees and what the host reported is compared with
 * `expect`.
 *
 * [Invariant] A scenario or `expect` key outside the lists below fails the case, naming it.
 * `initialValue` and `resolvedValue` are the observed property before and after the answer;
 * `siblings` are read the same way; `validationResult` is the first failing check of the observed
 * component (valid, message and lower-case severity); `surfaceError` is an error the host sent for
 * the call, whose `functionCallId` `"$outboundCallId"` is the id of the `callAgentFunction` it sent
 * (`#1582/L20`); `result` is the value the action produced; `dataModel` is the surface's data model
 * after the action. An answer is never written by this harness except the scenario's own.
 */
internal object RpcUiScenarios {

    private val BINDING_KEYS =
        setOf(
            "surfaceId",
            "catalogId",
            "component",
            "components",
            "observe",
            "inboundResponseValue",
            "inboundResponseError",
        )
    private val ACTION_KEYS =
        setOf(
            "surfaceId",
            "catalogId",
            "localFunctions",
            "actionPayload",
            "inboundResponseValue",
            "inboundResponseError",
        )
    private val EXPECT_KEYS =
        setOf(
            "initialValue",
            "outboundCall",
            "resolvedValue",
            "siblings",
            "surfaceError",
            "validationResult",
            "result",
            "dataModel",
        )
    private val LOCAL_KEYS = setOf("returnType", "effect")

    fun run(args: JsonObject, wanted: JsonObject?): CaseOutcome {
        val expect = wanted ?: throw CaseFailure("case declares no expect")
        val unknown = expect.keys - EXPECT_KEYS
        ensure(unknown.isEmpty()) { "expectation keys $unknown cannot be verified" }
        ensure(("uiBindingScenario" in args) != ("uiActionFallbackScenario" in args)) {
            "a case holds one scenario"
        }
        return if ("uiBindingScenario" in args) binding(args.getValue("uiBindingScenario"), expect)
        else action(args.getValue("uiActionFallbackScenario"), expect)
    }

    private class Rig(surfaceId: String, catalogId: String?, components: List<JsonObject>?) {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val transport = RecordingTransport()
        val registry = FunctionRegistry<SurfaceHost>()
        val host: SurfaceHost
        val state
            get() = host.surfaces.values.single()

        val calls
            get() = transport.sent.filterIsInstance<CallAgentFunction>()

        init {
            host =
                SurfaceHost(
                    transport = transport,
                    functionRegistry = registry,
                    coroutineScope = scope,
                )
            host.apply(CreateSurface(surfaceId, catalogId, components = components))
        }

        val renderScope: RenderScope by lazy {
            RenderScope(
                state,
                SurfaceExpectations.NoRenderer,
                readerSlot = ReaderSlot(AgentCallReader(state.agentCallValues)),
            )
        }

        fun respond(value: JsonElement?, error: JsonObject?) {
            val id =
                calls.firstOrNull()?.functionCallId
                    ?: throw CaseFailure("no callAgentFunction was sent")
            val result =
                if (error != null)
                    FunctionResult.Failure(
                        (error["code"] as? JsonPrimitive)?.content.orEmpty(),
                        (error["message"] as? JsonPrimitive)?.content.orEmpty(),
                    )
                else FunctionResult.Value(value ?: JsonNull)
            host.apply(AgentFunctionResponse(id, result))
        }

        fun close() = scope.cancel()
    }

    private fun obj(element: JsonElement?, label: String): JsonObject =
        element as? JsonObject ?: throw CaseFailure("$label is no object")

    private fun str(element: JsonElement?, label: String): String =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw CaseFailure("$label is no string")

    private fun binding(raw: JsonElement, expect: JsonObject): CaseOutcome {
        val scenario = obj(raw, "uiBindingScenario")
        ensure((scenario.keys - BINDING_KEYS).isEmpty()) {
            "uiBindingScenario keys ${scenario.keys - BINDING_KEYS} cannot be verified"
        }
        val surfaceId = str(scenario["surfaceId"], "surfaceId")
        val components =
            (scenario["components"] as? JsonArray)?.map { obj(it, "a component") }
                ?: listOf(obj(scenario["component"], "component"))
        val observe = scenario["observe"] as? JsonObject
        val componentId = observe?.let { str(it["componentId"], "observe.componentId") } ?: "root"
        val property = observe?.let { str(it["property"], "observe.property") } ?: "text"
        val rig = Rig(surfaceId, (scenario["catalogId"] as? JsonPrimitive)?.content, components)
        try {
            val node =
                rig.state.components[componentId]
                    ?: throw CaseFailure("component '$componentId' was not placed")

            fun read(id: String, prop: String): JsonElement =
                rig.renderScope.resolveValue(rig.state.components.getValue(id)[prop]) ?: JsonNull

            val checked = expect.containsKey("validationResult")
            val initial = if (checked) JsonNull else read(componentId, property)
            if (checked) rig.renderScope.checkResults(node)
            expect["initialValue"]?.let {
                ensure(JsonCompare.equal(initial, it)) { "initialValue is $initial, expected $it" }
            }
            checkOutbound(expect["outboundCall"], rig)
            rig.respond(
                scenario["inboundResponseValue"],
                scenario["inboundResponseError"] as? JsonObject,
            )
            if (expect.containsKey("resolvedValue")) {
                val resolved = read(componentId, property)
                ensure(JsonCompare.equal(resolved, expect["resolvedValue"])) {
                    "resolvedValue is $resolved, expected ${expect["resolvedValue"]}"
                }
            }
            (expect["siblings"] as? JsonObject)?.forEach { (id, props) ->
                for ((prop, want) in obj(props, "siblings.$id")) {
                    val actual = read(id, prop)
                    ensure(JsonCompare.equal(actual, want)) {
                        "sibling $id.$prop is $actual, expected $want"
                    }
                }
            }
            expect["validationResult"]?.let { wanted ->
                val failing = rig.renderScope.checkResults(node).firstOrNull()
                val actual = buildJsonObject {
                    put("valid", failing == null)
                    if (failing != null) {
                        failing.message?.let { put("message", it) }
                        put("severity", (failing.severity?.name ?: "ERROR").lowercase())
                    }
                }
                ensure(JsonCompare.equal(actual, wanted)) {
                    "validationResult is $actual, expected $wanted"
                }
            }
            checkSurfaceError(expect["surfaceError"], rig)
            return CaseOutcome.Pass("sent ${rig.calls.size} callAgentFunction message(s)")
        } finally {
            rig.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun action(raw: JsonElement, expect: JsonObject): CaseOutcome {
        val scenario = obj(raw, "uiActionFallbackScenario")
        ensure((scenario.keys - ACTION_KEYS).isEmpty()) {
            "uiActionFallbackScenario keys ${scenario.keys - ACTION_KEYS} cannot be verified"
        }
        val surfaceId = str(scenario["surfaceId"], "surfaceId")
        val rig = Rig(surfaceId, (scenario["catalogId"] as? JsonPrimitive)?.content, null)
        try {
            for ((name, body) in (scenario["localFunctions"] as? JsonObject).orEmpty()) {
                val function = obj(body, "localFunctions.$name")
                ensure((function.keys - LOCAL_KEYS).isEmpty()) {
                    "localFunctions.$name keys ${function.keys - LOCAL_KEYS} cannot be verified"
                }
                val set =
                    obj(
                        obj(function["effect"], "localFunctions.$name.effect")["setData"],
                        "setData",
                    )
                val path = str(set["path"], "setData.path")
                val value = set["value"] ?: JsonNull
                rig.registry.register(
                    RegisteredFunction(
                        name = name,
                        callableFrom = CallableFrom.RENDERER_ONLY,
                        requiresUserActivation = false,
                        handler = { _, _ ->
                            rig.state.dataModel[path] = value
                            JsonPrimitive(true)
                        },
                    )
                )
            }
            val call =
                obj(obj(scenario["actionPayload"], "actionPayload")["functionCall"], "functionCall")
            val ran: Deferred<ImperativeResult> =
                rig.scope.async(start = CoroutineStart.UNDISPATCHED) {
                    rig.host.runImperative(rig.state, rig.renderScope, call, userActivated = true)
                }
            checkOutbound(expect["outboundCall"], rig)
            rig.respond(
                scenario["inboundResponseValue"],
                scenario["inboundResponseError"] as? JsonObject,
            )
            ensure(ran.isCompleted) { "the action did not settle after the answer" }
            expect["result"]?.let { wanted ->
                val result = (ran.getCompleted() as? ImperativeResult.Value)?.value
                ensure(result != null && JsonCompare.equal(result, wanted)) {
                    "result is $result, expected $wanted"
                }
            }
            expect["dataModel"]?.let { wanted ->
                val root = rig.state.dataModel.root
                ensure(JsonCompare.equal(root, wanted)) { "data model is $root, expected $wanted" }
            }
            checkSurfaceError(expect["surfaceError"], rig)
            return CaseOutcome.Pass("sent ${rig.calls.size} callAgentFunction message(s)")
        } finally {
            rig.close()
        }
    }

    private fun checkOutbound(expected: JsonElement?, rig: Rig) {
        if (expected == null) return
        val sent = rig.calls
        ensure(sent.isNotEmpty()) { "no callAgentFunction was sent, expected $expected" }
        val actual =
            (A2uiJson.encodeToJsonElement(A2uiMessageSerializer, sent.first()) as JsonObject).let {
                val body = it.getValue("callAgentFunction") as JsonObject
                JsonObject(it + ("callAgentFunction" to JsonObject(body - "functionCallId")))
            }
        // An empty `args` is omitted on the wire.
        ensure(JsonCompare.equal(actual, withoutEmptyArgs(expected))) {
            "outbound call is $actual, expected $expected"
        }
    }

    private fun withoutEmptyArgs(expected: JsonElement): JsonElement {
        val envelope = expected as? JsonObject ?: return expected
        val body = envelope["callAgentFunction"] as? JsonObject ?: return expected
        val call = body["callFunction"] as? JsonObject ?: return expected
        val trimmed = if ((call["args"] as? JsonObject)?.isEmpty() == true) call - "args" else call
        return JsonObject(
            envelope +
                ("callAgentFunction" to JsonObject(body + ("callFunction" to JsonObject(trimmed))))
        )
    }

    private fun checkSurfaceError(expected: JsonElement?, rig: Rig) {
        if (expected == null) return
        val want = obj(expected, "surfaceError")
        val id = rig.calls.firstOrNull()?.functionCallId
        val errors = rig.transport.sent.filterIsInstance<A2uiError>()
        val wantedId =
            (want["functionCallId"] as? JsonPrimitive)?.content?.let {
                if (it == "\$outboundCallId") id else it
            }
        val match = errors.firstOrNull { error ->
            error.code == (want["code"] as? JsonPrimitive)?.content &&
                (wantedId == null || (error as? A2uiError.FunctionCall)?.functionCallId == wantedId)
        }
        ensure(match != null) { "surfaceError $want (call id $id) was not sent; sent $errors" }
    }
}
