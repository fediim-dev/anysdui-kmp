import org.gradle.api.publish.PublishingExtension
import org.gradle.authentication.http.BasicAuthentication
import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.dokka.gradle.engine.parameters.VisibilityModifier
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.mavenPublish) apply false
    alias(libs.plugins.dokka)
}

allprojects {
    tasks
        .matching { it.name.startsWith("checkComposeUiTestConfiguration") }
        .configureEach {
            enabled = false
        }
    tasks.withType<Test>().configureEach {
        testLogging {
            events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

val abiValidationKeepUnsupportedTargets =
    providers
        .gradleProperty("abiValidationKeepUnsupportedTargets")
        .map { it.toBooleanStrict() }
        .orElse(true)

// Must stay aligned with EXPECTED_MODULES in tools/verify-publication.sh (anysdui-bom is pom-only).
val abiValidatedModules =
    setOf(
        "anysdui-annotations",
        "anysdui-protocol",
        "anysdui-runtime",
        "anysdui-processor",
        "anysdui-compose-foundation",
        "anysdui-compose-material3",
        "anysdui-compose-3d",
        "anysdui-compose-charts",
        "anysdui-compose-cupertino",
        "anysdui-compose-markdown",
        "anysdui-compose-mcp",
        "anysdui-compose-media",
        "anysdui-compose-testing",
        "anysdui-compose-xr",
        "anysdui-a2a",
        "anysdui-agent",
        "anysdui-transport-ktor",
        "anysdui-validation",
    )

subprojects {
    // The catalog modules add KSP's metadata output to commonMain, which every per-target KSP task
    // (kspKotlinJvm, kspAndroidMain, ...) reads; Gradle 9.9 fails a build on that undeclared input.
    plugins.withId("com.google.devtools.ksp") {
        // By name only: resolving a task collection would create every task, and under Kotlin 2.5
        // creating an iOS KSP task fails on an Intel Mac host.
        val metadataKsp = "kspCommonMainKotlinMetadata"
        tasks
            .named { it.startsWith("ksp") && it != metadataKsp }
            .configureEach { if (metadataKsp in project.tasks.names) dependsOn(metadataKsp) }
    }
    plugins.withId("com.vanniktech.maven.publish") {
        extensions.configure<PublishingExtension> {
            repositories {
                val reposiliteBaseUrl =
                    providers
                        .gradleProperty("reposilite.url")
                        .orElse(providers.environmentVariable("REPOSILITE_URL"))
                        .orNull
                        ?.trim()
                        ?.trimEnd('/')
                if (!reposiliteBaseUrl.isNullOrEmpty()) {
                    val publishVersion =
                        providers
                            .gradleProperty("VERSION_NAME")
                            .orElse(provider { version.toString() })
                            .get()
                    val reposiliteTargetUrl =
                        if (publishVersion.endsWith("-SNAPSHOT")) {
                            "$reposiliteBaseUrl/snapshots"
                        } else {
                            "$reposiliteBaseUrl/releases"
                        }
                    maven {
                        name = "Reposilite"
                        url = uri(reposiliteTargetUrl)
                        isAllowInsecureProtocol = reposiliteTargetUrl.startsWith("http://")
                        credentials {
                            username =
                                providers
                                    .gradleProperty("reposilite.user")
                                    .orElse(providers.gradleProperty("ReposiliteUsername"))
                                    .orElse(providers.environmentVariable("REPOSILITE_USERNAME"))
                                    .orNull
                            password =
                                providers
                                    .gradleProperty("reposilite.token")
                                    .orElse(providers.gradleProperty("ReposilitePassword"))
                                    .orElse(providers.environmentVariable("REPOSILITE_TOKEN"))
                                    .orNull
                        }
                        authentication { create<BasicAuthentication>("basic") }
                    }
                }
            }
        }
    }
    if (name in abiValidatedModules) {
        pluginManager.apply("org.jetbrains.dokka")
        extensions.configure<DokkaExtension> {
            dokkaSourceSets.configureEach { documentedVisibilities(VisibilityModifier.Public) }
        }
        dependencies { "dokkaPlugin"(project(":dokka-ai-doc-markers")) }
        listOf("org.jetbrains.kotlin.multiplatform", "org.jetbrains.kotlin.jvm").forEach {
            kotlinPlugin ->
            pluginManager.withPlugin(kotlinPlugin) {
                extensions.configure<KotlinProjectExtension> {
                    @OptIn(ExperimentalAbiValidation::class)
                    abiValidation {
                        keepLocallyUnsupportedTargets.set(abiValidationKeepUnsupportedTargets)
                        filters {
                            exclude {
                                annotatedWith.add(
                                    "dev.fediim.anysdui.validation.AnysduiInternalApi"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

dependencies {
    abiValidatedModules.forEach { dokka(project(":$it")) }
    dokkaPlugin(project(":dokka-ai-doc-markers"))
}

dokka { dokkaPublications.html { failOnWarning.set(true) } }
