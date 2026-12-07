plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mnm.filearranger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mnm.workphotos"
        minSdk = 24
        targetSdk = 34
        versionCode = 9
        versionName = "9.0"
        // Only phone processors (keeps the app much smaller)
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // One fixed key, so every new version installs over the old one
    signingConfigs {
        getByName("debug") {
            storeFile = file("filearranger.jks")
            storePassword = "filearranger"
            keyAlias = "filearranger"
            keyPassword = "filearranger"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Offline on-device image recognition (model is inside the app, no internet needed)
    implementation("com.google.mlkit:image-labeling:17.0.9")
    // Daily background sorting
    implementation("androidx.work:work-runtime:2.9.1")
}
