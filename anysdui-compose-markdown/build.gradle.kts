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
        namespace = "dev.fediim.anysdui.compose.markdown"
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
                // CatalogRenderer and exposes ComponentNode and RenderScope, so a consumer using
                // it needs those types too.
                api(project(":anysdui-runtime"))
                // implementation: no public type names a JSON type (`text` is a String).
                implementation(libs.kotlinx.serialization.json)
                api(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.kotlinx.coroutines.core)
                // api: the public Markdown composable takes a Modifier (C7).
                api(libs.compose.ui)
                // implementation: no parser type is public; this is the only module with it
                // (#1640).
                implementation(libs.jetbrains.markdown)
                // implementation: no highlights type is public; this is the only module with it
                // (#1641).
                implementation(libs.snipme.highlights)
                // implementation: the shared image loader (RFC-0004 A.7.4) loads Markdown images
                // (#1642, Human gate 2, decision comment 6827476207). It brings Ktor and its
                // engines (declared only in basic), components-resources and
                // material-icons-extended into this module's graph; no basic type is public
                // here.
                implementation(project(":anysdui-compose-foundation"))
            }
        }
        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            // Test-only, never in the POM: the test kit and the skiko natives that
            // runComposeUiTest needs.
            implementation(project(":anysdui-compose-testing"))
            implementation(compose.desktop.currentOs)
            implementation(libs.ktor.client.mock)
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:anysdui:compose-markdown")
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

// Sources jars package the KSP output registered as a commonMain source dir above.
tasks
    .matching { it.name.endsWith("SourcesJar") || it.name == "sourcesJar" }
    .configureEach {
        dependsOn("kspCommonMainKotlinMetadata")
    }

// The render tests draw off screen (no display on CI runners) and read the vendored catalogs.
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
