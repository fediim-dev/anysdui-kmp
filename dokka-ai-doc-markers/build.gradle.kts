// Build-only Dokka plugin (#1688): hides ai-doc KDoc markers in the API reference.
// Not published and not in abiValidatedModules (C7).
plugins { alias(libs.plugins.kotlinJvm) }

dependencies {
    compileOnly(libs.dokka.core)
    implementation(libs.dokka.base)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.junit)
}
