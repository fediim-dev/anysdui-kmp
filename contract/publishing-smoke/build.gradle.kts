plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// The version under test; verify-publication.sh passes the VERSION_NAME it just published.
val anysduiVersion = providers.gradleProperty("anysduiVersion").get()

// The BOM aligns every dev.fediim library; no other dev.fediim line in this build carries a
// version.
// KotlinDependencyHandler has no platform(), so the form is project.dependencies.platform(...).
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:$anysduiVersion")

kotlin {
    jvm {
        // A consumer that has not opted in cannot call what AnySDUI's modules share (RFC-0009 §6).
        // This
        // compilation is expected to fail and is attached to no lifecycle task; see UnoptedCall.kt.
        compilations.create("optInNegative") {
            defaultSourceSet.dependencies {
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-transport-ktor")
            }
        }
        // The snapshot collections of SurfaceHost and SurfaceState are read-only to a consumer
        // (#1738).
        // This compilation is expected to fail and is attached to no lifecycle task; see
        // ReadOnlyWrites.kt.
        compilations.create("readOnlyNegative") {
            defaultSourceSet.dependencies {
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-runtime")
            }
        }

        // A consumer that depends on one catalog and nothing else compiles against the types its
        // public API names (#1736, C7); attached to no lifecycle task, see CatalogOnlyAbi.kt.
        compilations.create("catalogOnly") {
            defaultSourceSet.dependencies {
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-compose-material3")
            }
        }
    }

    js {
        browser()
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(anysduiBom)
                // No direct dev.fediim:anysdui-runtime: CatalogRenderer must arrive through the
                // catalog's api dependency, which is what this build exists to prove.
                implementation("dev.fediim:anysdui-compose-foundation")
                // A component author declares the annotations KSP resolves (assumption
                // publishing-smoke-direct-annotations).
                implementation("dev.fediim:anysdui-annotations")
                // The agent SDK as a consumer gets it (RFC-0008 §9); see AgentSmoke.kt.
                implementation("dev.fediim:anysdui-agent")
                // The catalog model and validators as their own artifact (RFC-0009); see
                // ValidationSmoke.kt.
                implementation("dev.fediim:anysdui-validation")
                // The WebSocket transport is its own artifact since #902; see TransportSmoke.kt.
                implementation("dev.fediim:anysdui-transport-ktor")
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
            }
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:anysdui:publishing-smoke")
    arg("anysdui.libraryVersion", anysduiVersion)
}

dependencies {
    // kspCommonMainMetadata does not extend commonMain's configurations, so it imports the BOM
    // itself.
    add("kspCommonMainMetadata", anysduiBom)
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") {
        dependsOn("kspCommonMainKotlinMetadata")
    }
}
