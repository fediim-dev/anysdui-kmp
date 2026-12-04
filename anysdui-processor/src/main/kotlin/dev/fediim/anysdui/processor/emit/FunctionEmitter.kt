package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// The catalog's `functions` section, in the A2UI v1.0 `FunctionDefinition` shape.

/** Function-set names accepted by the `anysdui.functionSets` KSP option. */
internal val KNOWN_FUNCTION_SETS: Set<String> = setOf("model3d", "mcp")

/**
 * Builds the catalog's `functions` map: the 14 upstream basic-catalog functions, `setTheme` and
 * `setThemeMode` for every catalog, plus each named set in [functionSets] (`model3d`, and `mcp` for
 * upstream's `callMcpTool`).
 *
 * [Invariant] Every entry is a v1.0 `FunctionDefinition`: it never carries `callableFrom` or a
 * function-level `unevaluatedProperties` (the spec closes the definition), and every name is a
 * UAX #31 identifier. [Invariant] The basic functions equal upstream's `basic_catalog.json` entries
 * once `description` keys are removed; `CatalogTest` and `AnySduiProcessorTest` diff them.
 * [Anti-Pattern] Do not pass a name outside [KNOWN_FUNCTION_SETS]; the caller reports those as
 * compile errors before calling.
 */
internal fun buildFunctionsJson(typesFileName: String, functionSets: List<String>): JsonObject =
    buildJsonObject {
        putBasicCheckFunctions()
        putBasicFormatFunctions()
        putBasicLogicFunctions()
        putThemeFunctions(typesFileName)
        if ("model3d" in functionSets) {
            putModel3dFunctions()
        }
        if ("mcp" in functionSets) {
            putMcpFunctions()
        }
    }

/**
 * Puts one function entry under [name].
 *
 * `allowedCallers` is omitted for the spec default `rendererOnly`, matching how upstream writes its
 * basic catalog, unless `requiresUserActivation` is true: a2ui-agent-sdk 0.9.0 reads an absent
 * `allowedCallers` as not `rendererOnly` and refuses the function. `requiresUserActivation` is
 * emitted when true, and also as an explicit `false` whenever `allowedCallers` is not
 * `rendererOnly`.
 *
 * [Invariant] A non-`rendererOnly` function always carries `requiresUserActivation: false`: the
 * pinned v1.0 schema's user-activation `if` lacks `required`, so an absent key would force
 * `rendererOnly` (ledger `mig05-rc-function-defaults`).
 */
internal fun JsonObjectBuilder.putFunction(
    name: String,
    description: String,
    returnType: String,
    args: JsonObject,
    allowedCallers: String = "rendererOnly",
    requiresUserActivation: Boolean = false,
) {
    require(!requiresUserActivation || allowedCallers == "rendererOnly") {
        "Function '$name': requiresUserActivation needs allowedCallers rendererOnly (catalog_definition.json)"
    }
    put(
        name,
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put("description", JsonPrimitive(description))
            put("returnType", JsonPrimitive(returnType))
            if (allowedCallers != "rendererOnly" || requiresUserActivation) {
                put("allowedCallers", JsonPrimitive(allowedCallers))
            }
            if (requiresUserActivation || allowedCallers != "rendererOnly") {
                put("requiresUserActivation", JsonPrimitive(requiresUserActivation))
            }
            put(
                "properties",
                buildJsonObject {
                    put("@call", buildJsonObject { put("const", JsonPrimitive(name)) })
                    put("args", args)
                },
            )
            put("required", stringArray("@call", "args"))
        },
    )
}

/** Builds a closed `args` object schema; [extra] adds sibling keys such as `anyOf`. */
internal fun argsSchema(
    required: List<String>,
    extra: JsonObjectBuilder.() -> Unit = {},
    properties: JsonObjectBuilder.() -> Unit,
): JsonObject = buildJsonObject {
    put("type", JsonPrimitive("object"))
    put("properties", buildJsonObject(properties))
    put("required", stringArray(*required.toTypedArray()))
    extra()
    put("unevaluatedProperties", JsonPrimitive(false))
}

/** A `$ref` to `common_types.json#/$defs/<typeName>`, relative to the catalog file. */
internal fun commonTypeRef(typeName: String, description: String? = null): JsonObject =
    buildJsonObject {
        put("\$ref", JsonPrimitive("common_types.json#/\$defs/$typeName"))
        if (description != null) put("description", JsonPrimitive(description))
    }

internal fun stringArray(vararg values: String): JsonArray = buildJsonArray {
    values.forEach { add(JsonPrimitive(it)) }
}
