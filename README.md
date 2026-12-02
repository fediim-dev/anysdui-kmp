# AnySDUI for Kotlin Multiplatform

[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![Maven Central](https://img.shields.io/badge/maven%20central-1.0.0--alpha04-ff4f8b)](https://central.sonatype.com/namespace/dev.fediim)
[![KMP Targets](https://img.shields.io/badge/KMP-6%20targets%20(Android%20%7C%20JVM%20%7C%20iOS%20%7C%20JS%20%7C%20WasmJs)-7F52FF)](#supported-targets)
[![Protocol](https://img.shields.io/badge/A2UI-v1.0%20%2B%20A2A-2ea44f)](docs/reference/a2ui-conformance.md)

**AnySDUI** turns any Kotlin Multiplatform or Jetpack Compose design system into an **A2UI v1.0** server-driven UI renderer and **Agent-to-UI** platform. Annotate your existing `@Composable` components once, let KSP generate a type-safe renderer and JSON schema at compile time, and stream validated layouts from Kotlin or A2A agents across mobile, desktop, and web.

> **Live Hosted Studio Demo (BYOK):** Try generating screens and previewing live A2UI surfaces in the browser without installing anything at **[studio.anysdui.dev](https://studio.anysdui.dev)** (bring your own Gemini, Anthropic, or OpenAI key over TLS — keys are never stored server-side).

> **Alpha release:** `1.0.0-alpha04` is an early pre-release published to **Maven Central**. [Public APIs may still evolve between alpha cuts](COMPATIBILITY.md).

---

## 30-Second Quickstart (Zero Tokens / No PAT Required)

All published `dev.fediim` libraries resolve directly from `mavenCentral()`. Use the BOM so every AnySDUI dependency aligns to `1.0.0-alpha04`:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts (KMP shared module)
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha04")

kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-annotations")
                implementation("dev.fediim:anysdui-compose-material3")
                // Or pick anysdui-compose-foundation, anysdui-compose-basic, anysdui-compose-charts, etc.
            }
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:yourco:designsystem")
    arg("anysdui.libraryVersion", "1.0.0")
}

dependencies {
    add("kspCommonMainMetadata", anysduiBom)
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor")
}
```

> Looking for unreleased CI builds? See the optional GitHub Packages `-SNAPSHOT` setup note in [Installation](docs/get-started/install.md).

---

## Published Artifacts (`1.0.0-alpha04`)

All **21 Maven artifacts** (`20` libraries + `anysdui-bom`) are published to Maven Central under `dev.fediim` (`Apache-2.0`):

### Core, Agent SDK & Transports

| Artifact | Purpose |
|---|---|
| `dev.fediim:anysdui-bom` | Version-alignment BOM for all 20 published AnySDUI libraries |
| `dev.fediim:anysdui-annotations` | Compile-time annotations (`@SduiComponent`, `@SduiCatalog`, `@SduiTheme`, `@SduiExample`, `@SduiUsage`) |
| `dev.fediim:anysdui-processor` | KSP generator emitting `<Slug>Renderer`, `catalog.json`, `anysdui_types.<slug>.json`, and `catalog.bundle.json` |
| `dev.fediim:anysdui-protocol` | A2UI v1.0 wire DTOs, JSON codec (`A2uiJson`), `DataModel`, and RFC 6901 JSON Pointer engine |
| `dev.fediim:anysdui-validation` | Catalog schema model, `STRICT` validator, and expression checks (zero Compose or Ktor deps) |
| `dev.fediim:anysdui-runtime` | `SurfaceHost`, `SduiSurface`, `CatalogRenderer`, `ThemeSpec`, and `ActionInterceptor` |
| `dev.fediim:anysdui-transport-ktor` | Ktor WebSocket client transport with bounded frames, headers redaction, and backoff |
| `dev.fediim:anysdui-a2a` | A2A v0.3 / v1.0 JSON-RPC + SSE client and wire models |
| `dev.fediim:anysdui-agent` | Kotlin Agent SDK (capability negotiation, prompts, streaming Direct JSON parser, repair validation) |
| `dev.fediim:anysdui-compose-testing` | `SduiTestController` and `SduiTestSurface` for headless Compose UI tests |

### Official Compose Catalogs & Renderers (11 Modules)

| Artifact | Purpose |
|---|---|
| `dev.fediim:anysdui-compose-foundation` | Core Compose Foundation layout, typography, image, spacer, and modifier catalog |
| `dev.fediim:anysdui-compose-material` | Material 2 component catalog |
| `dev.fediim:anysdui-compose-material3` | Material 3 Expressive component catalog |
| `dev.fediim:anysdui-compose-basic` | Upstream A2UI v1.0 basic catalog for portable cross-renderer agents |
| `dev.fediim:anysdui-compose-charts` | Charts catalog (`LineChart`, `BarChart`, `PieChart` and `Sparkline`, drawn with Vico) |
| `dev.fediim:anysdui-compose-cupertino` | iOS-styled Cupertino component catalog built on Compose Foundation |
| `dev.fediim:anysdui-compose-markdown` | GitHub Flavored Markdown and syntax-highlighted code catalog |
| `dev.fediim:anysdui-compose-mcp` | A2UI v1.0 MCP catalog (`McpApp` sandboxed widget and MCP data functions) |
| `dev.fediim:anysdui-compose-media` | Native `AudioPlayer` and `Video` player catalog extensions (AndroidX Media3 on Android; graceful fallback elsewhere) |
| `dev.fediim:anysdui-compose-3d` | Interactive glTF / GLB 3D model viewer catalog |
| `dev.fediim:anysdui-compose-xr` | Android XR spatial panel & orbiter catalog (with 2D fallback on non-XR targets) |

### Companion Open-Source SDK Modules (Repository Source)

The public SDK repository also exports **4 modules that are not published** to Maven Central. Build them from source or through a Gradle composite build (`includeBuild`). That makes **25 exported modules**: the 21 published artifacts above plus these 4.

| Module | Status | Purpose |
|---|---|---|
| `anysdui-agent-a2a` | Exported, unpublished (experimental, no ABI guarantee); publishing is open under RFC-0008 AD-11 | A2A capability and response-part adapter bridging `anysdui-agent` with `anysdui-a2a` |
| `anysdui-theme-import` | Exported, unpublished JVM tool | CLI and library converting W3C DTCG and AGenUI design tokens into AnySDUI `ThemeSpec` |
| `sample-designsystem` | Exported, unpublished sample | Annotated multiplatform showcase design system (`CatalogRegistration` + theming reference) |
| `dokka-ai-doc-markers` | Exported, unpublished build-only Dokka plugin | Hides ai-doc KDoc markers in the generated API reference |

---

## Supported Targets

<a id="supported-targets"></a>
Core runtime, protocol, validation, agent SDK, and catalogs support **6 Kotlin Multiplatform targets**:

- **Android** (`android`)
- **JVM Desktop & Server** (`jvm`)
- **iOS Devices** (`iosArm64`)
- **iOS Apple Silicon Simulator** (`iosSimulatorArm64`)
- **Web JS** (`js` Browser)
- **Web Wasm** (`wasmJs` Browser)

> Note: `anysdui-processor` runs on JVM (KSP), and `anysdui-compose-media` / `anysdui-compose-xr` bundle Android-specific Media3 / Jetpack XR engines on `android` with safe non-Android fallbacks.

---

## Standalone Sample: Brand Chatbot

See AnySDUI wrap an unannotated design system, serve an agent with `anysdui-agent`, and render A2UI responses in a Compose chat app in [`samples/brand-chatbot`](samples/brand-chatbot/README.md) (walkthrough: [Design-System Chatbot Tutorial](docs/tutorials/design-system-chatbot.md)).

Run against published `1.0.0-alpha04` artifacts from Maven Central (`ANDROID_HOME` configured for Android modules):

```bash
# Verify agent unit tests & tutorial snippets
./gradlew -p samples/brand-chatbot :chat-agent:test -PanysduiUseMaven=true

# Start the local agent server (offline scripted model by default; optional ANTHROPIC_API_KEY)
./gradlew -p samples/brand-chatbot :chat-agent:run -PanysduiUseMaven=true

# Build the Android chat app
./gradlew -p samples/brand-chatbot :chat-app:assembleDebug -PanysduiUseMaven=true
```

Omit `-PanysduiUseMaven=true` when running inside a clone of this repository to resolve modules directly from the working tree via composite build. Explore all public samples in [`samples/README.md`](samples/README.md).

---

## AnySDUI Studio Cloud, Self-Hosted Pro & Integration Sprints

The open-source AnySDUI SDK (these 25 modules under Apache 2.0) gives you the full runtime, KSP compiler, A2UI/A2A protocols, Compose catalogs, and Kotlin Agent SDK. Teams that also want a visual AI screen builder, collaborative device rooms, share links, and Figma-to-device workflows can choose from:

- **Hosted BYOK Studio Demo (Free):** [studio.anysdui.dev](https://studio.anysdui.dev) — instant browser workspace using your own model API key.
- **AnySDUI Studio Cloud Pro:** Managed workspace, persistent screen library, team collaboration rooms, and hosted design-to-device sharing.
- **Self-Hosted Studio Pro:** Commercial Docker distribution (`anysdui-server`, `anysdui-web`, and enterprise Figma plugin pipeline) deployed inside your own VPC / Kubernetes cluster ([Docker Deployment Guide](docs/get-started/docker.md)).
- **Integration Sprints & Maintainer Retainers:** Hands-on *Design-System-to-AI-Catalog* sprints, *Agent-to-Mobile/Web* production pilots, and SLA maintainer retainers.

Compare plans and book an integration sprint at **[anysdui.dev/pricing.html](https://anysdui.dev/pricing.html)**.

---

## Documentation

- [Getting Started](docs/get-started/index.md) · [Installation](docs/get-started/install.md) · [Quickstart](docs/get-started/quickstart.md) · [Samples](docs/get-started/samples.md)
- [How AnySDUI Works](docs/get-started/how-it-works.md)
- [Developer Guides](docs/guides/index.md) & [Playground / Studio Overview](docs/guides/tools/playground.md)
- [Kotlin Agent SDK](docs/agent-sdk/index.md) & [Infrastructure Integration](docs/agent-sdk/integration.md)
- [A2UI v1.0 Conformance](docs/reference/a2ui-conformance.md) & [Roadmap](docs/roadmap.md)
- [Changelog](CHANGELOG.md) & [Compatibility policy](COMPATIBILITY.md)

---

## Contributing

Contributions to the open-source SDK are welcome! Start with [Development](docs/project/development.md) for repository layout, SDK tests (`make verify`, `make docs-check`), and architectural rules in [`CONSTRAINTS.md`](CONSTRAINTS.md).

---

## License

| Component | License |
|---|---|
| AnySDUI SDK modules | [Apache License 2.0](LICENSE) |
| Third-party runtime dependencies | Apache License 2.0; each is attributed in [`NOTICE`](NOTICE) |

An app that bundles the SDK keeps the [`NOTICE`](NOTICE) attributions in its open-source notices (Apache 2.0 §4(d)).
