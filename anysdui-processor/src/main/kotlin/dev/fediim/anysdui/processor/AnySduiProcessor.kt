package dev.fediim.anysdui.processor

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.processor.emit.buildEmitContext
import dev.fediim.anysdui.processor.emit.emitCatalogJson
import dev.fediim.anysdui.processor.emit.emitExampleFiles
import dev.fediim.anysdui.processor.emit.emitMappers
import dev.fediim.anysdui.processor.emit.emitRenderer
import dev.fediim.anysdui.processor.emit.resolveExamples
import dev.fediim.anysdui.processor.scan.CatalogModel
import dev.fediim.anysdui.processor.scan.ParameterSchemaMapper
import dev.fediim.anysdui.processor.scan.checkIncludedNameClashes
import dev.fediim.anysdui.processor.scan.includeCatalogEntries
import dev.fediim.anysdui.processor.scan.scanCatalogMetadata
import dev.fediim.anysdui.processor.scan.scanComponents
import dev.fediim.anysdui.processor.scan.scanIncludedCatalogs
import dev.fediim.anysdui.processor.scan.scanThemeTokens

/**
 * Compiles `@SduiComponent` composables into A2UI catalog definitions and per-catalog extension
 * type schemas.
 *
 * Emits `catalog.json`, `anysdui_types.<slug>.json` and one `examples/<name>.json` per
 * `@SduiExample` under commonMain resources, where slug is the `anysdui.catalogSlug` KSP option or,
 * without it, derived from the catalog's URN id. Threading: single-threaded symbol processing per
 * KSP round. [Invariant] Emits exactly one `anysdui_types.<catalog-slug>.json` whose `$id` matches
 * its file name. [Anti-Pattern] Do not run concurrently across multiple modules into the same
 * output directory.
 */
class AnySduiProcessor(private val environment: SymbolProcessorEnvironment) : SymbolProcessor {

    private var generated = false
    private val enumClasses = mutableSetOf<KSClassDeclaration>()

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (generated) return emptyList()

        val symbols = resolver.getSymbolsWithAnnotation(SduiComponent::class.qualifiedName!!)
        val functions = symbols.filterIsInstance<KSFunctionDeclaration>().toList()
        if (functions.isEmpty()) return emptyList()

        // Validate that all annotated symbols are functions
        symbols.forEach { symbol ->
            if (symbol !is KSFunctionDeclaration) {
                environment.logger.error("@SduiComponent can only be applied to functions", symbol)
            }
        }

        val metadata = scanCatalogMetadata(resolver, environment)
        val included = scanIncludedCatalogs(resolver, environment, metadata.typesFileName)
        val themeTokens = scanThemeTokens(resolver, environment)
        val parameterSchemaMapper =
            ParameterSchemaMapper(environment, enumClasses, metadata.schemaStyle)
        val componentScan =
            scanComponents(
                functions = functions,
                environment = environment,
                typesFileName = metadata.typesFileName,
                typographyTokens = themeTokens.typographyTokens,
                parameterSchemaMapper = parameterSchemaMapper,
            )
        // A bad include entry or a name clash is already reported; nothing is written.
        if (
            included.size != includeCatalogEntries(environment).size ||
                !checkIncludedNameClashes(
                    componentScan.validComponents,
                    included,
                    environment.logger,
                )
        ) {
            generated = true
            return emptyList()
        }
        val model =
            CatalogModel(
                finalCatalogId = metadata.finalCatalogId,
                catalogSlug = metadata.catalogSlug,
                typesFileName = metadata.typesFileName,
                libraryVersion = metadata.libraryVersion,
                catalogTitle = metadata.catalogTitle,
                catalogDescription = metadata.catalogDescription,
                catalogInstructions = metadata.catalogInstructions,
                colorTokens = themeTokens.colorTokens,
                typographyTokens = themeTokens.typographyTokens,
                iconTokens = themeTokens.iconTokens,
                shapeTokens = themeTokens.shapeTokens,
                themeSymbols = themeTokens.themeSymbols,
                validComponents = componentScan.validComponents,
                functionSets = metadata.functionSets,
                animatesInternally = metadata.animatesInternally,
                animatedFloats = metadata.animatedFloats,
                schemaStyle = metadata.schemaStyle,
                componentWeight = metadata.componentWeight,
                componentModifier = metadata.componentModifier,
                catalogFile = metadata.catalogFile,
                exportedCount = componentScan.exportedCount,
                skippedCount = componentScan.skippedCount,
                includedCatalogs = included,
            )

        // Steps 0–3 scan (scan/*); steps 4–6 emit catalog.json, anysdui_types.<slug>.json,
        // Mappers.kt and the renderer (emit/*).
        if (model.validComponents.isNotEmpty()) {
            // An invalid @SduiExample is already reported; nothing is written for the catalog.
            val examples = resolveExamples(model, environment)
            if (examples == null) {
                generated = true
                return emptyList()
            }
            val context = buildEmitContext(model, functions, resolver, enumClasses)
            emitCatalogJson(model, context, environment, examples)
            emitExampleFiles(examples, context, environment)
            emitMappers(model, context, environment)
            emitRenderer(model, context, environment)

            environment.logger.info(
                "AnySDUI Catalog emitted. Exported: ${model.exportedCount}, Skipped: ${model.skippedCount}"
            )
            environment.logger.info("AnySDUI Catalog ID: ${model.finalCatalogId}")
            environment.logger.info("AnySDUI Library Version: ${model.libraryVersion}")
            val componentNames = model.validComponents.map { it.name }
            environment.logger.info(
                "AnySDUI Discovered Components: ${componentNames.joinToString()}"
            )
        }

        generated = true
        return emptyList()
    }
}

/**
 * KSP entry point registered through `META-INF/services`; apply it with `ksp(...)` rather than
 * instantiating it. Returns a new [AnySduiProcessor] per KSP run, which reads the `anysdui.*` KSP
 * options (`catalogId`, `catalogSlug`, `libraryVersion`, `schemaStyle`, `componentWeight`,
 * `componentModifier`, `instructions`, `functionSets`, `includeCatalogs`, `themeObjects`,
 * `animatesInternally`, `animatedFloats`).
 */
class AnySduiProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor {
        return AnySduiProcessor(environment)
    }
}
