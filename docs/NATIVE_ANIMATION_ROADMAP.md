# Sflip Native 2D Animation Roadmap

**Updated:** 2026-12-06  
**Repository:** `Sarim4151/Sflip`  
**Branch:** `main`  
**Product scope:** Android-first, local-first 2D animation studio. Native KinetiFrame editor only.

This roadmap incorporates useful workflow ideas from Krita, Pencil2D, OpenToonz and TupiTube Desk. These are design references, not runtime dependencies or applications to embed. Sflip remains its own native 2D editor. Mesh2Motion, Blender's 3D workflow, Bforartists, stick-figure-only animation and motion-graphics tooling are not product targets.

## Non-negotiable product rules

- Prioritize genuine editable frame-by-frame raster artwork. A pose guide, imported still, transformed image, tween or placeholder is not a newly drawn frame.
- Manual drawing and automation must share the native editor's renderer, cel persistence, compositing and undo/redo history.
- Route automated strokes through the supported KinetiFrame drawing/session APIs. Never write directly to the live frame cache in a way that bypasses editor history, layer/frame identity, linked-cel copy-on-write or save lifecycle.
- Keep the core editor usable offline and without an AI model.
- Do not claim painterly quality, intended-artwork success, device behavior or phase completion from compilation or command dispatch alone.
- Physical pressure/tilt/orientation may be reported only when supplied by actual input hardware. Programmatic dynamics must be identified as simulated parameters.
- Preserve the user's 2D-only scope, phone-first CMF Phone 1 constraints, existing commits and CI verification gates.
- No automatic narration, TTS, voice-over, voice recording or audio-editing feature. User-selected background music and sound effects remain supported.
- Do not introduce image-generation output into this roadmap. Original editable drawings and user-provided/imported artwork remain distinct from reference assets.

## Reference-tool lessons

| Reference | Adopt selectively | Do not copy |
|---|---|---|
| Krita | Raster brush families, brush dynamics, stabilisation, layer compositing, onion skin and frame-by-frame drawing ergonomics | A desktop-sized interface or a second painting application |
| Pencil2D | A clear, low-friction timeline and direct frame drawing | A reduced feature set that blocks advanced production |
| OpenToonz | Exposure-sheet concepts, drawing levels, palette consistency, explicit holds and production timing | Unnecessary complexity or assumptions that all frames are vector levels |
| TupiTube Desk | Approachable frame creation and simple animation controls | A separate editor/runtime |
| Pivot Animator / Stykz | Pose blocking, readable silhouettes, timing and reusable motion studies as optional planning aids | Stick figures as final character artwork |
| Synfig Studio | Optional timing curves and carefully controlled interpolation for supported motion | Using interpolation to fake major new poses or anatomy |
| Glaxnimate | Optional vector path workflows where they genuinely help | Making vector motion graphics the core product |
| Blender / Bforartists | Only general lessons about editable strokes and workflow ergonomics | A 3D production dependency or 3D-first product direction |

## Phase 1 — Native drawing and automation foundation

**Status: IN PROGRESS. Do not mark complete until every acceptance gate below is verified.**

### 1. Native editor integration seam
- [ ] Open the exact imported native project directly in a Sflip-owned editor host.
- [ ] Obtain the same keyed `StudioViewModel` / `StudioSession` used by the visible KinetiFrame editor.
- [ ] Dispatch automation through the public `StudioIntent.Draw.BakeStroke` path (or a verified equivalent), not detached cache writes.
- [ ] Keep layer/frame identity stable across queued operations and cancellation.
- [ ] Prove manual and automated strokes share the same compositing, linked-cel, history, save and reopen lifecycle.

**Acceptance:** a test dispatches a bounded stroke batch through the same editor session, verifies actual pixel changes on the intended layer/frame, undoes and redoes the result, saves, reopens and verifies the pixels and timeline state.

### 2. Raster brush quality and reliability
- [x] Existing native raster dab engine, brush-tip cache, brush presets, paper grain, alpha lock and layer compositor foundation.
- [x] Existing stabilisation, smudge and soft-blur implementation has source-level tests.
- [ ] Audit and unify brush parameter semantics: size, opacity, flow, spacing, tip, rotation, aspect, hardness, texture/grain, scatter, smoothing, taper and blend mode.
- [ ] Add a coherent, curated brush library: pencil/sketch, tapered ink, hard/soft paint, translucent wash, charcoal/dry media, airbrush/grain, texture/stamp and alpha-aware eraser.
- [ ] Verify pressure/tilt/orientation handling only from real Android input events; provide neutral fallback for finger input.
- [ ] Add brush preview and responsive settings that do not obscure the canvas.
- [ ] Verify each brush family with golden raster tests, alpha-edge tests, undo/redo hash checks and representative portrait/landscape stage sizes.

**Acceptance:** each advertised preset produces a distinct, deterministic raster result; settings round-trip; erase and blend behavior are correct; undo/redo restores exact pixels. Physical stylus claims remain unverified until tested on hardware.

