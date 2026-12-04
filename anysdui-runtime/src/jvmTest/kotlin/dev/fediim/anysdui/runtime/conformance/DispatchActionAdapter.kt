package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Runs `dispatch_action` cases: seeds the surface's data model with `dataModel`, runs
 * [RenderScope.action] with `actionPayload` scoped at `scope` and the case's `metadata`, and
 * compares what the host sends and the data model afterwards with the case's expectations.
 *
 * [Invariant] Inputs: the surface is `surfaceId` (default "dispatch"), the source node is
 * `sourceComponentId` (default "source"), `userActivation` must be a JSON boolean (default true)
 * and is passed as the action's `userActivated`. A `scope` whose last segment is a non-negative
 * integer is entered as a template row with that index ([RenderScope.withIndex]); any other is a
 * plain prefix. The functions are the default registry (`openUrl` with an opener that is never
 * called) plus the harness fixtures `incrementCounter` (adds `args.step`, default 1, to
 * `args.path`, default `/count`) and `failingAction` (throws).
 *
 * [Invariant] Every present expectation is checked, and a case with none fails. An
 * `expectDispatched` object requires exactly one [Action] and compares `name`, `context` (whole, an
 * absent one meaning empty), `userMessage` (an absent one meaning none), `metadata` (when named,
 * whole, a null one meaning none), and `surfaceId` and `sourceComponentId` when named;
 * `timestampIso8601: true` requires an ISO-8601 timestamp. `timestampIso8601: false`, `catalogId`
 * and `hasTimestamp` cannot be verified and fail the case. `expectDispatched: null`, and an
 * `expectError` with no `expectDispatched`, require that no [Action] and no [CallAgentFunction] was
 * sent. `expectDataModel` is compared with the whole data model root.
 *
 * [Invariant] The observed errors are the [IllegalArgumentException] `action()` throws (a
 * `ValidationError`, only its type mapped) and every [A2uiError] the host sends while the action
 * runs. With `expectError` they are matched by [ErrorExpectation]; with none, any observed error
 * fails the case. A case or expectation key the adapter does not verify fails the case.
 */
object DispatchActionAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "surfaceId",
            "sourceComponentId",
            "userActivation",
            "dataModel",
            "scope",
            "actionPayload",
            "metadata",
            "expectDispatched",
            "expectDataModel",
            "expectError",
        )
    private val EXPECT_KEYS =
        setOf(
            "name",
            "context",
            "userMessage",
            "metadata",
            "surfaceId",
            "sourceComponentId",
            "timestampIso8601",
        )

    /** Fails the case when [sent] holds an [Action] or a [CallAgentFunction]. */
    internal fun ensureNothingSent(sent: List<A2uiMessage>) {
        val dispatched = sent.filter { it is Action || it is CallAgentFunction }
        ensure(dispatched.isEmpty()) {
            "nothing was to be dispatched but the host sent $dispatched"
        }
    }

    private fun functions(): FunctionRegistry<SurfaceHost> =
        FunctionRegistry.default<SurfaceHost>(urlOpener = {}).apply {
            register(
                RegisteredFunction(
                    "incrementCounter",
                    handler = { args, host ->
                        val path = (args["path"] as? JsonPrimitive)?.content ?: "/count"
                        val step = (args["step"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                        val surface = host.surfaces.values.single()
                        val current = (surface.resolvePointer(path) as? JsonPrimitive)?.doubleOrNull
                        val sum = (current ?: 0.0) + step
                        val written =
                            if (sum % 1.0 == 0.0) JsonPrimitive(sum.toLong())
                            else JsonPrimitive(sum)
                        host.apply(UpdateDataModel(surface.surfaceId, path, written))
                        JsonNull
                    },
                )
            )
            register(
                RegisteredFunction(
                    "failingAction",
                    handler = { _, _ -> throw RuntimeException("Action execution failed") },
                )
            )
        }

    private fun stringKey(raw: JsonObject, key: String, default: String): String {
        val value = raw[key] ?: return default
        ensure(value is JsonPrimitive && value.isString) { "$key is not a string" }
        return (value as JsonPrimitive).content
    }

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknown = raw.keys - CASE_KEYS
        ensure(unknown.isEmpty()) { "case keys $unknown cannot be verified" }
        val payload =
            raw["actionPayload"] as? JsonObject
                ?: throw CaseFailure("case declares no actionPayload")
        val expectError = raw["expectError"]
        val expectedDispatch = raw["expectDispatched"]
        ensure(expectError == null || expectedDispatch !is JsonObject) {
            "a case with both expectError and an expectDispatched object cannot be verified"
        }
        ensure(
            expectedDispatch == null ||
                expectedDispatch is JsonNull ||
                expectedDispatch is JsonObject
        ) {
            "expectDispatched is neither null nor an object"
        }
        ensure(expectedDispatch != null || expectError != null || "expectDataModel" in raw) {
            "case declares neither expectDispatched nor expectError"
        }
        val expected = expectedDispatch as? JsonObject
        val unknownExpected = expected?.keys.orEmpty() - EXPECT_KEYS
        ensure(unknownExpected.isEmpty()) {
            "expectDispatched keys $unknownExpected cannot be verified"
        }
        val timestampExpectation = expected?.get("timestampIso8601")
        ensure(timestampExpectation == null || timestampExpectation == JsonPrimitive(true)) {
            "expectDispatched.timestampIso8601 $timestampExpectation cannot be verified"
        }
        val userActivated =
            raw["userActivation"]?.let {
                (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.booleanOrNull
                    ?: throw CaseFailure("userActivation $it is not a boolean")
            } ?: true
        val surfaceId = stringKey(raw, "surfaceId", "dispatch")
        val sourceId = stringKey(raw, "sourceComponentId", "source")
        val metadata =
            raw["metadata"]?.let {
                try {
                    A2uiJson.decodeFromJsonElement(A2uiMetadata.serializer(), it)
                } catch (e: IllegalArgumentException) {
                    throw CaseFailure("metadata is not a metadata object: $it")
                }
            }
        val dataModel = raw["dataModel"]
        ensure(dataModel == null || dataModel is JsonObject) { "dataModel is not an object" }

        val coroutines = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val transport = RecordingTransport()
            val host =
                SurfaceHost(
                    transport = transport,
                    validator = null,
                    validationMode = ValidationMode.STRICT,
                    functionRegistry = functions(),
                    coroutineScope = coroutines,
                )
            host.apply(CreateSurface(surfaceId, "basic", dataModel = dataModel as? JsonObject))
            val surface = host.surfaces.getValue(surfaceId)
            val root = RenderScope(surface, SurfaceExpectations.NoRenderer)
            val scopePath = (raw["scope"] as? JsonPrimitive)?.content
            val index = scopePath?.substringAfterLast('/')?.toIntOrNull()?.takeIf { it >= 0 }
            val scope =
                when {
                    scopePath == null -> root
                    index != null -> root.withIndex(index, scopePath)
                    else -> root.withPrefix(scopePath)
                }
            val before = transport.sent.size
            var thrown: ObservedError? = null
            val trigger =
                try {
                    scope.action(
                        ComponentNode(sourceId, "Button", JsonObject(emptyMap())),
                        "action",
                        payload,
                        userActivated = userActivated,
                        metadata = metadata,
                    )
                } catch (e: IllegalArgumentException) {
                    thrown = ObservedError("ValidationError", null, e.message.orEmpty())
                    null
                }
            trigger?.invoke()
            val sent = transport.sent.drop(before)
            val observed =
                listOfNotNull(thrown) +
                    sent.filterIsInstance<A2uiError>().map { ObservedError.of(it) }
            if (expectError != null) {
                ErrorExpectation.mismatch(expectError, observed)?.let { throw CaseFailure(it) }
            } else {
                ensure(thrown == null) { "action() threw: ${thrown?.message}" }
                ensure(observed.isEmpty()) {
                    "unexpected error(s): ${observed.joinToString { "${it.category}(${it.code}): ${it.message}" }}"
                }
            }
            if (expected != null) {
                checkDispatched(expected, sent)
            } else if (expectedDispatch is JsonNull || expectError != null) {
                ensureNothingSent(sent)
            }
            raw["expectDataModel"]?.let { expectedModel ->
                val modelRoot = surface.dataModel.root
                ensure(JsonCompare.equal(modelRoot, expectedModel)) {
                    "data model is $modelRoot, expected $expectedModel"
                }
            }
            return CaseOutcome.Pass("")
        } finally {
            coroutines.cancel()
        }
    }

    private fun checkDispatched(expected: JsonObject, sent: List<A2uiMessage>) {
        val actions = sent.filterIsInstance<Action>()
        ensure(actions.size == 1) { "expected one dispatched action, the host sent $sent" }
        val action = actions.single()
        ensure(action.name == (expected["name"] as? JsonPrimitive)?.content) {
            "dispatched name '${action.name}', expected ${expected["name"]}"
        }
        val expectedContext = expected["context"] ?: JsonObject(emptyMap())
        ensure(JsonCompare.equal(action.context, expectedContext)) {
            "dispatched context ${action.context}, expected $expectedContext"
        }
        val expectedMessage = (expected["userMessage"] as? JsonPrimitive)?.content
        ensure(action.userMessage == expectedMessage) {
            "dispatched userMessage '${action.userMessage}', expected '$expectedMessage'"
        }
        if ("metadata" in expected) {
            val observed =
                action.metadata?.let { A2uiJson.encodeToJsonElement(A2uiMetadata.serializer(), it) }
            ensure(JsonCompare.equal(observed, expected["metadata"])) {
                "dispatched metadata $observed, expected ${expected["metadata"]}"
            }
        }
        (expected["surfaceId"] as? JsonPrimitive)?.let {
            ensure(action.surfaceId == it.content) {
                "dispatched surfaceId '${action.surfaceId}', expected ${it.content}"
            }
        }
        (expected["sourceComponentId"] as? JsonPrimitive)?.let {
            ensure(action.sourceComponentId == it.content) {
                "dispatched sourceComponentId '${action.sourceComponentId}', expected ${it.content}"
            }
        }
        if (expected["timestampIso8601"] != null) {
            ensure(runCatching { java.time.Instant.parse(action.timestamp) }.isSuccess) {
                "dispatched timestamp '${action.timestamp}' is not ISO-8601"
            }
        }
    }
}
