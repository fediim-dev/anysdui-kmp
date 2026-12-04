package dev.fediim.anysdui.processor.emit

import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import dev.fediim.anysdui.processor.scan.CatalogModel

// Package boundary: `processor.emit` turns a scanned CatalogModel into generated files. Entry
// points are buildEmitContext, emitCatalogJson, emitMappers and emitRenderer. It may import
// `processor.scan` but never the root processor package, and never `dev.fediim.anysdui.runtime` or
// `dev.fediim.anysdui.validation`.
//
// This file: per-catalog state shared by the emit steps.

/**
 * State shared by the catalog, mapper and renderer emitters, computed once per catalog.
 *
 * [Invariant] The four `has*Theme` flags come from the `@SduiTheme` declarations' resource types.
 * [hasTypographyTheme] is therefore not the scan-phase `typographyTokens.isNotEmpty()` that
 * `ParameterSchemaMapper.mapParameter` receives; the two can differ. [themeImports] are the sorted
 * qualified names of the `@SduiTheme` class declarations; [dsThemeFqn] is
 * `<libraryPackage>.DsTheme` when the library declares that class, else null.
 */
internal class EmitContext(
    val dependencies: Dependencies,
    val libraryPackage: String,
    val targetPackage: String,
    val hasColorTheme: Boolean,
    val hasTypographyTheme: Boolean,
    val hasIconTheme: Boolean,
    val hasShapeTheme: Boolean,
    val resolver: Resolver,
    val enumClasses: Set<KSClassDeclaration>,
    val themeImports: List<String>,
    val dsThemeFqn: String?,
)

internal fun buildEmitContext(
    model: CatalogModel,
    functions: List<KSFunctionDeclaration>,
    resolver: Resolver,
    enumClasses: Set<KSClassDeclaration>,
): EmitContext {
    val themeSymbols = model.themeSymbols
    val validComponents = model.validComponents
    val themeDeclarations = themeSymbols.filterIsInstance<KSClassDeclaration>().toList()
    // The @SduiCatalog file too: an incremental round only re-reads the files an output names, so
    // without
    // it a catalog declared in a file of its own loses its id, title and description after any
    // other edit.
    val firstFunction = functions.first()
    val fullPackage = firstFunction.packageName.asString()
    val libraryPackage =
        if (fullPackage.endsWith(".components")) {
            fullPackage.substringBeforeLast(".components")
        } else {
            fullPackage
        }
    val dsTheme =
        resolver.getClassDeclarationByName(resolver.getKSNameFromString("$libraryPackage.DsTheme"))
    val containingFiles =
        ((validComponents.map { it.declaration } + themeDeclarations + listOfNotNull(dsTheme))
                .mapNotNull { it.containingFile } + listOfNotNull(model.catalogFile))
            .toSet()
    val dependencies = Dependencies(aggregating = true, *containingFiles.toTypedArray())
    val targetPackage = "$libraryPackage.anysdui.generated"

    fun declaresThemeResType(resType: String): Boolean =
        themeSymbols.filterIsInstance<KSClassDeclaration>().any { classDecl ->
            val themeAnnotation =
                classDecl.annotations.firstOrNull { annotation ->
                    annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                        "dev.fediim.anysdui.annotations.SduiTheme"
                }
            val typeArg =
                themeAnnotation
                    ?.arguments
                    ?.firstOrNull {
                        it.name?.asString() == "value" || it.name?.asString() == "type"
                    }
                    ?.value
            typeArg?.toString()?.contains(resType) == true
        }

    val hasColorTheme = declaresThemeResType("COLOR")
    val hasTypographyTheme = declaresThemeResType("TYPOGRAPHY")
    val hasIconTheme = declaresThemeResType("ICON")
    val hasShapeTheme = declaresThemeResType("SHAPE")

    return EmitContext(
        dependencies = dependencies,
        libraryPackage = libraryPackage,
        targetPackage = targetPackage,
        hasColorTheme = hasColorTheme,
        hasTypographyTheme = hasTypographyTheme,
        hasIconTheme = hasIconTheme,
        hasShapeTheme = hasShapeTheme,
        resolver = resolver,
        enumClasses = enumClasses,
        themeImports =
            themeDeclarations.mapNotNull { it.qualifiedName?.asString() }.distinct().sorted(),
        dsThemeFqn = dsTheme?.let { "$libraryPackage.DsTheme" },
    )
}
