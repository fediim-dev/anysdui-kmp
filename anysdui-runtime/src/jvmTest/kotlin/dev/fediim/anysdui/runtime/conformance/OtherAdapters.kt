package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.runtime.derivedAccessibility
import dev.fediim.anysdui.validation.CanonicalEnvelope
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.canonicalComponentEnvelope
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
 * Runs `accessibility_check` cases against the semantics [RenderScope.modifier] attaches.
 *
 * [Invariant] An unknown case key or `assertions` key fails the case, as does a missing or empty
 * `accessibilityTree` or an asserted id with no key. [Invariant] The surface is validated in
 * [ValidationMode.STRICT]. An error under `/@accessibility` fails the case; other errors are
 * tolerated and listed in the evidence, because upstream's surfaces are shorthand that the pinned
 * basic catalog rejects (ledger `#336/L4`). An asserted component whose validation stopped before
 * its properties (unknown component, unresolved catalog) fails, since its `accessibility` was never
 * checked. [Invariant] Each asserted id is read with `derivedAccessibility` on a fresh surface: a
 * pass verifies the runtime modifier on a node of that type, not a rendered basic-catalog
 * component. A literal expectation must equal the derived value. A `@path` expectation requires the
 * raw attribute to be that binding and the derived value to follow two values written to the path
 * (`#336/L5`). [Invariant] A tree key other than `label`, `description`, `live`, `hidden` fails: it
 * needs component-renderer semantics. `axeCore` rules need a DOM and are listed in the evidence as
 * not run (`#336/L3`). [Invariant] A case with `messages` or `steps` is mounted and read from the
 * rendered semantics instead ([RenderedAccessibility]).
 */
object AccessibilityAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "protocolVersion",
            "catalog",
            "catalogPath",
            "action",
            "surface",
            "assertions",
            "messages",
            "steps",
        )
    private val ASSERTION_KEYS = setOf("axeCore", "accessibilityTree")
    private val TREE_KEYS = setOf("label", "description", "live", "hidden")

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknownKeys = raw.keys - CASE_KEYS
        ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
        if ("messages" in raw || "steps" in raw) return RenderedAccessibility.run(raw)
        val surface = raw["surface"] as? JsonObject ?: throw CaseFailure("case declares no surface")
        val components = buildList {
            add(JsonObject(surface.filterKeys { it != "components" }))
            (surface["components"] as? JsonObject)?.forEach { (id, body) ->
                add(JsonObject(body.jsonObject + ("id" to JsonPrimitive(id))))
            }
        }
        val assertions =
            raw["assertions"] as? JsonObject ?: throw CaseFailure("case declares no assertions")
        val unknownAssertions = assertions.keys - ASSERTION_KEYS
        ensure(unknownAssertions.isEmpty()) { "assertions $unknownAssertions cannot be verified" }
        val tree =
            assertions["accessibilityTree"] as? JsonObject
                ?: throw CaseFailure(
                    "assertions declare no accessibilityTree; axeCore rules need a DOM the harness does not have"
                )

        ensure(tree.isNotEmpty()) { "accessibilityTree asserts no component" }

        val validator =
            MessageScenarioAdapter.buildValidator(raw) ?: throw CaseFailure("case names no catalog")
        val errors = validator.validateTree(components, "a11y", ValidationMode.STRICT).errors
        val (accessibilityErrors, tolerated) = errors.partition { "accessibility" in it.path }
        ensure(accessibilityErrors.isEmpty()) {
            "accessibility attributes fail STRICT validation: ${accessibilityErrors.joinToString { "${it.path}: ${it.message}" }}"
        }

        val derivedTree = buildJsonObject {
            for ((id, expected) in tree) {
                val index = components.indexOfFirst { (it["id"] as? JsonPrimitive)?.content == id }
                ensure(index >= 0) { "asserted component '$id' is not in the surface" }
                val unchecked = tolerated.firstOrNull {
                    it.path == "/components/$index/component" ||
                        it.path == "/components/$index/@catalogId"
                }
                ensure(unchecked == null) {
                    "asserted component '$id' was not validated: ${unchecked?.message}"
                }
                val body =
                    (canonicalComponentEnvelope(components[index], emptySet(), "")
                            as? CanonicalEnvelope.Ok)
                        ?.component ?: components[index]
                val node =
                    ComponentNode(
                        id,
                        (body["component"] as? JsonPrimitive)?.content.orEmpty(),
                        body,
                    )
                val state = SurfaceState(surfaceId = "a11y", catalogId = "conformance")
                val scope = RenderScope(state, SurfaceExpectations.NoRenderer)
                val rawAttributes = body["@accessibility"] as? JsonObject
                ensure((expected as? JsonObject)?.isNotEmpty() == true) {
                    "'$id' asserts no accessibility key"
                }
                for ((key, value) in expected.jsonObject) {
                    ensure(key in TREE_KEYS) {
                        "'$id'.$key needs component-renderer semantics the harness does not have"
                    }
                    // Upstream's accessibilityTree states a binding as `{path}`; the attribute it
                    // binds is `{"@path"}`, so either spelling asks for the component's own
                    // binding.
                    val path =
                        ((value as? JsonObject)?.let { it["@path"] ?: it["path"] }
                                as? JsonPrimitive)
                            ?.content
                    val binding = path?.let { buildJsonObject { put("@path", it) } }
                    if (path == null) {
                        val observed = derivedAccessibility(scope, node)[key]
                        ensure(JsonCompare.equal(observed, value)) {
                            "'$id'.$key is $observed, expected $value"
                        }
                    } else {
                        ensure(rawAttributes?.get(key) == binding) {
                            "'$id'.$key is ${rawAttributes?.get(key)}, expected the binding $binding"
                        }
                        val probes =
                            if (key == "hidden") listOf(JsonPrimitive(true), JsonPrimitive(false))
                            else listOf(JsonPrimitive("first"), JsonPrimitive("second"))
                        for (probe in probes) {
                            state.dataModel[path] = probe
                            // An unset key is how the modifier reports `hidden: false`.
                            val observed =
                                derivedAccessibility(scope, node)[key] ?: JsonPrimitive(false)
                            ensure(JsonCompare.equal(observed, probe)) {
                                "'$id'.$key is $observed after writing $probe to $path"
                            }
                        }
                    }
                }
                put(id, derivedAccessibility(scope, node))
            }
        }
        return CaseOutcome.Pass(
            "derived $derivedTree; axeCore not run (no DOM): ${assertions["axeCore"] ?: "[]"}; " +
                "tolerated non-accessibility errors: ${tolerated.map { "${it.path}: ${it.message}" }}"
        )
    }
}

