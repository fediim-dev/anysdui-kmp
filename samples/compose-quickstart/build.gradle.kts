import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    kotlin("multiplatform") version "2.4.0"
    id("org.jetbrains.compose") version "1.12.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0"
}

kotlin {
    jvmToolchain(21)
    jvm("desktop")

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig {
                outputFileName = "compose-quickstart.js"
            }
        }
        binaries.executable()
    }

    // This version applies only with -PanysduiUseMaven=true; the default build substitutes the
    // checkout's projects (settings.gradle.kts) and ignores it.
    val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha04")

    sourceSets {
        commonMain.dependencies {
            implementation(anysduiBom)
            implementation("dev.fediim:anysdui-runtime")
            implementation("dev.fediim:anysdui-validation")
            implementation("dev.fediim:anysdui-compose-basic")
            implementation("dev.fediim:anysdui-compose-material3")
            implementation("dev.fediim:anysdui-compose-charts")
            implementation("dev.fediim:anysdui-compose-markdown")
            implementation("org.jetbrains.compose.runtime:runtime:1.12.0")
            implementation("org.jetbrains.compose.foundation:foundation:1.12.0")
            implementation("org.jetbrains.compose.material3:material3:1.12.0-alpha03")
            implementation("org.jetbrains.compose.ui:ui:1.12.0")
            implementation("org.jetbrains.compose.components:components-resources:1.12.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
        }

        getByName("desktopMain") {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
            }
        }

        getByName("desktopTest") {
            kotlin.srcDir("src/jvmTest/kotlin")
            dependencies {
                implementation(kotlin("test"))
                implementation(anysduiBom)
                implementation("dev.fediim:anysdui-compose-testing")
                implementation(compose.desktop.currentOs)
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.fediim.anysdui.sample.quickstart.MainKt"
    }
}

compose.resources {
    packageOfResClass = "dev.fediim.anysdui.sample.quickstart.generated.resources"
}

tasks.register("jvmTest") {
    group = "verification"
    dependsOn(tasks.named("desktopTest"))
}

tasks.withType<Test>().configureEach {
    systemProperty("java.awt.headless", "true")
}
