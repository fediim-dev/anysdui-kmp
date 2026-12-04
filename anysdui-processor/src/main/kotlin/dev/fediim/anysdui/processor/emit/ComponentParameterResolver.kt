package dev.fediim.anysdui.processor.emit

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSValueParameter
import dev.fediim.anysdui.processor.scan.TwoWayKind

// Renderer-side parameter resolution: how each component parameter is decoded and passed
// in the generated renderer, and how theme accessors are named in generated mappers.

/**
 * Determines whether a component parameter resolves a design system theme token.
 *
 * [Invariant] Returns true for Color, ImageVector, typography theme tokens, or parameters annotated
 * with @SduiRes.
 */
internal fun KSValueParameter.resolvesThemeToken(hasTypographyTheme: Boolean = false): Boolean {
    val type = this.type.resolve()
    val typeDecl = type.declaration
    val typeName = typeDecl.qualifiedName?.asString() ?: typeDecl.simpleName.asString()
    val sduiRes =
        this.annotations.firstOrNull { annotation ->
            annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "dev.fediim.anysdui.annotations.SduiRes"
        }
    val sduiResTypeArg =
        sduiRes
            ?.arguments
            ?.firstOrNull { it.name?.asString() == "value" || it.name?.asString() == "type" }
            ?.value
            ?.toString()

    val sduiDefault =
        this.annotations.firstOrNull { annotation ->
            annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "dev.fediim.anysdui.annotations.SduiDefault"
        }
    val defaultValueString =
        (sduiDefault?.arguments?.firstOrNull { it.name?.asString() == "expression" }?.value
            ?: sduiDefault?.arguments?.firstOrNull { it.name?.asString() == "value" }?.value)
            as? String

    val isColor =
        typeName == "androidx.compose.ui.graphics.Color" ||
            sduiResTypeArg?.contains("COLOR") == true
    val isTypography =
        (typeName == "androidx.compose.ui.text.TextStyle" &&
            hasTypographyTheme &&
            (sduiResTypeArg?.contains("TYPOGRAPHY") == true ||
                defaultValueString?.contains("typography") == true)) ||
            sduiResTypeArg?.contains("TYPOGRAPHY") == true
    val isIcon =
        typeName == "androidx.compose.ui.graphics.vector.ImageVector" ||
            sduiResTypeArg?.contains("ICON") == true
    return isColor || isTypography || isIcon
}

internal fun resolveAccessorPrefix(
    resolver: Resolver,
    classDecl: KSClassDeclaration,
    resTypeName: String,
): String {
    val packageName = classDecl.packageName.asString()
    val className = classDecl.simpleName.asString()
    val classQualifiedName = classDecl.qualifiedName?.asString()

    if (classDecl.classKind == ClassKind.OBJECT) {
        return classDecl.qualifiedName?.asString() ?: className
    }

    val dsThemeDecl =
        resolver.getClassDeclarationByName(resolver.getKSNameFromString("$packageName.DsTheme"))
    if (dsThemeDecl != null) {
        val matchingProp =
            dsThemeDecl.declarations.filterIsInstance<KSPropertyDeclaration>().firstOrNull { prop ->
                prop.type.resolve().declaration.qualifiedName?.asString() == classQualifiedName
            }
        if (matchingProp != null) {
            return "${dsThemeDecl.qualifiedName?.asString()}.${matchingProp.simpleName.asString()}"
        }
    }

    return when {
        resTypeName.contains("COLOR") -> "$packageName.DsTheme.colors"
        resTypeName.contains("TYPOGRAPHY") -> "$packageName.DsTheme.typography"
        else -> classDecl.qualifiedName?.asString() ?: className
    }
}

/**
 * Represents resolved parameter metadata for code generation in the catalog renderer.
 *
 * [Invariant] Decodable parameters are parsed in a non-composable decode step returning Result,
 * while ComposableOnly parameters (modifiers, composable slots, actions) are passed directly inside
 * the Composable function body.
 */
