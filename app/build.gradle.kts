plugins {
    id("com.android.application")
}

val ytdlpAndroid = "0.18.1"

android {
    namespace = "com.ytdlpstudio"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ytdlpstudio"
        minSdk = 24
        targetSdk = 34
        versionCode = 7
        versionName = "2.1"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
    }

    signingConfigs {
        create("studio") {
            storeFile = file("studio.keystore")
            storePassword = "ytdlpstudio"
            keyAlias = "studio"
            keyPassword = "ytdlpstudio"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("studio")
        }
        debug {
            signingConfig = signingConfigs.getByName("studio")
        }
    }

    // One small APK per CPU type + one universal APK (works everywhere, bigger).
    splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        isUniversalApk = true
    }

    packaging {
        jniLibs { useLegacyPackaging = true }   // python/ffmpeg must be extracted to run
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:$ytdlpAndroid")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$ytdlpAndroid")
    // Finds the subject of a photo, on the phone itself. The model comes from Google Play services the first time it's used.
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
}
