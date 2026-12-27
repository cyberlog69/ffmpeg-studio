pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "FFmpegStudio"
include(":composeApp")

// Reusable build cache shared by every project that applies the same
// gradle/reusable-cache.init.gradle.kts script. Defining it here too keeps the
// checkout self-contained when the global init script is not installed yet.
buildCache {
    local {
        isEnabled = true
        directory = File(gradle.gradleUserHomeDir, "caches/reusable-build-cache")
        removeUnusedEntriesAfterDays = 30
    }
}
