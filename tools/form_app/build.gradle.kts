// Built and installed by tools/compare_screens.py, on the emulator only. Not part of Kibo.
plugins {
    id("com.android.application") version "9.1.1"
}

layout.buildDirectory = rootDir.resolve("../../build/form_app")

android {
    namespace = "com.iannox.kibo.form"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }
    defaultConfig {
        applicationId = "com.iannox.kibo.form"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
}

dependencies {
    // What password managers draw their offers with.
    implementation("androidx.autofill:autofill:1.3.0")
}
