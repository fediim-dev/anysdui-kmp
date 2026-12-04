plugins {
    alias(libs.plugins.kotlinJvm)
}

// The chat frames both sides of the socket read and write, so the two codecs cannot drift.
kotlin { jvmToolchain(21) }

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.testJunit)
}
