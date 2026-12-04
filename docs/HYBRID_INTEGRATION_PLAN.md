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

## Dual-editor animation automation — governing architecture (2026-12-02)

Sflip must provide **two first-class automatic animation production routes**. Native Sflip/KinetiFrame automation is not a secondary feature and must never be reduced to a FlipaClip import button. FlipaClip remains an optional companion route; Sflip must create, edit, save, preview and export animation without FlipaClip installed.

### Shared animation brain, separate editor adapters

Both routes consume the same editor-independent, versioned animation production plan:
- Approved project brief, style guide and character bibles.
- Scene/shot/action breakdown with integer frame ranges and explicit FPS.
- Character/object/environment identities and approved visual references.
- Key poses, motion intent, timing, spacing, holds, transitions and continuity constraints.
- Original artwork assets or drawing instructions, with provenance and generation metadata.
- Layer/cel/rig assignments, audio placements and expected visual outcomes.
- Stable IDs, dependencies, validation results, checkpoints and resumable execution state.

The shared plan is the source of intent, not a substitute for editor-native project data. Each adapter must report supported, unsupported and degraded operations explicitly. Never silently drop rigging, frame timing, layers, assets or audio when converting between routes.

### Route A — native Sflip / KinetiFrame automation (required, first-class)

Prefer **direct native project/domain commands**, not accessibility taps against Sflip's own editor. Use the editor's own project, frame, actor, performance, storage and rendering APIs where supported by the exact pinned dependency.

Required command families:
1. Project lifecycle: create, open, validate, checkpoint, save, recover and export.
2. Frame-by-frame: create frames/cels, write/import original raster artwork, preserve transparent layer separation, duplicate/hold exposures, reorder and set timing.
3. Drawing/editing: create or update editable artwork layers, preserve source assets, support undoable/revisioned operations, and avoid flattening unless explicitly requested.
4. Rigged animation: create/import an actor definition and authored revision, attach original artwork to the rig, create a performance with pose/artwork/root-motion keys, place it on the project timeline, and validate rendering. Support non-human species and custom rigs; do not hardcode the sample actor.
5. Scene assembly: combine hand-drawn cels and rigged actors, backgrounds, props, camera, narration, dialogue and other permitted audio.
6. Validation: inspect project schema, references, frame/layer coverage, actor revision compatibility, duration, FPS, media paths and save/reopen integrity.
7. Visual evidence: render representative and boundary frames through the native renderer, build contact sheets, inspect playback and compare against approved character/scene continuity. A successful import/save is not visual-quality proof.

Current observed foundation in Sflip:
- `MainActivity.kt` launches the embedded KinetiFrame Activity.
- `KinetiFrameProjectImporter.kt` creates a native project through the KinetiFrame application container, converts Sflip stroke/fill frames into raster cels using a disk-backed `FrameCacheManager`, preserves supported layer separation and imports narration as timeline audio.
- This is an import bridge, not a complete native AI animation controller. It currently rasterizes vector strokes; it does not prove autonomous original anime-quality drawing or complete actor/rig/performance authoring.
- The current Sflip `AnimationProject` schema is mainly frame/stroke/fill based. It does not yet represent a complete species-agnostic actor rig, actor revision, performance curves, artwork keys or native actor placement as a shared production plan.

### Route B — FlipaClip automation (required, first-class companion)

Keep the dedicated FlipaClip AccessibilityService adapter and its live UI catalogue. It must:
- Discover the installed FlipaClip UI and editor mode from fresh, app-scoped accessibility snapshots and screenshots.
- Use semantic, unique, enabled actions; OCR/icon recognition is advisory only.
- Verify tool, brush, color, layer, frame, cel, exposure and timeline state before and after actions.
- Use calibrated gestures only; never guess coordinates or gesture timing.
- Support pause, cancel, recovery and per-action execution records.
- Distinguish gesture completion, visible canvas change, intended drawing verification and artistic quality acceptance.
- Preserve the parent-tool settings-panel dismissal rule and the distinction between More Tools and Brush/Bucket option panels.
- Report unsupported controls and stop safely on ambiguous or stale UI.

