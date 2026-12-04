package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSValueParameter
import kotlinx.serialization.json.*

// Parameter-to-schema mapping used while scanning components.

/**
 * Maps a component function parameter to its catalog property schema.
 *
 * [Invariant] Records every enum type it maps in [enumClasses], which the mapper emitter later
 * reads; the processor passes its own set so both phases share it. [Invariant] `@SduiSchema`
 * replaces the mapped schema verbatim except `x-preferred` (no `description`, no `x-default`), and
 * only after the Kotlin type mapped, so an unsupported type still skips the component. [Invariant]
 * Under [SchemaStyle.A2UI_BASIC] an enum carries `"type": "string"` and `@SduiDefault("null")`
 * emits no `default`/`x-default`, as upstream's schemas have neither.
 */
internal class ParameterSchemaMapper(
    private val environment: SymbolProcessorEnvironment,
    private val enumClasses: MutableSet<KSClassDeclaration>,
    private val schemaStyle: SchemaStyle = SchemaStyle.ANYSDUI,
) {

    fun mapParameter(
        componentName: String,
        param: KSValueParameter,
        isTwoWayValue: Boolean,
        typesFileName: String,
        paramDoc: String? = null,
        hasTypographyTheme: Boolean = false,
    ): ResolvedParameter? {
        val paramName = param.name?.asString() ?: return null
        val type = param.type.resolve()
        val typeDeclaration = type.declaration
        val typeName =
            typeDeclaration.qualifiedName?.asString() ?: typeDeclaration.simpleName.asString()
        val isRequired = !param.hasDefault

        // Extract @SduiDefault annotation (checking for both "expression" and "value" fields to be
        // resilient)
        val sduiDefault =
            param.annotations.firstOrNull { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiDefault"
            }
        val defaultValueString =
            ((sduiDefault?.arguments?.firstOrNull { it.name?.asString() == "expression" }?.value
                    ?: sduiDefault
                        ?.arguments
                        ?.firstOrNull { it.name?.asString() == "value" }
                        ?.value)
                    as? String)
                ?.takeUnless { schemaStyle == SchemaStyle.A2UI_BASIC && it == "null" }

        fun annotation(simpleName: String) =
            param.annotations.firstOrNull { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.$simpleName"
            }
        val isSingleChild = annotation("SduiChild") != null
        // `@SduiPreferred` marks the property for the generation profile; written after the schema
        // is decided, also on an `@SduiSchema` override.
        val preferred = annotation("SduiPreferred") != null
        fun marked(schema: JsonObject) =
            if (preferred) JsonObject(schema + ("x-preferred" to JsonPrimitive(true))) else schema
        val schemaOverride =
            annotation("SduiSchema")?.let { override ->
                val json =
                    override.arguments.firstOrNull { it.name?.asString() == "json" }?.value
                        as? String
                val parsed =
                    runCatching { Json.parseToJsonElement(json.orEmpty()) }.getOrNull()
                        as? JsonObject
                if (parsed == null || isSingleChild) {
                    environment.logger.error(
                        if (isSingleChild)
                            "$componentName: parameter '$paramName' has both @SduiChild and @SduiSchema; keep one"
                        else
                            "$componentName: @SduiSchema on parameter '$paramName' must be one JSON object",
                        param,
                    )
                    return null
                }
                // An unquoted token the writer would print as something else, or cannot print
                // ([literalFault]).
                firstFaultyLiteral(parsed)?.let { token ->
                    environment.logger.error(
                        "$componentName: @SduiSchema on parameter '$paramName': expected ${literalFault(token.content)}, " +
                            "got ${echoedToken(token.content, MAX_ECHO)}",
                        param,
                    )
                    return null
                }
                parsed
            }

        val sduiRes =
            param.annotations.firstOrNull { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiRes"
            }
        val sduiResTypeArg =
            sduiRes
                ?.arguments
                ?.firstOrNull { it.name?.asString() == "value" || it.name?.asString() == "type" }
                ?.value
                ?.toString()

        val isComposableType =
            type.annotations.any { it.shortName.asString() == "Composable" } ||
                param.annotations.any { it.shortName.asString() == "Composable" }
        val isFunctionType = typeName.startsWith("kotlin.Function")
        if (isSingleChild && !(isFunctionType && isComposableType)) {
            environment.logger.error(
                "$componentName: @SduiChild on parameter '$paramName' needs a @Composable lambda type",
                param,
            )
            return null
        }

        val schema =
            when {
                // 1. Modifier
                typeName == "androidx.compose.ui.Modifier" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/ModifierOps"))
                    }
                }

                // 2. Composable Lambda Slot
                isFunctionType && isComposableType -> {
                    val isExtension =
                        type.annotations.any { it.shortName.asString() == "ExtensionFunctionType" }
                    val receiverType =
                        if (isExtension) type.arguments.firstOrNull()?.type?.resolve() else null
                    val receiverName = receiverType?.declaration?.simpleName?.asString()

                    buildJsonObject {
                        put(
                            "\$ref",
                            JsonPrimitive(
                                "common_types.json#/\$defs/${if (isSingleChild) "Child" else "ChildList"}"
                            ),
                        )
                        if (receiverName != null) {
                            put("x-scope", JsonPrimitive(receiverName))
                        }
                    }
                }

                // 3. Action function type
                isFunctionType && !isComposableType -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("common_types.json#/\$defs/Action"))
                    }
                }

                // 4. ResourceRef (Color, TextStyle, ImageVector, or annotated with SduiRes)
                typeName == "androidx.compose.ui.graphics.Color" ||
                    sduiResTypeArg?.contains("COLOR") == true -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/ColorRef"))
                        if (
                            defaultValueString != null &&
                                !isUnresolvableResourceDefault(
                                    defaultValueString,
                                    ResourceRefKind.COLOR,
                                )
                        ) {
                            val token = defaultValueString.substringAfterLast(".")
                            put(
                                "default",
                                buildJsonObject {
                                    put("type", JsonPrimitive("color"))
                                    put("value", JsonPrimitive(token))
                                },
                            )
                        }
                    }
                }
                (typeName == "androidx.compose.ui.text.TextStyle" &&
                    hasTypographyTheme &&
                    (sduiResTypeArg?.contains("TYPOGRAPHY") == true ||
                        defaultValueString?.contains("typography") == true)) ||
                    sduiResTypeArg?.contains("TYPOGRAPHY") == true -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/TypographyRef"))
                        if (
                            defaultValueString != null &&
                                !isUnresolvableResourceDefault(
                                    defaultValueString,
                                    ResourceRefKind.TYPOGRAPHY,
                                )
                        ) {
                            val token = defaultValueString.substringAfterLast(".")
                            put(
                                "default",
                                buildJsonObject {
                                    put("type", JsonPrimitive("typography"))
                                    put("value", JsonPrimitive(token))
                                },
                            )
                        }
                    }
                }
                typeName == "androidx.compose.ui.text.TextStyle" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/TextStyleOverride"))
                    }
                }
                typeName == "androidx.compose.ui.graphics.vector.ImageVector" ||
                    sduiResTypeArg?.contains("ICON") == true -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/IconRef"))
                        if (
                            defaultValueString != null &&
                                !isUnresolvableResourceDefault(
                                    defaultValueString,
                                    ResourceRefKind.ICON,
                                )
                        ) {
                            val token = defaultValueString.substringAfterLast(".").toLowerCamel()
                            put(
                                "default",
                                buildJsonObject {
                                    put("type", JsonPrimitive("icon"))
                                    put("value", JsonPrimitive(token))
                                },
                            )
                        }
                    }
                }

                // Styling Extension Types: Dp, Shape, BorderStroke, Brush, FontWeight
                typeName == "androidx.compose.ui.unit.Dp" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/DimenRef"))
                        if (defaultValueString != null) {
                            val num = defaultValueString.removeSuffix(".dp").toFloatOrNull()
                            if (num != null) {
                                put("default", JsonPrimitive(num))
                            }
                        }
                    }
                }
                typeName == "androidx.compose.ui.graphics.Shape" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/ShapeRef"))
                    }
                }
                typeName == "androidx.compose.foundation.BorderStroke" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/BorderRef"))
                    }
                }
                typeName == "androidx.compose.ui.graphics.Brush" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/BrushRef"))
                    }
                }
                typeName == "androidx.compose.ui.text.font.FontWeight" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("$typesFileName#/\$defs/FontWeightRef"))
                        if (defaultValueString != null) {
                            val weight =
                                when (defaultValueString.substringAfterLast(".")) {
                                    "W100",
                                    "Thin" -> 100
                                    "W200",
                                    "ExtraLight" -> 200
                                    "W300",
                                    "Light" -> 300
                                    "W400",
                                    "Normal" -> 400
                                    "W500",
                                    "Medium" -> 500
                                    "W600",
                                    "SemiBold" -> 600
                                    "W700",
                                    "Bold" -> 700
                                    "W800",
                                    "ExtraBold" -> 800
                                    "W900",
                                    "Black" -> 900
                                    else -> defaultValueString.toIntOrNull()
                                }
                            if (weight != null) {
                                put("default", JsonPrimitive(weight))
                            }
                        }
                    }
                }

                // 5. String
                typeName == "kotlin.String" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("common_types.json#/\$defs/DynamicString"))
                        if (isTwoWayValue) {
                            put("x-twoWay", JsonPrimitive(true))
                        }
                        if (defaultValueString != null) {
                            val cleanValue =
                                if (
                                    defaultValueString.startsWith("\"") &&
                                        defaultValueString.endsWith("\"") &&
                                        defaultValueString.length >= 2
                                ) {
                                    defaultValueString.substring(1, defaultValueString.length - 1)
                                } else {
                                    defaultValueString
                                }
                            put("default", JsonPrimitive(cleanValue))
                        }
                    }
                }

                // 6. Numbers
                typeName == "kotlin.Int" ||
                    typeName == "kotlin.Long" ||
                    typeName == "kotlin.Float" ||
                    typeName == "kotlin.Double" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("common_types.json#/\$defs/DynamicNumber"))
                        if (isTwoWayValue) {
                            put("x-twoWay", JsonPrimitive(true))
                        }
                        if (defaultValueString != null) {
                            val num =
                                defaultValueString.toIntOrNull()
                                    ?: defaultValueString.toLongOrNull()
                                    ?: defaultValueString.toDoubleOrNull()
                                    ?: defaultValueString.toFloatOrNull()
                            if (num != null) {
                                put("default", JsonPrimitive(num))
                            }
                        }
                    }
                }

                // 7. Boolean
                typeName == "kotlin.Boolean" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("common_types.json#/\$defs/DynamicBoolean"))
                        if (isTwoWayValue) {
                            put("x-twoWay", JsonPrimitive(true))
                        }
                        if (defaultValueString != null) {
                            put("default", JsonPrimitive(defaultValueString.toBoolean()))
                        }
                    }
                }

                // 7b. A two-way List<String> value ([twoWayKind] checked the element type); any
                // other list is unsupported.
                typeName == "kotlin.collections.List" && isTwoWayValue -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("common_types.json#/\$defs/DynamicStringList"))
                        put("x-twoWay", JsonPrimitive(true))
                    }
                }

                // 8. Enums
                typeDeclaration is KSClassDeclaration &&
                    typeDeclaration.classKind == ClassKind.ENUM_CLASS -> {
                    enumClasses.add(typeDeclaration)
                    val enumDocMap = mutableMapOf<String, String>()
                    val enumEntries =
                        typeDeclaration.declarations
                            .filterIsInstance<KSClassDeclaration>()
                            .filter { it.classKind == ClassKind.ENUM_ENTRY }
                            .map { entry ->
                                val wireName = entry.simpleName.asString().toLowerCamel()
                                val entryDoc =
                                    entry.docString
                                        ?.let { KDocParser.cleanText(it) }
                                        ?.ifBlank { null }
                                if (entryDoc != null) {
                                    enumDocMap[wireName] = entryDoc
                                }
                                wireName
                            }
                            .toList()
                    buildJsonObject {
                        if (schemaStyle == SchemaStyle.A2UI_BASIC)
                            put("type", JsonPrimitive("string"))
                        put(
                            "enum",
                            buildJsonArray {
                                enumEntries.forEach { add(JsonPrimitive(it)) }
                            },
                        )
                        if (defaultValueString != null) {
                            val entryName =
                                defaultValueString.substringAfterLast(".").toLowerCamel()
                            put("default", JsonPrimitive(entryName))
                        }
                        if (enumDocMap.isNotEmpty()) {
                            put(
                                "x-enumDescriptions",
                                buildJsonObject {
                                    enumDocMap.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                                },
                            )
                        }
                    }
                }

                // 9. Raw Json types
                typeName == "kotlinx.serialization.json.JsonArray" -> {
                    buildJsonObject {
                        put("type", JsonPrimitive("array"))
                    }
                }
                typeName == "kotlinx.serialization.json.JsonObject" -> {
                    buildJsonObject {
                        put("type", JsonPrimitive("object"))
                    }
                }
                typeName == "kotlinx.serialization.json.JsonElement" -> {
                    buildJsonObject {
                        put("\$ref", JsonPrimitive("common_types.json#/\$defs/DynamicValue"))
                    }
                }

                // Otherwise: unsupported
                else -> {
                    environment.logger.warn(
                        "$componentName skipped: parameter '$paramName' of type $typeName unsupported"
                    )
                    return null
                }
            }

        if (schemaOverride != null) {
            return ResolvedParameter(paramName, marked(schemaOverride), isRequired)
        }

        val schemaMap = schema.toMutableMap()
        if (defaultValueString != null) {
            schemaMap["x-default"] = JsonPrimitive(defaultValueString)
        }

        val resolvedDoc =
            paramDoc
                ?: if (
                    typeDeclaration is KSClassDeclaration &&
                        typeDeclaration.classKind == ClassKind.ENUM_CLASS
                ) {
                    typeDeclaration.docString?.let { KDocParser.parse(it).summary }
                } else
                    when {
                        typeName == "androidx.compose.ui.Modifier" ->
                            "Array of modifier operations applied to this component."
                        typeName == "androidx.compose.ui.unit.Dp" ->
                            "Dimension or spacing in dp (number) or design token ref."
                        typeName == "androidx.compose.ui.graphics.Shape" ->
                            "Shape definition: rectangle, circle, roundedCorner, or design token ref."
                        typeName == "androidx.compose.foundation.BorderStroke" ->
                            "Border stroke styling with width, optional color, or brush."
                        typeName == "androidx.compose.ui.graphics.Brush" ->
                            "Gradient or solid brush styling (linear, radial, sweep, or solid)."
                        typeName == "androidx.compose.ui.text.font.FontWeight" ->
                            "Font weight integer from 100 to 900."
                        typeName == "androidx.compose.ui.text.TextStyle" &&
                            (schemaMap["\$ref"] as? JsonPrimitive)
                                ?.content
                                ?.endsWith("TextStyleOverride") == true ->
                            "Text style specification with base typography token and font overrides."
                        typeName == "androidx.compose.ui.text.TextStyle" ->
                            "Typography token reference from the design system."
                        typeName == "androidx.compose.ui.graphics.Color" ->
                            "Color token reference or hex color string."
                        typeName == "androidx.compose.ui.graphics.vector.ImageVector" ->
                            "Icon token reference from the design system."
                        else -> null
                    }

        if (!resolvedDoc.isNullOrBlank()) {
            schemaMap["description"] = JsonPrimitive(resolvedDoc)
        }

        return ResolvedParameter(paramName, marked(JsonObject(schemaMap)), isRequired)
    }

    /**
     * The three resource-reference kinds whose catalog `default` is a theme token.
     *
     * [Invariant] Mirrors `ResType`, but stays local to the processor: it names the *schema* branch
     * that emitted the default, not the annotation that was read.
     */
    private enum class ResourceRefKind {
        COLOR,
        TYPOGRAPHY,
        ICON,
    }

    /**
     * Whether an `@SduiDefault` expression names "whatever the component itself decides" rather
     * than a theme token.
     *
     * Such a default has no token to name, so the catalog omits `default` entirely and carries only
     * `x-default`, which is what code generation reads. Emitting a token anyway produces a value
     * that contradicts the property's own `$ref` — an agent is told a value is valid when the
     * schema says it is not.
     *
     * [Invariant] Matches the **whole expression**, never the token `substringAfterLast(".")`
     * yields. The case-folded neighbours are real declared tokens — `Material3Colors.unspecified`
     * and `Material3Typography.default` both exist — so a match on the trailing segment would
     * silently strip legitimate defaults. [Anti-Pattern] Do not compare case-insensitively, and do
     * not match a bare `Unspecified`: only the qualified or receiver-qualified forms below are
     * sentinels.
     */
    private fun isUnresolvableResourceDefault(expression: String, kind: ResourceRefKind): Boolean {
        val sentinels =
            when (kind) {
                ResourceRefKind.COLOR -> COLOR_UNSPECIFIED_EXPRESSIONS
                ResourceRefKind.TYPOGRAPHY -> TYPOGRAPHY_UNSPECIFIED_EXPRESSIONS
                // No unspecified ImageVector exists in Compose today. The branch is wired so an
                // icon
                // sentinel behaves like the other two the day one appears.
                ResourceRefKind.ICON -> ICON_UNSPECIFIED_EXPRESSIONS
            }
        return expression.trim() in sentinels
    }

    private companion object {
        /** `Color.Unspecified` — "the component picks its own colour". */
        val COLOR_UNSPECIFIED_EXPRESSIONS =
            setOf(
                "androidx.compose.ui.graphics.Color.Unspecified",
                "Color.Unspecified",
            )

        /** `TextStyle.Default` — "the component picks its own text style". */
        val TYPOGRAPHY_UNSPECIFIED_EXPRESSIONS =
            setOf(
                "androidx.compose.ui.text.TextStyle.Default",
                "TextStyle.Default",
            )

        /** Empty: Compose has no unspecified `ImageVector`. */
        val ICON_UNSPECIFIED_EXPRESSIONS = emptySet<String>()
    }
}
