import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    id("com.android.lint")
    alias(libs.plugins.mavenPublish)
}

// The one module that puts the Ktor client on a host's classpath for the runtime's sake (#902):
// :anysdui-runtime has no Ktor dependency, so a consumer that brings another transport inherits
// none.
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
        // The Kotlin package of WebSocketTransport is dev.fediim.anysdui.transport.ktor, the
        // namespace too.
        namespace = "dev.fediim.anysdui.transport.ktor"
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

    // RFC-0009 §6: this module may use what AnySDUI's modules share behind @AnysduiInternalApi.
    sourceSets.all { languageSettings.optIn("dev.fediim.anysdui.validation.AnysduiInternalApi") }

    sourceSets {
        commonMain.dependencies {
            api(project(":anysdui-runtime"))
            // api, not implementation: WebSocketTransport's constructor takes an HttpClient
            // (CONSTRAINTS.md C7).
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets)
        }
        // JVM and Android share one copy of the pinned-key trust code (#2019).
        val okHttpMain =
            create("okHttpMain") {
                dependsOn(commonMain.get())
                dependencies {
                    implementation(libs.ktor.client.okhttp)
                }
            }
        val jvmMain by getting {
            dependsOn(okHttpMain)
        }
        val androidMain by getting {
            dependsOn(okHttpMain)
        }
        val jsMain by getting {
            dependencies {
                implementation(libs.ktor.client.js)
            }
        }
        val wasmJsMain by getting {
            dependencies {
                implementation(libs.ktor.client.js)
            }
        }
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
                dependencies {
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
        val jvmTest by getting {
            dependencies {
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.websockets)
                // Test-only: WebSocketTransportTest checks sent frames against the pinned A2UI
                // schema; never in the POM.
                implementation(libs.json.schema.validator)
                // Test-only: one case reads a SurfaceHost list that is Compose snapshot state.
                implementation(libs.compose.runtime)
            }
        }
    }
}

// WebSocketTransportTest reads the pinned spec from contract/a2ui. Declared as an input so that
// editing it re-runs the tests instead of restoring a cached result.
tasks.named<Test>("jvmTest") {
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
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
