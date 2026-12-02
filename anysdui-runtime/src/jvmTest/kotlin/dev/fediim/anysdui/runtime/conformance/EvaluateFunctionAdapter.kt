package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Runs `evaluate_function` cases: evaluates `{"@call": function, "catalogId"?, "args"}` through
 * [RenderScope.resolveValue] on a surface of a [SurfaceHost].
 *
 * [Invariant] The host holds the case's `catalogPaths` (else the basic catalog) through
 * [MessageScenarioAdapter.hostValidator]. The surface's default catalog is `surface.catalogId`:
 * none when the `surface` block omits it, `basic` when the case has no block. [Invariant] An error
 * counts only when the runtime signals it: an [A2uiError] the host sends while the call resolves. A
 * call that resolves to no value without a signal has no error, so a case expecting one fails and
 * is triaged as a divergence. [Invariant] A case without `expectError` fails on any signalled
 * error. A case `dataModel` is the surface's data model, set before the call. A case or `surface`
 * key the adapter does not verify fails the case.
 */
object EvaluateFunctionAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "catalogPaths",
            "surface",
            "dataModel",
            "function",
            "catalogId",
            "args",
            "expect",
            "expectError",
        )
    private const val SURFACE_ID = "evaluate"

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknown = raw.keys - CASE_KEYS
        ensure(unknown.isEmpty()) { "case keys $unknown cannot be verified" }
        val function =
            (raw["function"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("case names no function")
        val surfaceBlock = raw["surface"] as? JsonObject
        if (surfaceBlock != null) {
            val unknownSurface = surfaceBlock.keys - "catalogId"
            ensure(unknownSurface.isEmpty()) { "surface keys $unknownSurface cannot be verified" }
        }
        val defaultCatalogId =
            if (surfaceBlock == null) "basic"
            else (surfaceBlock["catalogId"] as? JsonPrimitive)?.content
        val call = buildJsonObject {
            put("@call", function)
            (raw["catalogId"] as? JsonPrimitive)?.let { put("catalogId", it.content) }
            put("args", raw["args"] as? JsonObject ?: JsonObject(emptyMap()))
        }

        val coroutines = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val transport = RecordingTransport()
            val host =
                SurfaceHost(
                    transport = transport,
                    validator = MessageScenarioAdapter.hostValidator(raw, fallbackToBasic = true),
                    validationMode = ValidationMode.STRICT,
                    coroutineScope = coroutines,
                )
            host.apply(CreateSurface(SURFACE_ID, defaultCatalogId))
            (raw["dataModel"] as? JsonObject)?.let {
                host.apply(UpdateDataModel(SURFACE_ID, value = it))
            }
            val surface = host.surfaces.getValue(SURFACE_ID)
            val before = transport.sent.size
            val result = RenderScope(surface, SurfaceExpectations.NoRenderer).resolveValue(call)
            val observed =
                transport.sent.drop(before).filterIsInstance<A2uiError>().map {
                    ObservedError.of(it)
                }

            val expectedError = raw["expectError"]
            if (expectedError != null) {
                ErrorExpectation.mismatch(expectedError, observed)?.let { throw CaseFailure(it) }
                return CaseOutcome.Pass(
                    "raised ${observed.joinToString { "${it.category}: ${it.message}" }}"
                )
            }
            ensure(observed.isEmpty()) {
                "unexpected error(s): ${observed.joinToString { "${it.category}(${it.code}): ${it.message}" }}"
            }
            ensure("expect" in raw) { "case declares neither expect nor expectError" }
            ensure(JsonCompare.equal(result, raw["expect"])) {
                "$function resolved to $result, expected ${raw["expect"]}"
            }
            return CaseOutcome.Pass("")
        } finally {
            coroutines.cancel()
        }
    }
}
