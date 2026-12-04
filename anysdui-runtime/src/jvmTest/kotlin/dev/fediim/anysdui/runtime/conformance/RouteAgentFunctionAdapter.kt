package dev.fediim.anysdui.runtime.conformance

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.AgentCallReader
import dev.fediim.anysdui.runtime.ReaderSlot
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Runs `route_agent_function` cases: builds the case's catalogs and a [SurfaceHost],
 * creates surface `main`, runs the steps and compares what the host sent and reported with the
 * step's expectations.
 *
 * [Invariant] Only the keys of the upstream schema can be expressed; any other case, catalog,
 * surface, step or `evaluate` key fails the case naming it. A step takes one of `evaluate`,
 * `respond`, `updateData`, `cancelSurfaceCalls`, `deleteSurface`. [Invariant] The host is STRICT
 * and holds each catalog under its id: `localFunctions` are the vendored basic catalog's
 * declarations, `agentFunctions` are declared with their `args` schema and nothing else. With
 * `surface.outboundListener: false` it has no transport (L10), and the errors it reported are read
 * from its `[CODE]` diagnostics. [Invariant] Every `binding` and `check` evaluated gets a reader of
 * its own, read under a [SnapshotStateObserver]: it is read again only after the step's snapshot
 * notifications, as composition would, and only when a state it read changed. An `action` and an
 * `event` run at once as a user activation; neither has a value. [Invariant] A step without
 * `expectOutbound`, `expectErrors` or `expectActions` must send, report or dispatch none; an absent
 * `expectValues` is not compared. `respond.call` indexes the `callAgentFunction` messages sent so
 * far and never writes anything of its own: the answer is the case's. The expectation is never read
 * to decide what the host does.
 */
object RouteAgentFunctionAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "catalogs",
            "surface",
            "dataModel",
            "steps",
        )
    private val CATALOG_KEYS = setOf("catalogId", "localFunctions", "agentFunctions")
    private val AGENT_FUNCTION_KEYS =
        setOf("args", "returnType", "requiresUserActivation", "allowedCallers", "description")
    private val SURFACE_KEYS = setOf("catalogId", "outboundListener")
    private val STEP_KEYS =
        setOf(
            "evaluate",
            "respond",
            "updateData",
            "cancelSurfaceCalls",
            "deleteSurface",
            "as",
            "expectOutbound",
            "outboundInAnyOrder",
            "expectErrors",
            "expectValues",
            "expectActions",
        )
    private val ACTION_KEYS = setOf("name", "context", "userMessage")
    private const val SURFACE_ID = "main"
    private const val BASIC_CATALOG = "catalogs/basic/v1/catalog.json"
    private val DIAGNOSTIC_ERROR =
        Regex("""^AnySDUI: \[([A-Z_]+)] (.*)$""", RegexOption.DOT_MATCHES_ALL)

    /** One evaluated binding or check: re-read when a state it read changed. */
    private class Reading(
        val read: () -> JsonElement,
        var value: JsonElement = JsonNull,
        var dirty: Boolean = false,
    )

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        ensure((raw.keys - CASE_KEYS).isEmpty()) {
            "case keys ${raw.keys - CASE_KEYS} cannot be verified"
        }
        val version = (raw["protocolVersion"] as? JsonPrimitive)?.content
        ensure(version == "1.0") { "protocolVersion '$version' cannot be verified" }
        val surface = raw["surface"] as? JsonObject ?: JsonObject(emptyMap())
        ensure((surface.keys - SURFACE_KEYS).isEmpty()) {
            "surface keys ${surface.keys - SURFACE_KEYS} cannot be verified"
        }
        val defaultCatalog = (surface["catalogId"] as? JsonPrimitive)?.content
        val listener = (surface["outboundListener"] as? JsonPrimitive)?.content != "false"
        val validators = validatorsOf(raw["catalogs"] as? JsonArray ?: JsonArray(emptyList()))
        val steps = raw["steps"] as? JsonArray ?: throw CaseFailure("case declares no steps")

        val diagnostics = mutableListOf<String>()
        val previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val observer = SnapshotStateObserver { it() }
        observer.start()
        try {
            val transport = if (listener) RecordingTransport() else null
            val host =
                SurfaceHost(
                    transport = transport,
                    validator = validators.singleOrNull() ?: CompositeCatalogValidator(validators),
                    validationMode = ValidationMode.STRICT,
                    coroutineScope = scope,
                )
            host.apply(
                CreateSurface(
                    SURFACE_ID,
                    defaultCatalog,
                    dataModel = raw["dataModel"] as? JsonObject,
                )
            )
            val state = host.surfaces.getValue(SURFACE_ID)
            ensure((transport?.sent ?: emptyList()).none { it is A2uiError }) {
                "creating the surface reported ${transport?.sent}"
            }
            val sent = transport?.sent ?: mutableListOf()
            val readings = mutableListOf<Reading>()
            var deleted = false
            var nodes = 0

            fun scopeFor(reader: AgentCallReader) =
                RenderScope(state, SurfaceExpectations.NoRenderer, readerSlot = ReaderSlot(reader))

            fun reading(read: RenderScope.() -> JsonElement): Reading {
                val scoped = scopeFor(AgentCallReader(state.agentCallValues))
                lateinit var reading: Reading
                reading =
                    Reading({
                        var value: JsonElement = JsonNull
                        observer.observeReads(
                            reading,
                            { changed -> changed.dirty = true },
                            { value = scoped.read() },
                        )
                        value
                    })
                reading.value = reading.read()
                return reading
            }

            fun refresh() {
                if (deleted) return
                repeat(10) {
                    Snapshot.sendApplyNotifications()
                    val dirty = readings.filter { it.dirty }
                    if (dirty.isEmpty()) return
                    dirty.forEach {
                        it.dirty = false
                        it.value = it.read()
                    }
                }
            }

            for ((index, entry) in steps.withIndex()) {
                val step = entry as? JsonObject ?: throw CaseFailure("step $index is no object")
                val label = "step $index"
                ensure((step.keys - STEP_KEYS).isEmpty()) {
                    "$label: keys ${step.keys - STEP_KEYS} cannot be verified"
                }
                val commands =
                    step.keys.filter {
                        it in
                            setOf(
                                "evaluate",
                                "respond",
                                "updateData",
                                "cancelSurfaceCalls",
                                "deleteSurface",
                            )
                    }
                ensure(commands.size == 1) { "$label: expected one command, found $commands" }
                val sentFrom = sent.size
                val diagnosticsFrom = diagnostics.size
                when (commands.single()) {
                    "evaluate" -> {
                        val body = step.getValue("evaluate")
                        when (val kind = (step["as"] as? JsonPrimitive)?.content ?: "binding") {
                            "binding" -> readings += reading { resolveValue(body) ?: JsonNull }
                            "check" -> {
                                val node =
                                    node(
                                        "check${nodes++}",
                                        buildJsonObject {
                                            put(
                                                "@checks",
                                                JsonArray(
                                                    listOf(
                                                        buildJsonObject {
                                                            put("condition", body)
                                                            put("message", "check failed")
                                                        }
                                                    )
                                                ),
                                            )
                                        },
                                    )
                                readings += reading {
                                    JsonPrimitive(evaluateChecks(node).isEmpty())
                                }
                            }
                            "action" ->
                                run(scopeFor(AgentCallReader(state.agentCallValues)), "action") {
                                    buildJsonObject { put("functionCall", body) }
                                }
                            "event" -> {
                                val event =
                                    body as? JsonObject
                                        ?: throw CaseFailure("$label: event is no object")
                                ensure((event.keys - ACTION_KEYS).isEmpty()) {
                                    "$label: event keys ${event.keys - ACTION_KEYS} cannot be verified"
                                }
                                run(scopeFor(AgentCallReader(state.agentCallValues)), "event") {
                                    buildJsonObject { put("event", event) }
                                }
                            }
                            else -> throw CaseFailure("$label: as '$kind' cannot be verified")
                        }
                    }
                    "respond" -> {
                        val respond =
                            step.getValue("respond") as? JsonObject
                                ?: throw CaseFailure("$label: respond is no object")
                        ensure((respond.keys - setOf("call", "value", "error")).isEmpty()) {
                            "$label: respond keys ${respond.keys - setOf("call", "value", "error")} cannot be verified"
                        }
                        val calls = sent.filterIsInstance<CallAgentFunction>()
                        val number = (respond["call"] as? JsonPrimitive)?.content?.toIntOrNull()
                        ensure(number != null && number in calls.indices) {
                            "$label: respond.call ${respond["call"]} is not one of the ${calls.size} callAgentFunction message(s) sent"
                        }
                        val error = respond["error"] as? JsonObject
                        val result =
                            if (error != null)
                                FunctionResult.Failure(
                                    (error["code"] as? JsonPrimitive)?.content.orEmpty(),
                                    (error["message"] as? JsonPrimitive)?.content.orEmpty(),
                                )
                            else FunctionResult.Value(respond["value"] ?: JsonNull)
                        host.apply(AgentFunctionResponse(calls[number!!].functionCallId, result))
                    }
                    "updateData" -> {
                        val update =
                            step.getValue("updateData") as? JsonObject
                                ?: throw CaseFailure("$label: updateData is no object")
                        host.apply(
                            UpdateDataModel(
                                SURFACE_ID,
                                (update["path"] as? JsonPrimitive)?.content ?: "/",
                                update["value"] ?: JsonNull,
                            )
                        )
                    }
                    "cancelSurfaceCalls" -> host.cancelSurfaceCalls(SURFACE_ID)
                    "deleteSurface" -> {
                        host.apply(DeleteSurface(SURFACE_ID))
                        deleted = true
                    }
                }
                refresh()
                val stepSent = sent.drop(sentFrom)
                val errors =
                    if (transport != null)
                        stepSent.filterIsInstance<A2uiError>().map { it.code to it.message }
                    else
                        diagnostics.drop(diagnosticsFrom).mapNotNull {
                            DIAGNOSTIC_ERROR.matchEntire(it)?.let { m ->
                                m.groupValues[1] to m.groupValues[2]
                            }
                        }
                checkOutbound(step, stepSent.filterIsInstance<CallAgentFunction>(), label)
                checkErrors(step["expectErrors"], errors, label)
                checkActions(step["expectActions"], stepSent.filterIsInstance<Action>(), label)
                step["expectValues"]?.let { expected ->
                    val list =
                        expected as? JsonArray
                            ?: throw CaseFailure("$label: expectValues is no list")
                    ensure(list.size == readings.size) {
                        "$label: ${readings.size} value(s) ${readings.map { it.value }}, expected ${list.size}"
                    }
                    list.forEachIndexed { i, want ->
                        ensure(JsonCompare.equal(readings[i].value, want)) {
                            "$label: value $i is ${readings[i].value}, expected $want"
                        }
                    }
                }
            }
            return CaseOutcome.Pass(
                "sent ${(transport?.sent ?: emptyList<A2uiMessage>()).count { it is CallAgentFunction }} callAgentFunction message(s)"
            )
        } finally {
            observer.stop()
            observer.clear()
            scope.cancel()
            SduiDiagnostics.handler = previousHandler
        }
    }

    private fun node(id: String, props: JsonObject) = ComponentNode(id, "TextField", props)

    /**
     * Runs the [property] `functionCall` or `event` action of a fresh node, as a user activation.
     */
    private fun run(scope: RenderScope, property: String, action: () -> JsonObject) {
        val node = node("action-$property", buildJsonObject { put("onClick", action()) })
        scope.action(node, "onClick", userActivated = true)()
    }

    private fun checkOutbound(step: JsonObject, calls: List<CallAgentFunction>, label: String) {
        val expected = step["expectOutbound"] as? JsonArray ?: JsonArray(emptyList())
        ensure(step["expectOutbound"] == null || step["expectOutbound"] is JsonArray) {
            "$label: expectOutbound is no list"
        }
        val actual = calls.map { call ->
            buildJsonObject {
                put("@call", call.callFunction.call)
                call.callFunction.catalogId?.let { put("catalogId", it) }
                put("args", call.callFunction.args)
            }
        }
        ensure(actual.size == expected.size) {
            "$label: ${actual.size} outbound call(s) $actual, expected ${expected.size}"
        }
        ensure(calls.all { it.surfaceId == SURFACE_ID }) {
            "$label: an outbound call names a surface other than '$SURFACE_ID'"
        }
        val anyOrder = (step["outboundInAnyOrder"] as? JsonPrimitive)?.content == "true"
        if (anyOrder) {
            val remaining = actual.toMutableList()
            for (want in expected) {
                val at = remaining.indexOfFirst { matchesCall(it, want) }
                ensure(at >= 0) { "$label: no outbound call matches $want in $actual" }
                remaining.removeAt(at)
            }
        } else {
            expected.forEachIndexed { i, want ->
                ensure(matchesCall(actual[i], want)) {
                    "$label: outbound $i is ${actual[i]}, expected $want"
                }
            }
        }
    }

    private fun matchesCall(actual: JsonObject, want: JsonElement): Boolean {
        val expected = want as? JsonObject ?: return false
        val normalized =
            if ("args" in expected) expected
            else JsonObject(expected + ("args" to JsonObject(emptyMap())))
        return JsonCompare.equal(actual, normalized)
    }

    private fun checkErrors(
        expected: JsonElement?,
        errors: List<Pair<String, String>>,
        label: String,
    ) {
        val list = expected as? JsonArray ?: JsonArray(emptyList())
        ensure(expected == null || expected is JsonArray) { "$label: expectErrors is no list" }
        ensure(list.size == errors.size) {
            "$label: ${errors.size} error(s) ${errors.map { "${it.first}: ${it.second}" }}, expected ${list.size}"
        }
        list.forEachIndexed { i, item ->
            val want = item as? JsonObject ?: throw CaseFailure("$label: error $i is no object")
            ensure((want.keys - setOf("code", "message")).isEmpty()) {
                "$label: error $i keys ${want.keys - setOf("code", "message")} cannot be verified"
            }
            val code = (want["code"] as? JsonPrimitive)?.content
            val message = (want["message"] as? JsonPrimitive)?.content
            ensure(code == null || code == errors[i].first) {
                "$label: error $i code is ${errors[i].first}, expected $code"
            }
            ensure(message == null || message in errors[i].second) {
                "$label: error $i message '${errors[i].second}' does not contain '$message'"
            }
        }
    }

    private fun checkActions(expected: JsonElement?, actions: List<Action>, label: String) {
        val list = expected as? JsonArray ?: JsonArray(emptyList())
        ensure(expected == null || expected is JsonArray) { "$label: expectActions is no list" }
        ensure(list.size == actions.size) {
            "$label: ${actions.size} action(s) ${actions.map { it.name }}, expected ${list.size}"
        }
        list.forEachIndexed { i, item ->
            val want = item as? JsonObject ?: throw CaseFailure("$label: action $i is no object")
            ensure((want.keys - ACTION_KEYS).isEmpty()) {
                "$label: action $i keys ${want.keys - ACTION_KEYS} cannot be verified"
            }
            val actual = actions[i]
            ensure((want["name"] as? JsonPrimitive)?.content == actual.name) {
                "$label: action $i name is ${actual.name}, expected ${want["name"]}"
            }
            ensure(JsonCompare.equal(actual.context, want["context"] ?: JsonObject(emptyMap()))) {
                "$label: action $i context is ${actual.context}, expected ${want["context"]}"
            }
            ensure((want["userMessage"] as? JsonPrimitive)?.content == actual.userMessage) {
                "$label: action $i userMessage is ${actual.userMessage}, expected ${want["userMessage"]}"
            }
        }
    }

    private fun validatorsOf(catalogs: JsonArray): List<CatalogValidator> {
        val basic = ConformanceSuite.readUpstreamJson(BASIC_CATALOG).jsonObject
        val basicFunctions = basic["functions"] as? JsonObject ?: JsonObject(emptyMap())
        return catalogs.map { entry ->
            val catalog = entry as? JsonObject ?: throw CaseFailure("a catalog is no object")
            ensure((catalog.keys - CATALOG_KEYS).isEmpty()) {
                "catalog keys ${catalog.keys - CATALOG_KEYS} cannot be verified"
            }
            val id =
                (catalog["catalogId"] as? JsonPrimitive)?.content
                    ?: throw CaseFailure("a catalog has no catalogId")
            val local =
                (catalog["localFunctions"] as? JsonArray).orEmpty().associate { name ->
                    val key = (name as JsonPrimitive).content
                    key to
                        (basicFunctions[key]
                            ?: throw CaseFailure("the basic catalog declares no '$key'"))
                }
            val agent =
                (catalog["agentFunctions"] as? JsonObject).orEmpty().mapValues { (name, body) ->
                    val function =
                        body as? JsonObject
                            ?: throw CaseFailure("agentFunctions.$name is no object")
                    ensure((function.keys - AGENT_FUNCTION_KEYS).isEmpty()) {
                        "agentFunctions.$name keys ${function.keys - AGENT_FUNCTION_KEYS} cannot be verified"
                    }
                    buildJsonObject {
                        put(
                            "returnType",
                            (function["returnType"] as? JsonPrimitive)?.content ?: "any",
                        )
                        (function["allowedCallers"] as? JsonPrimitive)?.let {
                            put("allowedCallers", it)
                        }
                        put(
                            "requiresUserActivation",
                            (function["requiresUserActivation"] as? JsonPrimitive)?.content ==
                                "true",
                        )
                        put(
                            "properties",
                            buildJsonObject {
                                put("args", function["args"] ?: JsonObject(emptyMap()))
                            },
                        )
                    }
                }
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", id)
                    put("protocolVersion", "1.0")
                    put("components", JsonObject(emptyMap()))
                    put("functions", JsonObject(local + agent))
                }
            )
        }
    }
}
