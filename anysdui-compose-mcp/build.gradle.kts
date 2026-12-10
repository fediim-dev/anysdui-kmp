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

// The A2UI v1.0 MCP catalog (#1209): the McpApp component and the MCP data functions,
// published as dev.fediim:anysdui-compose-mcp (#1936).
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
        namespace = "dev.fediim.anysdui.compose.mcp"
        compileSdk {
            version =
                release(libs.versions.android.compileSdk.get().toInt()) {
                    minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
                }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        // #570, #1022: lintAndroidMain exists only with the com.android.lint plugin applied. Lint
        // runs its default checks and also reads commonMain; an error fails the task, warnings and
        // hints print and do not.
        lint {
            error += "NewApi"
        }

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
    }

    // RFC-0009 §6: this module may use what AnySDUI's modules share behind @AnysduiInternalApi.
    sourceSets.all { languageSettings.optIn("dev.fediim.anysdui.validation.AnysduiInternalApi") }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(project(":anysdui-annotations"))
                // api, not implementation: the generated *Renderer object implements
                // CatalogRenderer and exposes ComponentNode and RenderScope, so a consumer using
                // it needs those types too.
                api(project(":anysdui-runtime"))
                // api: the McpApp parameters are JsonElement, JsonArray and JsonObject (C7).
                api(libs.kotlinx.serialization.json)
                api(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            // Test-only, never in the POM: the test kit and the ui-test runner it carries.
            implementation(project(":anysdui-compose-testing"))
        }
        jvmTest.dependencies {
            // Test-only: the skiko natives that runComposeUiTest needs.
            implementation(compose.desktop.currentOs)
        }
    }
}

ksp {
    // The catalog id is upstream's URL, set by @SduiCatalog; a URL id needs an explicit slug.
    arg("anysdui.catalogSlug", "compose-mcp")
    arg("anysdui.schemaStyle", "a2ui-basic")
    // Upstream's McpApp declares no `weight`.
    arg("anysdui.componentWeight", "false")
    arg("anysdui.functionSets", "mcp")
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

// McpCatalogSchemaTest compares the generated catalog with the pinned upstream one;
// McpFixtureTest reads contract/fixtures/mcp-app.json.
tasks.named<Test>("jvmTest") {
    dependsOn("kspCommonMainKotlinMetadata")
    // runComposeUiTest draws off screen; no display on CI runners.
    systemProperty("java.awt.headless", "true")
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .file(rootProject.layout.projectDirectory.file("contract/fixtures/mcp-app.json"))
        .withPropertyName("mcpAppFixture")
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
