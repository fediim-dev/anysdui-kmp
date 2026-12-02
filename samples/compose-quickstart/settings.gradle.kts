pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// Default: build against this checkout. -PanysduiUseMaven=true resolves the published artifacts.
val useMaven = providers.gradleProperty("anysduiUseMaven").map { it.toBoolean() }.getOrElse(false)

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (useMaven) {
            mavenLocal { content { includeGroup("dev.fediim") } }
        }
    }
}

rootProject.name = "compose-quickstart"

if (!useMaven) {
    includeBuild("../..") {
        dependencySubstitution {
            listOf(
                    "anysdui-bom",
                    "anysdui-runtime",
                    "anysdui-validation",
                    "anysdui-compose-basic",
                    "anysdui-compose-material3",
                    "anysdui-compose-charts",
                    "anysdui-compose-markdown",
                    "anysdui-compose-testing",
                )
                .forEach { substitute(module("dev.fediim:$it")).using(project(":$it")) }
        }
    }
}
