plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
    application
}

kotlin { jvmToolchain(21) }

application { mainClass.set("com.acme.chat.agent.MainKt") }

// The agent loads the selected variant's catalog bundle from the classpath: /catalog.bundle.json.
sourceSets.main { resources.srcDir(rootProject.tasks.named("syncAcmeCatalog")) }

dependencies {
    implementation("dev.fediim:anysdui-agent:1.0.0-alpha04")
    implementation(project(":chat-wire"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    // The Compose compiler plugin is applied to every source set and wants the runtime on the
    // compile classpath; the agent's own code has no composables and ships without Compose.
    compileOnly(libs.compose.runtime)

    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.ktor.client.mock)
    // Compose is test-only: the render test draws the scripted surfaces with the KMP variant.
    testImplementation("dev.fediim:anysdui-compose-testing:1.0.0-alpha04")
    testImplementation("dev.fediim:anysdui-compose-basic:1.0.0-alpha04")
    testImplementation(project(":acme-sdui-kmp"))
    testImplementation(compose.desktop.currentOs)
}

tasks.test {
    // The tests read both variants' generated catalogs and types files and the tutorial with the
    // sample sources.
    val catalogs =
        mapOf(
            "acme.catalog.android" to
                rootProject.file(
                    "acme-sdui-android/build/generated/ksp/debug/resources/catalog.json"
                ),
            "acme.catalog.kmp" to
                rootProject.file(
                    "acme-sdui-kmp/build/generated/ksp/metadata/commonMain/resources/catalog.json"
                ),
            "acme.types.android" to
                rootProject.file(
                    "acme-sdui-android/build/generated/ksp/debug/resources/anysdui_types.brand.json"
                ),
            "acme.types.kmp" to
                rootProject.file(
                    "acme-sdui-kmp/build/generated/ksp/metadata/commonMain/resources/anysdui_types.brand.json"
                ),
            "acme.catalog.basic" to
                rootProject.file("../../contract/catalogs/compose-basic-catalog.json"),
        )
    dependsOn(":acme-sdui-android:kspDebugKotlin", ":acme-sdui-kmp:kspCommonMainKotlinMetadata")
    catalogs.forEach { (property, file) ->
        systemProperty(property, file.path)
        inputs.file(file).withPropertyName(property)
    }
    val tutorial = rootProject.file("../../docs/tutorials/design-system-chatbot.md")
    systemProperty("acme.tutorial", tutorial.path)
    systemProperty("acme.sample", rootProject.projectDir.path)
    inputs.files(tutorial).withPropertyName("tutorial")
    inputs
        .files(
            rootProject.fileTree(rootProject.projectDir) {
                include("**/*.kt", "**/*.kts", "**/*.md", "**/*.xml", "**/*.properties")
                exclude("**/build/**", "**/.gradle/**")
            }
        )
        .withPropertyName("sampleSources")
}
