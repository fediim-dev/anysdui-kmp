package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import kotlinx.serialization.json.JsonObject

// Package boundary: `processor.scan` reads KSP symbols into models and never generates output.
// Entry points are scanCatalogMetadata, scanThemeTokens and scanComponents. It must not import
// `processor.emit` or the root processor package (direction: root -> emit -> scan), and, like all
// processor code, never `dev.fediim.anysdui.runtime`.
//
// This file: data carried from the scan phase to the emit phase of AnySduiProcessor.

/** Shape of each emitted component schema, from the `anysdui.schemaStyle` KSP option. */
internal enum class SchemaStyle(val optionValue: String) {
    /** `allOf: [ComponentCommon, {properties, required}]`, closed with `unevaluatedProperties`. */
    ANYSDUI("anysdui"),

    /** Upstream basic-catalog shape: flat `{type, properties, required}`, open, with `weight`. */
    A2UI_BASIC("a2ui-basic"),
}

internal data class ResolvedParameter(
    val name: String,
    val schema: JsonObject,
    val isRequired: Boolean,
)

/**
 * One `@SduiExample` as written: [json] is unparsed and unchecked until the emit phase resolves it.
 */
internal data class ExampleSource(val name: String, val json: String)

internal data class ResolvedComponent(
    val name: String,
    val parameters: List<ResolvedParameter>,
    val declaration: KSFunctionDeclaration,
    val description: String? = null,
    val invariants: List<String> = emptyList(),
    val antiPatterns: List<String> = emptyList(),
    /** `kotlin.Deprecated` message; non-null marks the component `deprecated` in the catalog. */
    val deprecatedReason: String? = null,
    val example: ExampleSource? = null,
    /** `@SduiUsage` text, trimmed; emitted as `x-usage`. */
    val usage: String? = null,
    /** `@SduiCheckable`: the schema composes `common_types.json#/$defs/Checkable`. */
    val checkable: Boolean = false,
    /** `@SduiPreferred`: emitted as `x-preferred: true`; selects the generation profile only. */
    val preferred: Boolean = false,
    /**
     * Non-null when `value` and `onValueChange` are a two-way bound pair; decided once, by
     * [twoWayKind].
     */
    val twoWay: TwoWayKind? = null,
    val ontology: ResolvedOntology? = null,
    val allowedParents: List<String>? = null,
    val allowedChildren: List<String>? = null,
)

/** Derived semantic ontology emitted into `metadata.extensions.anysdui_ontology`. */
internal data class ResolvedOntology(
    val role: String,
    val traits: List<String> = emptyList(),
    val valueType: String? = null,
    val paramOrder: List<String> = emptyList(),
)

/**
 * The value type of a two-way bound `value` / `onValueChange` pair and the runtime codec ([codec],
 * as emitted source text) that reads and writes it.
 */
internal enum class TwoWayKind(val codec: String) {
    TEXT("TwoWayCodec.Text"),
    BOOL("TwoWayCodec.Bool"),
    FLOAT("TwoWayCodec.Number"),
    DOUBLE("TwoWayCodec.Number"),
    STRING_LIST("TwoWayCodec.StringList"),
}

/**
 * The two-way pair [function] declares, or null: a `value` parameter of type `String`, `Boolean`,
 * `Float`, `Double` or `List<String>` together with an `onValueChange` function of one argument.
 *
 * [Invariant] A nullable `Boolean`, number or list `value`, any other value type, and an
 * `onValueChange` that takes no argument are no pair: `value` is then an ordinary property and
 * `onValueChange` an ordinary action. An action is a `() -> Unit`, so a one-argument
 * `onValueChange` beside an unsupported `value` type would not compile in the generated renderer;
 * [unsupportedTwoWayPairError] reports it first. [Invariant] The callback's argument type is not
 * checked; a mismatch with `value` fails in that compile too.
 */
