package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.containingFile
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSFile

// Scan step 0: catalog identity and `@SduiCatalog` metadata.

internal data class CatalogMetadata(
    val finalCatalogId: String,
    val catalogSlug: String,
    val typesFileName: String,
    val libraryVersion: String,
    val catalogTitle: String?,
    val catalogDescription: String?,
    val catalogInstructions: String?,
    val functionSets: List<String>,
    /** Entries of the `anysdui.animatesInternally` KSP option: `Component` or `Component.param`. */
    val animatesInternally: List<String>,
    /** Entries of the `anysdui.animatedFloats` KSP option: `Component.param`. */
    val animatedFloats: List<String>,
    val schemaStyle: SchemaStyle,
    /** The `anysdui.componentWeight` option: whether the `a2ui-basic` style injects `weight`. */
    val componentWeight: Boolean,
    /** The `anysdui.componentModifier` option: whether `a2ui-basic` injects a `modifier` list. */
    val componentModifier: Boolean,
    /**
     * File declaring `@SduiCatalog`, if any; the emit phase registers it as an input of the
     * catalog.
     */
    val catalogFile: KSFile?,
)

/**
 * Reads the
 * `anysdui.catalogId`/`anysdui.libraryVersion`/`anysdui.functionSets`/`anysdui.catalogSlug`/`anysdui.schemaStyle`
 * KSP options and the first `@SduiCatalog` annotation, and derives the catalog id, slug and
 * extension-types file name.
 *
 * `anysdui.functionSets` is a comma-separated list of opt-in function sets (for example `model3d`);
 * blank entries are dropped and an absent option means none. Unknown names are reported by the
 * emitter.
 *
 * `anysdui.animatesInternally` lists the components (`Component`) and single parameters
 * (`Component.param`) whose colours and sizes the component animates itself, so the renderer reads
 * them with the non-animated accessors; `anysdui.animatedFloats` lists the `Float` style parameters
 * (`Component.param`) that animate. Both are comma-separated; entries are trimmed, blank entries
 * are dropped and an absent option means none. Unknown entries are reported by the emitter.
 *
 * `anysdui.instructions` is the catalog's instructions text (a module passes its
 * `catalog-instructions.md`); it is trimmed and a blank value counts as absent. It wins over
 * `@SduiCatalog.instructions`, and declaring both non-blank is a compile error.
 *
 * `anysdui.catalogSlug` names the extension-types file verbatim. Without it the slug is derived
 * from the colons of a URN id; a URL id (containing `://`) has no derivable slug, so omitting the
 * option is then a compile error.
 *
 * `anysdui.schemaStyle` is `anysdui` (default) or `a2ui-basic`; any other value is a compile error.
 *
 * `anysdui.componentWeight` is `true` (default) or `false`; it only matters in the `a2ui-basic`
 * style, where `false` leaves out the injected `weight` property (a catalog whose upstream
 * components declare none, such as the MCP catalog). Any other value is a compile error.
 *
 * `anysdui.componentModifier` is `true` or `false` (default); it only matters in the `a2ui-basic`
 * style, where `true` injects an optional `modifier` property (a ModifierOps reference) on every
 * component. Any other value is a compile error.
 *
 * [Invariant] An explicit, non-empty `@SduiCatalog.catalogId` wins over
 * `<option>:<libraryVersion>`.
 */
