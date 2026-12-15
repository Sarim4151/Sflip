plugins {
    id("com.android.application") version "9.5.1" apply false
    id("com.android.library") version "9.5.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.14" apply false
}

apply(from = "gradle/sflip-audio-policy.gradle.kts")

// Robolectric fetches Android SDK jars at test time, outside Gradle's dependency cache. Google's Maven
// Central mirror avoids shared-egress HTTP 429s without skipping tests; set here so the KinetiFrame
// modules' tests (their build files live in the submodule) use it too, not only :app.
subprojects {
    tasks.withType<Test>().configureEach {
        systemProperty("robolectric.dependency.repo.url", "https://maven-central-eu.storage-download.googleapis.com/maven2/")
        systemProperty("robolectric.dependency.repo.id", "google-maven-central")
    }
}

tasks.register("verify") {
    group = "verification"
    description = "Runs unit tests across Sflip and the embedded KinetiFrame editor."
    dependsOn(
        ":core:test", ":engine:testDebugUnitTest", ":data:testDebugUnitTest",
        ":media:testDebugUnitTest", ":actors:testDebugUnitTest", ":studio:testDebugUnitTest",
        ":presentation:testDebugUnitTest", ":designsystem:testDebugUnitTest",
        ":kinetiframe-app:testDebugUnitTest", ":app:testDebugUnitTest",
    )
}
