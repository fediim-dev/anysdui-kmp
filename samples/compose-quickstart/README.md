# AnySDUI Compose Multiplatform Quickstart

A standalone Compose Multiplatform sample demonstrating multi-catalog Server-Driven UI (SDUI) rendering across Desktop (JVM) and Web (WasmJs) using AnySDUI SDK `1.0.0-alpha04`.

## Features

- **Multi-Catalog SDUI Registration**: Combines Material 3 layouts (`anysdui-compose-material3`), form inputs with validation checks (`anysdui-compose-basic`), interactive Vico charts (`anysdui-compose-charts`), and rich GitHub-flavored Markdown (`anysdui-compose-markdown`).
- **Strict Ingress Validation**: Validates all component trees and dynamic bindings using `SurfaceHost(ValidationMode.STRICT)`.
- **Offline A2UI v1.0 Fixtures**: Pre-bundled JSON fixtures (`fixture-form.json`, `fixture-analytics.json`, `fixture-brand.json`) allowing standalone execution without a live backend or API keys.
- **Dynamic Brand Theming**: Swaps live W3C DTCG design token themes (`Ocean` and `Terracotta`) with light and dark mode adaptation.
- **Zero-Credential Resolution**: Builds against this checkout's AnySDUI modules by default (an included build); `-PanysduiUseMaven=true` resolves the published `1.0.0-alpha04` from `mavenCentral()` (or `mavenLocal()`) instead. Neither needs private registry credentials or PATs.

## Quickstart Run Commands

The sample has no Gradle wrapper of its own; run these tasks from the repository root with `-p samples/compose-quickstart`:

### 1. Run Desktop Application

```bash
./gradlew -p samples/compose-quickstart run
```

### 2. Run Web Wasm Application

```bash
./gradlew -p samples/compose-quickstart wasmJsBrowserDevelopmentRun
```

### 3. Run Verification Tests

```bash
./gradlew -p samples/compose-quickstart jvmTest
```

## Architecture & Project Structure

- `src/commonMain/composeResources/files/`: Bundled catalog schemas, offline fixtures, and theme token specifications.
- `src/commonMain/kotlin/`: Core multiplatform `QuickstartApp` composable driving `SurfaceHost`, `SduiSurface`, and dynamic theme switching.
- `src/desktopMain/kotlin/`: Desktop JVM `Window` entry point.
- `src/wasmJsMain/kotlin/`: Web Wasm `ComposeViewport` entry point and host HTML.
- `src/jvmTest/kotlin/`: Compose UI verification test suite validating theme models, strict ingress schemas, and interactive surface workflows.