internal fun scanCatalogMetadata(
    resolver: Resolver,
    environment: SymbolProcessorEnvironment,
): CatalogMetadata {
    val catalogIdOption = environment.options["anysdui.catalogId"] ?: "urn:anysdui:catalog"
    val libraryVersion = environment.options["anysdui.libraryVersion"] ?: "1.0.0"
    val functionSets = commaList(environment.options["anysdui.functionSets"])
    val animatesInternally = commaList(environment.options["anysdui.animatesInternally"])
    val animatedFloats = commaList(environment.options["anysdui.animatedFloats"])

    // 0. Scan @SduiCatalog metadata
    val catalogAnnotationSymbols =
        resolver.getSymbolsWithAnnotation("dev.fediim.anysdui.annotations.SduiCatalog")
    var catalogTitle: String? = null
    var catalogDescription: String? = null
    var catalogInstructions: String? = null
    var customCatalogId: String? = null

    catalogAnnotationSymbols.firstOrNull()?.let { symbol ->
        val annotation =
            symbol.annotations.firstOrNull {
                it.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiCatalog"
            }
        if (annotation != null) {
            customCatalogId =
                (annotation.arguments.firstOrNull { it.name?.asString() == "catalogId" }?.value
                        as? String)
                    ?.ifEmpty { null }
            catalogTitle =
                (annotation.arguments.firstOrNull { it.name?.asString() == "title" }?.value
                        as? String)
                    ?.ifEmpty { null }
            catalogDescription =
                (annotation.arguments.firstOrNull { it.name?.asString() == "description" }?.value
                        as? String)
                    ?.ifEmpty { null }
            catalogInstructions =
                (annotation.arguments.firstOrNull { it.name?.asString() == "instructions" }?.value
                        as? String)
                    ?.ifEmpty { null }
        }
    }

    val instructionsOption = environment.options["anysdui.instructions"]?.trim()?.ifEmpty { null }
    if (instructionsOption != null && !catalogInstructions.isNullOrBlank()) {
        environment.logger.error(
            "Catalog instructions are declared twice: the anysdui.instructions KSP option and @SduiCatalog(instructions). Keep one.",
            catalogAnnotationSymbols.firstOrNull(),
        )
    }

    val finalCatalogId = customCatalogId ?: "$catalogIdOption:$libraryVersion"

    val slugOption = environment.options["anysdui.catalogSlug"]?.trim()?.ifEmpty { null }
    if (slugOption == null && finalCatalogId.contains("://")) {
        environment.logger.error(
            "Catalog id '$finalCatalogId' is a URL, so no file-name slug can be derived from it. Set the anysdui.catalogSlug KSP option.",
            catalogAnnotationSymbols.firstOrNull(),
        )
    }
    val catalogSlug =
        when {
            slugOption != null -> slugOption
            finalCatalogId.count { it == ':' } >= 2 ->
                finalCatalogId.substringBeforeLast(":").substringAfterLast(":")
            finalCatalogId.contains(":") -> finalCatalogId.substringBeforeLast(":")
            else -> finalCatalogId
        }
    val typesFileName = "anysdui_types.$catalogSlug.json"

    val styleOption = environment.options["anysdui.schemaStyle"]?.trim()?.ifEmpty { null }
    val schemaStyle =
        SchemaStyle.entries.firstOrNull {
            it.optionValue == (styleOption ?: SchemaStyle.ANYSDUI.optionValue)
        }
    if (schemaStyle == null) {
        environment.logger.error(
            "Unknown anysdui.schemaStyle '$styleOption'; known styles: ${SchemaStyle.entries.joinToString { it.optionValue }}"
        )
    }

    val weightOption = environment.options["anysdui.componentWeight"]?.trim()?.ifEmpty { null }
    if (weightOption != null && weightOption != "true" && weightOption != "false") {
        environment.logger.error(
            "Unknown anysdui.componentWeight '$weightOption'; expected true or false"
        )
    }
    val componentWeight = weightOption != "false"

    val modifierOption = environment.options["anysdui.componentModifier"]?.trim()?.ifEmpty { null }
    if (modifierOption != null && modifierOption != "true" && modifierOption != "false") {
        environment.logger.error(
            "Unknown anysdui.componentModifier '$modifierOption'; expected true or false"
        )
    }
    val componentModifier = modifierOption == "true"

    return CatalogMetadata(
        finalCatalogId = finalCatalogId,
        catalogSlug = catalogSlug,
        typesFileName = typesFileName,
        libraryVersion = libraryVersion,
        catalogTitle = catalogTitle,
        catalogDescription = catalogDescription,
        catalogInstructions = instructionsOption ?: catalogInstructions,
        functionSets = functionSets,
        animatesInternally = animatesInternally,
        animatedFloats = animatedFloats,
        schemaStyle = schemaStyle ?: SchemaStyle.ANYSDUI,
        componentWeight = componentWeight,
        componentModifier = componentModifier,
        catalogFile = catalogAnnotationSymbols.firstOrNull()?.containingFile,
    )
}

/** A comma-separated KSP option as a list: trimmed, blank entries dropped, null as empty. */
private fun commaList(option: String?): List<String> =
    option.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
