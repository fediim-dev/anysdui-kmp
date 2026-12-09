# Installation & Setup Guide

The AnySDUI open-source SDK (`1.0.0-alpha05`) is published to **Maven Central** under `dev.fediim` (`Apache-2.0`). Zero GitHub PATs or private registry tokens are required to consume any published release.

## Prerequisites

*   **JDK 21**: Required for KSP compilation, Gradle builds, and Kotlin Multiplatform tooling.
*   **Kotlin Multiplatform / Compose Multiplatform**: Supported across **6 targets** (`Android`, `JVM`, `iosArm64`, `iosSimulatorArm64`, `JS`, `WasmJs`).
*   **Android SDK** *(optional)*: Needed when targeting Android or building Android samples such as `brand-chatbot` in [anysdui-samples](https://github.com/fediim-dev/anysdui-samples) (`ANDROID_HOME` configured).
*   **macOS on Apple silicon & Xcode** *(optional)*: Needed when compiling Apple targets (`iosArm64`, `iosSimulatorArm64`); Kotlin 2.5 has no Kotlin/Native host on Intel Macs.

## Using the Libraries (`1.0.0-alpha05`)

Add `mavenCentral()` to your consumer build and align library versions using `dev.fediim:anysdui-bom:1.0.0-alpha05`:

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
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha05")

kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-annotations")
                implementation("dev.fediim:anysdui-compose-material3")
                // Add other catalogs or agent modules as needed:
                // implementation("dev.fediim:anysdui-transport-ktor")
                // implementation("dev.fediim:anysdui-a2a")
            }
        }
    }
}

dependencies {
    add("kspCommonMainMetadata", anysduiBom)
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor")
}
```

For agent backends or JVM services that construct prompts and validate model responses without Compose, add `dev.fediim:anysdui-agent` (it brings `anysdui-protocol` and `anysdui-validation` without Compose or Ktor). See [Integrating agents with your infrastructure](../agent-sdk/integration.md) and [Kotlin Agent SDK](../agent-sdk/index.md).

!!! note "Optional: testing local builds"
    Local builds can be tested via `./gradlew publishToMavenLocal`. Releases live on `mavenCentral()`. See [Publishing & Consuming the Libraries](../guides/release/publishing.md).

### Published Maven Artifacts (21 Artifacts)

| Artifact | Category | Purpose |
|---|---|---|
| `dev.fediim:anysdui-bom` | BOM | Aligns all 20 published libraries at `1.0.0-alpha05` |
| `dev.fediim:anysdui-annotations` | Core | `@SduiComponent`, `@SduiCatalog`, `@SduiTheme`, `@SduiExample`, `@SduiUsage` |
| `dev.fediim:anysdui-processor` | Codegen | KSP processor generating `<Slug>Renderer`, `catalog.json`, `anysdui_types.<slug>.json`, `catalog.bundle.json` |
| `dev.fediim:anysdui-protocol` | Core | A2UI v1.0 wire models, JSON serializer (`A2uiJson`), `DataModel`, JSON Pointer |
| `dev.fediim:anysdui-validation` | Core | Schema model, `CatalogValidator`, `STRICT` checks, expression evaluator (no Compose/Ktor) |
| `dev.fediim:anysdui-runtime` | Core | `SurfaceHost`, `SduiSurface`, `CatalogRenderer`, `ThemeSpec`, `ActionInterceptor` |
| `dev.fediim:anysdui-transport-ktor` | Transport | Ktor WebSocket client transport with frame limits and circuit-breaker backoff |
| `dev.fediim:anysdui-a2a` | Transport | A2A v0.3 / v1.0 JSON-RPC and SSE client & models |
| `dev.fediim:anysdui-agent` | Agent SDK | Prompt generation, streaming Direct JSON parser, response validator & repair hints |
| `dev.fediim:anysdui-compose-testing` | Testing | `SduiTestController` and `SduiTestSurface` headless Compose test harness |
| `dev.fediim:anysdui-compose-foundation` | Catalog | Compose Foundation layout, text, image, surface, and modifier catalog |
| `dev.fediim:anysdui-compose-material` | Catalog | Material 2 component catalog |
| `dev.fediim:anysdui-compose-material3` | Catalog | Material 3 Expressive component catalog |
| `dev.fediim:anysdui-compose-basic` | Catalog | Upstream A2UI v1.0 basic component catalog |
| `dev.fediim:anysdui-compose-charts` | Catalog | Line, bar and pie charts and sparklines (Vico-backed) |
| `dev.fediim:anysdui-compose-cupertino` | Catalog | iOS-styled Cupertino widget catalog on Compose Foundation |
| `dev.fediim:anysdui-compose-markdown` | Catalog | GitHub Flavored Markdown & syntax-highlighted code catalog |
| `dev.fediim:anysdui-compose-mcp` | Catalog | A2UI v1.0 MCP catalog (`McpApp` sandboxed widget and MCP data functions) |
| `dev.fediim:anysdui-compose-media` | Catalog | `AudioPlayer` and `Video` extensions (AndroidX Media3 on Android; graceful fallback elsewhere) |
| `dev.fediim:anysdui-compose-3d` | Catalog | Interactive glTF / GLB 3D model viewer catalog |
| `dev.fediim:anysdui-compose-xr` | Catalog | Android XR spatial panels & orbiters (2D fallback on non-XR targets) |

### Companion Public SDK Modules (3 Unpublished Source Modules)

In addition to the 21 Maven artifacts, the open-source repository includes **3 companion modules** that are not published to Maven Central. Build them from source or wire them with a Gradle composite build (`includeBuild`). That makes **24 modules in total**:

| Module | Status | Purpose |
|---|---|---|
| `anysdui-theme-import` | Unpublished JVM tool | Converts W3C DTCG and AGenUI token files into AnySDUI `ThemeSpec` |
| `anysdui-agent-a2a` | Unpublished, experimental (publishing open under RFC-0008 AD-11) | A2A capability negotiation and response-part converter for `anysdui-agent` |
| `dokka-ai-doc-markers` | Unpublished build-only Dokka plugin | Hides ai-doc KDoc markers in the API reference |

## Building the Open-Source SDK

To build and verify the 24 open-source SDK modules from a checkout of this repository:

```bash
# Run CI unit tests & protocol/catalog checks across SDK modules
make test-ci

