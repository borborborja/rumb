pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Rumb"
include(":app", ":core")
// The F-Droid build strips the Google Play services modules before configuration.
if (file("wearlink").isDirectory) include(":wearlink", ":wear")
