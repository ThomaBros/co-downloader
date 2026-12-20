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
        minSdk = 29
        targetSdk = 36
        versionCode = (findProperty("testCode") as String?)?.toInt() ?: 7 // -PtestCode / -PtestName: only for update tests
        versionName = (findProperty("testName") as String?) ?: "1.1.4"
    }
    signingConfigs {
        if (signingFile.exists()) create("release") {
            storeFile = rootProject.file("../signing/" + signing.getProperty("file"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
    }
    buildTypes {
        debug { ndk { abiFilters += "x86_64" } } // PC emulator only
        release {
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = false
            if (signingFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }
    // Python, ffmpeg and QuickJS are run as programs, so Android must unpack them at install.
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation("androidx.activity:activity:1.13.0")
}
