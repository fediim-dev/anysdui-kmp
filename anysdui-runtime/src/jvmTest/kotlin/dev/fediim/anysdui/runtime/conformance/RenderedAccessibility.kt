package dev.fediim.anysdui.runtime.conformance

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Runs an `accessibility_check` case that has `messages` or `steps`: mounts them through
 * [RenderedSurface] and judges the assertions on the rendered semantics (ledger #1578/L6, L12).
 *
 * [Invariant] The host is STRICT with the full validator; any ingress or render-time error fails
 * the case. `steps` take precedence over `messages`. [Invariant] Each step's assertions are judged
 * after the step, and the case's own after the last step. The `surface` shorthand is not read
 * (L12). A `{path}` or `{"@path"}` value requires the mounted component's own attribute to be that
 * binding, and the rendered value to follow two values written to the path. A tree key outside
 * `label`, `description`, `live`, `hidden`, `role` and `checked` fails the case. `axeCore` is
 * reported as not run.
 */
@OptIn(ExperimentalTestApi::class)
internal object RenderedAccessibility {

    private val ASSERTION_KEYS = setOf("axeCore", "accessibilityTree")
    private val STEP_KEYS = setOf("messages", "assertions")

    fun run(raw: JsonObject): CaseOutcome {
        val steps = (raw["steps"] as? JsonArray)?.map { it.jsonObject } ?: listOf(raw)
        val validator = MessageScenarioAdapter.hostValidator(raw, fallbackToBasic = true)
        val surface =
            RenderedSurface(
                listOf(ComposeFoundationRenderer),
                validator,
                ValidationMode.STRICT,
                FunctionRegistry.default<SurfaceHost>(),
            )
        val evidence = mutableListOf<String>()
        try {
            try {
                runComposeUiTest {
                    surface.mount(this)
                    for ((index, step) in steps.withIndex()) {
                        val label = if (raw["steps"] == null) "case" else "step $index"
                        if (raw["steps"] != null) {
                            val unknown = step.keys - STEP_KEYS
                            ensure(unknown.isEmpty()) { "$label: keys $unknown cannot be verified" }
                        }
                        val sentFrom = surface.sent.size
                        val refused = surface.apply(MessageScenarioAdapter.messagesOf(step, label))
                        val errors = refused + surface.errorsSince(sentFrom)
                        ensure(errors.isEmpty()) {
                            "$label: unexpected error(s): ${errors.joinToString { "${it.code}: ${it.message}" }}"
                        }
                        judge(surface, step["assertions"], label, evidence)
                    }
                    if (raw["steps"] != null && "assertions" in raw)
                        judge(surface, raw["assertions"], "case", evidence)
                }
            } catch (e: AssertionError) {
                // The UI test reports a missing node or an input it could not inject as an Error.
                throw CaseFailure("${e::class.simpleName}: ${e.message}")
            }
        } finally {
            surface.close()
        }
        return CaseOutcome.Pass(evidence.joinToString("; "))
    }

    private fun judge(
        surface: RenderedSurface,
        assertionsElement: kotlinx.serialization.json.JsonElement?,
        label: String,
        evidence: MutableList<String>,
    ) {
        val assertions =
            assertionsElement as? JsonObject ?: throw CaseFailure("$label declares no assertions")
        val unknown = assertions.keys - ASSERTION_KEYS
        ensure(unknown.isEmpty()) { "$label: assertions $unknown cannot be verified" }
        val tree =
            assertions["accessibilityTree"] as? JsonObject
                ?: throw CaseFailure(
                    "$label: assertions declare no accessibilityTree; axeCore rules need a DOM the harness does not have"
                )
        ensure(tree.isNotEmpty()) { "$label: accessibilityTree asserts no component" }
        for ((id, expected) in tree) {
            val keys = expected as? JsonObject
            ensure(keys != null && keys.isNotEmpty()) {
                "$label: '$id' asserts no accessibility key"
            }
            val plain = JsonObject(keys!!.filterValues { bindingPath(it) == null })
            if (plain.isNotEmpty()) checkAccessibilityOf(surface, id, plain, "$label: '$id'")
            for ((key, value) in keys) {
                val path = bindingPath(value) ?: continue
                checkBinding(surface, id, key, path, "$label: '$id'")
            }
        }
        evidence.add("$label: axeCore not run (no DOM): ${assertions["axeCore"] ?: "[]"}")
    }

    /** The path of a `{path}` or `{"@path"}` expectation, upstream's spelling of a binding. */
    private fun bindingPath(value: kotlinx.serialization.json.JsonElement): String? =
        ((value as? JsonObject)?.let { it["@path"] ?: it["path"] } as? JsonPrimitive)?.content

    private fun checkBinding(
        surface: RenderedSurface,
        id: String,
        key: String,
        path: String,
        where: String,
    ) {
        val state = surface.host.surfaces.values.single()
        val raw = (state.components[id]?.get("@accessibility") as? JsonObject)?.get(key)
        val binding = JsonObject(mapOf("@path" to JsonPrimitive(path)))
        ensure(raw == binding) { "$where.$key is $raw, expected the binding $binding" }
        val probes =
            if (key == "hidden") listOf(JsonPrimitive(true), JsonPrimitive(false))
            else listOf(JsonPrimitive("first"), JsonPrimitive("second"))
        for (probe in probes) {
            state.dataModel[path] = probe
            surface.test.waitForIdle()
            checkAccessibilityOf(
                surface,
                id,
                JsonObject(mapOf(key to probe)),
                "$where after writing $probe to $path",
            )
        }
    }
}
