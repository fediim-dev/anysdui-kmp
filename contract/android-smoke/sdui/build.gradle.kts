plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// The version under test; verify-publication.sh passes the VERSION_NAME it just published.
val anysduiVersion = providers.gradleProperty("anysduiVersion").get()

android {
    namespace = "com.acme.sdui"
    compileSdk {
        version =
            release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
    }
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:sdui")
    arg("anysdui.libraryVersion", anysduiVersion)
}

dependencies {
    implementation(project(":designsystem"))
    implementation("dev.fediim:anysdui-annotations:$anysduiVersion")
    api("dev.fediim:anysdui-runtime:$anysduiVersion")
    implementation(libs.compose.foundation)
    ksp("dev.fediim:anysdui-processor:$anysduiVersion")
}
