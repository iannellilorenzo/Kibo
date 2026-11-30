plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.iannox.kibo"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.iannox.kibo"
        minSdk = 31
        targetSdk = 36
        versionCode = 17
        versionName = "0.6.10"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // Intentionally empty: zero third-party runtime dependencies.
}