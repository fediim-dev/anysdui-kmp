package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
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

/**
 * Collects token names from every `@SduiTheme` declaration, grouped by resource type.
 *
 * [Invariant] Each token list is sorted; names are lower-camel-cased property or constructor names.
 */
internal fun scanThemeTokens(resolver: Resolver): ThemeTokens {
    // 1. Scan Theme Tokens
    val themeSymbols = resolver.getSymbolsWithAnnotation("dev.fediim.anysdui.annotations.SduiTheme")
    val colorTokens = mutableListOf<String>()
    val typographyTokens = mutableListOf<String>()
    val iconTokens = mutableListOf<String>()
    val shapeTokens = mutableListOf<String>()

    themeSymbols.filterIsInstance<KSClassDeclaration>().forEach { classDecl ->
        val themeAnnotation =
            classDecl.annotations.first { annotation ->
                annotation.annotationType.resolve().declaration.qualifiedName?.asString() ==
                    "dev.fediim.anysdui.annotations.SduiTheme"
            }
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
