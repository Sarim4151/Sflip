# Sflip product roadmap

## Product goal

Build Sflip into one reliable Android-first 2D animation and motion-graphics production app. The embedded editor must be useful offline without FlipaClip. Sflip's AI/script tools and optional FlipaClip automation should enhance that editor rather than replace it.

## Architecture

1. Animation editor: upstream KinetiFrame source, pinned as a submodule and compiled into the Sflip APK.
2. AI director: Sflip-owned script parsing and AI provider routing, upgraded to produce a validated storyboard and editor-native project plan.
3. Asset library: reusable characters, images, audio, fonts, vector assets and references with provenance and license metadata.
4. FlipaClip companion: optional accessibility automation. It is not required for normal Sflip editing.
5. Production/export: editor-native playback, audio/video, camera and MP4 export, followed by resumable long-form production and final assembly.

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

### P0 — Replace the failed editor integration
- Retire the previous Studio library integration from the Sflip build.
- Embed the complete upstream KinetiFrame editor and all required production modules.
- Preserve Sflip's script tools, asset bank and FlipaClip companion.
- Verify editor launch, save/reopen, playback and MP4 export on-device.

### P1 — Native AI-to-editor bridge
- Upgrade script parsing into a structured production brief, scene breakdown, shot list and timing plan.
- Convert supported generated drawings/assets into KinetiFrame-native layers and frame cels.
- Keep a compatibility report; do not discard unsupported data.
- Add golden projects and deterministic tests for conversion.

### P2 — Asset and reference pipeline
- Search/download from allowed public sources only when requested or needed.
- Record source URL, creator, license, retrieval date, checksum and transformations.
- Cache reusable assets locally and show when an asset is missing or substituted.
- Support user-provided assets and licensed packs without a hosted account.

### P3 — Safe FlipaClip automation
- Expand the read-only control catalog into tested action adapters.
- Use semantic IDs, labels, action capabilities and bounds; visual recognition only as a fallback.
- Preview the plan and require user approval before execution.
- Support pause, cancel, resume and an execution log.

### P4 — Long-form production and quality
- Segment 10–15 minute projects into resumable scene/shot units.
- Preserve script, voice, timing and visual identity across segments.
- Validate frame rate, dimensions, audio continuity, dropped frames and export integrity.
- Profile memory, battery and thermal behaviour on the target phone.

A phase is complete only when its tests pass, the combined APK builds, the workflow uploads an APK artifact, and the relevant user-visible workflow is verified on an Android device. A successful compile alone is not proof that a feature works.
