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
        namespace = "dev.fediim.anysdui.compose.threed"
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
                // api, not implementation: LocalModelSourcePolicy exposes ModelSourcePolicy from
                // this module's public surface, so a consumer wiring it needs the type too.
                api(project(":anysdui-runtime"))
                // api, not implementation: ModelAssetLoader's constructor and `client` name
                // HttpClient (C7).
                // The loader moved here from the runtime (#902), which has no Ktor dependency.
                api(libs.ktor.client.core)
                api(libs.compose.runtime)
                implementation(libs.compose.foundation)
                api(libs.compose.ui)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        // Android, iOS and Desktop render through SceneViewer; web through sceneview-web
        // (CONSTRAINTS.md C1).
        val sceneViewMain =
            create("sceneViewMain") {
                dependsOn(commonMain.get())
                dependencies {
                    implementation(libs.sceneview.compose)
                }
            }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        // DefaultModelAssetLoader builds its own client, so each target ships an engine.
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        androidMain.get().dependsOn(sceneViewMain)
        jvmMain.get().dependsOn(sceneViewMain)
        jsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        val iosMain =
            create("iosMain") {
                dependsOn(sceneViewMain)
                dependencies {
                    api(libs.sceneview.compose)
                    implementation(libs.ktor.client.darwin)
                }
            }
        val iosArm64Main by getting {
            dependsOn(iosMain)
        }
        val iosSimulatorArm64Main by getting {
            dependsOn(iosMain)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            // ModelAssetLoaderTest serves models from a local Ktor server.
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
            implementation(project(":anysdui-compose-testing"))
            implementation(compose.desktop.currentOs)
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:anysdui:compose-3d")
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
    // Declares the agent-called model3d_* camera functions in this catalog (RFC-0004 A.6).
    arg("anysdui.functionSets", "model3d")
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
