plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
}

// Stands in for a design system that ships as a binary (an AAR): it knows nothing about AnySDUI.
android {
    namespace = "com.acme.ds"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

dependencies {
    api(libs.compose.runtime)
    api(libs.compose.foundation)
}
