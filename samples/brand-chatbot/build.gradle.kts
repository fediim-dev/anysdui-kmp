plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.ksp) apply false
}

// The generated catalog files of the selected variant, as the agent and the chat app read them.
val acmeVariant = providers.gradleProperty("acme.variant").getOrElse("android")

val syncAcmeCatalog by
    tasks.registering(Sync::class) {
        val (kspTask, resourcesDir) =
            when (acmeVariant) {
                "kmp" ->
                    ":acme-sdui-kmp:kspCommonMainKotlinMetadata" to
                        "acme-sdui-kmp/build/generated/ksp/metadata/commonMain/resources"
                else ->
                    ":acme-sdui-android:kspDebugKotlin" to
                        "acme-sdui-android/build/generated/ksp/debug/resources"
            }
        dependsOn(kspTask)
        // The app reads catalog.json and the types file; the agent reads the bundle, which inlines
        // the brand tokens.
        from(layout.projectDirectory.dir(resourcesDir)) {
            include("catalog.json", "anysdui_types.brand.json", "catalog.bundle.json")
        }
        // The basic catalog is mixed in alongside the brand catalog (multi-catalog rendering).
        from(layout.projectDirectory.dir("../../contract/catalogs")) {
            include("compose-basic-catalog.json", "compose-basic-catalog.bundle.json")
        }
        into(layout.buildDirectory.dir("acme-catalog"))
    }
