package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSValueParameter
import dev.fediim.anysdui.annotations.SduiSemanticRole
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Ontology, containment, and scope scanning for @SduiComponent functions and parameters.

private const val SDUIS_PKG = "dev.fediim.anysdui.annotations"
private val CHILD_REFS =
    setOf("common_types.json#/\$defs/Child", "common_types.json#/\$defs/ChildList")
private val ACTION_REFS = setOf("common_types.json#/\$defs/Action")

internal data class OntologyAnnotationData(
    val explicitRole: SduiSemanticRole?,
    val explicitTraits: Set<String>,
    val allowedParents: List<String>?,
    val allowedChildren: List<String>?,
)

/**
 * Checks whether [name] is a UAX #31 identifier (starting with `_` or Unicode identifier start,
 * followed by identifier parts) without leading `@`.
 */
internal fun isUax31Identifier(name: String): Boolean {
    if (name.isEmpty() || name.startsWith("@")) return false
    var index = 0
    while (index < name.length) {
        val codePoint = name.codePointAt(index)
        if (Character.isSurrogate(name[index]) && Character.charCount(codePoint) == 1) return false
        val allowed =
            if (index == 0) codePoint == '_'.code || Character.isUnicodeIdentifierStart(codePoint)
            else Character.isUnicodeIdentifierPart(codePoint)
        if (!allowed) return false
        index += Character.charCount(codePoint)
    }
    return true
}

/** Extracts the receiver simple name for an extension composable lambda type, or null. */
internal fun receiverScopeName(type: KSType): String? {
    val isExtension = type.annotations.any { it.shortName.asString() == "ExtensionFunctionType" }
    val receiverType = if (isExtension) type.arguments.firstOrNull()?.type?.resolve() else null
    return receiverType?.declaration?.simpleName?.asString()
}

/**
 * Applies `@SduiScope` and `@SduiRequiresScope` to [schema]. Logs a KSP error and returns null on
 * blank scope arguments.
 */
internal fun applyScopeAnnotations(
    schema: JsonObject,
    param: KSValueParameter,
    componentName: String,
    environment: SymbolProcessorEnvironment,
): JsonObject? {
    val paramName = param.name?.asString().orEmpty()
    val scopeAnn =
        param.annotations.firstOrNull {
            it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "$SDUIS_PKG.SduiScope"
        }
    val requiresScopeAnn =
        param.annotations.firstOrNull {
            it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "$SDUIS_PKG.SduiRequiresScope"
        }
    if (scopeAnn == null && requiresScopeAnn == null) return schema

    val updated = LinkedHashMap<String, JsonElement>(schema)
    if (scopeAnn != null) {
        val scope =
            (scopeAnn.arguments.firstOrNull { it.name?.asString() == "scope" }?.value as? String)
                ?.trim()
                .orEmpty()
        if (scope.isEmpty()) {
            environment.logger.error(
                "$componentName: @SduiScope on parameter '$paramName' must not be blank",
                param,
            )
            return null
        }
        updated["x-scope"] = JsonPrimitive(scope)
    }
    if (requiresScopeAnn != null) {
        val rawScopes =
            requiresScopeAnn.arguments.firstOrNull { it.name?.asString() == "scopes" }?.value
        val scopes =
            extractStringListArg(rawScopes)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
        if (scopes.isEmpty()) {
            environment.logger.error(
                "$componentName: @SduiRequiresScope on parameter '$paramName' must list at least one non-blank scope",
                param,
            )
            return null
        }
        updated["x-requiresScope"] = JsonArray(scopes.map(::JsonPrimitive))
    }
    return JsonObject(updated)
}

/**
 * Scans and validates `@SduiRole`, `@SduiAllowedParents`, and `@SduiAllowedChildren` on [function].
 * Logs KSP errors and returns null if any containment constraint is empty or invalid.
 */
