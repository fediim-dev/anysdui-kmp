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
    alias(libs.plugins.mavenPublish)
}

// The optional video and audio players for the basic catalog's renderer hooks (#1446). Media3 is
// confined to androidMain and is the only place androidx.media3 may appear (C7).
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
        namespace = "dev.fediim.anysdui.compose.media"
        compileSdk {
            version =
                release(libs.versions.android.compileSdk.get().toInt()) {
                    minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
                }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        // #570, #1022: an error fails lintAndroidMain; warnings and hints print and do not.
        lint {
            error += "NewApi"
        }

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }

        // #1756: the lifecycle pause test runs in :anysdui-compose-media:testAndroidHostTest.
        withHostTest {}
    }

    sourceSets {
        commonMain {
            dependencies {
                // api: the public vals are typed VideoRenderer and AudioPlayerRenderer (C7).
                api(project(":anysdui-compose-foundation"))
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.material3)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            // Test-only, never in the POM: the test kit and the ui-test runner it carries.
            implementation(project(":anysdui-compose-testing"))
        }
        // Test-only: runComposeUiTest needs skiko's native library on the desktop JVM.
        jvmTest.dependencies { implementation(compose.desktop.currentOs) }
        androidMain.dependencies {
            implementation(libs.androidx.media3.exoplayer)
            implementation(libs.androidx.media3.ui)
        }
    }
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
