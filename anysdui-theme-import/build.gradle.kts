// Unpublished JVM tool (C7): imports DTCG and AGenUI design tokens into a ThemeSpec (RFC-0002 §9
// Seq 14, #357).
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    application
}

application {
    mainClass.set("dev.fediim.anysdui.themeimport.ThemeImportCliKt")
    applicationName = "theme-import"
}

tasks.named<JavaExec>("run") {
    // Relative --light/--dark/--in/--out paths resolve against the repository root.
    workingDir = rootProject.projectDir
}

dependencies {
    implementation(project(":anysdui-runtime"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.junit)
}
