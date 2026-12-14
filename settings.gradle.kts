pluginManagement {
    repositories {
        maven("https://maven.google.com")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.google.com")
        mavenCentral()
    }
}

rootProject.name = "info-kierowca-mobile"

include(":core")
// CORE_ONLY=1 lets the pure-Kotlin logic be built and tested on a machine
// without the Android SDK.
if (System.getenv("CORE_ONLY") == null) {
    include(":app")
}
