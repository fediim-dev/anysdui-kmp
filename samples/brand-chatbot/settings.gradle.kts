// Design-system chatbot sample (#1289). A standalone build: the repository's root build does not
// include it. Run from the repository root: ./gradlew -p samples/brand-chatbot <task>
// A `-p` build reads no root local.properties: export ANDROID_HOME first.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// Set -PanysduiUseMaven=true to resolve published 1.0.0-alpha04 artifacts via
// mavenCentral()/mavenLocal() instead of the repository working tree.
val useMaven = providers.gradleProperty("anysduiUseMaven").map { it.toBoolean() }.getOrElse(false)

dependencyResolutionManagement {
    repositories {
        if (useMaven) {
            mavenLocal { content { includeGroup("dev.fediim") } }
        }
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "brand-chatbot"

// Which design-system variant the chat app and the synced catalog use: "android" (an AAR wrapped
// by thin components) or "kmp" (Kotlin Multiplatform sources annotated directly).
val acmeVariant = providers.gradleProperty("acme.variant").getOrElse("android")

if (acmeVariant !in setOf("android", "kmp")) {
    error("acme.variant must be 'android' or 'kmp', got '$acmeVariant'")
}

include(
    ":acme-designsystem",
    ":acme-sdui-android",
    ":acme-sdui-kmp",
    ":chat-wire",
    ":chat-agent",
    ":chat-app",
)

if (!useMaven) {
    // The AnySDUI modules come from the working tree unless -PanysduiUseMaven=true is passed.
    includeBuild("../..") {
        dependencySubstitution {
            listOf(
                    "anysdui-annotations",
                    "anysdui-processor",
                    "anysdui-runtime",
                    "anysdui-protocol",
                    "anysdui-validation",
                    "anysdui-agent",
                    "anysdui-compose-basic",
                    "anysdui-compose-testing",
                )
                .forEach { module ->
                    substitute(module("dev.fediim:$module")).using(project(":$module"))
                }
        }
    }
}
