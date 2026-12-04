import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    )

    jvm()

    js {
        browser()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    android {
        namespace = "dev.fediim.anysdui.designsystem"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
        androidResources {
            enable = true
        }
    }
    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(project(":anysdui-annotations"))
                implementation(project(":anysdui-runtime"))
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.material.icons.core)
                implementation(libs.compose.ui)
                implementation(libs.compose.components.resources)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:anysdui:sample-designsystem")
    arg("anysdui.libraryVersion", "1.0.0")
    // The catalog `instructions` (RFC-0004 RD-29). The text is the option, so editing the file
    // reruns KSP.
    arg(
        "anysdui.instructions",
        providers
            .fileContents(layout.projectDirectory.file("catalog-instructions.md"))
            .asText
            .get(),
    )
}

dependencies {
    add("kspCommonMainMetadata", project(":anysdui-processor"))
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") {
        dependsOn("kspCommonMainKotlinMetadata")
    }
}

// Desktop JAR manifest stamp (#1886). AnySDUI-Version: the resolved anysdui-runtime version.
// AnySDUI-Dependencies: the direct runtime dependencies as JVM coordinates, minus what the host
// provides (the AnySDUI core, Compose, kotlin-stdlib). Copy this block into a design system;
// docs/guides/catalog/generate-catalog.md#desktop-jar-manifest explains it.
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
