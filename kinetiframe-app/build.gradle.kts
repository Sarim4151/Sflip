import org.gradle.api.tasks.testing.Test

plugins {
    id("kinetiframe.android.library")
    id("kinetiframe.android.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.donnclab.kinetiframe"
    defaultConfig { minSdk = 29 }
    sourceSets {
        getByName("main") {
            kotlin.directories += "../KinetiFrame/app/src/main/java"
            res.setSrcDirs(listOf("../KinetiFrame/app/src/main/res"))
            assets.setSrcDirs(listOf("../KinetiFrame/app/src/main/assets"))
        }
        getByName("test") {
            kotlin.directories += "../KinetiFrame/app/src/test/java"
        }
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

// Robolectric in the imported app tests resolves the local test APK relative to the original
// KinetiFrame app directory. Keep this module's generated test APK beside that source tree.
layout.buildDirectory.set(rootProject.file("KinetiFrame/app/build"))

tasks.withType<Test>().configureEach {
    workingDir = rootProject.file("KinetiFrame/app")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":data"))
    implementation(project(":media"))
    implementation(project(":actors"))
    implementation(project(":studio"))
    implementation(project(":presentation"))
    implementation(project(":designsystem"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.material)
    implementation(libs.compose.colorpicker)
    implementation(libs.lucide.icons)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit5.vintage)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
