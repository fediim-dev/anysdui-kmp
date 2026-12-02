rootProject.name = "anysdui-kmp"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

include(
    ":anysdui-a2a",
    ":anysdui-agent",
    ":anysdui-agent-a2a",
    ":anysdui-annotations",
    ":anysdui-bom",
    ":anysdui-compose-3d",
    ":anysdui-compose-basic",
    ":anysdui-compose-charts",
    ":anysdui-compose-cupertino",
    ":anysdui-compose-foundation",
    ":anysdui-compose-markdown",
    ":anysdui-compose-material",
    ":anysdui-compose-material3",
    ":anysdui-compose-mcp",
    ":anysdui-compose-media",
    ":anysdui-compose-testing",
    ":anysdui-compose-xr",
    ":anysdui-processor",
    ":anysdui-protocol",
    ":anysdui-runtime",
    ":anysdui-theme-import",
    ":anysdui-transport-ktor",
    ":anysdui-validation",
    ":sample-designsystem",
    ":dokka-ai-doc-markers",
)
