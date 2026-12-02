package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.runtime.conformance.RpcAdapter.Declared
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ExpressionFunction
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The `handle_rpc` stand-ins a call nested in `callRendererFunction` arguments evaluates,
 * as upstream's reference harness defines them (`_make_mock_rpc_executor` in
 * `python/a2ui_core/tests/test_conformance.py` at the pin). [Invariant] Only the names below have a
 * nested stand-in, and each is registered only when the case's `functionMetadata` declares it, so
 * the caller boundary is decided by that metadata, never here. `renderTemplate` returns its
 * `value`, which the registry's template args (`templateArgs = setOf("value")`) interpolate in the
 * caller's evaluation, so its template calls meet the same caller checks as any nested call.
 */
internal object RpcMockFunctions {

    /** The nested stand-in for [name], or null when upstream defines none the suite nests. */
    fun expressionOf(name: String): ExpressionFunction? =
        when (name) {
            "echoArgs" -> ExpressionFunction { args, _ -> JsonObject(args) }
            "renderTemplate" -> ExpressionFunction { args, _ -> args["value"] ?: JsonNull }
            "tagValue" ->
                ExpressionFunction { args, _ ->
                    JsonPrimitive("tagged:${contentOf(args["value"])}")
                }
            "secretRendererOnly" -> ExpressionFunction { _, _ -> JsonPrimitive("SECRET") }
            "agentSecret" -> ExpressionFunction { _, _ -> JsonPrimitive("AGENT_OK") }
            else -> null
        }

    private fun contentOf(value: JsonElement?): String =
        (value as? JsonPrimitive)?.content ?: value.toString()
}

/**
 * One held catalog per `functionMetadata.<name>.catalogId`, declaring the functions that name it
 * (upstream `_build_rpc_mock_functions`, `target_cat_id`); each declares `protocolVersion` "1.0".
 */
internal fun functionCatalogs(functions: List<Declared>): List<CatalogValidator> =
    functions
        .groupBy { it.catalogId!! }
        .map { (id, group) ->
            CatalogValidator.fromJsonObject(
                JsonObject(
                    mapOf(
                        "catalogId" to JsonPrimitive(id),
                        "protocolVersion" to JsonPrimitive("1.0"),
                        "functions" to JsonObject(declaredFunctions(group)),
                    )
                )
            )
        }

/** The catalog `functions` entries declaring [functions] with their metadata. */
internal fun declaredFunctions(functions: List<Declared>): Map<String, JsonObject> =
    functions.associate { function ->
        function.name to
            buildJsonObject {
                put("returnType", "any")
                function.allowedCallers?.let { put("allowedCallers", it) }
                put("requiresUserActivation", function.requiresUserActivation)
                put(
                    "properties",
                    buildJsonObject { put("args", function.parameters ?: JsonObject(emptyMap())) },
                )
            }
    }