### 3. Frame-by-frame workflow
- [ ] Add clear key-pose, breakdown, in-between and hold distinctions in the timeline and production-plan UI.
- [ ] Add one-tap blank-frame creation and duplicate-as-editable-cel operations.
- [ ] Add onion-skin visibility, previous/next frame opacity and tint controls, with predictable performance on a 6 GB phone.
- [ ] Make exposure holds explicit and editable; distinguish linked cels from independent copies.
- [ ] Keep frame navigation, active layer, active cel and exposure range visible and unambiguous.
- [ ] Add safe bulk frame/layer operations with confirmation for destructive changes.

**Acceptance:** tests cover blank frames, independent duplicates, linked-cel copy-on-write, hold extension/trimming, frame insertion/deletion, layer isolation, undo/redo and save/reopen.

### 4. Native stroke planning and drawing automation
- [ ] Define a bounded, validated stroke-plan schema: stable command IDs, target layer/frame, coordinate space, brush preset/settings, color and ordered samples.
- [ ] Convert pose/construction plans into explicit brush paths only where geometry and references support the intended drawing.
- [ ] Support cancellation between strokes, per-command receipts and resumable checkpoints without pretending a partial batch is atomic.
- [ ] Keep pose landmarks as guides, not finished artwork. Major silhouette, anatomy, clothing, hair, expression or occlusion changes require newly authored raster strokes.
- [ ] If the reference does not establish hidden anatomy or a new pose reliably, request another reference or mark the frame for manual completion.

**Acceptance:** a small original test animation contains genuinely different, editable raster drawings across multiple frames. Pixel-difference checks, rendered contact sheets and human visual review all pass; transformations alone do not count.

### 5. Verification and recovery
- [ ] Separate statuses for command accepted, command executed, rasterization completed, pixels changed, intended artwork produced and visual acceptance.
- [ ] Add deterministic golden projects for line tests, simple character motion, occlusion changes, color cleanup and held exposures.
- [ ] Test interruption, cancellation, process recreation, save failure and checkpoint resume.
- [ ] Report CI, Robolectric, screenshot review and physical-device evidence separately.
- [ ] Validate on the user's CMF Phone 1 only through the user's own phone workflow; do not substitute an emulator or remote control.

**Phase 1 exit gate:** all five sections have verified acceptance evidence; native automated strokes use the visible editor's history/session path; at least one multi-frame original drawing test is visually accepted; CI passes; device-only claims are separately validated. Only then announce Phase 1 completion.

## Phase 2 — Production drawing experience

- [ ] Refine canvas-first mobile UI, compact brush controls and fast layer/frame navigation.
- [ ] Add onion-skin and contact-sheet review for pose spacing and continuity.
- [ ] Add palette/character-sheet references and per-frame continuity warnings without silently altering artwork.
- [ ] Add reusable 2D timing studies and optional interpolation previews, clearly marked as previews until rasterized and reviewed.
- [ ] Improve import/reference browsing with source, license, checksum and AI-disclosure provenance. References must not be mistaken for finished cels.

## Phase 3 — Animation quality and production pipeline

- [ ] Rendered-frame checks for flicker, silhouette consistency, palette drift, exposure errors and missing artwork.
- [ ] Human review workflow for anatomy, acting, staging, arcs, spacing, anticipation and follow-through.
- [ ] Resumable scene-level production and memory-aware long-form export.
- [ ] Verify native MP4 export, audio synchronization for user-selected music/SFX and recovery on the target phone.
- [ ] Extend rigged/mesh actor workflows only as optional 2D production support; hand-drawn animation remains first-class.

## Current engineering checkpoint

Last known verified source checkpoint from the active project handoff: commit `9d6bca00beb84ff436c05ca72e9dafdd88d6073e` (2026-12-06). The last fully inspected CI run recorded in the handoff is Actions #333 / `47561884157`: successful; 302 XML reports, 1,211 tests, zero failures/errors/skips; test-report and debug-APK archives passed integrity checks. This is CI evidence, not physical-device or visual-artwork acceptance.

Existing foundations include `RasterBrushCommandExecutor`, `RasterDabBrushEngine`, `NativeRasterPadDialog`, pose landmark guides and automatic frame scheduling. The key unresolved integration issue is that direct app writes to `FrameCacheManager` bypass `DrawingManager` history and lifecycle. The next engineering increment must establish the same-session editor integration seam before broadening automation.

## Immediate next steps

1. Re-check live `main` and latest Actions state before source edits.
2. Inspect the pinned KinetiFrame module graph and public editor-host APIs.
3. Prototype the smallest Sflip-owned editor host that opens the exact imported project and shares the visible editor's keyed ViewModel/session.
4. Add a bounded native stroke-batch controller through the editor's normal draw intent path.
5. Add tests for pixel mutation, frame/layer targeting, undo/redo, linked-cel behavior, cancellation and save/reopen.
6. Once that seam is proven, improve brush presets and timeline/onion-skin/exposure UX in small independently tested increments.
7. After every source commit, wait for all GitHub Actions jobs and inspect logs, complete XML reports and artifacts before the next source commit.

## Change log

- **2026-12-06:** Established this native-only roadmap; incorporated selective Krita, Pencil2D and OpenToonz workflow lessons; explicitly excluded Mesh2Motion and 3D-first or motion-graphics scope.
