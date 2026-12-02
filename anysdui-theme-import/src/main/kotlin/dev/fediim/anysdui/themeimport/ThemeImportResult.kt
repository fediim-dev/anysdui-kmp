package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.encodeThemeSpec
import dev.fediim.anysdui.validation.validateThemeSpec

/**
 * A source token the importer could not place in the [ThemeSpec], with why. [path] is the token's
 * source path or name, prefixed with `"<light|dark>: "` when the problem is specific to one DTCG
 * document.
 */
data class UnmappedToken(val path: String, val reason: String)

/**
 * Outcome of one import: the [theme] built from every token that mapped, plus what did not.
 *
 * [Invariant] [errors] includes what `validateThemeSpec` returns for [theme] (at most 100 errors
 * plus one that counts the rest), formatted `"<path>: <message>"`. Unmapped tokens and warnings
 * never make an import fail; only [errors] do.
 */
data class ThemeImportResult(
    val theme: ThemeSpec,
    val unmapped: List<UnmappedToken>,
    val warnings: List<String>,
    val errors: List<String>,
) {
    /** True when the import produced no errors, so [theme] is safe to write and serve. */
    val ok: Boolean
        get() = errors.isEmpty()
}

/** Diagnostics collected while an importer runs. */
internal class ImportReport {
    val unmapped = mutableListOf<UnmappedToken>()
    val warnings = mutableListOf<String>()
    val errors = mutableListOf<String>()

    fun unmapped(path: String, reason: String) {
        unmapped += UnmappedToken(path, reason)
    }

    /**
     * Validates [theme] as the runtime will and packages the result.
     *
     * [Invariant] Validation runs on `encodeThemeSpec(theme)`, the exact JSON the CLI writes.
     */
    fun finish(theme: ThemeSpec): ThemeImportResult {
        val validation =
            validateThemeSpec(
                encodeThemeSpec(theme),
                surfaceId = VALIDATION_SURFACE_ID,
                basePath = "",
            )
        val allErrors = errors + validation.map { "${it.path.ifEmpty { "/" }}: ${it.message}" }
        return ThemeImportResult(theme, unmapped.toList(), warnings.toList(), allErrors)
    }

    companion object {
        /** Surface id passed to `validateThemeSpec`; it only labels errors. */
        const val VALIDATION_SURFACE_ID = "theme-import"
    }
}
