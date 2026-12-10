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
        namespace = "dev.fediim.anysdui.compose.basic"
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
                implementation(project(":anysdui-annotations"))
                // api, not implementation: the generated *Renderer object implements
                // CatalogRenderer and
                // exposes ComponentNode and RenderScope, so a consumer using it needs those types
                // too.
                api(project(":anysdui-runtime"))
                // api: the Icon and Tabs parameters are JsonElement/JsonArray (C7).
                api(libs.kotlinx.serialization.json)
                api(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                // The 59 basic-catalog icon names; material-icons-core has 27 of them (#340,
                // operator-approved).
                implementation(libs.compose.material.icons.extended)
                // api: rememberMarkdown returns AnnotatedString (C7).
                api(libs.compose.ui)
                // Image.url loading (RFC-0004 A.7.4, RD-3): Ktor fetches, components-resources
                // decodes
                // (decodeToImageBitmap). resources is implementation (#536). ktor-client-core is
                // api (C7, #1642): the @AnysduiInternalApi LocalImageHttpClient names HttpClient.
                api(libs.ktor.client.core)
                implementation(libs.compose.components.resources)
            }
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        jsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            // Test-only (#508), never in the POM: the test kit and the ui-test runner it carries,
            // so NestingDepthRenderTest runs on every target this module tests.
            implementation(project(":anysdui-compose-testing"))
        }
        jvmTest.dependencies {
            // Test-only (#536, operator-approved): the mock engine serves the image, and
            // ImageComposeScene
            // needs skiko's native library to draw it.
            implementation(libs.ktor.client.mock)
            implementation(compose.desktop.currentOs)
        }
    }
}

ksp {
    // The catalog id is upstream's URL, set by @SduiCatalog; a URL id needs an explicit slug.
    arg("anysdui.catalogSlug", "compose-basic")
    arg("anysdui.schemaStyle", "a2ui-basic")
    arg("anysdui.libraryVersion", libs.versions.material3.get())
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

// Sources jars package the KSP output registered as a commonMain source dir above.
tasks
    .matching { it.name.endsWith("SourcesJar") || it.name == "sourcesJar" }
    .configureEach {
        dependsOn("kspCommonMainKotlinMetadata")
    }

// BasicCatalogSchemaTest compares the generated catalog with the pinned upstream one.
tasks.named<Test>("jvmTest") {
    dependsOn("kspCommonMainKotlinMetadata")
    // ImageComposeScene draws off screen; no display on CI runners.
    systemProperty("java.awt.headless", "true")
    // BasicSourceGuardTest scans every *Main source set, and only commonMain and jvmMain are
    // compile inputs.
    inputs
        .files(fileTree("src") { include("*Main/**/*.kt") })
        .withPropertyName("mainSourceSetsScannedByTests")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/resources"))
        .withPropertyName("generatedCatalog")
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
