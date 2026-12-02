// Standalone Android-only consumer build (#1284): a wrapper module over a design system that ships
// as an AAR, with no Kotlin Multiplatform. It is not part of the root build:
// .fediim/tools/verify-publication.sh compiles it against the published artifacts. The design
// system is a module because AGP refuses a library module with a direct local .aar dependency.
rootProject.name = "anysdui-android-smoke"

include(":designsystem", ":sdui")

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

// Where dev.fediim resolves from: "mavenLocal" (default) or "githubPackages" (verify-publication.sh
// --remote).
val anysduiRepository = providers.gradleProperty("anysduiRepository").getOrElse("mavenLocal")

dependencyResolutionManagement {
    repositories {
        // dev.fediim resolves from exactly one repository, so a copy elsewhere can never mask a
        // defect.
        exclusiveContent {
            forRepository {
                when (anysduiRepository) {
                    "mavenLocal" -> mavenLocal()
                    else ->
                        error(
                            "anysduiRepository must be mavenLocal, got '$anysduiRepository'"
                        )
                }
            }
            filter { includeGroup("dev.fediim") }
        }
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}
