import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

fun resolveNdkDir(): File? {
    System.getenv("ANDROID_NDK_HOME")?.takeIf { it.isNotBlank() }?.let { path ->
        val f = File(path)
        if (f.isDirectory) return f
    }
    System.getenv("NDK_HOME")?.takeIf { it.isNotBlank() }?.let { path ->
        val f = File(path)
        if (f.isDirectory) return f
    }

    val props = Properties()
    val localPropsFile = rootProject.file("local.properties")
    if (localPropsFile.isFile) {
        localPropsFile.inputStream().use { props.load(it) }
    }

    props.getProperty("ndk.dir")?.takeIf { it.isNotBlank() }?.let { path ->
        val f = File(path)
        if (f.isDirectory) return f
    }

    val sdkPath = props.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: "${System.getenv("LOCALAPPDATA")}\\Android\\Sdk"

    val ndkRoot = File(sdkPath, "ndk")
    return ndkRoot.listFiles()
        ?.filter { it.isDirectory && File(it, "source.properties").isFile }
        ?.maxByOrNull { it.name }
}

val detectedNdkDir = resolveNdkDir()

android {
    if (detectedNdkDir != null) {
        ndkVersion = detectedNdkDir.name
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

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
        versionCode = 45
        versionName = "0.16.0"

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
    // Zero third-party runtime dependencies; JUnit only runs on the host.
    testImplementation(libs.junit)
    // android.jar only stubs org.json; host tests need the real parser.
    testImplementation(libs.org.json)
}

val buildRustJni by tasks.registering(Exec::class) {
    group = "build"
    description = "Compiles krust-engine native libraries with cargo-ndk (16 KB page aligned)"
    val rustDir = rootProject.file("krust-engine")
    val outJniDir = file("src/main/jniLibs")
    val ndkDir = detectedNdkDir
    workingDir = rustDir

    val customTargets = (project.findProperty("rustTargets") as? String)
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
    val targets = if (!customTargets.isNullOrEmpty()) customTargets else listOf("arm64-v8a")

    doFirst {
        if (ndkDir == null) {
            throw GradleException(
                "No Android NDK found. Install 'NDK (Side by side)' from Android Studio -> SDK Manager -> SDK Tools or set ANDROID_NDK_HOME."
            )
        }
        environment["ANDROID_NDK_HOME"] = ndkDir.absolutePath
        environment.remove("RUSTFLAGS")
        environment.remove("CARGO_ENCODED_RUSTFLAGS")
    }

    val cmd = mutableListOf("cargo", "ndk")
    for (t in targets) {
        cmd.add("-t")
        cmd.add(t)
    }
    cmd.addAll(listOf("-o", outJniDir.absolutePath, "build", "--release"))
    commandLine(cmd)
}

tasks.matching { it.name == "preBuild" }.configureEach {
    if (!project.hasProperty("skipRustBuild")) {
        dependsOn(buildRustJni)
    }
}