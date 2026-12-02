# Module Context: anysdui-theme-import
Design-token import CLI.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
object dev.fediim.anysdui.themeimport.AgenuiImporter — Imports AGenUI `designTokens` (the JSON a host passes to AGenUI 1.5.0's `registerDefaultTheme`) into [ThemeSpec] colours. (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/AgenuiImporter.kt:22-95)
object dev.fediim.anysdui.themeimport.DtcgImporter — Imports W3C Design Tokens (DTCG Format Module 2025.10), modes as two documents (light, dark), into a [ThemeSpec] (RFC-0002 §9 Seq 14). (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/DtcgImporter.kt:35-94)
const dev.fediim.anysdui.themeimport.EXIT_IMPORT_ERRORS — Exit code: the import or its validation reported errors, an input file is missing or not JSON, or `--out` could not be written. (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportCli.kt:21)
const dev.fediim.anysdui.themeimport.EXIT_OK — Exit code: the theme was written (or help printed). (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportCli.kt:15)
const dev.fediim.anysdui.themeimport.EXIT_USAGE — Exit code: the command line was malformed. (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportCli.kt:24)
class dev.fediim.anysdui.themeimport.ThemeImportResult — Outcome of one import: the [theme] built from every token that mapped, plus what did not. (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportResult.kt:21-30)
class dev.fediim.anysdui.themeimport.UnmappedToken — A source token the importer could not place in the [ThemeSpec], with why. (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportResult.kt:12)
fun dev.fediim.anysdui.themeimport.main (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportCli.kt:36-38)
fun dev.fediim.anysdui.themeimport.runCli — Runs the `theme-import` command with [args], printing the summary to [out] and diagnostics to [err]. (anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/ThemeImportCli.kt:49-124)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.ThemeSpec
import java.io.PrintStream
import kotlinx.serialization.json.JsonElement

/**
 * Input shape: `{"designTokens": {"<name>": {"type": "color", "light": "#…", "dark": "#…"}}}`.
 *  ThemeSpec hex (`#RRGGBB`, or `#AARRGGBB` with alpha first). [Invariant] `type`, `light` and
 *  `dark` are read only when they are JSON strings; a token whose `light` and `dark` are both empty
 *  is skipped, as AGenUI does. A `type` other than `color` is reported unmapped: AGenUI 1.5.0
 *  defines only colours. [Invariant] Names are sanitised to `[A-Za-z0-9_-]` (a rename is a warning)
 *  unless a mapping (`{"<agenui name>": "colors.<name>"}`) names them; collisions are errors, the
 *  first token in document order wins.
 */
// [Invariant] Colours are CSS-order hex (`#RGB`, `#RGBA`, `#RRGGBB`, `#RRGGBBAA`) and come out as
object AgenuiImporter {
    fun import(root: JsonElement, mapping: JsonElement?): ThemeImportResult
    // [Invariant] Colours are CSS-order hex (`#RGB`, `#RGBA`, `#RRGGBB`, `#RRGGBBAA`) and come out as
    constructor()
}

/**
 * Section routing, naming and the mapping file are described in `docs/guides/catalog/design-tokens.md`. [Invariant] Default names are the path joined with `-` and sanitised; one over 64 characters is reported unmapped. [Invariant] A whole-token alias becomes `{"ref": …}` when its target lands in the same section and every document holding the token aliases the same target (a document without the token does not count); `fontFamilies` and `transitions`, which have no ref form, and every other alias are resolved to values. [Invariant] A `transition` lands in `motion.defaultTransition` (path ending in `default`) or `motion.components.<name>.transition` (mapped to `transitions.<name>`); it names tokens, so each literal `duration` or `timingFunction` becomes a synthesized `<name>-duration` or `<name>-easing` token. [Recipe] Import a light/dark pair
 * 
 *  ```kotlin
 *  val result = DtcgImporter.import(Json.parseToJsonElement(lightJson), Json.parseToJsonElement(darkJson))
 *  if (result.ok) println(encodeThemeSpec(result.theme)) else result.errors.forEach(::println)
 *  ```
 */
object DtcgImporter {
    fun import(light: JsonElement, dark: JsonElement?, mapping: JsonElement?): ThemeImportResult
    constructor()
}

const val EXIT_IMPORT_ERRORS: Int

/**
 * Unmapped tokens and warnings alone do not change it.
 */
const val EXIT_OK: Int

const val EXIT_USAGE: Int

/**
 * plus one that counts the rest), formatted `"<path>: <message>"`. Unmapped tokens and warnings
 *  never make an import fail; only [errors] do.
 */
// [Invariant] [errors] includes what `validateThemeSpec` returns for [theme] (at most 100 errors
data class ThemeImportResult {
    val theme: ThemeSpec
    val unmapped: List<UnmappedToken>
    val warnings: List<String>
    val errors: List<String>
    val ok: Boolean
    constructor(theme: ThemeSpec, unmapped: List<UnmappedToken>, warnings: List<String>, errors: List<String>)
}

/**
 * [path] is the token's source path or name, prefixed with `"<light|dark>: "` when the problem is specific to one DTCG document.
 */
data class UnmappedToken {
    val path: String
    val reason: String
}

fun main(args: Array<String>): Unit

/**
 * (creating parent dirs).
 * 
 *  @return [EXIT_OK], [EXIT_IMPORT_ERRORS] or [EXIT_USAGE].
 */
// [SideEffects] Reads the input files and, only when the import has no errors, writes `--out`
fun runCli(args: Array<String>, out: PrintStream, err: PrintStream): Int

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
