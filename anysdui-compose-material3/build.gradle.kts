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
        namespace = "dev.fediim.anysdui.compose.material3"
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
                // The @SduiTheme token objects live here (#2013); named in ksp
                // `anysdui.themeObjects`.
                api(project(":anysdui-compose-foundation"))
                // api, not implementation: the generated *Renderer object implements
                // CatalogRenderer and
                // exposes ComponentNode and RenderScope, so a consumer using it needs those types
                // too.
                api(project(":anysdui-runtime"))
                api(libs.compose.runtime)
                api(libs.compose.foundation)
                api(libs.compose.material3)
                implementation(libs.compose.material.icons.core)
                api(libs.compose.ui)
                implementation(libs.compose.components.resources)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.serialization.json)
        }
        jvmTest.dependencies {
            // Test-only (#479), never in the POM: the test kit and the skiko natives that
            // runComposeUiTest needs.
            implementation(project(":anysdui-compose-testing"))
            implementation(compose.desktop.currentOs)
            // Test-only (#1186): sends the back event that the window gives Escape.
            implementation(libs.androidx.navigationevent.desktop)
            implementation(libs.androidx.navigationevent.compose.desktop)
        }
    }
}

val foundationCatalog =
    rootProject.layout.projectDirectory.file(
        "anysdui-compose-foundation/build/generated/ksp/metadata/commonMain/resources/catalog.json"
    )

ksp {
    arg("anysdui.catalogId", "urn:anysdui:compose-material3")
    arg("anysdui.libraryVersion", libs.versions.material3.get())
    // The components that animate their own state colours (RFC-0006 §4.3, §6.4): their colour
    // parameters are read with the non-animated accessors, so the two motions do not fight.
    arg(
        "anysdui.animatesInternally",
        "M3RadioButton,M3OutlinedTextField,M3NavigationBarItem",
    )
    // The A2UI basic components and foundation's extras come from foundation's own KSP output
    // (#2015); the path is absolute because the processor opens it with File(path).
    arg(
        "anysdui.includeCatalogs",
        "dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer=" +
            foundationCatalog.asFile.absolutePath,
    )
    // The Material 3 token objects live in compose-foundation (#2013); this catalog uses them.
    arg(
        "anysdui.themeObjects",
        listOf("Colors", "Shapes", "Typography", "Icons").joinToString(",") {
            "dev.fediim.anysdui.compose.foundation.Material3$it"
        },
    )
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

tasks
    .matching { it.name == "kspCommonMainKotlinMetadata" }
    .configureEach {
        dependsOn(":anysdui-compose-foundation:kspCommonMainKotlinMetadata")
        inputs
            .file(foundationCatalog)
            .withPropertyName("foundationCatalog")
            .withPathSensitivity(PathSensitivity.RELATIVE)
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
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPin")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .file(
            rootProject.layout.projectDirectory.file("contract/fixtures/basic-all-components.json")
        )
        .withPropertyName("basicAllComponents")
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
