import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    id("com.android.lint")
    alias(libs.plugins.kotlinSerialization)
    // #436: test-only. composeCompiler compiles the @Composable lambda of the replay render test.
    // The org.jetbrains.compose plugin is not applied: it adds compose-resources artifacts to the
    // published iOS, JS and Wasm variants.
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.mavenPublish)
}

composeCompiler { targetKotlinPlatforms.set(setOf(KotlinPlatformType.jvm)) }

// What `compose.desktop.currentOs` resolves to, without the org.jetbrains.compose plugin: the
// desktop artifact with the skiko native runtime for the host running the tests.
val desktopTarget: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = if (System.getProperty("os.arch") in setOf("aarch64")) "arm64" else "x64"
    when {
        os.contains("mac") -> "macos-$arch"
        os.contains("win") -> "windows-$arch"
        else -> "linux-$arch"
    }
}

// Since #1788 the runtime module exposes the Compose runtime as `api`, so the jvm main compilation
// sees it and the compiler plugin lowers there, adding `$stable` fields to the ABI dump. The skip
// option only matters if the runtime leaves that classpath again. It belongs to the compiler
// plugin; the Gradle extension does not expose it.
kotlin.jvm().compilations.named("main") {
    compileTaskProvider.configure {
        compilerOptions.freeCompilerArgs.addAll(
            "-P",
            "plugin:androidx.compose.compiler.plugins.kotlin:skipIrLoweringIfRuntimeNotFound=true",
        )
    }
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
        namespace = "dev.fediim.anysdui.a2a"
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
            // Both are on the public surface (A2uiMessage; JsonElement/JsonObject fields), so `api`
            // per C7.
            api(project(":anysdui-protocol"))
            api(libs.kotlinx.serialization.json)
            // RFC-0004 B.2: `A2aTransport` implements the runtime's `SduiTransport`, the session
            // exposes `Flow`, and
            // the app passes a Ktor `HttpClientEngine`, so all three are on the public surface
            // (C7). The engine
            // itself is the app's (B.7); this module declares none.
            api(project(":anysdui-runtime"))
            api(libs.kotlinx.coroutines.core)
            api(libs.ktor.client.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest {
            // Validates the A2UI extension helpers' output against the vendored v1.0 schemas
            // (C2), and
            // reads the SPIKE-00 recordings in contract/fixtures/a2a/. JVM-only build-time contract
            // checks.
            kotlin.srcDir(rootProject.layout.projectDirectory.dir("contract/testing/kotlin"))
            dependencies {
                implementation(libs.json.schema.validator)
                // The fake A2A agent (FakeA2aAgent.kt) and the OkHttp engine the client tests run
                // on.
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.client.okhttp)
                // A real SurfaceHost exposes its surfaces as Compose snapshot state; the runtime
                // keeps Compose
                // `implementation`, so tests that read surfaces need it on their own classpath.
                implementation(libs.compose.runtime)
                // #436: the replay render test draws the basic catalog in a headless skiko scene.
                implementation(project(":anysdui-compose-foundation"))
                implementation(
                    "org.jetbrains.compose.desktop:desktop-jvm-$desktopTarget:" +
                        libs.versions.composeMultiplatform.get()
                )
            }
        }
    }
}

// The replay suite (#349) and the schema checks read the recordings in contract/fixtures/a2a/ and
// the pinned spec in
// contract/a2ui/. Declared as inputs so that editing a fixture re-runs the tests instead of
// restoring a cached result.
tasks.named<Test>("jvmTest") {
    systemProperty("java.awt.headless", "true")
    inputs
        .file(
            rootProject.layout.projectDirectory.file(
                "contract/catalogs/compose-foundation-catalog.json"
            )
        )
        .withPropertyName("composeFoundationCatalog")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/fixtures/a2a"))
        .withPropertyName("a2aFixtures")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/code-first"))
        .withPropertyName("codeFirstGolden")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // #1447: ManualCatalogGuideTest reads the guide, the nav and the two guides that link to it,
    // and the agent-side snippet file.
    inputs
        .file(rootProject.layout.projectDirectory.file("docs/guides/catalog/manual-catalog.md"))
        .withPropertyName("manualCatalogGuide")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .file(rootProject.layout.projectDirectory.file("mkdocs.yml"))
        .withPropertyName("mkdocsNav")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .file(
            rootProject.layout.projectDirectory.file("docs/guides/catalog/annotate-components.md")
        )
        .withPropertyName("annotateComponentsGuide")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .file(rootProject.layout.projectDirectory.file("docs/guides/catalog/generate-catalog.md"))
        .withPropertyName("generateCatalogGuide")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .file(
            rootProject.layout.projectDirectory.file(
                "anysdui-agent/src/commonTest/kotlin/dev/fediim/anysdui/agent/guide/ManualCatalogAgentSnippet.kt"
            )
        )
        .withPropertyName("manualCatalogAgentSnippet")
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