internal sealed interface ResolvedParamInfo {
    val paramName: String
    val callExpr: String

    data class Decodable(
        override val paramName: String,
        val decodedTypeName: String,
        val decodeExpr: String,
        override val callExpr: String = "decoded.$paramName",
    ) : ResolvedParamInfo

    data class ComposableOnly(
        override val paramName: String,
        override val callExpr: String,
    ) : ResolvedParamInfo
}

/** Whether [param] is a composable slot (rendered through `RenderChildren`). */
private fun isComposableSlot(param: KSValueParameter, typeDeclaration: KSDeclaration): Boolean =
    param.annotations.any { it.shortName.asString() == "Composable" } ||
        (typeDeclaration as? KSClassDeclaration)?.annotations?.any {
            it.shortName.asString() == "Composable"
        } == true ||
        param.type.toString().contains("@Composable") // robust check

/**
 * The names of [params] that carry `@SduiReadyWhenResolved`, in declaration order.
 *
 * [SideEffects] Logs a build error for an annotated parameter that is not a bound value: a
 * `Modifier`, a composable slot, an action callback, a two-way `value`/`onValueChange`, or a raw
 * JSON parameter.
 */
internal fun readyWhenResolvedParams(
    environment: SymbolProcessorEnvironment,
    componentName: String,
    params: List<KSValueParameter>,
    twoWay: TwoWayKind?,
): List<String> =
    params
        .filter { param ->
            param.annotations.any {
                it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiReadyWhenResolved"
            }
        }
        .mapNotNull { param ->
            val paramName = param.name?.asString() ?: ""
            val typeDeclaration = param.type.resolve().declaration
            val typeName =
                typeDeclaration.qualifiedName?.asString() ?: typeDeclaration.simpleName.asString()
            val notBound =
                (twoWay != null && (paramName == "value" || paramName == "onValueChange")) ||
                    typeName == "androidx.compose.ui.Modifier" ||
                    isComposableSlot(param, typeDeclaration) ||
                    typeName.startsWith("kotlin.Function") ||
                    typeName.startsWith("kotlinx.serialization.json.Json")
            if (notBound) {
                environment.logger.error(
                    "Parameter '$paramName' in component '$componentName' cannot carry @SduiReadyWhenResolved: it is not a bound value (a Modifier, a composable slot, an action, a two-way value or a raw JSON parameter).",
                    param,
                )
                null
            } else {
                paramName
            }
        }

/**
 * Resolves parameter decoding and invocation expressions for a component parameter.
 *
 * [Invariant] Returns Decodable for primitives, enums, JSON elements, and theme tokens, or
 * ComposableOnly for two-way bindings, modifiers, composable slots, and actions. [Invariant] With
 * [twoWay], `value` and `onValueChange` go through `bindingForValue`: a missing or non-numeric
 * number reads 0, as does a number a `Float` cannot hold, and a `Float` is stored as the `Double`
 * it widens to (`TwoWayCodec.Number` holds `Double?`). [Invariant] A non-null `Color`, a `Dp` with
 * a non-null fallback and a `Float` the catalog lists in `anysdui.animatedFloats` are read through
 * `scope.animatedColor`, `animatedDp` or `animatedFloat`, or `resolved*` for a component that
 * animates itself ([motion]), with today's expression as the default; every other parameter is read
 * as before (RFC-0006 MD-4).
 */
