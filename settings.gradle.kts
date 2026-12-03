pluginManagement {
    includeBuild("KinetiFrame/buildSrc") {
        name = "kinetiframe-build-logic"
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Sflip"
include(
    ":app", ":kinetiframe-app", ":core", ":engine", ":data", ":media",
    ":actors", ":studio", ":presentation", ":designsystem", ":flipaclip-diagnostic",
)

listOf("core", "engine", "data", "media", "actors", "studio", "presentation", "designsystem").forEach { name ->
    project(":$name").projectDir = file("KinetiFrame/modules/$name")
}
