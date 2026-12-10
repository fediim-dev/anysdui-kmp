---
name: integrating-anysdui
description: Use when adding AnySDUI (anysdui-kmp, dev.fediim:anysdui-*) to a Kotlin Multiplatform / Compose Multiplatform project or a pure Android project that wraps an AAR design system, exposing the project's own design system composables as server-driven (SDUI, A2UI) components, or debugging "Unknown component", a missing generated *Renderer, or an unresolved dev.fediim artifact.
---

# Integrating AnySDUI

AnySDUI renders A2UI v1.0 server-driven screens with native Compose Multiplatform components. You annotate your composables; a KSP processor generates a `CatalogRenderer`, `catalog.json` and a types file; the app renders with `SduiSurface`.

Source of truth: [`docs/guides/index.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/docs/guides/index.md) and [`docs/guides/release/publishing.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/docs/guides/release/publishing.md) in `fediim-dev/anysdui-kmp`. Working examples there: [`anysdui-compose-material3/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-material3) (a design system) and [`contract/publishing-smoke/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract/publishing-smoke) (an external consumer), and [`contract/android-smoke/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract/android-smoke) (an Android-only consumer wrapping a binary design system). Read them before guessing an API; the library is pre-1.0 and changes.

## 1. Resolve the artifacts

Group `dev.fediim`, releases starting at `1.0.0-alpha03` on **Maven Central** (no token required), or `VERSION_NAME` from `anysdui-kmp/gradle.properties` for local/`-SNAPSHOT` builds.

| Source | Setup |
|---|---|
| Maven Central *(releases `1.0.0-alpha03+`)* | Token-free. In the consumer `settings.gradle.kts`: `google()` and `mavenCentral()`. Recommend aligning versions with `val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha05")`. |
| mavenLocal | In `anysdui-kmp`: `./gradlew publishToMavenLocal` (on macOS, for the iOS targets). In the consumer `settings.gradle.kts`: `mavenLocal()` before `google()`. |

## 2. Wire the design-system module

Needs the Kotlin Multiplatform, Compose Multiplatform, Compose compiler and KSP plugins.

```kotlin
kotlin {
    sourceSets {
        commonMain {
            // KSP runs on common metadata; its output must be added by hand.
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation("dev.fediim:anysdui-annotations:$anysduiVersion")
                api("dev.fediim:anysdui-runtime:$anysduiVersion") // the generated renderer implements CatalogRenderer
            }
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:yourco:designsystem")
    arg("anysdui.libraryVersion", "1.0.0")
}

dependencies {
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor:$anysduiVersion")
}

// Every target compilation must wait for the common KSP pass.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") dependsOn("kspCommonMainKotlinMetadata")
}
```

The runtime catalog id is `<catalogId>:<libraryVersion>`, here `urn:yourco:designsystem:1.0.0`.

Optional KSP options: `anysdui.instructions` (agent-facing catalog guidance, usually `providers.fileContents(layout.projectDirectory.file("catalog-instructions.md")).asText.get()`), `anysdui.catalogSlug` (required when the catalog id is a URL, not a URN), `anysdui.schemaStyle`.

Desktop JAR manifest: a design system's `jvmJar` must carry `AnySDUI-Version` (resolved `dev.fediim:anysdui-runtime` version; the marketplace rejects a JAR without it) and `AnySDUI-Dependencies` (comma-separated direct runtime dependencies as JVM `group:artifact:version`, minus the AnySDUI core — `anysdui-protocol`, `-validation`, `-runtime`, `-annotations`, `-compose-foundation` — Compose and `kotlin-stdlib*`; other `anysdui-compose-*` modules **are** listed). Copy the `// Desktop JAR manifest stamp` block from [`docs/guides/catalog/generate-catalog.md#desktop-jar-manifest`](https://github.com/fediim-dev/anysdui-kmp/blob/main/docs/guides/catalog/generate-catalog.md#desktop-jar-manifest), never hand-type the values; check with `unzip -p build/libs/*-jvm*.jar META-INF/MANIFEST.MF`. Details: [`docs/guides/catalog/generate-catalog.md#desktop-jar-manifest`](https://github.com/fediim-dev/anysdui-kmp/blob/main/docs/guides/catalog/generate-catalog.md#desktop-jar-manifest).

### Android-only (no KMP)

For a pure Android project, or a design system that is a binary you cannot annotate, write a wrapper `@Composable` in your own module and annotate that. The module needs the Android library, Compose compiler and KSP plugins (root: `apply false`, plus `android.useAndroidX=true`); AGP 9 compiles Kotlin itself and picks the KSP output up with no `srcDir` or `dependsOn`:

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
    compileSdk {
        version =
            release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
    }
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

```kotlin
package com.acme.sdui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.acme.ds.AcmeButton
import com.acme.ds.AcmeButtonStyle
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiUserGesture

/** Served as "AcmeButton"; the generated renderer calls this function by its own name. */
@SduiComponent(name = "AcmeButton")
@Composable
fun AcmeButtonSdui(
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("AcmeButtonStyle.Primary") style: AcmeButtonStyle = AcmeButtonStyle.Primary,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    AcmeButton(onClick = onClick, style = style, modifier = modifier, content = content)
}
```

- `name` is the catalog and wire name; the generated renderer calls the function by its own name.
- Each parameter type is imported, so `@SduiDefault("AcmeButtonStyle.Primary")` resolves by simple name. Use the fully qualified name when two parameter types share a simple name. A nested type is imported by its own name: write `Inner.X` or the fully qualified name, not `Outer.Inner.X`.
- A library module cannot take a local `.aar` file as a dependency (AGP: "Direct local .aar file dependencies are not supported when building an AAR"). Publish the design system to a Maven repository and depend on it by coordinates, or put the wrapper in the app module.

## 3. Annotate components

Annotations are in `dev.fediim.anysdui.annotations`.

```kotlin
@SduiUsage("Use MyButton for the primary action of a form.")
@SduiComponent
@Composable
fun MyButton(
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("MyButtonVariant.Primary") variant: MyButtonVariant = MyButtonVariant.Primary,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) { ... }
```

| Annotation | Use |
|---|---|
| `@SduiComponent(name = …)` | Exposes a `@Composable`; name defaults to the function name. |
| `@SduiDefault("<expr>")` | **Required on every optional parameter** except a `Modifier`. KSP cannot read Kotlin default values. |
| `@SduiUserGesture` | Every function-typed parameter becomes an action. This marks one as invoked only from the user's own input (click, tap, key press), which lets its action run a function that needs a user activation, such as `openUrl`. Never put it on a callback fired from composition, an effect, a timer or a load callback. |
| `@SduiChildren` / `@SduiChild` | A `@Composable` lambda slot taking a list of children / exactly one child. |
| `@SduiUsage`, `@SduiExample`, `@SduiPreferred` | Tell an agent when to pick the component, show a valid payload, and mark the preferred components and the properties an agent should set (they select the generation profile only). |
| `@SduiTheme`, `@SduiRes`, `@SduiCheckable`, `@SduiSchema`, `@SduiReadyWhenResolved`, `@SduiCatalog` | See [`docs/guides/catalog/annotate-components.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/docs/guides/catalog/annotate-components.md#1-design-system-author-guide). |

A `value` + `onValueChange` pair is two-way bound to the data model with no annotation, when `value` is a `String`, `Boolean`, `Float`, `Double` or `List<String>`. A one-argument `onValueChange` beside any other `value` type, or with no `value`, fails the build.

## 4. What gets generated

Under `build/generated/ksp/metadata/commonMain/` (an Android-only module: `build/generated/ksp/<variant>/`, for example `debug/`):

- `kotlin/<package>/anysdui/generated/<Slug>Renderer.kt`, an `object` implementing `CatalogRenderer`. `<package>` is the package of the first `@SduiComponent` function with a trailing `.components` removed: components in `com.yourco.ds.components` give `com.yourco.ds.anysdui.generated.DesignsystemRenderer`. With the two KSP options above, the name is the last `:`-segment of `anysdui.catalogId` in PascalCase: `urn:yourco:designsystem` gives `DesignsystemRenderer`, `…:my-ds` gives `MyDsRenderer`. Only the text after the last `.` of that segment is used, so `urn:yourco:com.yourco.ds` gives `DsRenderer`. Setting `anysdui.catalogSlug` or `@SduiCatalog(catalogId = …)` changes the slug, and with it the renderer and types-file names.
- `resources/catalog.json` and `resources/anysdui_types.<slug>.json`.

The generated renderer imports from `dev.fediim.anysdui.runtime` (renderer types) and `dev.fediim.anysdui.validation` (`AnysduiInternalApi`, catalog types); `WebSocketTransport` is `dev.fediim.anysdui.transport.ktor.WebSocketTransport`.

`catalog.json` is **not** shipped in any artifact. Copy or publish it to wherever the server or agent validates and prompts from, and regenerate that copy whenever a component signature changes.

## 5. Render in the app

`WebSocketTransport` is in its own artifact: the app module that builds it also declares `implementation("dev.fediim:anysdui-transport-ktor:$anysduiVersion")` (the runtime has no Ktor dependency; see `docs/guides/release/publishing.md`).

```kotlin
val catalogId = "urn:yourco:designsystem:1.0.0"
val transport = remember { WebSocketTransport(host = "localhost", port = 8081, supportedCatalogIds = listOf(catalogId)) } // path defaults to /a2ui
val state = remember(transport) { SurfaceState(surfaceId = "screen", catalogId = catalogId, transport = transport) }
LaunchedEffect(state, transport) { transport.incoming.collect { state.apply(it) } }
SduiSurface(state = state, renderer = DesignsystemRenderer)
```

A bare `SurfaceState` validates nothing, so route agent input through `SurfaceHost`, as below.

To mix in a built-in catalog (`anysdui-compose-foundation`, `anysdui-compose-material`, `anysdui-compose-material3`, `anysdui-compose-basic`, `anysdui-compose-3d`, `anysdui-compose-charts`, `anysdui-compose-cupertino`, `anysdui-compose-markdown`, `anysdui-compose-mcp`, `anysdui-compose-xr`), register renderer and validator together. Each built-in renderer is generated the same way, for example `dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer`:

```kotlin
val host = remember(transport) {
    // Validates STRICT against the registered catalogs with SurfaceHostLimits.DEFAULT, no extra arguments.
    SurfaceHost(
        transport = transport,
        registrations = listOf(
            CatalogRegistration(DesignsystemRenderer, CatalogValidator.fromJsonString(myCatalogJson)),
            CatalogRegistration(ComposeFoundationRenderer, CatalogValidator.fromJsonString(foundationCatalogJson)),
        ),
    )
}
// The host does not read the transport itself; without this loop the surface stays empty.
LaunchedEffect(host, transport) { transport.incoming.collect { host.apply(it) } }
SduiSurface(host = host)
```

Pass the catalog's `anysdui_types.<slug>.json` text as the second argument of `CatalogValidator.fromJsonString` to have an agent's `createSurface` theme checked against that file's `$defs.ThemeSpec`. `setTheme` keeps only `validateThemeSpec`, so this is a consistency check, not a security boundary.

Loading/error slots, action interceptors and runtime theming: [`docs/guides/client/render-a-surface.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/docs/guides/client/render-a-surface.md#2-client-developer-integration).

## Common mistakes

| Symptom | Cause |
|---|---|
| `Unresolved reference: …Renderer` | Missing `kotlin.srcDir(…/generated/ksp/metadata/commonMain/kotlin)`, missing `dependsOn("kspCommonMainKotlinMetadata")`, an import from the wrong package (see step 4), or the processor added to a per-target `ksp*` configuration instead of `kspCommonMainMetadata`. |
| KSP error `Parameter '…' in component '…' has a Kotlin default value but is missing the @SduiDefault annotation` | Add `@SduiDefault("<expr>")` to that parameter. |
| `SduiSurface(host = …)` shows "Surface empty or loading..." forever | Nothing collects `transport.incoming` into `host.apply`, or the host is rebuilt on each recomposition (not remembered). |
| A component draws nothing and the log says `[UNKNOWN_COMPONENT_TYPE] Unknown component: …` | It resolved to a catalog that does not declare it. Resolution is by `catalogId`, never by name: a component outside the surface's default catalog must carry its own `"catalogId"`. Also check the id includes `:<libraryVersion>`. |
| `IllegalArgumentException` from `SduiSurface` | Renderer and validator lists hold different catalog ids; use `CatalogRegistration` so they cannot drift. |
| `Direct local .aar file dependencies are not supported when building an AAR` | The wrapper module depends on a local `.aar` file. Publish the design system to a Maven repository, or put the wrapper in the app module. |
| `Could not find dev.fediim:…` | Repository from step 1 missing, or iOS variants published from a non-macOS host. |
| Server rejects a valid-looking layout | Its copy of `catalog.json` is stale. |
| Unexpected pre-release dependency | `anysdui-compose-xr` pulls `androidx.xr.compose` `1.0.0-rc01` on Android; `anysdui-compose-3d` adds Filament native jars on Desktop. |
