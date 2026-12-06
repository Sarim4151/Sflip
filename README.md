# Sflip — script-driven native 2D animation studio

Sflip is an Android-first, local-first **2D animation studio**. It combines a native KinetiFrame animation editor with Sflip's script-understanding and native drawing production engine. Automation is confined to Sflip's own native studio. Its scope is character, object and environment animation—not motion-graphics templates or 3D production.

## Workspaces

- **Animation Studio:** powered by the upstream KinetiFrame editor, compiled into the Sflip APK. Includes frame-by-frame drawing, layers, onion skin, actor rigging, camera movement for animated scenes, media tracks, project library and MP4 export.
- **Script-to-Drawing workspace:** Sflip understands scripts, constructs original characters and environments, plans scenes/shots/actions/timing and compiles them into native drawing commands. The native engine draws editable artwork frame by frame through KinetiFrame's supported drawing/session APIs, preserving cels, layers, history and save lifecycle. Text-only AI may assist script analysis, but image-generation providers are disabled and prohibited for production artwork.

## Native animation workflow

Sflip has one active animation automation route: **native Sflip / KinetiFrame drawing automation**. The production planner creates and updates native editable frame/cel projects and, where verified engine APIs allow, rigged actors, performances and placements directly through native project/domain APIs. It must not depend on screen-coordinate tapping of Sflip's own editor.

**Status:** native raster-cel import, `AnimationProductionPlan` JSON parsing, text-based AI plan generation and native Studio import wiring, stage-dimension selection, and editable background-music/sound-effect import into KinetiFrame are implemented, including source/licence provenance manifests. Automatic narration/TTS is not part of Sflip. Sflip's required destination is autonomous script-to-drawing: it must construct characters/environments, plan motion and author genuine editable brush strokes/paths/fills on every frame, then validate continuity and correct errors. This full pipeline is under implementation and must not be claimed complete until visually verified. AI image-generation services are prohibited for production artwork; no prompts, references or user material may be sent to image-generation endpoints.

## Animation requirements

- Support hand-drawn frame-by-frame animation as a first-class workflow, with optional rigged/mesh-based 2D character animation.
- Focus on expressive character acting, organic linework, believable movement, and consistent character identity and art style across frames.
- Support animated objects, creatures, environments, scene backgrounds, props and effects that belong to animated scenes.
- Do not present geometric placeholders, polygon-only characters or procedural stand-ins as finished artwork.
- Keep animation timing, frame exposure, layers, background music and sound effects editable wherever the underlying editor supports them. Sflip does not generate automatic narration or speech.
- Manual drawing and automation must share the native renderer, cel persistence, compositing and undo/redo lifecycle. A pose guide, transformed image or imported still is not a newly drawn frame.

## Engineering priorities

- Local-first projects and offline editing; no AI model is required for core drawing.
- Optional text-only AI providers for script understanding/planning; no image-generation providers for artwork and no account required for core editing.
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

The GitHub Actions workflow checks out the pinned KinetiFrame submodule, runs editor and Sflip unit tests, builds the combined debug APK, then runs Android Emulator UI smoke tests for app launch and workspace navigation. Test reports are uploaded separately for host and emulator runs. Emulator coverage does not replace physical CMF Phone 1 validation. The project handoff and next-step checklist live in [docs/PROJECT_HANDOFF.md](docs/PROJECT_HANDOFF.md). The consolidated requirements and decisions are in [docs/PROJECT_REQUIREMENTS.md](docs/PROJECT_REQUIREMENTS.md), and the external research/source index is in [docs/REFERENCES.md](docs/REFERENCES.md).

## Roadmap and references

- **[Script-to-native-drawing specification](docs/SCRIPT_TO_NATIVE_DRAWING_SPEC.md):** authoritative end-to-end product behavior and acceptance gates.
- **[Native 2D animation roadmap](docs/NATIVE_ANIMATION_ROADMAP.md):** prioritized Phase 1 acceptance gates, native drawing automation architecture, brush/timeline improvements and verification criteria.
- Animation knowledge architecture: [docs/ANIMATION_KNOWLEDGE.md](docs/ANIMATION_KNOWLEDGE.md).
- Engine selection: [docs/ENGINE_SELECTION.md](docs/ENGINE_SELECTION.md).
- Third-party notices: [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md).

Krita, Pencil2D, OpenToonz and TupiTube Desk are workflow/design references only; they are not bundled runtime dependencies. Mesh2Motion and 3D-first workflows are outside Sflip's scope.

Sflip does not modify the separate Sarim4151/Studio repository. The previous Studio library integration has been removed from the Sflip build.
