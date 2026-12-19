# Module Context: anysdui-processor
KSP2 processor emitting catalog.json and renderer glue.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.processor.AnySduiProcessor — Compiles `@SduiComponent` composables into A2UI catalog definitions and per-catalog extension type schemas. (anysdui-processor/src/main/kotlin/dev/fediim/anysdui/processor/AnySduiProcessor.kt:37-137)
class dev.fediim.anysdui.processor.AnySduiProcessorProvider — KSP entry point registered through `META-INF/services`; apply it with `ksp(...)` rather than instantiating it. (anysdui-processor/src/main/kotlin/dev/fediim/anysdui/processor/AnySduiProcessor.kt:146-150)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.processor

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated

/**
 * Emits `catalog.json`, `anysdui_types.<slug>.json` and one `examples/<name>.json` per
 *  `@SduiExample` under commonMain resources, where slug is the `anysdui.catalogSlug` KSP option or,
 *  without it, derived from the catalog's URN id. Threading: single-threaded symbol processing per
 *  KSP round. [Invariant] Emits exactly one `anysdui_types.<catalog-slug>.json` whose `$id` matches
 *  its file name. [Anti-Pattern] Do not run concurrently across multiple modules into the same
 *  output directory.
 */
class AnySduiProcessor : SymbolProcessor {
    override fun process(resolver: Resolver): List<KSAnnotated>
    constructor(environment: SymbolProcessorEnvironment)
}

/**
 * Returns a new [AnySduiProcessor] per KSP run, which reads the `anysdui.*` KSP options (`catalogId`, `catalogSlug`, `libraryVersion`, `schemaStyle`, `componentWeight`, `componentModifier`, `instructions`, `functionSets`, `includeCatalogs`, `themeObjects`, `animatesInternally`, `animatedFloats`).
 */
class AnySduiProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor
    constructor()
}

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
