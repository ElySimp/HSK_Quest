import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

base {
    archivesName.set("MaoCAT-v1.0.3-android")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}
val rawDebugBaseUrl = localProps.getProperty("CATQUEST_DEBUG_BASE_URL")?.trim().orEmpty()
    .ifEmpty { "https://catquest.duckdns.org/" }
val normalizedDebugBaseUrl = (if (rawDebugBaseUrl.endsWith("/")) rawDebugBaseUrl else "$rawDebugBaseUrl/")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val releaseStoreFileProp = localProps.getProperty("RELEASE_STORE_FILE")?.trim().orEmpty()
    .ifEmpty { localProps.getProperty("CATQUEST_STORE_FILE")?.trim().orEmpty() }
val releaseStorePasswordProp = localProps.getProperty("RELEASE_STORE_PASSWORD")?.trim().orEmpty()
    .ifEmpty { localProps.getProperty("CATQUEST_STORE_PASSWORD")?.trim().orEmpty() }
val releaseKeyAliasProp = localProps.getProperty("RELEASE_KEY_ALIAS")?.trim().orEmpty()
    .ifEmpty { localProps.getProperty("CATQUEST_KEY_ALIAS")?.trim().orEmpty() }
val releaseKeyPasswordProp = localProps.getProperty("RELEASE_KEY_PASSWORD")?.trim().orEmpty()
    .ifEmpty { localProps.getProperty("CATQUEST_KEY_PASSWORD")?.trim().orEmpty() }
val hasReleaseSigning = releaseStoreFileProp.isNotEmpty()
    && releaseStorePasswordProp.isNotEmpty()
    && releaseKeyAliasProp.isNotEmpty()
    && releaseKeyPasswordProp.isNotEmpty()

android {
    namespace = "com.faldo.hsk_quest"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.faldo.hsk_quest"
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "1.0.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField(
            "String",
            "GITHUB_RELEASES_API_URL",
            "\"https://api.github.com/repos/ElySimp/HSK_Quest/releases/latest\"",
        )
        buildConfigField(
            "String",
            "GITHUB_RELEASES_WEB_URL",
            "\"https://github.com/ElySimp/HSK_Quest/releases/latest\"",
        )
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFileProp)
                storePassword = releaseStorePasswordProp
                keyAlias = releaseKeyAliasProp
                keyPassword = releaseKeyPasswordProp
            }
        }
    }

    buildTypes {
        debug {
            // Production GCP VM URL by default; override via CATQUEST_DEBUG_BASE_URL in local.properties
            buildConfigField("String", "BASE_URL", "\"$normalizedDebugBaseUrl\"")
        }
        release {
            buildConfigField("String", "BASE_URL", "\"https://catquest.duckdns.org/\"")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            ndk {
                // Package 64-bit + 32-bit ARM native libs for all Android phones without x86/x86_64 emulator bloat
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    androidResources {
        noCompress += "tflite"
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)

    // Fragments & Navigation
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // Lifecycle / ViewModel
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Networking
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp.logging)

    // Local persistence
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    // Images / sprites
    implementation(libs.glide)

    // Custom TFLite Hanzi classifier, CameraX, and Google ML Kit Chinese OCR
    implementation(libs.tensorflow.lite)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}