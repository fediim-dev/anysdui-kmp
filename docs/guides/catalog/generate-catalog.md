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
5. Inside this repository nothing needs installing: `anysdui-compose-material3` is wired this way already.

## Use

1. Annotate a composable:

    ```kotlin
    @SduiComponent(name = "M3ElevatedCard")
    @Composable
    fun M3ElevatedCard(
        modifier: Modifier = Modifier,
        @SduiChildren content: @Composable ColumnScope.() -> Unit
    ) { ... }
    ```

2. Put `@SduiDefault("…")` on every parameter that has a default value. The processor cannot read default expressions.
3. Run the processor. For the Material 3 catalog:

    ```bash
    ./gradlew :anysdui-compose-material3:kspCommonMainKotlinMetadata
    ```

    `make ksp` runs it for every catalog module.

4. Read the output under the module's `build/generated/ksp/metadata/commonMain/`: the `<Slug>Renderer` object in `kotlin/`, and `catalog.json` with `anysdui_types.<slug>.json` in `resources/`.
5. Give `catalog.json` to whatever validates or prompts from it. This repository keeps those copies in `contract/catalogs/`.

Details: [Design System Author Guide](annotate-components.md#1-design-system-author-guide) for every annotation and KSP option; the `integrating-anysdui` skill for the same setup, written for a coding agent.

## Desktop JAR manifest

A design system's desktop (JVM) JAR names what it was built against in two main attributes of `META-INF/MANIFEST.MF`. The build writes them from the resolved `jvmRuntimeClasspath`; never type them by hand:

```text
AnySDUI-Version: 1.0.0-alpha06
AnySDUI-Dependencies: dev.fediim:anysdui-compose-material3-jvm:1.0.0-alpha06
```

- `AnySDUI-Version` is the resolved `dev.fediim:anysdui-runtime` version. The build fails when no `anysdui-runtime` is on the classpath. The AnySDUI marketplace rejects a JAR without it and matches it exactly.
- `AnySDUI-Dependencies` lists the JAR's **direct** runtime dependencies as comma-separated `group:artifact:version` JVM coordinates (a multiplatform module gives its `-jvm` artifact). It leaves out only what the host provides: the AnySDUI core (`dev.fediim:anysdui-protocol`, `anysdui-validation`, `anysdui-runtime`, `anysdui-annotations` and `anysdui-compose-foundation`, with their `-jvm` artifacts), Compose (`org.jetbrains.compose*`, `androidx.compose*`) and `org.jetbrains.kotlin:kotlin-stdlib*`. Every other `anysdui-compose-*` module (material3, cupertino, …) and every `kotlinx-*` library is listed. The value is empty when nothing remains.

A consumer such as the marketplace preview generator resolves these coordinates, with their transitive dependencies, from Maven repositories and loads the JAR's `*Renderer` classes against them.

To stamp your design system:

1. Copy this block to the end of your module's `build.gradle.kts`:

    ```kotlin
    // Desktop JAR manifest stamp. AnySDUI-Version: the resolved anysdui-runtime version.
    // AnySDUI-Dependencies: the direct runtime dependencies as JVM coordinates, minus what the host
    // provides (the AnySDUI core, Compose, kotlin-stdlib). Copy this block into a design system.
    val anysduiJvmGraph =
        configurations.named("jvmRuntimeClasspath").flatMap {
            it.incoming.resolutionResult.rootComponent
        }
    // Inside this repository only: AnySDUI modules are project dependencies, published as
    // `$GROUP:<project>-jvm:$VERSION_NAME`. A design system outside it resolves real modules.
    val anysduiGroup = providers.gradleProperty("GROUP").getOrElse("dev.fediim")
    val anysduiVersionName = providers.gradleProperty("VERSION_NAME").getOrElse("unspecified")
    val anysduiHostModules =
        listOf("protocol", "validation", "runtime", "annotations", "compose-foundation").flatMap {
            listOf("anysdui-$it", "anysdui-$it-jvm")
        }

    tasks.named<Jar>("jvmJar") {
        // Each value is group:artifact:version; a KMP module redirects (available-at) to its -jvm one.
        val coordinate = { dependency: ResolvedDependencyResult ->
            val variant = dependency.resolvedVariant
            when (val owner = variant.externalVariant.orElse(variant).owner) {
                is ModuleComponentIdentifier -> "${owner.group}:${owner.module}:${owner.version}"
                is ProjectComponentIdentifier ->
                    "$anysduiGroup:${owner.projectName}-jvm:$anysduiVersionName"
                else -> error("AnySDUI-Dependencies: unsupported dependency $owner")
            }
        }
        manifest.attributes(
            mapOf(
                "AnySDUI-Version" to
                    anysduiJvmGraph.map { root ->
                        val seen = mutableSetOf<ResolvedComponentResult>()
                        val queue = ArrayDeque(listOf(root))
                        var version: String? = null
                        while (version == null && queue.isNotEmpty()) {
                            queue
                                .removeFirst()
                                .dependencies
                                .filterIsInstance<ResolvedDependencyResult>()
                                .filter { !it.isConstraint && seen.add(it.selected) }
                                .forEach { dependency ->
                                    val (group, name, resolved) = coordinate(dependency).split(":")
                                    if (group == "dev.fediim" && name.startsWith("anysdui-runtime")) {
                                        version = resolved
                                    }
                                    queue.addLast(dependency.selected)
                                }
                        }
                        version
                            ?: error(
                                "AnySDUI-Version: no dev.fediim:anysdui-runtime* on jvmRuntimeClasspath"
                            )
                    },
                "AnySDUI-Dependencies" to
                    anysduiJvmGraph.map { root ->
                        root.dependencies
                            .filterIsInstance<ResolvedDependencyResult>()
                            .filter { !it.isConstraint }
                            .map(coordinate)
                            .filterNot {
                                val (group, name) = it.split(":")
                                (group == "dev.fediim" && name in anysduiHostModules) ||
                                    group == "org.jetbrains.compose" ||
                                    group.startsWith("org.jetbrains.compose.") ||
                                    group == "androidx.compose" ||
                                    group.startsWith("androidx.compose.") ||
                                    (group == "org.jetbrains.kotlin" &&
                                        name.startsWith("kotlin-stdlib"))
                            }
                            .distinct()
                            .joinToString(",")
                    },
            )
        )
    }
    ```

2. Its `ProjectComponentIdentifier` branch maps this repository's project dependencies to `$GROUP:<project>-jvm:$VERSION_NAME`. If your module depends on other projects in its build, map them to their published coordinates there; otherwise leave it.
3. Build the JAR and read the manifest:

    ```bash
    ./gradlew :<your-module>:jvmJar
    unzip -p <your-module>/build/libs/*-jvm*.jar META-INF/MANIFEST.MF
    ```

4. A changed AnySDUI version changes `AnySDUI-Version` on the next build with no other edit.

## Test

1. Run the processor's tests:

    ```bash
    make test-processor
    ```

2. Run the tests of the catalog you changed, for example `./gradlew :anysdui-compose-material3:jvmTest`.

The generated `catalog.json` is the preferred path. To declare a catalog in code without KSP, or to extend the basic catalog, see [Manual catalog (code-first)](manual-catalog.md).

---
