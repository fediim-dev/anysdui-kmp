import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ksp)
    alias(libs.plugins.mavenPublish)
}

dependencies {
    implementation(libs.ksp.api)
    implementation(libs.kotlinpoet)
    implementation(libs.kotlinpoet.ksp)
    implementation(libs.kotlinx.serialization.json)
    implementation(project(":anysdui-annotations"))

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.compile.testing)
    testImplementation(libs.kotlin.compile.testing.ksp)
    testImplementation(libs.ksp.compiler)
    testImplementation(project(":anysdui-runtime"))
    // Shares the A2UI conformance harness with :anysdui-protocol — see the srcDir below (#338).
    testImplementation(libs.json.schema.validator)
}

sourceSets {
    named("test") {
        kotlin.srcDir(rootProject.layout.projectDirectory.dir("contract/testing/kotlin"))
    }
}

// The pinned A2UI common_types.json, which catalog.bundle.json inlines (#345); one source, no hand
// copy.
tasks.named<ProcessResources>("processResources") {
    from(rootProject.layout.projectDirectory.file("contract/a2ui/common_types.json")) {
        into("a2ui")
    }
}

tasks.named<Test>("test") {
    // BasicCatalogEquivalenceTest reads the pinned spec; declared so a spec-only edit re-runs it.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("contract/a2ui"))
        .withPropertyName("a2uiPinnedSpec")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

mavenPublishing {
    configure(
        KotlinJvm(
            javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationHtml"),
            sourcesJar = SourcesJar.Sources(),
        )
    )
    // Central-ready only: registers the Portal target; nothing in this repo invokes it (#195).
    publishToMavenCentral()
}
