plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sarim.frameoverlay"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.sarim.frameoverlay"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        versionName = "10.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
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
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")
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
