import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    id("com.android.lint")
    alias(libs.plugins.kotlinSerialization)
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
        namespace = "dev.fediim.anysdui.protocol"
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
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest {
            // A2UI conformance harness: validates wire artifacts and catalogs against the v1.0
            // pin in contract/a2ui/ (envelopes since MIG-03 #332, catalogs since MIG-05 #333).
            // JVM-only — the harness is a build-time contract check, not runtime code. The helper
            // lives outside the module so :server can validate its DSL output against the same one
            // copy.
            kotlin.srcDir(rootProject.layout.projectDirectory.dir("contract/testing/kotlin"))
            dependencies {
                implementation(libs.json.schema.validator)
            }
        }
    }
}

// Every catalog module, because testEveryVendoredCatalogMatchesItsGeneratedOutput compares each
// vendored catalog against the processor output it came from. Until #219 only one catalog module
// was wired, which is why the Material catalogs drifted unnoticed through #205 and #210.
val catalogModules =
    listOf(
        "anysdui-compose-material",
        "anysdui-compose-material3",
        "anysdui-compose-foundation",
        "anysdui-compose-3d",
        "anysdui-compose-charts",
        "anysdui-compose-cupertino",
        "anysdui-compose-markdown",
        "anysdui-compose-basic",
        "anysdui-compose-mcp",
        "anysdui-compose-xr",
    )

tasks
    .matching { it.name == "jvmTest" }
    .configureEach { catalogModules.forEach { dependsOn(":$it:kspCommonMainKotlinMetadata") } }

// The contract directories the JVM tests read at run time, declared so that an edit to any of them
// re-runs the
// tests instead of restoring a cached pass (#379).
tasks.named<Test>("jvmTest") {
    val root = rootProject.layout.projectDirectory
    // A2uiSchemas (contract/testing): the pinned spec, for A2uiConformanceTest and CatalogTest.
    inputs
        .dir(root.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // A2uiSchemas.fixturesDir: the wire fixtures A2uiConformanceTest validates.
    inputs
        .dir(root.dir("contract/fixtures"))
        .withPropertyName("wireFixtures")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // CatalogTest and A2uiConformanceTest: the vendored catalogs, their type files and their
    // examples.
    inputs
        .dir(root.dir("contract/catalogs"))
        .withPropertyName("vendoredCatalogs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // CatalogTest, CatalogBundleTest and GenerationProfileTest compare against each module's KSP
    // output; the dependsOn above produces it, this makes a changed output re-run the tests (#876).
    catalogModules.forEach { module ->
        inputs
            .dir(root.dir("$module/build/generated/ksp/metadata/commonMain/resources"))
            .withPropertyName("generatedCatalog.$module")
            .withPathSensitivity(PathSensitivity.RELATIVE)
    }
    // CatalogTest checks the catalog list these documents state.
    inputs
        .files(
            root.dir("docs/reference/protocol").asFileTree.matching { include("**/*.md") },
                    )
        .withPropertyName("protocolDocs")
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
