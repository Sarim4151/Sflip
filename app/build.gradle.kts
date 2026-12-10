plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// GitHub Actions supplies a repository-managed key so every distributed debug APK
// can update the previously installed Sflip app without changing its app data.
val persistentDebugKeystorePath = providers.environmentVariable("SFLIP_DEBUG_KEYSTORE_PATH").orNull
val persistentDebugStorePassword = providers.environmentVariable("SFLIP_DEBUG_KEYSTORE_PASSWORD").orNull
val persistentDebugKeyPassword = providers.environmentVariable("SFLIP_DEBUG_KEY_PASSWORD").orNull

// A monotonically increasing workflow run number gives each CI APK an installable
// versionCode. Local builds retain a safe version above the original v10 install.
val sflipVersionCode = providers.environmentVariable("GITHUB_RUN_NUMBER")
    .orNull
    ?.toIntOrNull()
    ?.coerceAtLeast(11)
    ?: 11

android {
    signingConfigs {
        if (persistentDebugKeystorePath != null) {
            create("persistentDebug") {
                storeFile = file(persistentDebugKeystorePath)
                storePassword = requireNotNull(persistentDebugStorePassword) {
                    "SFLIP_DEBUG_KEYSTORE_PASSWORD is required with SFLIP_DEBUG_KEYSTORE_PATH"
                }
                keyAlias = "sflip-debug"
                keyPassword = requireNotNull(persistentDebugKeyPassword) {
                    "SFLIP_DEBUG_KEY_PASSWORD is required with SFLIP_DEBUG_KEYSTORE_PATH"
                }
            }
        }
    }
    namespace = "com.sarim.frameoverlay"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.sarim.frameoverlay"
        minSdk = 29
        targetSdk = 36
        versionCode = sflipVersionCode
        versionName = "10.0.$sflipVersionCode"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        getByName("debug") {
            if (persistentDebugKeystorePath != null) {
                signingConfig = signingConfigs.getByName("persistentDebug")
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric fetches Android SDK jars at test time, outside Gradle's dependency cache.
            // Google's Maven Central mirror avoids shared-egress HTTP 429s without skipping tests.
            it.systemProperty(
                "robolectric.dependency.repo.url",
                "https://maven-central-eu.storage-download.googleapis.com/maven2/",
            )
            it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
        }
    }
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES") }
}

dependencies {
    implementation(project(":kinetiframe-app"))
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":studio"))
    // Sflip's native automation adapter dispatches through the exact ViewModel/session
    // that EditorScreen owns; do not create a parallel renderer or detached frame cache.
    implementation(project(":presentation"))
    // NativeEditorActivity hosts KinetiFrame's actual theme directly.
    implementation(project(":designsystem"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    // Text-only on-device script understanding; model weights are user-selected and stay outside the APK.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    // On-device painting model runtime (Stable Diffusion 1.5 converted for MediaPipe); weights are user-installed, never in the APK.
    implementation("com.google.mediapipe:tasks-vision-image-generator:0.10.26.1")
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
}
