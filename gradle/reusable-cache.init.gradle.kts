// Reusable local build cache for every Gradle project on this machine.
// Install once: copy this file to ~/.gradle/init.d/reusable-cache.init.gradle.kts
// (or run scripts/install-reusable-cache.ps1). Gradle reads init.d for every
// project, so all Android projects share ~/.gradle/caches/reusable-build-cache.

val sharedCacheDir = File(gradle.gradleUserHomeDir, "caches/reusable-build-cache")

// Turn caching on for projects that do not set org.gradle.caching=true themselves.
startParameter.isBuildCacheEnabled = true

beforeSettings {
    buildCache {
        local {
            isEnabled = true
            directory = sharedCacheDir
            removeUnusedEntriesAfterDays = 30
        }
    }
}
