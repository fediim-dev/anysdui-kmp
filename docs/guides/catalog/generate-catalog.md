---
description: Generate the renderer and the catalog.json file from your annotated composables.
---

# 2. Catalog generation

## Install

1. In the module that holds your composables, apply the Kotlin Multiplatform, Compose compiler and KSP plugins.
2. Add `dev.fediim:anysdui-annotations` and `dev.fediim:anysdui-runtime` to `commonMain`, and the processor to KSP:

    ```kotlin
    dependencies {
        add("kspCommonMainMetadata", "dev.fediim:anysdui-processor:1.0.0-alpha02")
    }
    ```

3. Set the KSP options `anysdui.catalogId` and `anysdui.libraryVersion`. Together they form the catalog id, `<catalogId>:<libraryVersion>`; unset, they default to `urn:anysdui:catalog` and `1.0.0`.
4. Add the generated-source directory to `commonMain` and make every compilation depend on `kspCommonMainKotlinMetadata`, as [`contract/publishing-smoke/build.gradle.kts`](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/publishing-smoke/build.gradle.kts) does.
5. Inside this repository nothing needs installing: `sample-designsystem` is wired this way already.

## Use

1. Annotate a composable:

    ```kotlin
    @SduiComponent(name = "DsCard")
    @Composable
    fun DsCard(
        modifier: Modifier = Modifier,
        @SduiChildren content: @Composable ColumnScope.() -> Unit
    ) { ... }
    ```

2. Put `@SduiDefault("…")` on every parameter that has a default value. The processor cannot read default expressions.
3. Run the processor. For the sample design system:

    ```bash
    ./gradlew :sample-designsystem:kspCommonMainKotlinMetadata
    ```

    `make ksp` runs it for every catalog module.

4. Read the output under the module's `build/generated/ksp/metadata/commonMain/`: the `<Slug>Renderer` object in `kotlin/`, and `catalog.json` with `anysdui_types.<slug>.json` in `resources/`.
5. Give `catalog.json` to whatever validates or prompts from it. This repository keeps those copies in `contract/catalogs/`.

Details: [Design System Author Guide](annotate-components.md#1-design-system-author-guide) for every annotation and KSP option; the `integrating-anysdui` skill for the same setup, written for a coding agent.

## Desktop JAR manifest

A design system's desktop (JVM) JAR names what it was built against in two main attributes of `META-INF/MANIFEST.MF`. The build writes them from the resolved `jvmRuntimeClasspath`; never type them by hand:

```text
AnySDUI-Version: 1.0.0-alpha04
AnySDUI-Dependencies: dev.fediim:anysdui-compose-material3-jvm:1.0.0-alpha04
```

- `AnySDUI-Version` is the resolved `dev.fediim:anysdui-runtime` version. The build fails when no `anysdui-runtime` is on the classpath. The AnySDUI marketplace rejects a JAR without it and matches it exactly.
- `AnySDUI-Dependencies` lists the JAR's **direct** runtime dependencies as comma-separated `group:artifact:version` JVM coordinates (a multiplatform module gives its `-jvm` artifact). It leaves out only what the host provides: the AnySDUI core (`dev.fediim:anysdui-protocol`, `anysdui-validation`, `anysdui-runtime`, `anysdui-annotations` and `anysdui-compose-foundation`, with their `-jvm` artifacts), Compose (`org.jetbrains.compose*`, `androidx.compose*`) and `org.jetbrains.kotlin:kotlin-stdlib*`. Every other `anysdui-compose-*` module (material3, cupertino, …) and every `kotlinx-*` library is listed. The value is empty when nothing remains.

A consumer such as the marketplace preview generator resolves these coordinates, with their transitive dependencies, from Maven repositories and loads the JAR's `*Renderer` classes against them.

To stamp your design system:

1. Copy the block that starts at `// Desktop JAR manifest stamp` from [`sample-designsystem/build.gradle.kts`](https://github.com/fediim-dev/anysdui-kmp/blob/main/sample-designsystem/build.gradle.kts) to the end of your module's `build.gradle.kts`.
2. Its `ProjectComponentIdentifier` branch maps this repository's project dependencies to `$GROUP:<project>-jvm:$VERSION_NAME`. If your module depends on other projects in its build, map them to their published coordinates there; otherwise leave it.
3. Build the JAR and read the manifest:

    ```bash
    ./gradlew :sample-designsystem:jvmJar
    unzip -p sample-designsystem/build/libs/*-jvm*.jar META-INF/MANIFEST.MF
    ```

4. A changed AnySDUI version changes `AnySDUI-Version` on the next build with no other edit, for example `./gradlew :sample-designsystem:jvmJar -PVERSION_NAME=1.0.0-alpha04` in this repository.

## Test

1. Run the processor's tests:

    ```bash
    make test-processor
    ```

2. Run the tests of the catalog you changed, for example `./gradlew :sample-designsystem:jvmTest`.

The generated `catalog.json` is the preferred path. To declare a catalog in code without KSP, or to extend the basic catalog, see [Manual catalog (code-first)](manual-catalog.md).

---
