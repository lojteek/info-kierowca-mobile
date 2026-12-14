import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.lojteek.ikmobile"
    compileSdk = 36
    sourceSets["main"].assets.srcDir("../docs/map")

    defaultConfig {
        // The Play package name can never change after the first upload.
        applicationId = "io.github.lojteek.prawkoradar"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "0.1.0"

        // Accounts (Firebase) and payments (RevenueCat). Values come from environment
        // variables (CI secrets) or ~/.gradle/gradle.properties, never from the repo.
        // Empty values turn the feature off (handy for local test builds).
        fun cfg(name: String): String =
            (System.getenv(name) ?: project.findProperty(name) as String? ?: "").replace("\"", "")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${cfg("FIREBASE_API_KEY")}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${cfg("FIREBASE_ANDROID_APP_ID")}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${cfg("FIREBASE_PROJECT_ID")}\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${cfg("GOOGLE_WEB_CLIENT_ID")}\"")
        buildConfigField("String", "REVENUECAT_KEY", "\"${cfg("REVENUECAT_ANDROID_KEY")}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // Release builds are signed with a key from CI secrets when present
    // (keeps updates installable over each other); otherwise with the debug key.
    val releaseKeystore = System.getenv("SIGNING_KEYSTORE_PATH")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    // play: Google Play (no SMS access). full: APK from GitHub (reads the SMS code itself).
    flavorDimensions += "store"
    productFlavors {
        create("play") { dimension = "store" }
        create("full") { dimension = "store" }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.activity:activity:1.10.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")

    // Accounts: e-mail, Google and Apple sign-in.
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    // Shared observation pool.
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Payments through Google Play Billing, verified by RevenueCat.
    implementation("com.revenuecat.purchases:purchases:11.9.0")
}
