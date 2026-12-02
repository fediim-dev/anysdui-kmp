package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// Upstream basic-catalog functions other than the formatters: the five checks, openUrl, and/or/not.
// Copied from contract/a2ui/basic_catalog.json (v1.0 pin), including array order. Descriptions
// are upstream's verbatim; the four check `value` args upstream leaves undescribed gain one here
// for the catalog-docs gate. Any other drift is a defect caught by the upstream-equality tests.

internal fun JsonObjectBuilder.putBasicCheckFunctions() {
    putFunction(
        name = "required",
        description = "Checks that the value is not null, undefined, or empty.",
        returnType = "validationResult",
        args =
            argsSchema(required = listOf("value")) {
                put(
                    "value",
                    buildJsonObject { put("description", JsonPrimitive("The value to check.")) },
                )
            },
    )
    putFunction(
        name = "regex",
        description = "Checks that the value matches a regular expression string.",
        returnType = "validationResult",
        args =
            argsSchema(required = listOf("value", "pattern")) {
                put(
                    "value",
                    commonTypeRef("DynamicString", "The string to test against the pattern."),
                )
                put(
                    "pattern",
                    buildJsonObject {
                        put("type", JsonPrimitive("string"))
                        put(
                            "description",
                            JsonPrimitive(
                                "The regular expression to search for in the value. Uses the A2UI regex dialect: a portable subset of ECMAScript pattern syntax in Unicode mode with no flags. Matching is case-sensitive, '.' excludes line terminators, and '^' and '\$' match only at the ends of the value. Backreferences, lookbehind, named groups and '\\p{...}' are not allowed. Patterns longer than 256 code points or that could backtrack catastrophically are rejected."
                            ),
                        )
                    },
                )
            },
    )
    putFunction(
        name = "length",
        description = "Checks string length constraints.",
        returnType = "validationResult",
        args =
            argsSchema(
                required = listOf("value"),
                extra = { put("anyOf", requireOneOf("min", "max")) },
            ) {
                put("value", commonTypeRef("DynamicString", "The string whose length is checked."))
                put("min", nonNegativeInteger("The minimum allowed length."))
                put("max", nonNegativeInteger("The maximum allowed length."))
            },
    )
    putFunction(
        name = "numeric",
        description = "Checks numeric range constraints.",
        returnType = "validationResult",
        args =
            argsSchema(
                required = listOf("value"),
                extra = { put("anyOf", requireOneOf("min", "max")) },
            ) {
                put("value", commonTypeRef("DynamicNumber", "The number whose range is checked."))
                put("min", typedArg("number", "The minimum allowed value."))
                put("max", typedArg("number", "The maximum allowed value."))
            },
    )
    putFunction(
        name = "email",
        description = "Checks that the value is a valid email address.",
        returnType = "validationResult",
        args =
            argsSchema(required = listOf("value")) {
                put(
                    "value",
                    commonTypeRef("DynamicString", "The string to check as an email address."),
                )
            },
    )
}

internal fun JsonObjectBuilder.putBasicLogicFunctions() {
    putFunction(
        name = "openUrl",
        description =
            "Opens the specified URL in a browser or handler (requires user activation). This function has no return value.",
        returnType = "void",
        requiresUserActivation = true,
        args =
            argsSchema(required = listOf("url")) {
                put(
                    "url",
                    buildJsonObject {
                        put("description", JsonPrimitive("The URL to open."))
                        put(
                            "oneOf",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("type", JsonPrimitive("string"))
                                        put("format", JsonPrimitive("uri"))
                                    }
                                )
                                add(commonTypeRef("DataBinding"))
                                add(commonTypeRef("FunctionCall"))
                            },
                        )
                    },
                )
            },
    )
    putFunction(
        name = "and",
        description = "Performs a logical AND operation on a list of boolean values.",
        returnType = "boolean",
        args = booleanListArgs(),
    )
    putFunction(
        name = "or",
        description = "Performs a logical OR operation on a list of boolean values.",
        returnType = "boolean",
        args = booleanListArgs(),
    )
    putFunction(
        name = "not",
        description = "Performs a logical NOT operation on a boolean value.",
        returnType = "boolean",
        args =
            argsSchema(required = listOf("value")) {
                put("value", commonTypeRef("DynamicBoolean", "The boolean value to negate."))
            },
    )
}

private fun booleanListArgs(): JsonObject =
    argsSchema(required = listOf("values")) {
        put(
            "values",
            buildJsonObject {
                put("type", JsonPrimitive("array"))
                put("description", JsonPrimitive("The list of boolean values to evaluate."))
                put("items", commonTypeRef("DynamicBoolean"))
                put("minItems", JsonPrimitive(2))
            },
        )
    }

private fun requireOneOf(vararg names: String): JsonArray = buildJsonArray {
    names.forEach { name -> add(buildJsonObject { put("required", stringArray(name)) }) }
}

private fun nonNegativeInteger(description: String): JsonObject = buildJsonObject {
    put("type", JsonPrimitive("integer"))
    put("minimum", JsonPrimitive(0))
    put("description", JsonPrimitive(description))
}

internal fun typedArg(type: String, description: String): JsonObject = buildJsonObject {
    put("type", JsonPrimitive(type))
    put("description", JsonPrimitive(description))
}
