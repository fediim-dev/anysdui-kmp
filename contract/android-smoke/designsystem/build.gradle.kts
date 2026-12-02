// Stands in for the binary design system a consumer cannot modify: no AnySDUI annotations.
plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "com.acme.ds"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

dependencies { implementation(libs.compose.foundation) }