internal fun resolveComponentParameter(
    environment: SymbolProcessorEnvironment,
    componentName: String,
    param: KSValueParameter,
    twoWay: TwoWayKind?,
    hasTypographyTheme: Boolean = false,
    motion: MotionEmission = MotionEmission(emptyList(), emptyList()),
): ResolvedParamInfo {
    val paramName = param.name?.asString() ?: ""
    val type = param.type.resolve()
    val typeDeclaration = type.declaration
    val typeName =
        typeDeclaration.qualifiedName?.asString() ?: typeDeclaration.simpleName.asString()

    // 1. Two-way bindings
    if (twoWay != null && paramName == "value") {
        val valueExpr =
            when (twoWay) {
                // Float.fromBits(toRawBits()): on Kotlin/JS toFloat() does not narrow, so 1e39
                // would stay finite there (#1067).
                TwoWayKind.FLOAT ->
                    "bindingForValue.value?.toFloat()?.takeIf { Float.fromBits(it.toRawBits()).isFinite() } ?: 0f"
                TwoWayKind.DOUBLE -> "bindingForValue.value ?: 0.0"
                else -> "bindingForValue.value"
            }
        return ResolvedParamInfo.ComposableOnly(paramName, valueExpr)
    }
    if (twoWay != null && paramName == "onValueChange") {
        val argument = if (twoWay == TwoWayKind.FLOAT) "it.toDouble()" else "it"
        return ResolvedParamInfo.ComposableOnly(
            paramName,
            "{ bindingForValue.update?.invoke($argument) }",
        )
    }

    // 2. Extract @SduiDefault
    val sduiDefault =
        param.annotations.firstOrNull { annotation ->
            annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "dev.fediim.anysdui.annotations.SduiDefault"
        }
    val defaultValueString =
        (sduiDefault?.arguments?.firstOrNull { it.name?.asString() == "expression" }?.value
            ?: sduiDefault?.arguments?.firstOrNull { it.name?.asString() == "value" }?.value)
            as? String

    // Check PoC policy: if parameter has a Kotlin default value (is optional), but has no
    // @SduiDefault annotation -> raise error!
    if (
        param.hasDefault && defaultValueString == null && typeName != "androidx.compose.ui.Modifier"
    ) {
        environment.logger.error(
            "Parameter '$paramName' in component '$componentName' has a Kotlin default value but is missing the @SduiDefault annotation. Please annotate it with @SduiDefault(\"...\") specifying the default fallback expression.",
            param,
        )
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

    // 3. Modifier parameter
    // Decoded in the runCatching step rather than applied composably, so a malformed ops array
    // routes to RenderErrorComponent like any other bad argument instead of throwing in
    // composition. See issue #200.
    if (typeName == "androidx.compose.ui.Modifier") {
        return ResolvedParamInfo.Decodable(
            paramName = paramName,
            decodedTypeName = "List<ModifierOp>",
            decodeExpr = "decodeModifierOps(node, \"$paramName\").getOrThrow()",
            callExpr = "scope.modifier(node, decoded.$paramName)",
        )
    }

    // 4. Children slot parameter
    val isComposableType = isComposableSlot(param, typeDeclaration)
    if (isComposableType) {
        // Slots render through the enclosing wrapper scope (WithTheme, WithActionInterceptor),
        // else `scope` (#1325).
        return ResolvedParamInfo.ComposableOnly(
            paramName,
            "{ scope.RenderSlot(node, \"$paramName\") }",
        )
    }

    // 5. Action parameter
    val isFunctionType =
        typeDeclaration.qualifiedName?.asString()?.startsWith("kotlin.Function") == true
    if (isFunctionType) {
        // Fail-closed: only a callback the component author declared a user gesture is a user
        // activation (#520).
        val userGesture =
            param.annotations.any { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiUserGesture"
            }
        val activation = if (userGesture) ", userActivated = true" else ""
        return ResolvedParamInfo.ComposableOnly(
            paramName,
            "scope.action(node, \"$paramName\"$activation)",
        )
    }

    // 6. ResourceRef (Color, TextStyle, ImageVector)
    val isColor =
        typeName == "androidx.compose.ui.graphics.Color" ||
            sduiResTypeArg?.contains("COLOR") == true
    val isTypography =
        (typeName == "androidx.compose.ui.text.TextStyle" &&
            hasTypographyTheme &&
            (sduiResTypeArg?.contains("TYPOGRAPHY") == true ||
                defaultValueString?.contains("typography") == true)) ||
            sduiResTypeArg?.contains("TYPOGRAPHY") == true
    val isIcon =
        typeName == "androidx.compose.ui.graphics.vector.ImageVector" ||
            sduiResTypeArg?.contains("ICON") == true

    // A non-null Color goes through the accessor, with today's expression as its default; a
    // nullable one keeps today's path, as the accessor takes no null default.
    val accessorPrefix = motion.prefix(componentName, paramName)
    val wrapColor = typeName == COLOR_TYPE && !type.isMarkedNullable && defaultValueString != "null"

    fun colorCall(today: String): String =
        if (wrapColor) "scope.${accessorPrefix}Color(node, \"$paramName\", $today)" else today

    if (isColor) {
        return if (defaultValueString == null) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "kotlin.String",
                decodeExpr =
                    "scope.resourceToken(node, \"$paramName\")?.also { if (it.startsWith(\"#\")) parseHexColor(it) } ?: throw SduiDecodeException(\"DsColor\", \"$paramName is required for $componentName\")",
                callExpr = colorCall("resolveDsColor(decoded.$paramName)"),
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "kotlin.String?",
                decodeExpr =
                    "scope.resourceToken(node, \"$paramName\")?.also { if (it.startsWith(\"#\")) parseHexColor(it) }",
                callExpr =
                    colorCall(
                        "decoded.$paramName?.let { resolveDsColor(it) } ?: $defaultValueString"
                    ),
            )
        }
    }
    if (isTypography) {
        return if (defaultValueString == null) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "kotlin.String",
                decodeExpr =
                    "scope.resourceToken(node, \"$paramName\") ?: throw SduiDecodeException(\"DsTypography\", \"$paramName is required for $componentName\")",
                callExpr = "resolveDsTypography(decoded.$paramName)",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "kotlin.String?",
                decodeExpr = "scope.resourceToken(node, \"$paramName\")",
                callExpr =
                    "decoded.$paramName?.let { resolveDsTypography(it) } ?: $defaultValueString",
            )
        }
    }
    if (isIcon) {
        return if (defaultValueString == null) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "kotlin.String",
                decodeExpr =
                    "scope.resourceToken(node, \"$paramName\") ?: throw SduiDecodeException(\"DsIcon\", \"$paramName is required for $componentName\")",
                callExpr = "resolveDsIcon(decoded.$paramName)",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "kotlin.String?",
                decodeExpr = "scope.resourceToken(node, \"$paramName\")",
                callExpr = "decoded.$paramName?.let { resolveDsIcon(it) } ?: $defaultValueString",
            )
        }
    }

    if (typeName == "androidx.compose.ui.unit.Dp") {
        val fallbackExpr = defaultValueString ?: "null"

        fun dpCall(today: String, animates: Boolean = true): String =
            if (animates) "scope.${accessorPrefix}Dp(node, \"$paramName\", $today)" else today

        return if (defaultValueString == null && !type.isMarkedNullable) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.DimenSpec",
                decodeExpr =
                    "decodeDimenSpec(node, \"$paramName\") ?: throw SduiDecodeException(\"Dp\", \"$paramName is required for $componentName\")",
                callExpr = dpCall("scope.dp(decoded.$paramName)"),
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.DimenSpec?",
                decodeExpr = "decodeDimenSpec(node, \"$paramName\")",
                callExpr =
                    dpCall(
                        "decoded.$paramName?.let { scope.dp(it) } ?: $fallbackExpr",
                        animates = fallbackExpr != "null",
                    ),
            )
        }
    }
    if (typeName == "androidx.compose.ui.graphics.Shape") {
        val fallbackExpr = defaultValueString ?: "null"
        return if (defaultValueString == null && !type.isMarkedNullable) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.ShapeSpec",
                decodeExpr =
                    "decodeShapeSpec(node, \"$paramName\") ?: throw SduiDecodeException(\"Shape\", \"$paramName is required for $componentName\")",
                callExpr = "scope.shape(decoded.$paramName)",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.ShapeSpec?",
                decodeExpr = "decodeShapeSpec(node, \"$paramName\")",
                callExpr = "decoded.$paramName?.let { scope.shape(it) } ?: $fallbackExpr",
            )
        }
    }
    if (typeName == "androidx.compose.foundation.BorderStroke") {
        val fallbackExpr = defaultValueString ?: "null"
        return if (defaultValueString == null && !type.isMarkedNullable) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.BorderSpec",
                decodeExpr =
                    "decodeBorderSpec(node, \"$paramName\") ?: throw SduiDecodeException(\"BorderStroke\", \"$paramName is required for $componentName\")",
                callExpr = "scope.border(decoded.$paramName)",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.BorderSpec?",
                decodeExpr = "decodeBorderSpec(node, \"$paramName\")",
                callExpr = "decoded.$paramName?.let { scope.border(it) } ?: $fallbackExpr",
            )
        }
    }
    if (typeName == "androidx.compose.ui.graphics.Brush") {
        val fallbackExpr = defaultValueString ?: "null"
        return if (defaultValueString == null && !type.isMarkedNullable) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.BrushSpec",
                decodeExpr =
                    "decodeBrushSpec(node, \"$paramName\") ?: throw SduiDecodeException(\"Brush\", \"$paramName is required for $componentName\")",
                callExpr = "scope.brush(decoded.$paramName)",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.BrushSpec?",
                decodeExpr = "decodeBrushSpec(node, \"$paramName\")",
                callExpr = "decoded.$paramName?.let { scope.brush(it) } ?: $fallbackExpr",
            )
        }
    }
    if (typeName == "androidx.compose.ui.text.font.FontWeight") {
        val fallbackExpr = defaultValueString ?: "null"
        return if (defaultValueString == null && !type.isMarkedNullable) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "androidx.compose.ui.text.font.FontWeight",
                decodeExpr =
                    "decodeFontWeight(node, \"$paramName\") ?: throw SduiDecodeException(\"FontWeight\", \"$paramName is required for $componentName\")",
                callExpr = "decoded.$paramName",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "androidx.compose.ui.text.font.FontWeight?",
                decodeExpr = "decodeFontWeight(node, \"$paramName\")",
                callExpr = "decoded.$paramName ?: $fallbackExpr",
            )
        }
    }
    if (typeName == "androidx.compose.ui.text.TextStyle" && !isTypography) {
        val fallbackExpr = defaultValueString ?: "null"
        return if (defaultValueString == null && !type.isMarkedNullable) {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.TextStyleSpec",
                decodeExpr =
                    "decodeTextStyleSpec(node, \"$paramName\") ?: throw SduiDecodeException(\"TextStyle\", \"$paramName is required for $componentName\")",
                callExpr = "scope.textStyle(decoded.$paramName)",
            )
        } else {
            ResolvedParamInfo.Decodable(
                paramName = paramName,
                decodedTypeName = "dev.fediim.anysdui.validation.TextStyleSpec?",
                decodeExpr = "decodeTextStyleSpec(node, \"$paramName\")",
                callExpr = "decoded.$paramName?.let { scope.textStyle(it) } ?: $fallbackExpr",
            )
        }
    }

    // 7. Enums
    val isEnum =
        typeDeclaration is KSClassDeclaration && typeDeclaration.classKind == ClassKind.ENUM_CLASS
    if (isEnum) {
        val enumQualified =
            typeDeclaration.qualifiedName?.asString() ?: typeDeclaration.simpleName.asString()
        val isNullable = type.isMarkedNullable || defaultValueString == "null"
        val decodedTypeName = "$enumQualified${if (isNullable) "?" else ""}"
        val fallback =
            defaultValueString
                ?: "throw SduiDecodeException(\"$typeName\", \"$paramName is required for $componentName\")"
        val decodeExpr =
            "scope.string(node, \"$paramName\")?.to${typeDeclaration.simpleName.asString()}() ?: $fallback"
        return ResolvedParamInfo.Decodable(
            paramName = paramName,
            decodedTypeName = decodedTypeName,
            decodeExpr = decodeExpr,
        )
    }

    // 8. Primitives
    val isNullable = type.isMarkedNullable || defaultValueString == "null"
    val nullSuffix = if (isNullable) "?" else ""

    val (decodedTypeName, decodeExpr) =
        when (typeName) {
            "kotlin.String" -> {
                val fallback =
                    when {
                        defaultValueString == null ->
                            "throw SduiDecodeException(\"String\", \"$paramName is required for $componentName\")"
                        defaultValueString == "null" -> "null"
                        defaultValueString.startsWith("\"") && defaultValueString.endsWith("\"") ->
                            defaultValueString
                        else -> "\"$defaultValueString\""
                    }
                "kotlin.String$nullSuffix" to "scope.string(node, \"$paramName\") ?: $fallback"
            }
            "kotlin.Boolean" -> {
                val fallback =
                    defaultValueString
                        ?: "throw SduiDecodeException(\"Boolean\", \"$paramName is required for $componentName\")"
                "kotlin.Boolean$nullSuffix" to "scope.boolean(node, \"$paramName\") ?: $fallback"
            }
            "kotlin.Int" -> {
                val fallback =
                    defaultValueString
                        ?: "throw SduiDecodeException(\"Int\", \"$paramName is required for $componentName\")"
                "kotlin.Int$nullSuffix" to
                    "scope.number(node, \"$paramName\")?.toInt() ?: $fallback"
            }
            "kotlin.Long" -> {
                val fallback =
                    defaultValueString
                        ?: "throw SduiDecodeException(\"Long\", \"$paramName is required for $componentName\")"
                "kotlin.Long$nullSuffix" to
                    "scope.number(node, \"$paramName\")?.toLong() ?: $fallback"
            }
            "kotlin.Float" -> {
                val fallback =
                    defaultValueString
                        ?: "throw SduiDecodeException(\"Float\", \"$paramName is required for $componentName\")"
                "kotlin.Float$nullSuffix" to
                    "scope.number(node, \"$paramName\")?.toFloat() ?: $fallback"
            }
            "kotlin.Double" -> {
                val fallback =
                    defaultValueString
                        ?: "throw SduiDecodeException(\"Double\", \"$paramName is required for $componentName\")"
                "kotlin.Double$nullSuffix" to "scope.number(node, \"$paramName\") ?: $fallback"
            }
            "kotlinx.serialization.json.JsonArray" -> {
                val fallback =
                    defaultValueString ?: "kotlinx.serialization.json.JsonArray(emptyList())"
                "kotlinx.serialization.json.JsonArray$nullSuffix" to
                    "((node[\"$paramName\"] as? kotlinx.serialization.json.JsonArray) ?: $fallback)"
            }
            "kotlinx.serialization.json.JsonObject" -> {
                val fallback =
                    defaultValueString ?: "kotlinx.serialization.json.JsonObject(emptyMap())"
                "kotlinx.serialization.json.JsonObject$nullSuffix" to
                    "((node[\"$paramName\"] as? kotlinx.serialization.json.JsonObject) ?: $fallback)"
            }
            "kotlinx.serialization.json.JsonElement" -> {
                val fallback = defaultValueString ?: "null"
                "kotlinx.serialization.json.JsonElement?" to "(node[\"$paramName\"] ?: $fallback)"
            }
            else -> {
                "kotlin.Any?" to
                    "throw SduiDecodeException(\"Unsupported\", \"$paramName has unsupported type $typeName\")"
            }
        }

    // A Float the catalog lists as a style parameter is read through the accessor, with the decoded
    // value (today's expression) as its default; the decode step is unchanged.
    val listedFloat =
        typeName == FLOAT_TYPE && !isNullable && motion.listsFloat(componentName, paramName)
    return ResolvedParamInfo.Decodable(
        paramName = paramName,
        decodedTypeName = decodedTypeName,
        decodeExpr = decodeExpr,
        callExpr =
            if (listedFloat)
                "scope.${accessorPrefix}Float(node, \"$paramName\", decoded.$paramName)"
            else "decoded.$paramName",
    )
}
