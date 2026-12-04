# Publishing & Consuming the Libraries

The AnySDUI libraries publish as Apache 2.0 Maven artifacts under the `dev.fediim` group:

- **Tagged releases (`1.0.0-alpha04+`):** signed and published to **Maven Central** (`mavenCentral()`, no credentials needed for consumers) (see [Maven Central](#maven-central)).
- **Local testing:** local builds publish to **mavenLocal**.

The server and the web Studio ship as container images on GHCR instead: see [Run the backend with Docker](../../get-started/docker.md). The rules behind this are in [`CONSTRAINTS.md` C7](https://github.com/fediim-dev/anysdui-kmp/blob/main/CONSTRAINTS.md).

---

## Coordinates

All artifacts share the group `dev.fediim` and the version in `VERSION_NAME` in the root `gradle.properties`; the release version for Maven Central is `1.0.0-alpha04`. An alpha (`1.0.0-alphaNN`) makes no binary-compatibility promise: public APIs may change between alphas.

| Artifact | Purpose | Targets |
|---|---|---|
| `anysdui-annotations` | `@SduiComponent`, `@SduiCatalog`, `@SduiTheme` and friends; zero dependencies | Android, JVM, JS, WasmJs, iosArm64, iosSimulatorArm64 |
| `anysdui-protocol` | A2UI v1.0 envelopes, DTOs and serializers | same |
| `anysdui-validation` | The catalog model (`RcCatalog`), the catalog and message validators (`CatalogValidator`, `CompositeCatalogValidator`), the expression evaluator, the checks evaluator (`ChecksEvaluator`, `CheckScope`), the modifier model, the theme model (`ThemeSpec`), the function registry (`FunctionRegistry`, `FunctionHost`) and the catalog registration (`CatalogRegistration`, `CatalogIdentity`); no Compose, no Ktor ([RFC-0009](../../rfc/0009-runtime-logic-ui-separation.md)) | same |
| `anysdui-runtime` | `SduiSurface`, `SurfaceHost`, data model, rendering, the `SduiTransport` interface; brings `anysdui-validation`; no Ktor | same |
| `anysdui-transport-ktor` | `WebSocketTransport`: the runtime's WebSocket transport on the Ktor client | same |
| `anysdui-a2a` | A2A 0.3 and 1.0 wire models, A2UI extension helpers and the A2A client over Ktor ([RFC-0004](../../rfc/0004-a2ui-v1-conformance-and-a2a.md) B.2) | same |
| `anysdui-agent` | The Kotlin agent SDK for A2UI v1.0: catalog negotiation, prompt snippet, Direct JSON parsing with streaming, renderer-grade validation, skill generation ([guide](../../agent-sdk/index.md), [RFC-0008](../../rfc/0008-kotlin-agent-sdk.md)) | same |
| `anysdui-processor` | KSP processor that generates renderers, `catalog.json`, `anysdui_types.<catalog-slug>.json` and `<catalog-slug>.generation-profile.json` | JVM (KSP classpath) |
| `anysdui-compose-foundation` | Compose Foundation catalog | Android, JVM, JS, WasmJs, iosArm64, iosSimulatorArm64 |
| `anysdui-compose-material` | Compose Material (M2) catalog | same |
| `anysdui-compose-material3` | Compose Material3 catalog | same |
| `anysdui-compose-3d` | `Model3D` catalog ([RFC-0001](../../rfc/0001-3d-model-rendering.md)) | same |
| `anysdui-compose-basic` | The A2UI v1.0 basic catalog in Material 3 style ([RFC-0004](../../rfc/0004-a2ui-v1-conformance-and-a2a.md) A.7), all 18 components | same |
| `anysdui-compose-charts` | `LineChart`, `BarChart`, `PieChart` and `Sparkline` drawn with Vico ([usage](../catalogs/charts.md#the-charts-catalog)) | same |
| `anysdui-compose-cupertino` | `CupertinoSwitch`, `CupertinoSegmentedControl`, `CupertinoSlider`, `CupertinoButton`, `CupertinoActivityIndicator`, `CupertinoAlertDialog`, `CupertinoNavigationBar`, `CupertinoToolbar`, `CupertinoTabBar`, `CupertinoTabBarItem`, `CupertinoBadge`, `CupertinoBadgedBox`, `CupertinoSidebar`, `CupertinoSidebarItem`, `CupertinoModalSidebar`, `CupertinoListRow`, `CupertinoPullDownMenu`, `CupertinoPullDownMenuItem`, `CupertinoSheet`, `CupertinoTooltipBox`, `CupertinoTooltip`, `CupertinoToast`, `CupertinoToastHost`, `CupertinoProgressView`, `CupertinoMultiSegmentedControl`, `CupertinoFloatingButton`, `CupertinoChip` and `CupertinoScaffold` drawn with Compose foundation ([usage](../catalogs/cupertino.md#the-cupertino-catalog)) | same |
| `anysdui-compose-markdown` | The `Markdown` component and the `Markdown` composable: GFM headings, lists, task lists, quotes, code, tables and links ([usage](../catalogs/markdown.md#the-markdown-catalog)) | same |
| `anysdui-compose-mcp` | The `McpApp` component and MCP data functions (`callMcpTool`, `transformData`, `updateDataModel`, `split`, `regexCapture`) ([usage](../catalogs/mcp.md#the-mcp-catalog)) | same |
| `anysdui-compose-media` | Players for the basic catalog's `Video` and `AudioPlayer`: Media3 on Android, AVPlayer on iOS, HTML elements on the web ([usage](../catalogs/media.md#the-media-players)) | same |
| `anysdui-compose-testing` | The test kit for catalog components: `SduiTestController`, stubs by id and by component name, and `SduiTestSurface` that fails the test on a render error; on Compose `ui-test` ([usage](../catalog/testing.md#testing-catalog-components)) | same |
| `anysdui-compose-xr` | `XrSpatialSurface` and `XrOrbiter`: Android XR spatial panels and orbiters, 2D fallbacks on every other target ([usage](../catalogs/xr.md#the-xr-catalog), [RFC-0013](../../rfc/0013-spatial-computing-and-xr.md)) | same |
| `anysdui-bom` | The bill of materials: a pom-packaged platform that constrains each library above to this version, so you write the version once. It has no code, sources jar or javadoc jar, and publishes a POM and Gradle module metadata | none |

`sample-designsystem`, `anysdui-theme-import`, `anysdui-agent-a2a` are not published.

Things a consumer should know:

- Each catalog exposes `anysdui-runtime` as an `api` dependency, because its generated `*Renderer` object implements `CatalogRenderer`. Depending on a catalog is enough to use its renderer. A module exposes as `api` every dependency whose types its public signatures name (Compose runtime, UI and foundation, Material3, coroutines, `anysdui-annotations` where the dump names them); the others stay `implementation`.
- `anysdui-compose-material3` depends on `org.jetbrains.compose.material3:material3` **1.12.0-alpha03**. There is no stable Material3 at or above that line yet, so consumers inherit a pre-release dependency.
- `anysdui-compose-basic` depends on `org.jetbrains.compose.material:material-icons-extended` **1.7.3** for the catalog's 59 icon names, so the full Material icon set is on your classpath unless your build shrinks it. `Video` and `AudioPlayer` draw a labelled placeholder unless the app adds `anysdui-compose-media`.
- `anysdui-compose-media` depends (`implementation`, Android only) on `androidx.media3:media3-exoplayer` and `media3-ui` **1.11.1**; no other module or platform carries Media3.
- `anysdui-compose-basic` loads `Image.url` itself, so it depends on `io.ktor:ktor-client-core` and one Ktor engine per target (OkHttp on Android and Desktop, Darwin on iOS, Js on JS and WasmJs), and on `org.jetbrains.compose.components:components-resources` for decoding (`implementation`). `ktor-client-core` is `api`, because the `@AnysduiInternalApi` seam `LocalImageHttpClient` names `HttpClient`; no resources type is on its public API. `Image` fetches nothing until the app allows an origin, and Markdown images (opt-in) accept any public https URL on Android and Desktop, and only allowed origins on iOS and Web ([usage](../client/multiple-catalogs.md#loading-images)).
- `anysdui-validation` exposes `anysdui-protocol` and kotlinx-serialization-json as `api` and depends on nothing else: a server or an agent that only validates takes it without Compose on its classpath. Its Kotlin packages are `dev.fediim.anysdui.validation`, `.validation.validation` and `.validation.catalog`, none shared with `anysdui-runtime`. `anysdui-runtime` exposes it as `api`, so a consumer of the runtime or of a catalog sees the same types as before and declares nothing new. Declarations marked `@AnysduiInternalApi` are shared between AnySDUI's modules and are not API.
- `anysdui-transport-ktor` exposes `anysdui-runtime` and `io.ktor:ktor-client-core` as `api` (`WebSocketTransport`'s constructor takes an `HttpClient`) and ships one Ktor engine per target (OkHttp on Android and Desktop, Darwin on iOS, Js on JS and WasmJs). **`WebSocketTransport` used to be in `anysdui-runtime`: a consumer of a runtime snapshot that builds one adds `dev.fediim:anysdui-transport-ktor`; the Kotlin package is now `dev.fediim.anysdui.transport.ktor`, so change the import.**
- `anysdui-compose-testing` exposes `anysdui-runtime`, kotlinx-serialization-json and `org.jetbrains.compose.ui:ui-test` as `api`, so `runComposeUiTest` comes with the kit. Declare it in test source sets only (`jvmTest`, or `commonTest` for a multiplatform test): the kit is a test tool and must not reach an app's main classpath. `ui-test` 1.12.0 publishes all six targets of the kit, and the module's JS and Wasm main compile in CI.
- `anysdui-compose-charts` depends (`implementation`) on `com.patrykandpatrick.vico:compose` **3.3.1**, which no other module carries and which is built on Kotlin stdlib 2.4.10: Gradle raises `kotlin-stdlib` to 2.4.10 for every consumer of the module. Vico publishes all six targets, so the module draws on each of them and has no placeholder. No Vico type is on its public API; it exposes `anysdui-runtime` and kotlinx-serialization-json as `api`.
- `anysdui-compose-xr` depends (`implementation`, Android only) on `androidx.xr.compose:compose` and `androidx.xr.scenecore:scenecore`; `androidx.xr.compose` is still a beta, so Android consumers inherit a pre-release dependency. No other platform carries `androidx.xr`, and no `androidx.xr` type is on its public API; it exposes `anysdui-runtime` and kotlinx-serialization-json as `api`.
- `anysdui-compose-cupertino` has no third-party UI dependency: it draws with Compose foundation, so it adds nothing to a consumer's classpath beyond the runtime, and it draws on all six targets with no placeholder. It exposes `anysdui-runtime`, kotlinx-serialization-json, Compose runtime and Compose UI as `api`.
- `anysdui-compose-markdown` depends (`implementation`) on `anysdui-compose-basic`, so it brings Ktor, its engines, components-resources and material-icons-extended; it loads Markdown images through basic's image loader. It depends (`implementation`) on `org.jetbrains:markdown` **0.7.18**, which no other module carries; its published module metadata requires kotlin-stdlib 2.0.0 (`repo1.maven.org/maven2/org/jetbrains/markdown/0.7.18/markdown-0.7.18.module`, checked 2026-11-12). No parser type is on the public API, and the library publishes all six targets, so the module draws on all of them. It also depends (`implementation`) on `dev.snipme:highlights` **1.2.0**, with no highlights type on the public API; it publishes JVM (which Android uses), JS, wasmJs and iOS variants, so the module draws on all six targets, and its published `.module` requires kotlin-stdlib 2.2.0 (coroutines 1.9.0 and serialization 1.7.1, which Gradle resolves up to the repository's versions). It exposes `anysdui-runtime`, Compose runtime and Compose UI as `api`; kotlinx-serialization-json stays `implementation` because no public type names a JSON type.
- `anysdui-compose-mcp` carries zero third-party runtime dependencies: it uses platform Android `WebView`, iOS `WKWebView`, and JS/WasmJs sandboxed DOM `iframe` views, and draws a labelled placeholder on Desktop (JVM). It exposes `anysdui-runtime`, kotlinx-serialization-json, and Compose runtime as `api`, while Compose UI and Foundation stay `implementation`.
- `anysdui-compose-3d` brings in `sceneview-compose` on Android, iOS and Desktop. On Desktop that adds `sceneview-compose-desktop` and the five `io.github.erkko68.filament:filament-jni-runtime-*` native jars (linux-x64, linux-arm64, macos-arm64, windows-x64, windows-arm64) to the runtime classpath; JDK 21 is enough (C1). It also holds `ModelAssetLoader`, `DefaultModelAssetLoader` and `ModelAssetResult` (package `dev.fediim.anysdui.compose.threed`, before in `dev.fediim.anysdui.runtime`), so it exposes `io.ktor:ktor-client-core` as `api` (the loader takes an `HttpClient`) and ships one Ktor engine per target.
- `anysdui-a2a` exposes `anysdui-runtime` (and so Compose runtime, UI and foundation at compile scope), coroutines and ktor-client-core as `api`, and ships no Ktor engine: the app passes one with no redirects, cookies or credentials of its own ([architecture §3a](../../get-started/how-it-works.md)).
- `anysdui-agent` exposes `anysdui-protocol`, `anysdui-validation` and kotlinx-serialization-json as `api`: its public surface names `A2uiMessage`, `RcCatalog` and `JsonObject`. Neither Compose nor Ktor reaches an agent's classpath (RFC-0009; RFC-0008 §6.4). **It used to expose `anysdui-runtime`: a consumer of an SDK snapshot that uses a runtime type it got that way (`SurfaceHost`, `SduiTransport`) now declares `dev.fediim:anysdui-runtime` itself.**
- Catalog JSON (`catalog.json`, `anysdui_types.<catalog-slug>.json`, `catalog.bundle.json`, `<catalog-slug>.generation-profile.json`, `examples/<name>.json`) is not packaged in the artifacts. Servers read the vendored copies under `contract/catalogs/`; the example lists are in `contract/catalogs/<catalog-slug>/examples/`, the bundles are `contract/catalogs/<catalog-slug>-catalog.bundle.json` and the generation profiles `contract/catalogs/<catalog-slug>.generation-profile.json`. The server also serves them, with the catalog and its skill, at `GET /catalogs/{artifact}?id=<catalogId>` (usage).

---

## Consuming from Maven Central

Starting with `1.0.0-alpha04`, consumers resolve AnySDUI releases directly from `mavenCentral()` with no GitHub token or extra repository block:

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
// build.gradle.kts (using the BOM to align versions)
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha04")

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(anysduiBom)
            implementation("dev.fediim:anysdui-compose-foundation")
            // Only needed when you annotate your own components:
            implementation("dev.fediim:anysdui-annotations")
        }
    }
}

dependencies {
    add("kspCommonMainMetadata", anysduiBom)
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor")
}
```

---

## Consuming from mavenLocal

Publish every library into your local Maven repository:

```bash
make publish-local
```

It runs `./gradlew publishToMavenLocal`.

Then, in the consuming build:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts (a Kotlin Multiplatform module with the Compose compiler and KSP plugins)
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("dev.fediim:anysdui-compose-foundation:1.0.0-alpha04")
            // Only needed when you annotate your own components:
            implementation("dev.fediim:anysdui-annotations:1.0.0-alpha04")
        }
    }
}

dependencies {
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor:1.0.0-alpha04")
}
```

A complete, compiling example of this setup is [`contract/publishing-smoke/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract/publishing-smoke). It also shows the generated-source wiring KSP needs in `commonMain`. A coding agent can follow the [`integrating-anysdui`](https://github.com/fediim-dev/anysdui-kmp/tree/main/skills/integrating-anysdui) skill for this setup (usage).

!!! note "Publishing host"
    The iOS publications (`-iosarm64`, `-iossimulatorarm64`) can only be built on macOS. Publish from a Mac to get the full target set.

### Aligning versions with the BOM

`dev.fediim:anysdui-bom` constrains every library in the table above to its own version, and nothing third-party. Import it once as a platform and declare the libraries without a version. A Kotlin Multiplatform build takes it from `project.dependencies.platform(...)`, because `KotlinDependencyHandler` has no `platform()`, and imports it again in each configuration that does not extend `commonMain`, such as `kspCommonMainMetadata`:

```kotlin
// build.gradle.kts, as in contract/publishing-smoke
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha04")

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(anysduiBom)
            implementation("dev.fediim:anysdui-compose-foundation")
            implementation("dev.fediim:anysdui-annotations")
        }
    }
}

dependencies {
    add("kspCommonMainMetadata", anysduiBom)
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor")
}
```

The constraints name the root coordinates (`anysdui-compose-foundation`, not `-jvm`). Gradle reaches the target artifacts through the libraries' module metadata. A Maven build that depends directly on a target artifact such as `anysdui-runtime-jvm` gets no version from the BOM.

---

## Android-only projects
A project that is not Kotlin Multiplatform and wraps a binary (AAR) design system consumes the same artifacts through a wrapper module; see [Android-only projects](../catalog/annotate-components.md#android-only-projects) for the wrapper itself. The wrapper module's `build.gradle.kts` (with `android.useAndroidX=true` in `gradle.properties` and the three plugins `apply false` in the root build):

```kotlin
plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// The version under test; verify-publication.sh passes the VERSION_NAME it just published.
val anysduiVersion = providers.gradleProperty("anysduiVersion").get()

android {
    namespace = "com.acme.sdui"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:sdui")
    arg("anysdui.libraryVersion", anysduiVersion)
}

dependencies {
    implementation(project(":designsystem"))
    implementation("dev.fediim:anysdui-annotations:$anysduiVersion")
    api("dev.fediim:anysdui-runtime:$anysduiVersion")
    implementation(libs.compose.foundation)
    ksp("dev.fediim:anysdui-processor:$anysduiVersion")
}
```
In a real project, replace `libs.compose.foundation` with your own Compose dependency (for example the androidx Compose BOM and `androidx.compose.foundation:foundation`), `libs.plugins.*` with your plugin ids and versions, and the `anysduiVersion` property lookup with the `dev.fediim` version you consume.

A library module cannot take a local `.aar` file as a dependency (AGP: "Direct local .aar file dependencies are not supported when building an AAR"). Publish the design system to a Maven repository and depend on it by coordinates, or put the wrapper in the app module. The build is [`contract/android-smoke/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract/android-smoke); `tools/verify-publication.sh --remote <version>` passes only against a version published with the wrapper fix and the BOM (the smoke build imports `anysdui-bom`).

---

## Local testing with mavenLocal

Released versions (`1.0.0-alpha04+`) are available from `mavenCentral()` without credentials. Local builds publish to `mavenLocal()`.


---

## Publishing from CI

`publish-release.yml` publishes the 21 Maven artifacts (20 code modules + `anysdui-bom`). It runs on `macos-latest`, so every target including iOS is published:

| Workflow | Trigger | Publishes | Refuses to run when |
|---|---|---|---|
| [`publish-release.yml`](https://github.com/fediim-dev/anysdui-kmp/blob/main/.github/workflows/publish-release.yml) | manual dispatch on tag `v<VERSION_NAME>` (`gh workflow run publish-release.yml --ref v<VERSION_NAME>`) | signed release `VERSION_NAME` to Maven Central | tag != `v<VERSION_NAME>`, `VERSION_NAME` is a SNAPSHOT, strict ABI check fails, a published module's JVM test fails, or `--signed` fails; it publishes only after a required reviewer of the `maven-central` environment approves |

`publish-release.yml` requires the Maven Central and in-memory PGP signing secrets listed under [Maven Central](#maven-central), stored as secrets of the `maven-central` environment.

To release:

1. On `main`, set `VERSION_NAME` in `gradle.properties` to the release version (for example `1.0.0-alpha04`), update the version badge and the alpha note at the top of `README.md`, the latest release in the Coordinates section above, and the consumer coordinates in the README, get-started, guides, tutorials, samples and `skills/integrating-anysdui` to match, and merge. Before tagging, the operator dates the `CHANGELOG.md` section for `VERSION_NAME` (replace `Unreleased`) and makes sure each "Migration (next alpha)" note under `docs/reference/protocol/` (such as the one in `data-binding.md`) is under its **Breaking** list.
2. On a clean `main` equal to `origin/main`, run `make publish-release`. It checks that `VERSION_NAME` is a release version, then tags `v<VERSION_NAME>` and pushes the tag. The tag push does not start `publish-release`.
3. Dispatch the release on that tag: `gh workflow run publish-release.yml --ref v<VERSION_NAME>`. The `verify` job runs the tag check, the strict ABI check, the published modules' JVM tests and `--signed`, with no secrets. It also fails the run when `CHANGELOG.md` has no section for the tag. After `publish` succeeds, the `release-notes` job creates the GitHub release from that section (a pre-release for `-alpha`, `-beta` and `-rc` versions). If a later step in `publish` fails after Central succeeds, `release-notes` is skipped and the operator creates the release by hand with the same `gh release create` command.
4. Once `verify` is green, a required reviewer of the `maven-central` environment approves the `publish` job (the run's **Review deployments** button). The dispatcher does not approve their own run. Before approving, the reviewer checks that the run is on tag `v<VERSION_NAME>` cut from `main`, that `verify` is green, that every `reversible · confirm at the tag gate` assumption is confirmed, and that the `CHANGELOG.md` section is dated and lists the migration notes. Rejecting stops the run before any secret is read or anything is published.
5. Once `publish-release` is green, set `VERSION_NAME` to the next SNAPSHOT (for example `1.0.0-alpha05-SNAPSHOT` after releasing `1.0.0-alpha04`).

One-time setup by the operator, before the first release from this workflow: in Settings → Environments, create `maven-central`, add its required reviewers, tick **Prevent self-review**, limit deployments to tags matching `v*`, and store the five Maven Central and signing secrets listed under [Required GitHub Actions secrets](#required-github-actions-secrets) as environment secrets, deleting the repository copies. Until then, GitHub creates an unprotected `maven-central` environment on the first run, so the approval does not apply.

A published release version is never overwritten. Fix a bad release forward with a new patch version.

---

## Verifying a publication

[`tools/verify-publication.sh`](https://github.com/fediim-dev/anysdui-kmp/blob/main/tools/verify-publication.sh) publishes into a temporary Maven repository, leaving `~/.m2` untouched, and fails on any defect:

```bash
tools/verify-publication.sh
```

It checks that:

- exactly the artifacts in the table above are published, the BOM included;
- every KMP module has all six target publications and its root Gradle module metadata;
- every publication has a POM with name, description, url, license, scm and developer, and every one but the BOM has a sources jar and a javadoc jar (the javadoc jar holds the Dokka HTML API reference);
- `anysdui-bom` is pom-packaged with no jar, and its POM and its Gradle module metadata constrain exactly the libraries in the table above at `VERSION_NAME`, with no third-party entry and no dependency outside the constraints;
- the ABI dumps of every library name only packages whose provider (Compose runtime, UI, foundation or Material3, kotlinx coroutines or serialization, Ktor client, `anysdui-annotations`, or another `dev.fediim` module) reaches consumers at compile scope: each JVM POM lists it directly at compile scope or inherits it through a compile-scope `dev.fediim` dependency (C7, [`verify-api-scopes.sh`](https://github.com/fediim-dev/anysdui-kmp/blob/main/tools/verify-api-scopes.sh), which holds the package-to-provider table);
- the JVM POM of `anysdui-agent` lists `anysdui-validation` and `anysdui-protocol` at compile scope (C7), and no publication of `anysdui-agent` lists a Compose dependency or `anysdui-runtime` at any scope (RFC-0009 D4);
- no publication of `anysdui-protocol`, `anysdui-validation`, `anysdui-runtime` or `anysdui-agent` (the root and every target, POM and Gradle module metadata) lists an `io.ktor` dependency at any scope;
- no publication of `anysdui-validation` lists a Compose dependency (the group `org.jetbrains.compose` or `androidx.compose`, or one below either) at any scope, and the JVM POM of `anysdui-runtime` lists `anysdui-validation` at compile scope (RFC-0009, C7);
- the JVM POMs of `anysdui-transport-ktor`, `anysdui-compose-3d` and `anysdui-compose-basic` list `ktor-client-core` at compile scope, and the first also `anysdui-runtime` (C7);
- the JVM POM of `anysdui-compose-markdown` lists `anysdui-compose-basic` at runtime scope;
- `contract/publishing-smoke` compiles for JVM and JS against the result, with no version on any `dev.fediim` line but the BOM, including a kotlinx JSON type it does not declare itself, a `catalogOnly` JVM compilation that depends on `anysdui-compose-material3` alone and names Compose, coroutines and annotation types from its signatures, a use of the agent SDK's facade, a `CatalogValidator` from `anysdui-validation` and a `WebSocketTransport` from `anysdui-transport-ktor`;
- `contract/android-smoke`, an Android-only wrapper module over a design system module, compiles its debug variant against the result, with a renamed component and an enum from another package, and generates its catalog under `build/generated/ksp/debug/`;
- a consumer that has not opted in cannot compile a call to a declaration marked `@AnysduiInternalApi` (the smoke build's `optInNegative` compilation must fail with that one error; RFC-0009 §6);
- a consumer cannot write `SurfaceHost.surfaces`, `SurfaceHost.emittedErrors`, `SurfaceState.components` or `SurfaceState.host` (the smoke build's `readOnlyNegative` compilation must fail with one error per write, four in all, on four lines of `ReadOnlyWrites.kt`);
- every one of the 20 published code modules keeps its complete reference ABI dump set under `<module>/api/` with no leaked `@AnysduiInternalApi` declarations, and POM-only `anysdui-bom` has no `api/` directory (`--check-abi-dumps`);
- Maven Central publishing (`publishAndReleaseToMavenCentral`) is confined strictly to `.github/workflows/publish-release.yml` (gated on a `v*` tag push or `workflow_dispatch`, a push trigger only with `tags: ['v*']`, without `pull_request` or branch triggers, with `--check-release`) and this guide, while `build.yml`, `Makefile`, bare `publishToMavenCentral` tasks, and `*.gradle.kts` task wiring (`dependsOn`/`finalizedBy`/`mustRunAfter`) stay blocked (`--guard-only`).

Two further modes cover signing:

```bash
tools/verify-publication.sh --unsigned-release
```

```bash
tools/verify-publication.sh --signed
```

`--unsigned-release` publishes a non-SNAPSHOT version without a key and checks that it succeeds and produces no signatures. `--signed` generates a throwaway GPG key, sets `ORG_GRADLE_PROJECT_signAllPublications=true`, and checks that all 21 artifacts and their target publications receive `.asc` signatures. It skips when `gpg` is not installed.

The version, POM/BOM, ABI dump, and Central guard checks are self-tested against fixtures (the Central guard accepts a dispatch-only `publish-release.yml` and rejects a bare `push` trigger without `tags: ['v*']`) with:

```bash
tools/verify-publication.sh --self-test-checks
```

`--check-snapshot` and `--check-release <tag>` run the same checks against the real `gradle.properties`.

### Verifying binary compatibility (ABI)

All 20 published code modules enable KGP 2.4.0's built-in `abiValidation` centrally in `build.gradle.kts`, excluding declarations annotated with `@AnysduiInternalApi`. POM-only `anysdui-bom` has no Kotlin code and is excluded.

To verify binary compatibility locally or regenerate reference dumps on macOS after an intentional public API change:

```bash
./gradlew updateKotlinAbi --no-daemon
tools/verify-publication.sh --check-abi-dumps
./gradlew checkKotlinAbi --no-daemon
```

Or run both checks together via `make abi-check`. Any PR that modifies a committed `.api` or `.klib.api` dump must state the compatibility impact and the version bump required.

- **Observed target coverage (KGP 2.4.0):** Each of the 19 KMP modules commits `api/jvm/<module>.api` (JVM) and `api/<module>.klib.api` (`// Targets: [iosArm64, iosSimulatorArm64, js, wasmJs]`). JVM-only `anysdui-processor` commits `api/anysdui-processor.api`. AGP 9.4.0's `androidMultiplatformLibrary` target produces no separate Android `.api` file under KGP 2.4.0.
- **Linux CI vs. macOS release builds:** `keepLocallyUnsupportedTargets` defaults to `true` via `-PabiValidationKeepUnsupportedTargets` so Linux CI (`build.yml`) infers unsupported Apple klib targets from the committed dumps. On macOS, `.github/workflows/publish-release.yml` sets `-PabiValidationKeepUnsupportedTargets=false` so a release dispatched on a tag verifies native coverage strictly without inference:

```bash
./gradlew checkKotlinAbi -PabiValidationKeepUnsupportedTargets=false --no-daemon
```

---

## Signing

Signing is off unless it is enabled explicitly, so local `mavenLocal` builds need no key. Tagged Maven Central releases (`v*`, starting at `v1.0.0-alpha04`) enable signing for all 21 publications via these Gradle properties passed through environment variables (never commit secrets):

| Environment variable | GitHub Actions secret | Meaning |
|---|---|---|
| `ORG_GRADLE_PROJECT_signAllPublications` | *(set to `true` in workflow)* | Enables PGP signing for all publications |
| `ORG_GRADLE_PROJECT_signingInMemoryKey` | `SIGNING_IN_MEMORY_KEY` | ASCII-armored PGP private key |
| `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` | `SIGNING_IN_MEMORY_KEY_PASSWORD` | Passphrase for the PGP private key |
| `ORG_GRADLE_PROJECT_signingInMemoryKeyId` | `SIGNING_IN_MEMORY_KEY_ID` | Optional short 8-hex key ID (omit if unset) |

---

## Maven Central

Signed release publishing to Maven Central is active from **`v1.0.0-alpha04`** under the verified `dev.fediim` (`fediim.dev` DNS) namespace (`CONSTRAINTS.md` C7). Every published module configures `publishToMavenCentral()` with complete POM metadata, `-sources.jar`, and `-javadoc.jar` (POM-only `anysdui-bom` publishes POM and Gradle module metadata with no jars).

### Required GitHub Actions secrets

Store these as secrets of the `maven-central` environment before dispatching `publish-release`, so only the approved `publish` job can read them:

| GitHub Actions secret | Mapped environment variable | Purpose |
|---|---|---|
| `MAVEN_CENTRAL_USERNAME` | `ORG_GRADLE_PROJECT_mavenCentralUsername` | Sonatype Central Portal user token username |
| `MAVEN_CENTRAL_PASSWORD` | `ORG_GRADLE_PROJECT_mavenCentralPassword` | Sonatype Central Portal user token password |
| `SIGNING_IN_MEMORY_KEY` | `ORG_GRADLE_PROJECT_signingInMemoryKey` | ASCII-armored PGP private key |
| `SIGNING_IN_MEMORY_KEY_PASSWORD` | `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` | Passphrase for the PGP private key |
| `SIGNING_IN_MEMORY_KEY_ID` | `ORG_GRADLE_PROJECT_signingInMemoryKeyId` | Optional short key ID |

### GPG public-key server upload

Central Portal validates every `.asc` signature during bundle verification against public keys fetched from public OpenPGP keyservers. Before releasing with a signing key, publish its public key to both supported keyservers (and verify lookup works):

```bash
gpg --keyserver keys.openpgp.org --send-keys <KEY_ID>
gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
```

### Release publish task

On dispatch on a `v*` tag, the `verify` job of `.github/workflows/publish-release.yml` checks `--check-release`, strict ABI coverage (`checkKotlinAbi -PabiValidationKeepUnsupportedTargets=false`), the published modules' JVM tests (each module's `jvmTest` and `:anysdui-processor:test`), and `--signed`. After a required reviewer of the `maven-central` environment approves, the `publish` job uploads and releases all 21 publications via:

```bash
./gradlew publishAndReleaseToMavenCentral --no-configuration-cache --console=plain
```

`--no-configuration-cache` is required because `gradle.properties` enables `org.gradle.configuration-cache=true`, whereas signing and Central Portal deployment release tasks are not configuration-cache compatible.
