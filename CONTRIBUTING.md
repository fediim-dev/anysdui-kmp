# Contributing to AnySDUI

Thank you for your interest in contributing to AnySDUI (`fediim-dev/anysdui-kmp`), an Apache 2.0 Kotlin Multiplatform and Jetpack Compose Server-Driven UI (A2UI v1.0) SDK.

## Prerequisites

- **JDK 21** (all Gradle modules emit JVM 21 bytecode).
- **Android SDK** (`compileSdk` 37, `minSdk` 28) if building Android targets.
- **Xcode / macOS** if compiling or testing Apple (`iosArm64`, `iosSimulatorArm64`) targets.
- **Node.js / Chromium** (if running Kotlin/JS or WasmJs browser tests) and **Python / MkDocs** (`pip install -r docs/requirements.txt` or project venv) if editing documentation under `docs/`.

## Public SDK Module Layout (24 Modules)

### Published Maven Artifacts (`dev.fediim:*`, 19 Code Modules + 1 BOM)

| Category | Module | Role |
|---|---|---|
| Core & Codegen | `anysdui-annotations` | `@SduiCatalog`, `@SduiComponent`, `@SduiProp`, `@SduiEvent`, and `@AnysduiInternalApi` annotations |
| Core & Codegen | `anysdui-processor` | JVM KSP processor emitting deterministic renderers, `catalog.bundle.json`, and `<slug>.generation-profile.json` |
| Protocol & Safety | `anysdui-protocol` | Stable A2UI v1.0 wire models and strict JSON serializers |
| Protocol & Safety | `anysdui-validation` | Catalog validation (`STRICT` / `LENIENT`), JSON/recursion depth guards, `SafeRegex`, and expression evaluator |
| Protocol & Safety | `anysdui-runtime` | Compose `SurfaceHost`, `DataModel` (RFC 6901 JSON Pointer), action dispatch, and `ModelSourcePolicy` |
| Transport & Agents | `anysdui-transport-ktor` | Ktor WebSocket & HTTP/SSE transport implementation |
| Transport & Agents | `anysdui-a2a` | Agent-to-Agent (A2A 0.3 / 1.0 JSON-RPC + SSE) client extension (`https://a2ui.org/a2a-extension/a2ui/v1.0`) |
| Transport & Agents | `anysdui-agent` | Headless Kotlin agent SDK (protocol + validation + skills, without Compose or Ktor dependencies) |
| Catalogs (UI) | `anysdui-compose-foundation` | Core Compose layout and widget catalog (`Row`, `Column`, `Box`, etc.) |
| Catalogs (UI) | `anysdui-compose-material` | Material 2 catalog bindings |
| Catalogs (UI) | `anysdui-compose-material3` | Material 3 catalog bindings |
| Catalogs (UI) | `anysdui-compose-basic` | Standard A2UI basic catalog implementation |
| Catalogs (UI) | `anysdui-compose-charts` | Chart components powered by Vico (`com.patrykandpatrick.vico:compose`) |
| Catalogs (UI) | `anysdui-compose-cupertino` | Cupertino / iOS-styled Compose foundation components |
| Catalogs (UI) | `anysdui-compose-markdown` | GitHub Flavored Markdown & code-highlighting catalog (`org.jetbrains:markdown`, `dev.snipme:highlights`) |
| Catalogs (UI) | `anysdui-compose-media` | Optional `Video` and `AudioPlayer` catalog (Android Media3 ExoPlayer + bounded placeholders elsewhere) |
| Catalogs (UI) | `anysdui-compose-3d` | 3D viewport catalog powered by SceneView / Filament (`io.github.sceneview:sceneview-compose`) |
| Catalogs (UI) | `anysdui-compose-xr` | Android XR spatial components (`androidx.xr.compose`, `androidx.xr.scenecore`) |
| Testing & BOM | `anysdui-compose-testing` | Compose UI test harness for custom and built-in catalogs |
| Testing & BOM | `anysdui-bom` | `pom`-packaged Bill of Materials aligning all 19 published library coordinates |

### Companion Public Modules (4 Modules)

- `anysdui-theme-import`: JVM CLI tool for importing DTCG and Figma token exports into AnySDUI themes.
- `sample-designsystem`: Reference KMP design-system catalog demonstrating `@SduiCatalog` / `@SduiComponent` KSP integration.
- `anysdui-compose-mcp`: Compose host bridge and sandboxed UI primitives for MCP Apps.
- `anysdui-agent-a2a`: Adapter conversions mapping `anysdui-agent` capabilities/parts to `anysdui-a2a` wire types.

