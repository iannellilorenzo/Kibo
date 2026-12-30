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

// CI decodes the keystore from a secret; without one, release builds stay unsigned so local builds still work.
val releaseKeystore = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }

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
        versionCode = 192
        versionName = "0.105.0"
    }

    signingConfigs {
        // One key for local and CI debug builds, or each CI runner signs with a fresh random one and no debug
        // APK installs over the last. Key and password stay out of git: holding them lets anyone ship an update
        // that stays the active keyboard on a debug install. The password comes from ~/.gradle/gradle.properties
        // locally and ORG_GRADLE_PROJECT_kiboDebugKeystorePassword in CI; without both, the default debug key.
        val debugKeystore = file("debug.keystore").takeIf { it.isFile }
        val debugKeystorePassword = providers.gradleProperty("kiboDebugKeystorePassword").orNull?.takeIf { it.isNotEmpty() }
        if (debugKeystore != null && debugKeystorePassword != null) {
            getByName("debug") {
                storeFile = debugKeystore
                storePassword = debugKeystorePassword
                keyAlias = "kibo-debug"
                keyPassword = debugKeystorePassword
            }
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Android keeps one signature per package across all profiles: a debug build sharing the release id
        // blocks the release install anywhere on the phone, so the two get separate ids and live side by side.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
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
    lint {
        warningsAsErrors = true
        // News of the tools and libraries, which would fail a build that has not changed.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable", "OldTargetApi")
        // Views are made in code and read the fingers themselves; no layout is inflated.
        disable += setOf("ViewConstructor", "ClickableViewAccessibility")
        // Italian asks for "many" from a million on; the other counts are never one, or not of the word after them.
        disable += setOf("MissingQuantity", "PluralsCandidate")
        // The "1-0" row is no range.
        disable += "TypographyDashes"
        // It takes Kotlin's trim() for Java's, which strips the zeros of a tar header too.
        disable += "TrimLambda"
        // Kibo is published as an APK, with all its languages in it.
        disable += "AppBundleLocaleChanges"
        // Kibo has no icon of its own yet, only the one Android Studio starts a project with.
        disable += "MissingApplicationIcon"
        // Moving to a new phone by cable is left to Android, as it is without rules.
        disable += "DataExtractionRules"
    }
    // Host tests run code that logs or takes a Context, and android.jar's stubs would throw.
    testOptions.unitTests.isReturnDefaultValues = true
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

    // The platform of minSdk: what plays the sounds of the keys came after the oldest one.
    val cmd = mutableListOf("cargo", "ndk", "--platform", "31")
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