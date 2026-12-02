plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// Variant "kmp": the design system is Kotlin Multiplatform source, so its components carry the
// annotations directly. KSP writes the catalog to
// build/generated/ksp/metadata/commonMain/resources/catalog.json.
kotlin {
    jvmToolchain(21)
    jvm()

    android {
        namespace = "com.acme.sdui.kmp"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation("dev.fediim:anysdui-annotations:1.0.0-alpha04")
                api("dev.fediim:anysdui-runtime:1.0.0-alpha04")
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
            }
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:brand")
    arg("anysdui.libraryVersion", "1.0.0")
    // One instructions file for both variants, so they cannot diverge.
    arg(
        "anysdui.instructions",
        providers
            .fileContents(
                layout.projectDirectory.file("../acme-sdui-android/catalog-instructions.md")
            )
            .asText
            .get(),
    )
}

dependencies {
    add("kspCommonMainMetadata", "dev.fediim:anysdui-processor:1.0.0-alpha04")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") {
        dependsOn("kspCommonMainKotlinMetadata")
    }
}
