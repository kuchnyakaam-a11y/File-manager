plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mnm.filearranger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mnm.filearranger"
        minSdk = 24
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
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
}
