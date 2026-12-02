# Sflip product roadmap

## Product goal

Build Sflip into a reliable Android-first, local-first **2D animation studio**. Its core purpose is animating characters, objects and environments through frame-by-frame drawing and rigged/mesh-based animation. The embedded editor must be useful offline without FlipaClip. Sflip's AI/script tools and optional FlipaClip automation should enhance that animation workflow rather than replace it.

Sflip is not a motion-graphics studio. Do not prioritize title-card templates, kinetic typography, infographic animation, generic animated graphic compositions or template-based explainers.

## Architecture

1. **Animation editor:** upstream KinetiFrame source, pinned as a submodule and compiled into the Sflip APK.
2. **AI director:** Sflip-owned script parsing and AI provider routing, upgraded to produce animation-ready characters, scene breakdowns, actions, shot timing and editor-native project plans.
3. **Asset library:** reusable character designs, backgrounds, props, effects, images, audio and references with provenance and license metadata.
4. **FlipaClip companion:** optional accessibility automation. It is not required for normal Sflip editing.
5. **Production/export:** editor-native animation playback, audio/video, camera and MP4 export, followed by resumable long-form production and final assembly.

## Animation quality requirements

- Support both genuine frame-by-frame drawing and skeletal/mesh character animation.
- Prioritize detailed organic artwork, expressive faces, natural poses, readable silhouettes and believable acting.
- Preserve character identity, proportions, line quality, palette and style across frames and scenes.
- Support animated humans, animals, creatures, robots, objects and environments without hardcoding one character type.
- Use scene backgrounds, props and effects as parts of animated scenes.
- Do not count polygon-only characters, geometric stand-ins, static slides or placeholder images as completed animation.
- Make frame timing, exposures, layers and audio editable wherever supported by the engine.
- Validate actual rendered frames and playback; a passing compile or generated project file alone is not proof of animation quality.

## Engineering rules

- Preserve source attribution and upstream licenses/notices.
- Keep user projects local by default; remote AI and downloads are opt-in.
- No silent placeholder art, fake export success or hidden fallback. Report which renderer/provider produced each result.
- No blind coordinate tapping. Read accessibility semantics first, re-scan after UI changes, and require confirmation for destructive or ambiguous actions.
- Never overwrite or delete user work without confirmation. Use atomic saves, recovery checkpoints and project migrations.
- Design for the CMF Phone 1's 6 GB RAM: bounded caches, background work, preview proxies, memory-aware export and thermal-friendly defaults.
- Every advertised control must work or be clearly marked unavailable. Every core operation needs a test.
- Keep long productions resumable: scene/shot checkpoints, stable voice/script continuity and recoverable export segments.

## Phases

### P0 — Reliable native animation foundation
- Retire the previous Studio library integration from the Sflip build.
- Embed the complete upstream KinetiFrame editor and all required production modules.
- Preserve Sflip's script tools, asset bank and FlipaClip companion.
- Verify editor launch, drawing, frame/layer editing, save/reopen, playback and MP4 export on-device.

### P1 — Native AI-to-editor bridge
- Upgrade script parsing into a structured animation brief, character/asset requirements, scene breakdown, shot list, action descriptions and timing plan.
- Convert supported generated drawings/assets into KinetiFrame-native layers and frame cels.
- Keep a compatibility report; do not discard unsupported data.
- Add golden animation projects and deterministic tests for conversion.
- Validate resulting frames visually and verify temporal consistency, not only data structure.

### P2 — Asset and reference pipeline
- Search/download from allowed public sources only when requested or needed.
- Record source URL, creator, license, retrieval date, checksum and transformations.
- Cache reusable assets locally and show when an asset is missing or substituted.
- Support user-provided assets and licensed packs without a hosted account.
- Organize assets around characters, environments, props, effects and animation references.

### P3 — Safe FlipaClip automation
- Expand the read-only control catalog into tested action adapters.
- Use semantic IDs, labels, action capabilities and bounds; visual recognition only as a fallback.
- Preview the plan and require user approval before execution.
- Support pause, cancel, resume and an execution log.
- Verify brush, bucket, fill, color, layer and frame operations after each action.
- Do not guess gesture coordinates or claim live gesture support without a supplied screen recording and verified calibration.

### P4 — Long-form animation and quality
- Segment 10–15 minute projects into resumable scene/shot units.
- Preserve script, character identity, art style, voice and timing across segments.
- Validate frame rate, dimensions, audio continuity, dropped frames and export integrity.
- Profile memory, battery and thermal behaviour on the target phone.
- Inspect actual rendered animation on-device.

A phase is complete only when its tests pass, the combined APK builds, the workflow uploads an APK artifact, and the relevant user-visible workflow is verified on an Android device. A successful compile alone is not proof that a feature works.
