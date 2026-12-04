package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Runs `validate_common_type` cases: each step's `value` goes to the AnySDUI entry point that
 * enforces the case's `definition`.
 *
 * [Invariant] `DynamicValue` and `FunctionCall` validate a one-component surface in a
 * [CatalogValidator] whose inline catalog types the prop `v` as
 * `common_types.json#/$defs/DynamicValue` and declares each function name the steps call, with the
 * argument names they use, so a case tests key rules and not function existence; a call that names
 * another catalog runs in a validator that holds it ([HeldCatalogs]). `IndexSystemFunction`
 * validates the value as the `functionCall` of an `action` on a ChildList template item in STRICT
 * mode, the one place a value is a function call and nothing else, and declares no function, so a
 * call other than `@index` is rejected as unknown. `Extensions` and `ComponentCommon` validate the
 * probe component carrying the value as `metadata.extensions` or as its own `id`, `catalogId` and
 * `metadata`. `ChildList` validates the probe component carrying the value as its `children`.
 * `FunctionResponse` decodes `{"version":"1.0","agentFunctionResponse": value}` with the protocol
 * serializer; an accepted value must encode back to itself. [Invariant] A step with `expectError`
 * must raise; any other step must raise nothing. A validation error is a `ValidationError`. A
 * definition without a probe, and a case or step key the adapter does not verify, fail the case.
 */
object CommonTypeAdapter {

