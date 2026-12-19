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
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.mavenPublish)
}

kotlin {
    explicitApi()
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
        namespace = "dev.fediim.anysdui.runtime"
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
            // The catalog model and the validators (RFC-0009): the runtime's public signatures name
            // their types.
            api(project(":anysdui-validation"))
            // C7: the internal catalog helpers take the annotation enums (#1759).
            api(project(":anysdui-annotations"))
            api(libs.kotlinx.serialization.json)
            // C7: the dump names Compose and coroutines types, so consumers get them at compile
            // scope.
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.kotlinx.coroutines.core)
            // No Ktor here (#902): WebSocketTransport lives in :anysdui-transport-ktor, so a
            // consumer of the
            // runtime, the agent SDK among them, inherits no Ktor client.
        }
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
            }
        val iosArm64Main by getting {
            dependsOn(iosMain)
        }
        val iosSimulatorArm64Main by getting {
            dependsOn(iosMain)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.datetime)
            // Test-only (#705): virtual time for the repaint throttle; not in the POM.
            implementation(libs.kotlinx.coroutines.test)
        }
        val jvmTest by getting {
            // The conformance harness checks the errors it expects against renderer_to_agent.json
            // with A2uiSchemas (#1574), as :anysdui-a2a's tests do.
            kotlin.srcDir(rootProject.layout.projectDirectory.dir("contract/testing/kotlin"))
            dependencies {
                // Test-only: its YAML support (Jackson 3) loads the vendored upstream conformance
                // suite (#326). Already used by the :anysdui-protocol and :server tests; never in
                // the POM.
                implementation(libs.json.schema.validator)
                // Test-only (#1876): 3.0.1, from Jackson 3 YAML, overruns its buffer when an
                // astral-plane character straddles a 1024-char read (upstream validator_v1_0.yaml).
                implementation(libs.snakeyaml.engine)
                // Test-only back-edge (#377/L3): the conformance harness builds the renderer
                // capabilities with :anysdui-a2a's a2uiRendererCapabilities. :anysdui-a2a already
                // depends on this module, but only for main code, so there is no task cycle; never
                // in the POM.
                implementation(project(":anysdui-a2a"))
                // Test-only, never in the POM (#1366): ImageComposeScene needs skiko's native
                // library to draw the pixel tests of GraphicsLayerRenderTest, as in
                // :anysdui-compose-charts.
                implementation(compose.desktop.currentOs)
                // Test-only back-edges, never in the POM (#1578): the framework adapter suites
                // render the vendored basic catalog's components through the kit's ui-test.
                // Both modules depend on this one's main code only, so there is no task cycle.
                implementation(project(":anysdui-compose-testing"))
                implementation(project(":anysdui-compose-foundation"))
            }
        }
    }
}

// The upstream conformance harness (#326) reads the pinned spec, the vendored suite and the
// known-failures list from contract/. Declared as inputs so that editing any of them re-runs the
// tests instead of restoring a cached result that would hide a grown known-failures list.
tasks.named<Test>("jvmTest") {
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui-conformance"))
        .withPropertyName("a2uiConformanceSuite")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // VendoredCatalogValidationRuntimeTest and CatalogFunctionCoverageTest read the vendored
    // catalogs (#379).
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/catalogs"))
        .withPropertyName("vendoredCatalogs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // TypedBasicCatalogTest scans the typed catalog's sources, which are in :anysdui-validation.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("anysdui-validation/src"))
        .withPropertyName("validationSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // TypedBasicCatalogTest also walks this module's own *Main source sets, resources included;
    // only commonMain and jvmMain are compile inputs (#876).
    inputs
        .files(fileTree("src") { include("*Main/**") })
        .withPropertyName("runtimeMainSourceSetsScannedByTests")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // A2uiErrorEchoSourceTest scans the agent's *Main source sets too (#827).
    inputs
        .dir(rootProject.layout.projectDirectory.dir("anysdui-agent/src"))
        .withPropertyName("agentSourcesScannedByTests")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The upstream suite's formatNumber/formatCurrency/formatDate expectations are en-US, and FN-02
    // (#352)
    // formats for the device locale, so the test JVM must not inherit the host's locale.
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    // Keeps the adapter suites' dialog (#1578) from needing a display on the build host.
    systemProperty("java.awt.headless", "true")
}

// The state benchmark (#358) is a measurement, not a test: `make bench-state` runs it through
// benchState, and jvmTest (so test-ci) excludes it. ImageComposeScene needs skiko's native library
// to draw, and only this configuration adds it, so the jvmTest, test-ci and POM classpaths are
// unchanged.
val benchStateRuntime: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(KotlinPlatformType.attribute, KotlinPlatformType.jvm)
    }
    shouldResolveConsistentlyWith(configurations.getByName("jvmTestRuntimeClasspath"))
}