internal fun twoWayKind(function: KSFunctionDeclaration): TwoWayKind? {
    val value = function.parameters.firstOrNull { it.name?.asString() == "value" } ?: return null
    val onValueChange =
        function.parameters.firstOrNull { it.name?.asString() == "onValueChange" } ?: return null
    if (onValueChange.type.resolve().declaration.qualifiedName?.asString() != "kotlin.Function1")
        return null
    val type = value.type.resolve()
    val name = type.declaration.qualifiedName?.asString()
    if (name == "kotlin.String") return TwoWayKind.TEXT
    if (type.isMarkedNullable) return null
    return when (name) {
        "kotlin.Boolean" -> TwoWayKind.BOOL
        "kotlin.Float" -> TwoWayKind.FLOAT
        "kotlin.Double" -> TwoWayKind.DOUBLE
        "kotlin.collections.List" ->
            TwoWayKind.STRING_LIST.takeIf {
                type.arguments.singleOrNull()?.type?.resolve()?.let { arg ->
                    !arg.isMarkedNullable &&
                        arg.declaration.qualifiedName?.asString() == "kotlin.String"
                } == true
            }
        else -> null
    }
}

/**
 * The build error for a one-argument `onValueChange` that [twoWayKind] does not pair with a
 * `value`, or null.
 *
 * [Invariant] Non-null only when [twoWayKind] is null and `onValueChange` is a one-argument
 * function that is not a composable slot; a zero-argument `onValueChange` is an ordinary action and
 * is never reported.
 */
internal fun unsupportedTwoWayPairError(
    function: KSFunctionDeclaration,
    componentName: String,
): String? {
    if (twoWayKind(function) != null) return null
    val onValueChange =
        function.parameters.firstOrNull { it.name?.asString() == "onValueChange" } ?: return null
    if (onValueChange.type.resolve().declaration.qualifiedName?.asString() != "kotlin.Function1")
        return null
    val composable =
        onValueChange.annotations.any { it.shortName.asString() == "Composable" } ||
            onValueChange.type.toString().contains("@Composable")
    if (composable) return null
    val valueType =
        function.parameters.firstOrNull { it.name?.asString() == "value" }?.type?.resolve()
    val found =
        if (valueType == null) {
            "has no 'value' parameter"
        } else {
            val name = valueType.declaration.qualifiedName?.asString() ?: valueType.toString()
            "has a 'value' of type $name${if (valueType.isMarkedNullable) "?" else ""}"
        }
    return "Component '$componentName' declares a one-argument onValueChange but $found: " +
        "a two-way pair needs a 'value' of type String, Boolean, Float, Double or List<String>"
}

/**
 * Everything the scan phase learns about one catalog. The emit phase only reads it.
 *
 * [Invariant] [validComponents] is non-empty whenever an emitter receives the model.
 */
internal data class CatalogModel(
    val finalCatalogId: String,
    val catalogSlug: String,
    val typesFileName: String,
    val libraryVersion: String,
    val catalogTitle: String?,
    val catalogDescription: String?,
    val catalogInstructions: String?,
    val colorTokens: List<String>,
    val typographyTokens: List<String>,
    val iconTokens: List<String>,
    val shapeTokens: List<String>,
    val themeSymbols: Sequence<KSAnnotated>,
    val validComponents: List<ResolvedComponent>,
    /** Opt-in catalog-specific function sets from the `anysdui.functionSets` KSP option. */
    val functionSets: List<String>,
    /** The `anysdui.animatesInternally` entries: `Component` or `Component.param`. */
    val animatesInternally: List<String>,
    /** The `anysdui.animatedFloats` entries: `Component.param`. */
    val animatedFloats: List<String>,
    val schemaStyle: SchemaStyle,
    /** The `anysdui.componentWeight` entry: `a2ui-basic` components carry `weight` when true. */
    val componentWeight: Boolean,
    /**
     * The `anysdui.componentModifier` entry: `a2ui-basic` components carry `modifier` when true.
     */
    val componentModifier: Boolean,
    /** File declaring `@SduiCatalog`, if any. */
    val catalogFile: KSFile?,
    val exportedCount: Int,
    val skippedCount: Int,
    /** Catalogs merged in by the `anysdui.includeCatalogs` KSP option. */
    val includedCatalogs: List<IncludedCatalog> = emptyList(),
)
