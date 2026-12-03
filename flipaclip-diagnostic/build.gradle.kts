plugins {
    id("com.android.application")
}

android {
    namespace = "com.sarim.flipaclipdiagnostic"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.sarim.flipaclipdiagnostic"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation(libs.junit)
}
