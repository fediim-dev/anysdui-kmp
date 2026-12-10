import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    id("com.android.lint")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.mavenPublish)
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
        namespace = "dev.fediim.anysdui.compose.foundation"
        compileSdk {
            version =
                release(libs.versions.android.compileSdk.get().toInt()) {
                    minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
                }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        // #570, #1022: lintAndroidMain exists only with the com.android.lint plugin applied. Lint
        // runs its default
        // checks and also reads commonMain; an error fails the task, warnings and hints print and
        // do not.
        lint {
            error += "NewApi"
        }

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                api(project(":anysdui-annotations"))
                // api, not implementation: the generated *Renderer object implements
                // CatalogRenderer and
                // exposes ComponentNode and RenderScope, so a consumer using it needs those types
                // too.
                api(project(":anysdui-runtime"))
                api(libs.compose.runtime)
                api(libs.compose.foundation)
                implementation(libs.compose.material3)
                api(libs.compose.ui)
                implementation(libs.compose.components.resources)
                api(libs.kotlinx.serialization.json)
                implementation(libs.kotlinx.datetime)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            // Test-only (#479), never in the POM: the test kit and the skiko natives that
            // runComposeUiTest needs.
            implementation(project(":anysdui-compose-testing"))
            // KitFoundationTest mixes a material3 component into a foundation surface.
            implementation(project(":anysdui-compose-material3"))
            implementation(compose.desktop.currentOs)
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:anysdui:compose-foundation")
    arg("anysdui.libraryVersion", libs.versions.composeMultiplatform.get())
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
    // The test-only fixture catalog in jvmTest runs the real emitted container code (#1325).
    add("kspJvmTest", project(":anysdui-processor"))
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") {
        dependsOn("kspCommonMainKotlinMetadata")
    }
}

// Sources jars package the KSP output registered as a commonMain source dir above.
tasks
    .matching { it.name.endsWith("SourcesJar") || it.name == "sourcesJar" }
    .configureEach {
        dependsOn("kspCommonMainKotlinMetadata")
    }

// The kit tests draw off screen (no display on CI runners) and read the vendored catalogs (#479).
tasks.named<Test>("jvmTest") {
    systemProperty("java.awt.headless", "true")
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/catalogs"))
        .withPropertyName("vendoredCatalogs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

mavenPublishing {
    configure(
        KotlinMultiplatform(
            javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationHtml"),
            sourcesJar = SourcesJar.Sources(),
        )
    )
    // Central-ready only: registers the Portal target; nothing in this repo invokes it (#195).
    publishToMavenCentral()
}