    private val CASE_KEYS =
        setOf("name", "description", "action", "protocolVersion", "definition", "steps")
    private val STEP_KEYS = setOf("value", "expectError")
    private const val SURFACE_ID = "common_types"
    private const val DYNAMIC_VALUE_REF = "common_types.json#/\$defs/DynamicValue"
    private val TEMPLATE_DEFINITION = "IndexSystemFunction"
    private val CALL_DEFINITIONS = setOf("DynamicValue", "FunctionCall")

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknown = raw.keys - CASE_KEYS
        ensure(unknown.isEmpty()) { "case keys $unknown cannot be verified" }
        val definition =
            (raw["definition"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("case names no definition")
        val steps = (raw["steps"] as? JsonArray) ?: throw CaseFailure("case declares no steps")
        val probeCatalog =
            if (definition == "FunctionResponse") null else validatorFor(definition, steps)
        val (validator, defaultCatalogId) =
            probeCatalog?.let {
                HeldCatalogs.around(it, steps.mapNotNull { s -> (s as? JsonObject)?.get("value") })
            } ?: (null to null)
        val evidence = mutableListOf<String>()
        for ((index, step) in steps.withIndex()) {
            val stepObject =
                step as? JsonObject ?: throw CaseFailure("step $index is not an object")
            val unknownStep = stepObject.keys - STEP_KEYS
            ensure(unknownStep.isEmpty()) { "step $index: keys $unknownStep cannot be verified" }
            ensure("value" in stepObject) { "step $index declares no value" }
            val value = stepObject.getValue("value")
            val observed =
                if (validator == null) decodeResponse(value)
                else validate(validator, defaultCatalogId, definition, value)
            val expectedError = stepObject["expectError"]
            if (expectedError != null) {
                ErrorExpectation.mismatch(expectedError, observed)?.let {
                    throw CaseFailure("step $index: $it")
                }
                evidence += "step $index raised ${observed.firstOrNull()?.message}"
            } else {
                ensure(observed.isEmpty()) {
                    "step $index: unexpected error(s): ${observed.joinToString { "${it.category}: ${it.message}" }}"
                }
                if (definition == "FunctionResponse") checkRoundTrip(index, value)
            }
        }
        return CaseOutcome.Pass(evidence.joinToString("; "))
    }

    private fun validate(
        validator: SduiValidator,
        defaultCatalogId: String?,
        definition: String,
        value: JsonElement,
    ): List<ObservedError> {
        val errors =
            when (definition) {
                "DynamicValue",
                "FunctionCall" ->
                    validator.validateComponent(
                        probe(buildJsonObject { put("v", value) }),
                        SURFACE_ID,
                        defaultCatalogId = defaultCatalogId,
                    )
                TEMPLATE_DEFINITION ->
                    validator
                        .validateTree(
                            listOf(
                                templateOwner(),
                                probe(
                                    buildJsonObject {
                                        put(
                                            "action",
                                            buildJsonObject { put("functionCall", value) },
                                        )
                                    },
                                    "item",
                                ),
                            ),
                            SURFACE_ID,
                            ValidationMode.STRICT,
                            validator.supportedCatalogIds.single(),
                        )
                        .errors
                "Extensions" ->
                    validator.validateComponent(
                        probe(
                            buildJsonObject {
                                put("@metadata", buildJsonObject { put("extensions", value) })
                            }
                        ),
                        SURFACE_ID,
                        defaultCatalogId = defaultCatalogId,
                    )
                "ChildList" ->
                    validator.validateComponent(
                        probe(buildJsonObject { put("children", value) }),
                        SURFACE_ID,
                        defaultCatalogId = defaultCatalogId,
                    )
                "ComponentCommon" -> {
                    val common = value as? JsonObject ?: throw CaseFailure("value is not an object")
                    validator.validateComponent(
                        JsonObject(common + ("component" to JsonPrimitive("Probe"))),
                        SURFACE_ID,
                        defaultCatalogId = defaultCatalogId,
                    )
                }
                else -> throw CaseFailure("definition '$definition' has no probe")
            }
        return errors.map { ObservedError.of(it) }
    }

    private fun probe(extra: JsonObject, id: String = "root"): JsonObject =
        JsonObject(mapOf("id" to JsonPrimitive(id), "component" to JsonPrimitive("Probe")) + extra)

    private fun templateOwner(): JsonObject =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("root"),
                "component" to JsonPrimitive("Probe"),
                "children" to
                    buildJsonObject {
                        put("componentId", "item")
                        put("path", "/items")
                    },
            )
        )

    private fun validatorFor(definition: String, steps: JsonArray): CatalogValidator {
        val called =
            if (definition in CALL_DEFINITIONS) HeldCatalogs.calledFunctions(steps) else emptyMap()
        val catalog = buildJsonObject {
            put("catalogId", "conformance/common_types")
            put("protocolVersion", "1.0")
            put(
                "components",
                buildJsonObject {
                    put(
                        "Probe",
                        buildJsonObject {
                            put("type", "object")
                            put(
                                "properties",
                                buildJsonObject {
                                    put("component", buildJsonObject { put("const", "Probe") })
                                    put("v", buildJsonObject { put("\$ref", DYNAMIC_VALUE_REF) })
                                    put(
                                        "action",
                                        buildJsonObject {
                                            put("\$ref", "common_types.json#/\$defs/Action")
                                        },
                                    )
                                    put(
                                        "children",
                                        buildJsonObject {
                                            put("\$ref", "common_types.json#/\$defs/ChildList")
                                        },
                                    )
                                },
                            )
                            put("required", JsonArray(listOf(JsonPrimitive("component"))))
                        },
                    )
                },
            )
            put("functions", HeldCatalogs.functions(called))
        }
        return try {
            CatalogValidator.fromJsonObject(catalog)
        } catch (e: Exception) {
            throw CaseFailure("the probe catalog could not be loaded: ${e.message}")
        }
    }

    private fun decodeResponse(value: JsonElement): List<ObservedError> =
        try {
            A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, envelope(value))
            emptyList()
        } catch (e: Exception) {
            listOf(ObservedError.decode(e, 0))
        }

    private fun checkRoundTrip(index: Int, value: JsonElement) {
        val message = A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, envelope(value))
        val encoded =
            (A2uiJson.encodeToJsonElement(A2uiMessageSerializer, message) as JsonObject)[
                "agentFunctionResponse"]
        ensure(JsonCompare.equal(encoded, value)) {
            "step $index: the accepted value is stored as $encoded, expected $value"
        }
    }

    private fun envelope(value: JsonElement): JsonObject = buildJsonObject {
        put("version", "1.0")
        put("agentFunctionResponse", value)
    }
}