# Run the full local verification suite (tests, docs, guards)
make verify

# Publish all 21 artifacts to your local ~/.m2 repository for testing
./gradlew publishToMavenLocal
```

The samples live in [anysdui-samples](https://github.com/fediim-dev/anysdui-samples) and resolve these artifacts from `mavenLocal()` until AnySDUI is on Maven Central. To build or test the design-system chatbot sample, from a clone of anysdui-samples:

```bash
./gradlew -p brand-chatbot :chat-agent:test
```

## Running the Backend Server

The visual **AnySDUI Studio** editor, collaborative room & pairing server (`anysdui-server`), companion client apps, and Figma plugin pipeline are commercial products distributed separately from the open-source SDK:

*   **Try it live immediately (free BYOK demo):** Open **[studio.anysdui.dev](https://studio.anysdui.dev)** in your browser and supply your own Gemini, Anthropic, or OpenAI key per turn (no server installation needed).
*   **Self-host in your VPC / Kubernetes:** Commercial **Self-Hosted Studio Pro** ships hardened Docker images (`anysdui-server` and `anysdui-web`) configured via environment variables. See [Docker Deployment](docker.md), Server Configuration, and [Pricing & Licensing](https://anysdui.dev/pricing.html).

## Running Tests

### Run the SDK Verification List

Run unit, protocol, and catalog conformance suites without launching emulators:

```bash
make test-ci
```

### Run Module-Specific Tests

Use standard Gradle commands on any open-source SDK module:

```bash
# Protocol, runtime, and validation
./gradlew :anysdui-protocol:jvmTest :anysdui-validation:jvmTest :anysdui-runtime:jvmTest

# KSP processor and test kit
./gradlew :anysdui-processor:test :anysdui-compose-testing:jvmTest

# Compose catalogs
./gradlew :anysdui-compose-foundation:jvmTest :anysdui-compose-material3:jvmTest :anysdui-compose-basic:jvmTest

# Agent SDK & companion A2A adapter
./gradlew :anysdui-agent:jvmTest :anysdui-agent-a2a:jvmTest

# Documentation strict build & Mermaid diagram checks
make docs-check
```

## Next Steps

Follow the [Quickstart](quickstart.md) to wire AnySDUI into your project or explore the [Design-System Chatbot Tutorial](../tutorials/design-system-chatbot.md).
