package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.isPublic
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.Modifier
import dev.fediim.anysdui.annotations.SduiComponent

// Scan step 2: component validation, parameter schemas and duplicate-name checks.

internal data class ComponentScanResult(
    val validComponents: List<ResolvedComponent>,
    val exportedCount: Int,
    val skippedCount: Int,
)

/**
 * Validates each `@SduiComponent` function and maps its parameters to catalog schemas, then reports
 * duplicate component names.
 *
 * [Invariant] A component with any unsupported parameter is skipped whole and counted in
 * `skippedCount`. [Invariant] Errors go to the KSP logger; this function never throws for invalid
 * components. [Invariant] A `@Deprecated` component carries its non-blank message as
 * `deprecatedReason`; a blank message is a compile error. [Invariant] `@SduiExample` and
 * `@SduiUsage` are carried as written; a blank argument is a compile error. [Invariant]
 * `@SduiPreferred` on the function is carried as `preferred` and never changes which components are
 * valid. [Invariant] `value` with `onValueChange` is a two-way pair for a `String`, `Boolean`,
 * `Float`, `Double` or `List<String>` value ([twoWayKind]); `onValueChange` is then left out of the
 * schema and `value` carries `x-twoWay`. A one-argument `onValueChange` beside any other `value`
 * type, or with no `value`, is a compile error naming the component ([unsupportedTwoWayPairError]).
 */
internal fun scanComponents(
    functions: List<KSFunctionDeclaration>,
    environment: SymbolProcessorEnvironment,
    typesFileName: String,
    typographyTokens: List<String>,
    parameterSchemaMapper: ParameterSchemaMapper,
): ComponentScanResult {
    // 2. Validate and build component schemas
    val validComponents = mutableListOf<ResolvedComponent>()
    var skippedCount = 0
    var exportedCount = 0

    functions.forEach { function ->
        val hasComposable =
            function.annotations.any { annotation ->
                annotation.shortName.asString() == "Composable"
            }
        if (!hasComposable) {
            environment.logger.error(
                "Function must be annotated with @Composable to be an SDUI component",
                function,
            )
            return@forEach
        }

        if (!function.isPublic()) {
            environment.logger.error("SDUI component function must be public", function)
            return@forEach
        }

        if (function.modifiers.contains(Modifier.SUSPEND)) {
            environment.logger.error("SDUI component function cannot be suspend", function)
            return@forEach
        }

        // Resolve name
        val sduiAnnotation =
            function.annotations.first { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    SduiComponent::class.qualifiedName
            }
        val nameArg =
            sduiAnnotation.arguments.firstOrNull { it.name?.asString() == "name" }?.value as? String
        val resolvedName = if (!nameArg.isNullOrEmpty()) nameArg else function.simpleName.asString()

        // Validate component name against UAX #31 identifier rule
        val identifierRegex = "^[a-zA-Z_][a-zA-Z0-9_]*$".toRegex()
        if (!identifierRegex.matches(resolvedName)) {
            environment.logger.error(
                "Invalid SDUI component name '$resolvedName': component names must conform to UAX #31 identifier rules (^[a-zA-Z_][a-zA-Z0-9_]*$)",
                function,
            )
            return@forEach
        }

        // Two-way binding pre-detection
        val twoWay = twoWayKind(function)
        unsupportedTwoWayPairError(function, resolvedName)?.let { message ->
            environment.logger.error(message, function)
            return@forEach
        }

        val parsedKDoc = KDocParser.parse(function.docString)

        val deprecatedAnnotation =
            function.annotations.firstOrNull { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "kotlin.Deprecated"
            }
        val deprecatedReason = deprecatedAnnotation?.let { annotation ->
            (annotation.arguments.firstOrNull { it.name?.asString() == "message" }?.value
                    as? String)
                ?.trim()
                .orEmpty()
        }
        if (deprecatedReason != null && deprecatedReason.isEmpty()) {
            environment.logger.error(
                "Deprecated SDUI component '$resolvedName' needs a non-blank @Deprecated message; it is emitted as x-deprecated-reason",
                function,
            )
            return@forEach
        }

        fun annotationArguments(qualifiedName: String): Map<String, String>? =
            function.annotations
                .firstOrNull { annotation ->
                    annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                        qualifiedName
                }
                ?.arguments
                ?.associate { (it.name?.asString() ?: "") to (it.value as? String).orEmpty() }

        val example =
            annotationArguments("dev.fediim.anysdui.annotations.SduiExample")?.let { arguments ->
                ExampleSource(
                    name = arguments["name"].orEmpty(),
                    json = arguments["json"].orEmpty(),
                )
            }
        if (example != null && (example.name.isBlank() || example.json.isBlank())) {
            environment.logger.error(
                "@SduiExample on $resolvedName needs a non-blank name and json",
                function,
            )
            return@forEach
        }
        val usage =
            annotationArguments("dev.fediim.anysdui.annotations.SduiUsage")?.let {
                it["text"].orEmpty().trim()
            }
        if (usage != null && usage.isEmpty()) {
            environment.logger.error("@SduiUsage on $resolvedName needs a non-blank text", function)
            return@forEach
        }

        val checkable =
            function.annotations.any { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiCheckable"
            }

        val preferred =
            function.annotations.any { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiPreferred"
            }

        val ontologyAnnotations =
            scanOntologyAnnotations(function, resolvedName, environment) ?: return@forEach

        // Map parameters
        val resolvedParams = mutableListOf<ResolvedParameter>()
        var isComponentSupported = true

        for (param in function.parameters) {
            val paramName = param.name?.asString()
            if (twoWay != null && paramName == "onValueChange") {
                // Drop onValueChange from the schema properties
                continue
            }

            val isTwoWayValue = twoWay != null && paramName == "value"
            val paramDoc = paramName?.let { parsedKDoc.params[it] }
            val resolvedParam =
                parameterSchemaMapper.mapParameter(
                    resolvedName,
                    param,
                    isTwoWayValue,
                    typesFileName,
                    paramDoc,
                    hasTypographyTheme = typographyTokens.isNotEmpty(),
                )
            if (resolvedParam == null) {
                isComponentSupported = false
                break
            }
            resolvedParams.add(resolvedParam)
        }

        if (isComponentSupported) {
            val ontology =
                deriveOntology(function, resolvedParams, twoWay, checkable, ontologyAnnotations)
            validComponents.add(
                ResolvedComponent(
                    name = resolvedName,
                    parameters = resolvedParams,
                    declaration = function,
                    description = parsedKDoc.summary,
                    invariants = parsedKDoc.invariants,
                    antiPatterns = parsedKDoc.antiPatterns,
                    deprecatedReason = deprecatedReason,
                    example = example,
                    usage = usage,
                    checkable = checkable,
                    preferred = preferred,
                    twoWay = twoWay,
                    ontology = ontology,
                    allowedParents = ontologyAnnotations.allowedParents,
                    allowedChildren = ontologyAnnotations.allowedChildren,
                )
            )
            exportedCount++
        } else {
            skippedCount++
        }
    }

    // 3. Check for overload name collisions
    val groupedByName = validComponents.groupBy { it.name }
    groupedByName.forEach { (name, list) ->
        if (list.size > 1) {
            val conflictingFunctions = list.map {
                it.declaration.qualifiedName?.asString() ?: it.declaration.simpleName.asString()
            }
            environment.logger.error(
                "Duplicate SDUI component name '$name' resolved from multiple functions: ${conflictingFunctions.joinToString()}",
                list.first().declaration,
            )
        }
    }

    return ComponentScanResult(validComponents, exportedCount, skippedCount)
}
