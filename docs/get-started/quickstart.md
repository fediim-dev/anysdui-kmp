---
description: Integrate AnySDUI 1.0.0-alpha06 from Maven Central in a KMP/Compose project and preview surfaces in Studio Demo or the brand-chatbot sample.
---

# Quickstart

Choose your starting point:

1. **Consume the libraries** (`dev.fediim:anysdui-bom:1.0.0-alpha06`) directly from `mavenCentral()` in your Kotlin Multiplatform or Android app.
2. **Try the visual Studio & standalone chatbot** — prototype screens immediately in the **[Live Hosted BYOK Studio Demo](https://studio.anysdui.dev)** or run the end-to-end `brand-chatbot` app from [anysdui-samples](https://github.com/fediim-dev/anysdui-samples).

<figure>
<img src="../../assets/media/counter-web-light.png" alt="AnySDUI Studio showing a profile card with an Increment button and a count that rises to 3, light theme">
<figcaption>The counter scenario: the Increment button updates the count over the live WebSocket. (light theme)</figcaption>
</figure>

## Before you start

Install **JDK 21** (set `JAVA_HOME`). No GitHub PAT or private registry credential is required for `1.0.0-alpha06`.

When running the standalone Android sample (`brand-chatbot`), also set `ANDROID_HOME` to your Android SDK location.

## 1. Consuming the published libraries

### Install

Add `mavenCentral()` (plus `google()` for AndroidX/Compose dependencies) to `settings.gradle.kts`, then declare `dev.fediim:anysdui-bom:1.0.0-alpha06` in your module's `build.gradle.kts`:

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
// build.gradle.kts (KMP common module)
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha06")

kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-annotations")
                implementation("dev.fediim:anysdui-compose-foundation")
                // Or choose anysdui-compose-material3, anysdui-compose-foundation, etc.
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

!!! note "Optional: testing local or `-SNAPSHOT` builds"
    Unpublished CI `-SNAPSHOT` builds are hosted on GitHub Packages (`read:packages` token required), or you can run `./gradlew publishToMavenLocal` in a checkout and add `mavenLocal()`. See [Installation](install.md) and [Publishing & Consuming the Libraries](../guides/release/publishing.md).

### Use

1. Annotate one `@Composable` with `@SduiComponent` (`anysdui-annotations`) and compile once so KSP generates `<Slug>Renderer` (`anysdui-processor`), or register a prebuilt catalog such as `Material3Renderer` / `FoundationRenderer`.
2. Create a `SurfaceHost` with a `CatalogRegistration` list (`ValidationMode.STRICT`), feed incoming A2UI v1.0 JSON messages (`A2uiJson.decodeFromString<A2uiMessage>(...)`), and render with `SduiSurface(host, surfaceId)`:

```kotlin
val host = remember {
    SurfaceHost(
        registrations = listOf(CatalogRegistration(MyRenderer, myValidator)),
        validationMode = ValidationMode.STRICT,
    )
}
SduiSurface(host = host, surfaceId = "main")
```

For an agent backend in Kotlin, add `dev.fediim:anysdui-agent` (from the same BOM) to generate catalog prompts, parse streaming `<a2ui-json>` model output, and validate surfaces before sending them to clients.

### Test

Use `dev.fediim:anysdui-compose-testing` (`SduiTestController`, `SduiTestSurface`) in JVM or Android Compose unit tests to render surfaces headlessly and assert zero `controller.errors`.

From a repository checkout, run the core SDK tests without opening an emulator:

```bash
./gradlew :anysdui-runtime:jvmTest :anysdui-validation:jvmTest :anysdui-agent:jvmTest
```

## 2. Live Hosted Studio Demo & Chatbot Sample

### Try the Hosted BYOK Studio Demo

Open **[studio.anysdui.dev](https://studio.anysdui.dev)** in your browser to author screens with AI (using your own Gemini, Anthropic, or OpenAI key per request), switch catalogs, share preview links, and export JSON payloads — zero local server setup required.

For production teams needing private cloud deployment (`anysdui-server` + `anysdui-web` in your own VPC) or Figma pipeline automation, see [Studio Cloud & Self-Hosted Studio Pro](https://anysdui.dev/pricing.html) and [Docker Deployment](docker.md).

### Run the Brand Chatbot Sample

Run the complete end-to-end sample (`acme-sdui` + `anysdui-agent` + Compose Android chat app) against `1.0.0-alpha06` artifacts. Clone [anysdui-samples](https://github.com/fediim-dev/anysdui-samples) and run these from its root. Until AnySDUI is on Maven Central, run `make publish-local` in this repository first; the samples then resolve the artifacts from `mavenLocal()`.

```bash
./gradlew -p brand-chatbot :chat-agent:test
./gradlew -p brand-chatbot :chat-app:assembleDebug
```

Walk through every line of code in the [Design-System Chatbot Tutorial](../tutorials/design-system-chatbot.md), or explore [All Samples](samples.md).
