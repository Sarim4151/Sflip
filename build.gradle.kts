plugins {
    id("com.android.application") version "9.5.1" apply false
    id("com.android.library") version "9.5.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.14" apply false
}

apply(from = "gradle/sflip-audio-policy.gradle.kts")

tasks.register("verify") {
    group = "verification"
    description = "Runs unit tests across Sflip and the embedded KinetiFrame editor."
    dependsOn(
        ":core:test", ":engine:testDebugUnitTest", ":data:testDebugUnitTest",
        ":media:testDebugUnitTest", ":actors:testDebugUnitTest", ":studio:testDebugUnitTest",
        ":presentation:testDebugUnitTest", ":designsystem:testDebugUnitTest", ":flipaclip-diagnostic:testDebugUnitTest",
        ":kinetiframe-app:testDebugUnitTest", ":app:testDebugUnitTest",
    )
}
