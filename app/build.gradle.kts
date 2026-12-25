import java.util.Properties

plugins { id("com.android.application") }

// The signing key lives outside the project, in ..\signing
val signingFile = rootProject.file("../signing/signing.properties")
val signing = Properties().apply { if (signingFile.exists()) signingFile.inputStream().use { load(it) } }

android {
    namespace = "app.codownloader"
    compileSdk { version = release(37) }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "app.codownloader"
        minSdk = 22          // Galaxy XCover 3 = Android 5.1.1
        targetSdk = 36
        versionCode = (findProperty("testCode") as String?)?.toInt() ?: 10 // -PtestCode / -PtestName: only for update tests
        versionName = (findProperty("testName") as String?) ?: "1.2.0"
    }
    signingConfigs {
        if (signingFile.exists()) create("release") {
            storeFile = rootProject.file("../signing/" + signing.getProperty("file"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
            enableV1Signing = true // Android 5 and 6 read only this one
            enableV2Signing = true
        }
    }
    lint { checkReleaseBuilds = false } // it would need the internet
    buildTypes {
        debug { ndk { abiFilters += "x86_64" } } // PC emulator only
        release {
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } // 32-bit = the Android 5 engine from ../engine51
            isMinifyEnabled = false
            if (signingFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }
    // Python, ffmpeg and QuickJS are run as programs, so Android must unpack them at install.
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so"; pickFirsts += "**/*.so" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// androidx parts that still run on Android 5
configurations.configureEach {
    if (name.endsWith("RuntimeClasspath") || name.endsWith("CompileClasspath")) resolutionStrategy.force(
        "androidx.annotation:annotation:1.3.0", "androidx.core:core:1.9.0", "androidx.core:core-ktx:1.9.0", "androidx.savedstate:savedstate:1.2.0", "androidx.tracing:tracing:1.0.0",
        "androidx.lifecycle:lifecycle-runtime:2.5.1", "androidx.lifecycle:lifecycle-common:2.5.1", "androidx.lifecycle:lifecycle-viewmodel:2.5.1",
        "androidx.lifecycle:lifecycle-viewmodel-savedstate:2.5.1", "androidx.lifecycle:lifecycle-livedata-core:2.5.1")
}

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1") { exclude(group = "androidx.appcompat"); exclude(group = "androidx.core", module = "core-ktx") } // it does not use them
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1") { exclude(group = "androidx.appcompat"); exclude(group = "androidx.core", module = "core-ktx") }
    implementation("androidx.activity:activity:1.6.0") // newer ones need Android 6
}