dependencies {
    benchStateRuntime(compose.desktop.currentOs)
}

val stateBenchmarkClass = "dev.fediim.anysdui.runtime.bench.StateBenchmark"

val motionBenchmarkClass = "dev.fediim.anysdui.runtime.bench.MotionBenchmark"

tasks.named<Test>("jvmTest") {
    filter.excludeTestsMatching(stateBenchmarkClass)
    filter.excludeTestsMatching(motionBenchmarkClass)
}

tasks.register<Test>("benchState") {
    group = "verification"
    description =
        "Runs the DataModel binding and recomposition benchmark (#358); writes build/bench/state-benchmark.json."
    val jvmTestCompilation = kotlin.jvm().compilations.getByName("test")
    useJUnit()
    testClassesDirs = jvmTestCompilation.output.classesDirs
    classpath =
        files(
            jvmTestCompilation.output.allOutputs,
            jvmTestCompilation.runtimeDependencyFiles,
            benchStateRuntime,
        )
    filter.includeTestsMatching(stateBenchmarkClass)
    outputs.upToDateWhen { false }
    maxHeapSize = "2g"
    jvmArgs("-Djava.awt.headless=true")
    systemProperty(
        "bench.warmupSeconds",
        providers.gradleProperty("bench.warmupSeconds").getOrElse("5"),
    )
    systemProperty(
        "bench.measureSeconds",
        providers.gradleProperty("bench.measureSeconds").getOrElse("30"),
    )
    systemProperty("bench.outDir", layout.buildDirectory.dir("bench").get().asFile.absolutePath)
    testLogging.showStandardStreams = true
}

// The state-transition benchmark (RFC-0006 MOT-02): the same measurement harness as benchState, so
// the classpath, the heap and the settings are shared; `make bench-motion` runs it.
tasks.register<Test>("benchMotion") {
    group = "verification"
    description =
        "Runs the state-transition benchmark (MOT-02); writes build/bench/motion-benchmark.json."
    val jvmTestCompilation = kotlin.jvm().compilations.getByName("test")
    useJUnit()
    testClassesDirs = jvmTestCompilation.output.classesDirs
    classpath =
        files(
            jvmTestCompilation.output.allOutputs,
            jvmTestCompilation.runtimeDependencyFiles,
            benchStateRuntime,
        )
    filter.includeTestsMatching(motionBenchmarkClass)
    outputs.upToDateWhen { false }
    maxHeapSize = "2g"
    jvmArgs("-Djava.awt.headless=true")
    systemProperty(
        "bench.warmupSeconds",
        providers.gradleProperty("bench.warmupSeconds").getOrElse("5"),
    )
    systemProperty(
        "bench.measureSeconds",
        providers.gradleProperty("bench.measureSeconds").getOrElse("30"),
    )
    systemProperty("bench.outDir", layout.buildDirectory.dir("bench").get().asFile.absolutePath)
    testLogging.showStandardStreams = true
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