> **API Dependency Rule:** Any type exposed on a published module's public surface—including types referenced by KSP-generated renderers—must be declared as an `api` dependency rather than `implementation` so external consumers' POM graphs compile cleanly.

## Building, Testing & Verification

### Standard Checks

Run the full verification suite before opening a pull request:

```bash
./gradlew check
```

To build and test a single module quickly (for example, `anysdui-validation` or `anysdui-runtime`):

```bash
./gradlew :anysdui-validation:jvmTest
./gradlew :anysdui-runtime:jvmTest
```

To publish artifacts locally for end-to-end consumer testing:

```bash
./gradlew publishToMavenLocal
```

### Binary Compatibility (`checkKotlinAbi`)

Every published code module uses Kotlin's built-in `abiValidation` (Kotlin 2.4.0) with `@AnysduiInternalApi` declarations excluded from public API stability guarantees.

1. Verify committed ABI reference dumps match your changes:
   ```bash
   ./gradlew checkKotlinAbi
   ```
2. If your PR intentionally adds, removes, or changes public API declarations:
   ```bash
   ./gradlew updateKotlinAbi
   ```
   Commit the updated ABI dump files in the same PR and clearly explain the compatibility impact in your PR description.

### KSP `@SduiComponent` Regeneration

Catalog schemas (`catalog.bundle.json`), generation profiles (`<slug>.generation-profile.json`), and typed component dispatchers are generated at compile time via KSP (`anysdui-processor`).

Whenever you add or modify `@SduiCatalog`, `@SduiComponent`, `@SduiProp`, `@SduiEvent`, or `@SduiDataModel` declarations:

```bash
./gradlew kspCommonMainKotlinMetadata
```

Never edit generated files under `build/generated/ksp/` manually. If a checked-in contract artifact under `contract/` depends on KSP output, regenerate it and verify there is no uncommitted drift.

### Documentation Checks

If you edit anything under `docs/` or `mkdocs.yml`, verify the site builds cleanly with strict link and asset validation:

```bash
mkdocs build --strict
```

## Pull Request Guidelines

1. **Discuss large changes early:** Open an issue before starting major protocol, catalog, or public API changes.
2. **Keep PRs focused:** One logical change or bug fix per PR, with unit/UI tests covering new behavior and edge cases.
3. **Preserve module boundaries:** Keep `anysdui-protocol` and `anysdui-validation` free of Compose UI dependencies, keep `anysdui-agent` free of Compose and Ktor, and do not introduce unapproved runtime dependencies into published modules.
4. **No secrets:** Never commit API keys, personal tokens, credentials, or local environment overrides (`local.properties`).
5. **Follow existing style:** Keep code explicit, documented on public APIs (contracts and invariants, not trivial restatements), and formatted to match the project style.

## Contributor Licensing & Open-Core Terms

AnySDUI (`fediim-dev/anysdui-kmp`) is licensed under the **Apache License, Version 2.0** (see [`LICENSE`](LICENSE)).

Under **Section 5 ("Submission of Contributions")** of the Apache License, Version 2.0, AnySDUI operates on an **inbound = outbound** licensing model:

- Unless you explicitly state otherwise in writing (by conspicuously marking a submission `"Not a Contribution"`), any Contribution intentionally submitted by you (via pull request, patch, issue comment, or other repository channel) for inclusion in AnySDUI is governed by the terms and conditions of the **Apache License, Version 2.0**, without any additional terms or conditions.
- By submitting a Contribution, you represent that you are legally entitled to grant Fediim and all downstream recipients the perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable copyright license (Apache 2.0 Section 2) and patent license (Apache 2.0 Section 3) to reproduce, prepare Derivative Works of, publicly display, publicly perform, sublicense, and distribute your Contribution and Derivative Works.
- **Commercial Studio / Cloud Compatibility:** The Apache 2.0 license grants Fediim the rights to incorporate, bundle, distribute, and host your Contribution in both the open-source Apache 2.0 AnySDUI SDK and Fediim's commercial offerings—including proprietary AnySDUI Studio, AnySDUI Cloud, and enterprise editions or hosted services—while you retain copyright ownership of your original Contribution and the open-source SDK remains available under Apache 2.0.
