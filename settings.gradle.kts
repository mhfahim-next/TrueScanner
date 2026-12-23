pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Only the OCR engine is published here, so nothing else may resolve from it.
        maven("https://jitpack.io") { content { includeGroupByRegex("cz\\.adaptech.*") } }
    }
}
rootProject.name = "TrueScanner"
include(":app")
