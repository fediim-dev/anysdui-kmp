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

// The catalog model, the validators and the expression evaluator, without Compose and without Ktor
// (RFC-0009): what an agent or a server needs to check A2UI messages, and what :anysdui-runtime
// renders from.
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
        // The Kotlin packages are dev.fediim.anysdui.validation(.validation|.catalog); a namespace
        // is per module.
        namespace = "dev.fediim.anysdui.validation"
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

    // RFC-0009 §6: this module declares @AnysduiInternalApi and uses what it marks.
    sourceSets.all { languageSettings.optIn("dev.fediim.anysdui.validation.AnysduiInternalApi") }

    sourceSets {
        commonMain.dependencies {
            api(project(":anysdui-protocol"))
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.datetime)
        }
    }
}

tasks.named<Test>("jvmTest") {
    val root = rootProject.layout.projectDirectory
    // FoundationItemCallsTest and VendoredCatalogValidationTest read the vendored catalogs (#379).
    inputs
        .dir(root.dir("contract/catalogs"))
        .withPropertyName("vendoredCatalogs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // CommonTypesDriftTest compares the embedded common types with the vendored file.
    inputs
        .file(root.file("contract/a2ui/common_types.json"))
        .withPropertyName("vendoredCommonTypes")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // PropertyMessageEmittersTest scans the runtime's common sources too: an emitter added there
    // must re-run it.
    inputs
        .dir(root.dir("anysdui-runtime/src/commonMain"))
        .withPropertyName("runtimeCommonSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // LocaleFormattersTest expects en-US, and FN-02 (#352) formats for the device locale, so the
    // test JVM
    // must not inherit the host's locale.
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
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
