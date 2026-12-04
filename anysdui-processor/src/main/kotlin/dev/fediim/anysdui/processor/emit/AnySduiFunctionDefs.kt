package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// Catalog-specific functions: the theme functions every catalog declares, and the opt-in
// `model3d` set (RFC-0004 A.6 UAX #31 names), agent-called commands returning void, and the `mcp`
// set, upstream's `callMcpTool`.

private const val SURFACE_ID_DESCRIPTION =
    "Optional target surface ID. Defaults to current surface."
private const val COMPONENT_ID_DESCRIPTION = "ID of the target Model3D component on the surface."

internal fun JsonObjectBuilder.putThemeFunctions(typesFileName: String) {
    putFunction(
        name = "setTheme",
        description = "Sets or updates the active theme on the target surface.",
        returnType = "void",
        allowedCallers = "agentOnly",
        args =
            argsSchema(required = listOf("theme")) {
                put(
                    "theme",
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/ThemeSpec"))
                        put("description", JsonPrimitive("The ThemeSpec to apply."))
                    },
                )
                put("surfaceId", typedArg("string", SURFACE_ID_DESCRIPTION))
            },
    )
    putFunction(
        name = "setThemeMode",
        description =
            "Switches the theme mode of the target surface between light, dark, or system.",
        returnType = "void",
        allowedCallers = "agentOnly",
        args =
            argsSchema(required = listOf("mode")) {
                put(
                    "mode",
                    buildJsonObject {
                        put("type", JsonPrimitive("string"))
                        put("enum", stringArray("light", "dark", "system"))
                        put(
                            "description",
                            JsonPrimitive("Target theme mode: 'light', 'dark', or 'system'."),
                        )
                    },
                )
                put("surfaceId", typedArg("string", SURFACE_ID_DESCRIPTION))
            },
    )
}

internal fun JsonObjectBuilder.putModel3dFunctions() {
    putFunction(
        name = "model3d_resetCamera",
        description =
            "Resets the camera of a mounted Model3D viewport to its default pose (distance 4, azimuth 0, elevation 15).",
        returnType = "void",
        allowedCallers = "agentOnly",
        args =
            argsSchema(required = listOf("componentId")) {
                put("componentId", typedArg("string", COMPONENT_ID_DESCRIPTION))
            },
    )
    putFunction(
        name = "model3d_frameContent",
        description =
            "Re-frames the model content in a mounted Model3D viewport, restoring the default framing distance and orientation.",
        returnType = "void",
        allowedCallers = "agentOnly",
        args =
            argsSchema(required = listOf("componentId")) {
                put("componentId", typedArg("string", COMPONENT_ID_DESCRIPTION))
            },
    )
    putFunction(
        name = "model3d_setCamera",
        description =
            "Sets the camera pose of a mounted Model3D viewport without recomposing the surface; omitted values stay unchanged.",
        returnType = "void",
        allowedCallers = "agentOnly",
        args =
            argsSchema(required = listOf("componentId")) {
                put("componentId", typedArg("string", COMPONENT_ID_DESCRIPTION))
                put(
                    "distance",
                    typedArg("number", "Distance from the orbit target, in scene units."),
                )
                put("azimuth", typedArg("number", "Horizontal orbit angle, in degrees."))
                put("elevation", typedArg("number", "Vertical orbit angle, in degrees."))
            },
    )
}

/**
 * Puts `callMcpTool` and the MCP data functions, equal to the entries of upstream's
 * `catalogs/mcp/v1/catalog.json`: `args` is closed with `additionalProperties: false` and the
 * function carries no `allowedCallers`.
 */
