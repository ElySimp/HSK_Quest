import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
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

android {
    namespace = "com.faldo.hsk_quest"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.faldo.hsk_quest"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Production GCP VM URL by default; override via CATQUEST_DEBUG_BASE_URL in local.properties
            buildConfigField("String", "BASE_URL", "\"$normalizedDebugBaseUrl\"")
        }
        release {
            buildConfigField("String", "BASE_URL", "\"https://catquest.duckdns.org/\"")
            optimization {
                enable = false
            }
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