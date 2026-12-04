# Sflip — AI-assisted 2D animation studio

Sflip is an Android-first, local-first 2D animation studio. It combines a native animation editor with Sflip's script/AI production tools and an optional FlipaClip automation companion. Its scope is character, object and environment animation—not motion-graphics templates or generic animated graphic compositions.

## Workspaces

- **Animation Studio:** powered by the upstream KinetiFrame editor, compiled into the Sflip APK. Includes frame-by-frame drawing, layers, onion skin, actor rigging, camera movement for animated scenes, media tracks, project library and MP4 export.
- **AI / Script workspace:** Sflip's scene parser, AI provider router, character and asset bank. It should turn scripts into animation-ready characters, scenes, actions, timing and editor-native project plans. The editor-native project bridge is a separate, testable phase.
- **FlipaClip companion:** optional accessibility-based drawing automation, calibration and live UI inventory. FlipaClip is not required to create or edit Sflip projects.

## Automatic animation routes

Sflip is being developed with **two first-class animation automation routes**:

- **Native Sflip / KinetiFrame automation:** the AI director will create and update native editable frame/cel projects and, as the verified engine APIs allow, rigged actors, performances and placements directly through native project/domain APIs. It must not depend on screen-coordinate tapping of Sflip's own editor.
- **FlipaClip automation:** an optional companion adapter will translate the same editor-independent animation plan into safe, state-verified FlipaClip actions through its AccessibilityService integration.

Both routes share the production plan, character/reference knowledge, original-artwork pipeline, scene/action timing and visual-quality requirements, but retain editor-specific capabilities and verification. Neither route is allowed to silently discard unsupported operations or report gesture completion as artistic success.

**Status:** native raster-cel import, `AnimationProductionPlan` JSON parsing/AI generation/Studio import wiring, stage-dimension selection, and editable background-music/sound-effect import into KinetiFrame are implemented, including source/licence provenance manifests; automatic narration/TTS is not part of Sflip. Physical-device audio playback, live AI provider generation, and FlipaClip live automation remain unverified on-device. Native rigged-actor/performance authoring and complete FlipaClip live-device automation are still in progress. See [the dual-editor automation architecture and roadmap](docs/HYBRID_INTEGRATION_PLAN.md).

## Animation requirements

- Support both hand-drawn frame-by-frame animation and rigged/mesh-based character animation.
- Focus on expressive character acting, organic linework, believable movement, and consistent character identity and art style across frames.
- Support animated objects, creatures, environments, scene backgrounds, props and effects that belong to animated scenes.
- Do not present geometric placeholders, polygon-only characters or procedural stand-ins as finished artwork.
- Keep animation timing, frame exposure, layers, background music and sound effects editable wherever the underlying editor supports them. Sflip does not generate automatic narration or speech.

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

The GitHub Actions workflow checks out the pinned KinetiFrame submodule, runs editor and Sflip unit tests, builds the combined debug APK, and uploads test reports. The project handoff and next-step checklist live in [docs/PROJECT_HANDOFF.md](docs/PROJECT_HANDOFF.md). The consolidated requirements and decisions are in [docs/PROJECT_REQUIREMENTS.md](docs/PROJECT_REQUIREMENTS.md), and the external research/source index is in [docs/REFERENCES.md](docs/REFERENCES.md).

## Source and attribution

- KinetiFrame: https://github.com/DonnC/kinetiframe (Apache-2.0; see docs/THIRD_PARTY_NOTICES.md)
- Engine selection: docs/ENGINE_SELECTION.md
- Product roadmap: docs/HYBRID_INTEGRATION_PLAN.md

Sflip does not modify the separate Sarim4151/Studio repository. The previous Studio library integration has been removed from the Sflip build.
\n\nSee [docs/ANIMATION_KNOWLEDGE.md](docs/ANIMATION_KNOWLEDGE.md) for the Reference Library + Animation Knowledge architecture.\n