The FlipaClip adapter must translate the same shared production plan into its own supported operations. It must not become the owner of Sflip's project model or a required runtime dependency.

### Shared quality and recovery contract

Both routes must emit comparable evidence:
- Plan/action IDs and intended frame, layer, actor and artwork identity.
- Preflight capability and target-state evidence.
- Actual operation outcome and saved project revision.
- Rendered frame/contact-sheet/playback evidence where available.
- Separate statuses for build/test, editor operation, visible change, semantic correctness and human visual approval.
- Checkpoint and recovery state after each scene/shot.

A route may say `NOT_IMPLEMENTED`, `UNAVAILABLE`, `DEGRADED` or `REVIEW_REQUIRED`; it must not upgrade those states to success because an API call returned or pixels changed.

### Ordered implementation sequence

1. **KinetiFrame dependency pin — verified in CI #141.** The Sflip submodule is pinned to 397376bbcb2431b4493fd7743c8f4f9cf65103eb; the CI checkout log confirms that exact commit was fetched and checked out. Do not change the pin because GitHub REST/raw browsing did not expose the object.
2. **Shared animation production contract — implemented and wired into AI/script & native import.** `AnimationProductionPlan.kt` defines versioned editor-independent scenes/shots, species-agnostic subjects, frame-by-frame/rigged/hybrid methods, arbitrary joint IDs, cels with half-open exposure ranges, layer ordering, audio placements, asset provenance/AI disclosure and per-route capability reports. `AnimationProductionPlanJsonParser.kt` parses/serializes and summarizes plans, `AiScriptClient.kt` generates validated plans preserving selected FPS and stage dimensions, and `MainActivity.kt` exposes plan generation, JSON import, readiness inspection, and native KinetiFrame plan import. FlipaClip plan-adapter execution remains next.
3. **Native KinetiFrame frame/cel adapter.** Connect the plan to native project commands. Preserve requested stage width/height (the current importer hardcodes Landscape HD), layer separation, raster artwork, frame timing, held exposures, audio, atomic save/reopen and rollback. Do not use screen-coordinate taps against Sflip's own editor.
4. **Native rig/actor adapter.** Against the pinned source, create/import actor definitions and revisions, attach original artwork, create performances and pose/artwork/root-motion keys, place performances on the timeline, and combine rigged actors with drawn cels. Keep arbitrary species and custom joint IDs.
5. **FlipaClip plan adapter — planner & queue compilation wired.** `FlipaClipProductionPlanAdapter` translates the shared plan into `FlipaClipHybridWorkflowPlanner` operations and contour-traced multi-layer FlipaClip queues, failing closed on rigged actions, audio clips, and unmaterialized briefs. Live-device FlipaClip brush/color/exposure/transform verification remains gated on physical-phone validation.
6. **Shared reference learning and original-artwork pipeline.** Connect Reference Library + Animation Knowledge to both routes. References teach construction and movement; they are not automatically pasted into the output.
7. **Cross-route quality and recovery.** Create golden projects for both routes, compare timing/identity/scene structure, inspect native renders and FlipaClip canvas/playback, checkpoint every scene/shot and repair semantic continuity problems.
8. **Complete device validation.** Test script-to-animation, editing, save/reopen, playback and export on CMF Phone 1; separately verify long-project memory, thermal behavior, offline use and recovery.

### Immediate next task

`KinetiFrameProductionPlanImporter` and `AnimationProductionPlanJsonParser` are now wired into Sflip's AI/script workspace (`AiScriptClient.generateProductionPlanWithModel`, FPS/stage-aware prompts, JSON plan detection in `FrameLoader.loadDocumentFromUri`, and the Production Plan inspection/import card in `MainActivity`). Next: verify CI on this wiring commit, build the separate FlipaClip `AnimationProductionPlan` adapter using verified UI state/action contracts, and extend native rigged-actor/performance authoring against the pinned KinetiFrame APIs.


### Native adapter CI correction
The first adapter CI attempt exposed a pinned-API named-argument mismatch in FrameCacheManager.holdDrawing. The adapter now uses the verified `first`/`last` parameters and removes a no-op disk persistence pass before any cels are written. See PROJECT_HANDOFF.md for CI #144 details.