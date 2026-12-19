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

// #1894: the design guides ship as classpath resources of the JVM artifact, copied from contract/.
val designGuideResources =
    tasks.register<Sync>("designGuideResources") {
        into(layout.buildDirectory.dir("generated/designGuideResources"))
        from(rootProject.layout.projectDirectory.dir("contract/design-guides")) {
            include("*/SKILL.md")
            into("dev/fediim/anysdui/agent/design/guides")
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
        namespace = "dev.fediim.anysdui.agent"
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
            api(project(":anysdui-protocol"))
            // RcCatalog and the validators (RFC-0009): api, because RcCatalog is on the SDK's
            // public surface.
            // Not :anysdui-runtime, so an agent's classpath has no Compose.
            api(project(":anysdui-validation"))
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmMain {
            resources.srcDir(designGuideResources)
        }
        jvmTest.dependencies {
            // Test-only: its YAML support (Jackson 3) loads the vendored upstream agent suites
            // (#812),
            // as :anysdui-runtime's tests do for the renderer suite; never in a POM.
            implementation(libs.json.schema.validator)
        }
    }
}

// Timed latency/scaling suites run apart from other modules' test JVMs in jvmScalingTest so
// parallel CPU contention on shared CI runners cannot skew wall-clock p95/ratio checks.
val scalingTests =
    listOf(
        "dev.fediim.anysdui.agent.conformance.DirectJsonScalingConformanceTest",
        "dev.fediim.anysdui.agent.format.tsx.TsxScalingTest",
    )

// The agent conformance harness (#812) reads the vendored blueprint suites and the known-failures
// files from contract/a2ui-agent. Declared as an input so that editing any of them re-runs the
// tests.
tasks.named<Test>("jvmTest") {
    filter { scalingTests.forEach { excludeTestsMatching(it) } }
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui-agent"))
        .withPropertyName("a2uiAgentSuites")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The example payloads the Direct JSON round-trip test reads (#814).
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/catalogs"))
        .withPropertyName("catalogExamples")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The generated skills the skill generator's output is compared with (#819).
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/skills"))
        .withPropertyName("catalogSkills")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The guide whose Kotlin blocks GuideSnippetSourceTest holds against the compiled snippets
    // (#820).
    inputs
        .dir(rootProject.layout.projectDirectory.dir("docs/agent-sdk"))
        .withPropertyName("agentSdkGuide")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The guide's A2A block is compiled in anysdui-agent-a2a; GuideSnippetSourceTest reads that
    // file too (#821).
    inputs
        .file(
            rootProject.layout.projectDirectory.file(
                "anysdui-agent-a2a/src/commonTest/kotlin/dev/fediim/anysdui/agent/a2a/A2aGuideSnippet.kt"
            )
        )
        .withPropertyName("a2aGuideSnippet")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The protocol's common types, which the basic catalog's prompt test supplies as a referenced
    // document (#816).
    inputs
        .file(rootProject.layout.projectDirectory.file("contract/a2ui/common_types.json"))
        .withPropertyName("commonTypes")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // #1447: the golden CodeFirstGoldenLoadTest loads.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/code-first"))
        .withPropertyName("codeFirstGolden")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // #1894: the design guides BuiltInDesignGuidesTest compares with the shipped resources.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/design-guides"))
        .withPropertyName("designGuides")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.register<Test>("jvmScalingTest") {
    description = "Runs the timed scaling/latency tests alone; run it on its own."
    group = "verification"
    val jvmTest = tasks.named<Test>("jvmTest").get()
    testClassesDirs = jvmTest.testClassesDirs
    classpath = jvmTest.classpath
    filter { scalingTests.forEach { includeTestsMatching(it) } }
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui-agent"))
        .withPropertyName("a2uiAgentSuites")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// #1350: lints a candidate payload against catalog bundles, running the jvm `main` compilation
// with no plugin: `./gradlew :anysdui-agent:lintA2ui --args="<candidate.json> <bundle.json>..."`
val jvmMainCompilation = kotlin.jvm().compilations.getByName("main")

tasks.register<JavaExec>("lintA2ui") {
    group = "verification"
    description = "Canonicalizes and lints an A2UI payload file against catalog bundles."
    classpath =
        files(jvmMainCompilation.output.allOutputs, jvmMainCompilation.runtimeDependencyFiles)
    mainClass.set("dev.fediim.anysdui.agent.cli.LintCliKt")
    workingDir = rootProject.projectDir
}

tasks.register<JavaExec>("compileA2ui") {
    group = "verification"
    description = "Compiles Structure IR JSON or static TSX into STRICT-validated A2UI messages."
    classpath =
        files(jvmMainCompilation.output.allOutputs, jvmMainCompilation.runtimeDependencyFiles)
    mainClass.set("dev.fediim.anysdui.agent.cli.CompileCliKt")
    workingDir = rootProject.projectDir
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
