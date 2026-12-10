import org.gradle.api.tasks.Exec

// Keep the pinned KinetiFrame checkout unchanged while applying Sflip's voice-over removal
// immediately before compilation. Exec is configuration-cache compatible; the patch logic
// lives in a standalone script rather than a task action that captures the Gradle script.
val sflipAudioOnlyPatch = tasks.register<Exec>("applySflipAudioOnlyKinetiFramePatch") {
    group = "build setup"
    description = "Applies Sflip's audio-only policy to the pinned KinetiFrame source."
    commandLine("python3", rootProject.file("scripts/apply_sflip_audio_policy.py").absolutePath)
}

subprojects {
    if (path == ":presentation" || path == ":kinetiframe-app") {
        tasks.configureEach {
            if (name.startsWith("compile") || name.startsWith("ksp")) {
                dependsOn(sflipAudioOnlyPatch)
            }
        }
    }
}