internal fun JsonObjectBuilder.putMcpFunctions() {
    putFunction(
        name = "callMcpTool",
        description =
            "Invokes a tool on a connected Model Context Protocol (MCP) server and returns a payload with `toolName`, `toolInput`, `toolResult` (the raw result), `structuredContent` (when the server sends one), `text` (the text blocks joined with newlines) and `json` (the parsed value of `text` when it is a JSON object or array; otherwise, for a result with several text blocks, the array of the parsed values of the blocks that are JSON, absent when none is), plus `resourceUri`, `html`, `csp` and `permissions` when the result has an MCP App resource. A result flagged `isError` fails the call and writes nothing.",
        returnType = "any",
        args =
            buildJsonObject {
                put("type", JsonPrimitive("object"))
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "name",
                            commonTypeRef("DynamicString", "The name of the MCP tool to execute."),
                        )
                        put(
                            "arguments",
                            buildJsonObject {
                                put("type", JsonPrimitive("object"))
                                put(
                                    "description",
                                    JsonPrimitive(
                                        "The arguments to pass to the MCP tool: an object of dynamic values, or a function call that returns one."
                                    ),
                                )
                                put("additionalProperties", commonTypeRef("DynamicValue"))
                            },
                        )
                        put(
                            "targetDataPath",
                            commonTypeRef(
                                "DynamicString",
                                "Optional JSON Pointer path on the surface data model where the payload of each successful call is written, replacing the object at that path. A call whose response arrives after a newer call to the same path has started does not write, so the latest call wins.",
                            ),
                        )
                    },
                )
                put("required", stringArray("name"))
                put("additionalProperties", JsonPrimitive(false))
            },
    )
    MCP_DATA_FUNCTIONS.forEach { function ->
        putFunction(
            name = function.name,
            description = function.description,
            returnType = "any",
            args =
                buildJsonObject {
                    put("type", JsonPrimitive("object"))
                    put(
                        "properties",
                        buildJsonObject {
                            function.args.forEach {
                                put(it.name, commonTypeRef(it.commonType, it.description))
                            }
                        },
                    )
                    put("required", stringArray(*function.args.map { it.name }.toTypedArray()))
                    put("additionalProperties", JsonPrimitive(false))
                },
        )
    }
}

/** One argument of an MCP data function: a `common_types.json` ref with its description. */
private data class McpArg(val name: String, val commonType: String, val description: String)

/** An MCP data function whose arguments are all required. */
private data class McpDataFunction(
    val name: String,
    val description: String,
    val args: List<McpArg>,
)

/**
 * Upstream's MCP data functions, copied from `contract/a2ui/mcp_catalog.json`. `split`,
 * `regexCapture` and `updateDataModel` run locally once the host registers them; `transformData`
 * has no local implementation, so a call routes to the agent like `callMcpTool`
 * (`contract/DEVIATIONS.md` §8).
 */
private val MCP_DATA_FUNCTIONS: List<McpDataFunction> =
    listOf(
        McpDataFunction(
            "transformData",
            "Evaluates a JMESPath expression (https://jmespath.org/specification.html) against `data`. Standard JMESPath only, no extensions.",
            listOf(
                McpArg(
                    "jmespath",
                    "DynamicString",
                    "A JMESPath expression (https://jmespath.org/specification.html) evaluated against `data`. Standard JMESPath only, no extensions.",
                ),
                McpArg(
                    "data",
                    "DynamicValue",
                    "The input data to evaluate the expression against.",
                ),
            ),
        ),
        McpDataFunction(
            "updateDataModel",
            "Writes key-value pairs to the surface data model.",
            listOf(
                McpArg(
                    "updates",
                    "DynamicValue",
                    "An object mapping data model paths to the values to write (e.g., {\"/entries\": [...], \"/title\": \"Home\"}). Paths starting with \"/\" are absolute; relative paths resolve against the current data context.",
                )
            ),
        ),
        McpDataFunction(
            "split",
            "Splits a string into an array of substrings using a literal separator.",
            listOf(
                McpArg("value", "DynamicValue", "The string or array of strings to split."),
                McpArg(
                    "separator",
                    "DynamicString",
                    "The delimiter string to split on. An empty string splits into individual characters (Unicode code points).",
                ),
            ),
        ),
        McpDataFunction(
            "regexCapture",
            "Extracts capture groups from the first regular expression match.",
            listOf(
                McpArg("value", "DynamicValue", "The string or array of strings to match against."),
                McpArg(
                    "pattern",
                    "DynamicString",
                    "A regular expression in the A2UI regex dialect: a portable subset of ECMAScript pattern syntax in Unicode mode with no flags. Returns an array of capture groups from the first match, or null if there is no match. Unmatched optional groups return empty strings.",
                ),
            ),
        ),
    )
