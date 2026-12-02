plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

// The design-system variant is chosen at build time: -Pacme.variant=android (default) or kmp.
val acmeVariant = providers.gradleProperty("acme.variant").getOrElse("android")

kotlin { jvmToolchain(21) }

android {
    namespace = "com.acme.chat"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.acme.chat"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    // The app validates against the catalog and types file of the selected variant, copied by
    // syncAcmeCatalog.
    // A plain path: the Android source set API refuses a Provider. preBuild below runs the sync
    // first.
    sourceSets["main"].assets.srcDir(rootProject.file("build/acme-catalog"))
}

tasks.named("preBuild") { dependsOn(rootProject.tasks.named("syncAcmeCatalog")) }

dependencies {
    implementation(project(":acme-sdui-$acmeVariant"))
    implementation(project(":chat-wire"))
    implementation("dev.fediim:anysdui-runtime:1.0.0-alpha04")
    implementation("dev.fediim:anysdui-compose-basic:1.0.0-alpha04")
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.websockets)

    testImplementation(libs.kotlin.testJunit)
}