/**
 * Runs `get_renderer_data_model` cases: applies the messages to a [SurfaceHost], then
 * builds what `A2uiExtension.a2uiRendererDataModel` sends: `{version, surfaces: {id: dataModel}}`
 * for the surfaces with `sendDataModel: true`, compared with `expect`.
 *
 * [Invariant] AnySDUI holds v1.0 surfaces only, so a request for any other version, and a request
 * when no surface sends its data model, gives null. A case or step key the harness does not know
 * fails the case.
 */
object RendererDataModelAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "catalogPath",
            "catalogPaths",
            "messages",
            "steps",
            "args",
            "expect",
        )

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknownKeys = raw.keys - CASE_KEYS
        ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val host =
                SurfaceHost(
                    transport = RecordingTransport(),
                    validator = MessageScenarioAdapter.hostValidator(raw, fallbackToBasic = true),
                    validationMode = ValidationMode.STRICT,
                    coroutineScope = scope,
                )
            val steps = (raw["steps"] as? JsonArray)?.map { it.jsonObject } ?: listOf(raw)
            for ((index, step) in steps.withIndex()) {
                val observed =
                    MessageScenarioAdapter.applyAll(
                        host,
                        MessageScenarioAdapter.messagesOf(step, "step $index"),
                    )
                ensure(observed.isEmpty()) {
                    "step $index: unexpected error(s): ${observed.joinToString { it.message }}"
                }
            }
            val version = (raw["args"]?.jsonObject?.get("version") as? JsonPrimitive)?.content
            val sending = host.surfaces.filterValues { it.sendDataModel }
            val actual: JsonElement =
                if (version != "1.0" || sending.isEmpty()) JsonNull
                else
                    buildJsonObject {
                        put("version", version)
                        put(
                            "surfaces",
                            JsonObject(
                                sending.mapValues { (_, surface) -> surface.dataModel.root }
                            ),
                        )
                    }
            val expected = raw["expect"] ?: JsonNull
            ensure(JsonCompare.equal(actual, expected)) {
                "renderer data model is $actual, expected $expected"
            }
            return CaseOutcome.Pass("renderer data model $actual")
        } finally {
            scope.cancel()
        }
    }
}

