buildscript {
    repositories {
        maven("https://maven.google.com")
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.0.21")
        // CORE_ONLY=1 builds just the pure-Kotlin :core module, without the Android SDK.
        if (System.getenv("CORE_ONLY") == null) {
            classpath("com.android.tools.build:gradle:8.11.1")
        }
    }
}
