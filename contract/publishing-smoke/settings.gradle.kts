// Standalone consumer build for the published dev.fediim artifacts (#195). It is not part of the
// root build: .fediim/tools/verify-publication.sh publishes into a temporary maven.repo.local and
// then compiles this build against it, so a broken POM, .module file or dependency scope fails
// here.
rootProject.name = "anysdui-publishing-smoke"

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