/** Dispatches a case to the adapter for its `action`. */
object CaseRunner {

    private val FEATURE_TAG = Regex("^F-(CORE|AGT|RND|BP)-[0-9]{2}$")

    /**
     * Why the case's top-level `features` tag list is malformed, or null when it is absent or an
     * array of `F-(CORE|AGT|RND|BP)-NN` strings. The key is a label only: [run] strips it before
     * dispatch, so no adapter sees it.
     */
    private fun featureTagFault(features: kotlinx.serialization.json.JsonElement?): String? =
        when {
            features == null -> null
            features !is JsonArray -> "features must be an array of feature tags"
            else ->
                features
                    .firstOrNull {
                        it !is JsonPrimitive || !it.isString || !FEATURE_TAG.matches(it.content)
                    }
                    ?.let { "features entry $it is not a feature tag (F-CORE|AGT|RND|BP-NN)" }
        }

    /**
     * Runs [case]; an adapter exception becomes a [CaseOutcome.Fail] and never aborts the suite.
     */
    fun run(source: ConformanceCase): CaseOutcome =
        try {
            val featureFault = featureTagFault(source.raw["features"])
            if (featureFault != null) return CaseOutcome.Fail(featureFault)
            val case = source.copy(raw = JsonObject(source.raw - "features"))
            when (case.action) {
                "process_messages",
                "validate" -> MessageScenarioAdapter.run(case)
                "data_model" -> DataModelAdapter.run(case)
                "accessibility_check" -> AccessibilityAdapter.run(case)
                "render_surface" -> RenderSurfaceAdapter.run(case)
                "handle_rpc" -> RpcAdapter.run(case)
                "route_agent_function" -> RouteAgentFunctionAdapter.run(case)
                "select_catalog" -> SelectCatalogAdapter.run(case)
                "parse_expression_template" -> ExpressionAdapter.run(case)
                "from_json",
                "derive",
                "validation_schema" -> CatalogAdapter.run(case)
                "evaluate_function" -> EvaluateFunctionAdapter.run(case)
                "dispatch_action" -> DispatchActionAdapter.run(case)
                "resolve_nodes" -> NodeResolutionAdapter.run(case)
                "validate_common_type" -> CommonTypeAdapter.run(case)
                "get_renderer_capabilities" -> RendererCapabilitiesAdapter.run(case)
                "get_renderer_data_model" -> RendererDataModelAdapter.run(case)
                else -> CaseOutcome.Fail("no adapter for action '${case.action}'")
            }
        } catch (e: CaseFailure) {
            CaseOutcome.Fail(e.detail)
        } catch (e: Exception) {
            CaseOutcome.Fail("${e::class.simpleName}: ${e.message}")
        }
}

/**
 * Structural JSON equality where numbers compare by value (`42` equals `42.0`); an absent value
 * equals `null`.
 */
object JsonCompare {
    fun equal(
        actual: kotlinx.serialization.json.JsonElement?,
        expected: kotlinx.serialization.json.JsonElement?,
    ): Boolean {
        if (actual == null || expected == null) {
            return (actual ?: kotlinx.serialization.json.JsonNull) ==
                (expected ?: kotlinx.serialization.json.JsonNull)
        }
        return when {
            actual is JsonObject && expected is JsonObject ->
                actual.keys == expected.keys && actual.keys.all { equal(actual[it], expected[it]) }
            actual is JsonArray && expected is JsonArray ->
                actual.size == expected.size &&
                    actual.indices.all { equal(actual[it], expected[it]) }
            actual is JsonPrimitive && expected is JsonPrimitive -> primitiveEqual(actual, expected)
            else -> false
        }
    }

    private fun primitiveEqual(a: JsonPrimitive, b: JsonPrimitive): Boolean {
        if (a.isString || b.isString) return a.isString == b.isString && a.content == b.content
        val x = a.content.toBigDecimalOrNull()
        val y = b.content.toBigDecimalOrNull()
        return if (x != null && y != null) x.compareTo(y) == 0 else a.content == b.content
    }
}
