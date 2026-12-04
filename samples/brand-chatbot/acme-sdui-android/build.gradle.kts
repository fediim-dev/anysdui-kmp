plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// Variant "android": the design system is an AAR with no Kotlin Multiplatform, so this module wraps
// each of its components in a thin annotated function. KSP writes the catalog to
// build/generated/ksp/debug/resources/catalog.json.
android {
    namespace = "com.acme.sdui"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:brand")
    arg("anysdui.libraryVersion", "1.0.0")
    // The catalog `instructions`. The text is the option, so editing the file reruns KSP.
    arg(
        "anysdui.instructions",
        providers
            .fileContents(layout.projectDirectory.file("catalog-instructions.md"))
            .asText
            .get(),
    )
}

dependencies {
    implementation(project(":acme-designsystem"))
    implementation("dev.fediim:anysdui-annotations:1.0.0-alpha04")
    api("dev.fediim:anysdui-runtime:1.0.0-alpha04")
    implementation(libs.compose.foundation)
    ksp("dev.fediim:anysdui-processor:1.0.0-alpha04")
}
