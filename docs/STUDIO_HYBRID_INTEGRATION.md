# Sflip animation editor integration

The previous Studio library integration is retired from the Sflip build. Its imported source compiled, but two bundled-knowledge tests failed because their file lookups assumed the original Studio repository working directory. Sflip should have one complete animation editor rather than an incomplete wrapper around a second project.

Sflip now embeds upstream KinetiFrame:
- Source: https://github.com/DonnC/kinetiframe
- Pinned revision: 397376bbcb2431b4493fd7748c3f4f9cf65103eb
- License: Apache-2.0; preserve its LICENSE, NOTICE, LICENSES and third-party notices.
- Upstream CI run #74 passed for this revision.
- Sflip host: com.sarim.frameoverlay
- Editor activity: com.donnclab.kinetiframe.MainActivity

The upstream repository is a submodule. Its eight production modules and app entry-point sources are compiled into the Sflip APK. The editor entry point is packaged as an Android library so Sflip remains the only installed application and launcher.

## Responsibilities

- KinetiFrame: drawing, layers, frame timeline, onion skin, actors/rigging, camera, media tracks, project library and MP4 export.
- Sflip: script parsing, AI provider routing, character/asset bank and scene preparation.
- External-app automation (FlipaClip): permanently removed; not a production route.

The separate Sarim4151/Studio repository is not modified and is no longer a build dependency of Sflip.

## Interchange boundary

Sflip AnimationProject and KinetiFrame ProjectDocument are different formats. No automatic conversion is claimed yet. A versioned adapter must preserve scene order, FPS, frame exposure, layer ordering, timing, audio, camera and asset provenance. Unsupported features must be reported rather than silently flattened.

## Build and test

The build uses Gradle 9.9.1, AGP 9.5.1, Kotlin 2.4.21, JDK 17 and Android SDK 37. Imported app unit tests run with the original KinetiFrame app directory as their working directory so bundled-asset tests resolve as upstream expects.

CI runs the KinetiFrame module tests, imported app tests, Sflip tests and combined debug APK build. The APK is not considered verified until the workflow and artifact upload both pass.
