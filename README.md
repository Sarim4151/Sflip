# Sflip — AI-assisted 2D animation studio

Sflip is an Android-first 2D animation and motion-graphics app. It combines a full native animation editor with Sflip's script/AI tools and an optional FlipaClip automation companion.

## Workspaces

- **Animation Studio:** powered by the upstream KinetiFrame editor, compiled into the Sflip APK. Includes frame-by-frame drawing, layers, onion skin, actor rigging, camera motion, media tracks, project library and MP4 export.
- **AI / Script workspace:** Sflip's existing scene parser, AI provider router, character and asset bank. The editor-native project bridge is a separate, testable phase.
- **FlipaClip companion:** optional accessibility-based drawing automation, calibration and live UI inventory. FlipaClip is not required to create or edit Sflip projects.

## Engineering priorities

- Local-first projects and offline editing.
- Optional remote AI providers; no account required for core editing.
- Asset provenance and license metadata for imported references and reusable assets.
- Safe saves, recovery checkpoints and resumable long-form production.
- Bounded memory, caches and export work for a 6 GB Android phone.
- No placeholder output presented as finished artwork, and no action reported successful unless it actually completed.

## Build

The Android build uses JDK 17, Gradle 9.9.1, AGP 9.5.1, Kotlin 2.4.21 and Android SDK 37.

~~~bash
git clone --recurse-submodules https://github.com/Sarim4151/Sflip.git
cd Sflip
./gradlew verify :app:assembleDebug
~~~

The GitHub Actions workflow checks out the pinned KinetiFrame submodule, runs editor and Sflip unit tests, builds the combined debug APK, enforces an 800 MiB APK ceiling, and uploads test reports. The project handoff and next-step checklist live in [docs/PROJECT_HANDOFF.md](docs/PROJECT_HANDOFF.md).

## Source and attribution

- KinetiFrame: https://github.com/DonnC/kinetiframe (Apache-2.0; see docs/THIRD_PARTY_NOTICES.md)
- Engine selection: docs/ENGINE_SELECTION.md
- Product roadmap: docs/HYBRID_INTEGRATION_PLAN.md

Sflip does not modify the separate Sarim4151/Studio repository. The previous Studio library integration has been removed from the Sflip build.
~~~