internal fun scanOntologyAnnotations(
    function: KSFunctionDeclaration,
    componentName: String,
    environment: SymbolProcessorEnvironment,
): OntologyAnnotationData? {
    val roleAnn =
        function.annotations.firstOrNull {
            it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "$SDUIS_PKG.SduiRole"
        }
    val explicitRole = roleAnn?.let { ann ->
        val rawRole = ann.arguments.firstOrNull { it.name?.asString() == "role" }?.value
        val enumName =
            when (rawRole) {
                is KSType -> rawRole.declaration.simpleName.asString()
                is KSClassDeclaration -> rawRole.simpleName.asString()
                else -> rawRole?.toString()?.substringAfterLast('.')
            }
        SduiSemanticRole.entries.firstOrNull { it.name == enumName }
    }
    val explicitTraits =
        roleAnn
            ?.arguments
            ?.firstOrNull { it.name?.asString() == "traits" }
            ?.value
            ?.let(::extractStringListArg)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            .orEmpty()

    var hasError = false
    val allowedParents =
        scanContainmentList(
            function = function,
            componentName = componentName,
            annotationName = "SduiAllowedParents",
            argName = "parents",
            environment = environment,
        ) {
            hasError = true
        }
    val allowedChildren =
        scanContainmentList(
            function = function,
            componentName = componentName,
            annotationName = "SduiAllowedChildren",
            argName = "children",
            environment = environment,
        ) {
            hasError = true
        }
    if (hasError) return null

    return OntologyAnnotationData(
        explicitRole = explicitRole,
        explicitTraits = explicitTraits,
        allowedParents = allowedParents,
        allowedChildren = allowedChildren,
    )
}

private fun scanContainmentList(
    function: KSFunctionDeclaration,
    componentName: String,
    annotationName: String,
    argName: String,
    environment: SymbolProcessorEnvironment,
    onError: () -> Unit,
): List<String>? {
    val ann =
        function.annotations.firstOrNull {
            it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                "$SDUIS_PKG.$annotationName"
        } ?: return null
    val raw = ann.arguments.firstOrNull { it.name?.asString() == argName }?.value
    val entries = extractStringListArg(raw)
    if (entries.isEmpty()) {
        environment.logger.error(
            "$componentName: @$annotationName must specify at least one identifier",
            function,
        )
        onError()
        return null
    }
    val invalid = entries.filterNot(::isUax31Identifier)
    if (invalid.isNotEmpty()) {
        environment.logger.error(
            "$componentName: @$annotationName contains invalid UAX #31 identifier(s): ${invalid.joinToString()}",
            function,
        )
        onError()
        return null
    }
    return entries.distinct()
}

private fun extractStringListArg(value: Any?): List<String> =
    when (value) {
        is List<*> -> value.mapNotNull { it as? String }
        is Array<*> -> value.mapNotNull { it as? String }
        is String -> listOf(value)
        else -> emptyList()
    }

/** Derives [ResolvedOntology] from [annotations], [function] parameters, and [parameters]. */
internal fun deriveOntology(
    function: KSFunctionDeclaration,
    parameters: List<ResolvedParameter>,
    twoWay: TwoWayKind?,
    checkable: Boolean,
    annotations: OntologyAnnotationData,
): ResolvedOntology {
    val hasChildSlot = parameters.any { schemaReferencesRef(it.schema, CHILD_REFS) }
    val hasActionParam =
        function.parameters.any { param ->
            param.annotations.any {
                it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "$SDUIS_PKG.SduiUserGesture"
            }
        } || parameters.any { schemaReferencesRef(it.schema, ACTION_REFS) }
    val hasTwoWay =
        twoWay != null || parameters.any { it.schema["x-twoWay"] == JsonPrimitive(true) }

    val role =
        annotations.explicitRole?.wireName
            ?: when {
                hasTwoWay && !hasChildSlot -> SduiSemanticRole.INPUT.wireName
                hasActionParam && !hasTwoWay -> SduiSemanticRole.ACTION.wireName
                hasChildSlot -> SduiSemanticRole.CONTAINER.wireName
                else -> SduiSemanticRole.DISPLAY.wireName
            }

    val valueType = deriveValueType(function, parameters, twoWay)
    val hasTwoWayTrait = hasTwoWay || "two_way" in annotations.explicitTraits
    val hasHorizontalScope = parameters.any {
        (it.schema["x-scope"] as? JsonPrimitive)?.content == "RowScope"
    }
    val hasVerticalScope = parameters.any {
        (it.schema["x-scope"] as? JsonPrimitive)?.content == "ColumnScope"
    }
    val hasExplicitInputTrait = annotations.explicitTraits.any { it.endsWith("_input") }
    val hasChoiceOptionsSchema = parameters.any { isChoiceOptionsSchema(it.schema) }
    val traits = buildSet {
        if (hasChildSlot) add("has_children")
        if (hasHorizontalScope) add("horizontal_container")
        if (hasVerticalScope) add("vertical_container")
        if (hasTwoWayTrait) add("two_way")
        if (role == "input" || role == "action" || hasTwoWayTrait || hasActionParam) {
            add("interactive")
        }
        if (checkable) add("checkable")
        if (!annotations.allowedParents.isNullOrEmpty()) add("requires_parent")
        if (!annotations.allowedChildren.isNullOrEmpty()) add("bounded_children")
        if (role == "input" && !hasExplicitInputTrait) {
            when {
                hasChoiceOptionsSchema ||
                    valueType == "stringList" ||
                    (!annotations.allowedChildren.isNullOrEmpty() && valueType != null) ->
                    add("choice_input")
                valueType == "boolean" && !hasChildSlot -> add("toggle_input")
                valueType == "number" -> add("slider_input")
                valueType == "string" && !hasChildSlot -> add("text_input")
            }
        }
        addAll(annotations.explicitTraits)
    }
        .sorted()

    val paramOrder = parameters.map { it.name }.filter { it != "modifier" }
    return ResolvedOntology(
        role = role,
        traits = traits,
        valueType = valueType,
        paramOrder = paramOrder,
    )
}

