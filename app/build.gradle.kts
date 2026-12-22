plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "de.nico.bilderrahmen"
    compileSdk = 35
    defaultConfig {
        applicationId = "de.nico.bilderrahmen"
        minSdk = 23
        targetSdk = 23
        versionCode = 13
        versionName = "1.11"
        // Personal greeting on the settings page, e.g. ./gradlew assembleRelease "-Pgreeting=Hallo Anna,"
        val greeting = providers.gradleProperty("greeting").getOrElse("").replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "GREETING", "\"$greeting\"")
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Key: ~/.android/debug.keystore. Updates only work with the same key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { disable += "ExpiredTargetSdkVersion" }
}
dependencies {
    // 3.3.3 is the last version that runs on Android 6 without workarounds
    implementation("com.google.zxing:core:3.3.3")
}
