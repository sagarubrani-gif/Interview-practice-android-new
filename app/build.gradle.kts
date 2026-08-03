plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.google.services)
}

// versionCode must strictly increase between builds so Android treats an install as an update
// rather than requiring an uninstall. CI passes the GitHub Actions run number in; local builds
// fall back to 1.
val ciVersionCode = (System.getenv("APP_VERSION_CODE") ?: "1").toIntOrNull() ?: 1

android {
    namespace = "com.interviewpractice.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.interviewpractice.app"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = "1.$ciVersionCode"
    }

    // Only configured when signing secrets are present (i.e. in CI). Local builds without these
    // env vars fall back to the auto-generated debug key.
    val keystorePath = System.getenv("SIGNING_KEYSTORE_PATH")
    val keystorePassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
    val keyAliasEnv = System.getenv("SIGNING_KEY_ALIAS")
    val keyPasswordEnv = System.getenv("SIGNING_KEY_PASSWORD")
    val hasStableSigning = !keystorePath.isNullOrBlank() && !keystorePassword.isNullOrBlank() &&
        !keyAliasEnv.isNullOrBlank() && !keyPasswordEnv.isNullOrBlank()

    signingConfigs {
        if (hasStableSigning) {
            create("stable") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Dependency injection
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    // Firebase. The BoM is deliberately NOT used here: a BoM contributes Gradle constraints that
    // raise resolved versions, so it would pull firebase-auth back up to a release built with a
    // Kotlin version newer than this project's compiler. The version is pinned explicitly in the
    // catalog instead. See ADR-007 in ARCHITECTURE.md.
    implementation(libs.firebase.auth)
    // Provides Task.await(), which is how Firebase's callback API is bridged to coroutines.
    implementation(libs.kotlinx.coroutines.play.services)

    // Google Sign-In via Credential Manager.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    // On-device speech recognition (Module 6). Model is downloaded on first use rather than
    // bundled, so the base APK is not carrying a ~40MB model file for a feature the user has not
    // reached yet.
    implementation(libs.vosk.android)

    // Speaker embedding for diarization (Module 6/7): ONNX Runtime runs the ECAPA-TDNN model,
    // kotlin_speech_features extracts the log mel-filterbank features it expects as input. See
    // ARCHITECTURE.md "Voice engine and speaker detection".
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlin.speech.features)

    // Persistence
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)

    // Networking. OkHttp directly rather than Retrofit: AI provider responses are consumed as
    // server-sent event streams, which Retrofit adds no value over raw OkHttp for. See
    // ARCHITECTURE.md.
    implementation(libs.okhttp)
}
