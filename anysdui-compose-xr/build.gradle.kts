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
    android {
        namespace = "dev.fediim.anysdui.compose.xr"
        compileSdk {
            version =
                release(libs.versions.android.compileSdk.get().toInt()) {
                    minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
                }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        // lintAndroidMain exists only with com.android.lint applied (#570, #1022); errors fail it.
        lint { error += "NewApi" }
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }

    jvm()

    iosArm64()
    iosSimulatorArm64()

    js { browser() }

    @OptIn(ExperimentalWasmDsl::class) wasmJs { browser() }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(project(":anysdui-annotations"))
                api(project(":anysdui-runtime"))
                api(libs.kotlinx.serialization.json)
                api(libs.compose.runtime)
                implementation(libs.compose.foundation)
                api(libs.compose.ui)
            }
        }
        androidMain.dependencies {
            implementation(libs.androidx.xr.compose)
            implementation(libs.androidx.xr.scenecore)
        }
        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(project(":anysdui-compose-testing"))
            implementation(compose.desktop.currentOs)
        }
    }
}

ksp {
    arg("anysdui.catalogId", "urn:anysdui:compose-xr")
    arg("anysdui.libraryVersion", "1.0.0")
    arg(
        "anysdui.instructions",
        providers
            .fileContents(layout.projectDirectory.file("catalog-instructions.md"))
            .asText
            .map { it.trim() }
            .get(),
    )
}

dependencies { add("kspCommonMainMetadata", project(":anysdui-processor")) }

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    if (name != "kspCommonMainKotlinMetadata") {
        dependsOn("kspCommonMainKotlinMetadata")
    }
}

tasks.named<Test>("jvmTest") {
    dependsOn("kspCommonMainKotlinMetadata")
    inputs
        .dir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/resources"))
        .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
}

// Sources jars package the KSP output registered as a commonMain source dir above.
tasks
    .matching { it.name.endsWith("SourcesJar") || it.name == "sourcesJar" }
    .configureEach { dependsOn("kspCommonMainKotlinMetadata") }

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