private fun isChoiceOptionsSchema(schema: JsonObject): Boolean {
    val type = (schema["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return false
    if (type != "array") return false
    val items = schema["items"] as? JsonObject ?: return false
    val itemProps = items["properties"] as? JsonObject ?: return false
    return itemProps.size >= 2 && "value" in itemProps && "label" in itemProps
}

private fun deriveValueType(
    function: KSFunctionDeclaration,
    parameters: List<ResolvedParameter>,
    twoWay: TwoWayKind?,
): String? {
    val resolvedValue = parameters.firstOrNull { it.name == "value" }?.schema
    if (resolvedValue != null) {
        valueTypeFromSchema(resolvedValue)?.let {
            return it
        }
    }
    val valueParam = function.parameters.firstOrNull { it.name?.asString() == "value" }
    if (valueParam != null) {
        val type = valueParam.type.resolve()
        val qn = type.declaration.qualifiedName?.asString()
        when (qn) {
            "kotlin.String" -> return "string"
            "kotlin.Boolean" -> return "boolean"
            "kotlin.Int",
            "kotlin.Long",
            "kotlin.Float",
            "kotlin.Double" -> return "number"
            "kotlin.collections.List" -> {
                val argQn =
                    type.arguments
                        .singleOrNull()
                        ?.type
                        ?.resolve()
                        ?.declaration
                        ?.qualifiedName
                        ?.asString()
                if (argQn == "kotlin.String") return "stringList"
            }
        }
    }
    return when (twoWay) {
        TwoWayKind.TEXT -> "string"
        TwoWayKind.BOOL -> "boolean"
        TwoWayKind.FLOAT,
        TwoWayKind.DOUBLE -> "number"
        TwoWayKind.STRING_LIST -> "stringList"
        null -> null
    }
}

private fun valueTypeFromSchema(schema: JsonObject): String? {
    val ref = (schema["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    when {
        ref?.endsWith("/DynamicString") == true -> return "string"
        ref?.endsWith("/DynamicBoolean") == true -> return "boolean"
        ref?.endsWith("/DynamicNumber") == true -> return "number"
        ref?.endsWith("/DynamicStringList") == true -> return "stringList"
    }
    val type = (schema["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    when (type) {
        "string" -> return "string"
        "boolean" -> return "boolean"
        "number",
        "integer" -> return "number"
        "array" -> {
            val items = schema["items"] as? JsonObject
            val itemType = (items?.get("type") as? JsonPrimitive)?.content
            val itemRef = (items?.get("\$ref") as? JsonPrimitive)?.content
            if (itemType == "string" || itemRef?.endsWith("/DynamicString") == true) {
                return "stringList"
            }
        }
    }
    val allOf = schema["allOf"] as? JsonArray
    if (allOf != null) {
        for (branch in allOf) {
            val obj = branch as? JsonObject ?: continue
            valueTypeFromSchema(obj)?.let {
                return it
            }
        }
    }
    return null
}

private fun schemaReferencesRef(element: JsonElement, targets: Set<String>): Boolean =
    when (element) {
        is JsonObject -> {
            val ref = (element["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            (ref != null && ref in targets) ||
                element.values.any { schemaReferencesRef(it, targets) }
        }
        is JsonArray -> element.any { schemaReferencesRef(it, targets) }
        else -> false
    }
