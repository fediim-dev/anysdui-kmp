package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration

// Scan step 1: `@SduiTheme` token vocabularies.

internal data class ThemeTokens(
    val themeSymbols: Sequence<KSAnnotated>,
    val colorTokens: List<String>,
    val typographyTokens: List<String>,
    val iconTokens: List<String>,
    val shapeTokens: List<String>,
)

private const val THEME_OBJECTS_OPTION = "anysdui.themeObjects"
private const val THEME_ANNOTATION = "dev.fediim.anysdui.annotations.SduiTheme"

/**
 * Collects token names from every `@SduiTheme` declaration, grouped by resource type.
 *
 * The declarations are this module's own `@SduiTheme` symbols followed by the classes named in the
 * comma-separated `anysdui.themeObjects` option (library classes on the classpath). An entry the
 * [resolver] does not find, or whose class has no `@SduiTheme`, is a compile error naming the entry
 * and is left out.
 *
 * [Invariant] Each token list is sorted; names are lower-camel-cased property or constructor names.
 */
internal fun scanThemeTokens(
    resolver: Resolver,
    environment: SymbolProcessorEnvironment,
): ThemeTokens {
    // 1. Scan Theme Tokens
    val libraryClasses =
        environment.options[THEME_OBJECTS_OPTION]
            .orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { fqn ->
                val decl = resolver.getClassDeclarationByName(resolver.getKSNameFromString(fqn))
                when {
                    decl == null -> {
                        environment.logger.error(
                            "$THEME_OBJECTS_OPTION entry '$fqn': class was not found"
                        )
                        null
                    }
                    decl.annotations.none { it.isSduiTheme() } -> {
                        environment.logger.error(
                            "$THEME_OBJECTS_OPTION entry '$fqn': class is not annotated @SduiTheme"
                        )
                        null
                    }
                    else -> decl
                }
            }
    val themeSymbols: Sequence<KSAnnotated> =
        (resolver.getSymbolsWithAnnotation(THEME_ANNOTATION).toList() + libraryClasses).asSequence()
    val colorTokens = mutableListOf<String>()
    val typographyTokens = mutableListOf<String>()
    val iconTokens = mutableListOf<String>()
    val shapeTokens = mutableListOf<String>()

    themeSymbols.filterIsInstance<KSClassDeclaration>().forEach { classDecl ->
        val themeAnnotation = classDecl.annotations.first { it.isSduiTheme() }
        val typeArg =
            themeAnnotation.arguments
                .firstOrNull { it.name?.asString() == "value" || it.name?.asString() == "type" }
                ?.value
        val resTypeName = typeArg?.toString()

        val tokens =
            if (classDecl.classKind == ClassKind.OBJECT) {
                classDecl.declarations
                    .filterIsInstance<KSPropertyDeclaration>()
                    .map { it.simpleName.asString().toLowerCamel() }
                    .toList()
            } else {
                classDecl.primaryConstructor?.parameters?.mapNotNull {
                    it.name?.asString()?.toLowerCamel()
                } ?: emptyList()
            }

        when {
            resTypeName?.contains("COLOR") == true -> colorTokens.addAll(tokens)
            resTypeName?.contains("TYPOGRAPHY") == true -> typographyTokens.addAll(tokens)
            resTypeName?.contains("ICON") == true -> iconTokens.addAll(tokens)
            resTypeName?.contains("SHAPE") == true -> shapeTokens.addAll(tokens)
        }
    }

    colorTokens.sort()
    typographyTokens.sort()
    iconTokens.sort()
    shapeTokens.sort()

    return ThemeTokens(themeSymbols, colorTokens, typographyTokens, iconTokens, shapeTokens)
}

private fun KSAnnotation.isSduiTheme(): Boolean =
    annotationType.resolve().declaration.qualifiedName?.asString() == THEME_ANNOTATION
