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
- **Native script-to-drawing is the production method.** Sflip must interpret a complete script, construct original characters/environments, plan every pose and timing beat, and author actual editable brush strokes/paths/fills/cels for every frame. AI image-generation services are prohibited for production artwork: do not call Gemini/OpenAI/OpenRouter image-generation endpoints or send prompts/reference/user material to those endpoints. Keep image-generation providers disabled. Use native geometry, character construction, procedural drawing, animation algorithms and the KinetiFrame drawing/session APIs. Text-only AI assistance for script analysis is separate and must never invoke image generation.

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

### 4. Script-to-native-drawing engine and stroke automation
- [ ] Parse scripts into scenes, shots, characters, props, environments, actions, emotional beats, staging, camera intent and frame timing.
- [ ] Construct original editable character/environment models from script descriptions and approved character bibles; support arbitrary species and designs rather than a fixed skeleton/cast.
- [ ] Solve staging, pose landmarks, silhouettes, anatomy, contact, arcs, anticipation, follow-through, overlap and recovery.
- [ ] Compile each frame into bounded native drawing commands: stable IDs, target layer/frame, coordinate space, brush preset/settings, color, ordered samples and path/fill operations.
- [ ] Draw original contours, anatomy, clothing, hair, facial features, props, backgrounds, shadows and highlights using native raster/vector primitives; every frame must contain the intended editable artwork.
- [ ] Use key poses, breakdowns and in-betweens as distinct authored drawings. Reuse static regions or holds only when the script justifies them; never present repeated stills or transforms as newly drawn motion.
- [ ] Support cancellation, per-command receipts, checkpoints and resume without pretending a partial batch is atomic.
- [ ] Validate geometry, anatomy, silhouette, occlusion, temporal continuity and script semantics; automatically repair safe errors and flag uncertain artistic decisions for review.
- [ ] Keep the core drawing path local and independent of image-generation models. References may inform general knowledge but must not be uploaded to cloud image-generation providers or silently copied/traced.

**Acceptance:** a small original test animation contains genuinely different, editable raster drawings across multiple frames. Pixel-difference checks, rendered contact sheets and human visual review all pass; transformations alone do not count.

### 5. Verification and recovery
- [ ] Separate statuses for command accepted, command executed, rasterization completed, pixels changed, intended artwork produced and visual acceptance.
- [ ] Add deterministic golden projects for line tests, simple character motion, occlusion changes, color cleanup and held exposures.
- [ ] Test interruption, cancellation, process recreation, save failure and checkpoint resume.
- [ ] Report CI, Robolectric, Android Emulator instrumentation, screenshot review and physical-device evidence separately.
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

## Gaps found in the 2026-12-06 review

- The #341 report artifact contained 303 XML files and 1,213 tests; 1,212 passed and the new native-stroke integration test failed at runtime because it called the removed `ViewModelStore.put(String, ViewModel)` API. The test must use `ViewModelProvider` and pass before the dispatcher behavior is accepted.
- The first native-stroke integration test's "reopen" path rebuilds a ViewModel from the saved editor snapshot while relying on the disk-backed frame cache. This proves raster-cache persistence, not a full `ProjectSaver` / `ProjectOpener` round-trip; that stronger storage lifecycle still needs coverage.
- `NativeEditorActivity` was loading the project before composing `EditorScreen`, while `EditorScreen` also opens it. Pass the preloaded `initialEditorState` into `EditorScreen` so the same keyed ViewModel is used without a second project read.
- The persistent automation card covered the editor's top controls. Replace it with a floating entry point and a temporary bottom sheet.
- The main workspace used a horizontally scrolling top tab strip and exposed API keys as plain text. Replace navigation with a clear bottom bar and mask remote-provider keys by default; local Ollama URLs remain readable.
- The dispatcher currently configures only brush color, size and opacity. Brush preset identity, tip/texture, flow, spacing, stabilization, taper and pressure-aware samples are not yet part of its command contract.
- The native host still needs emulator runtime verification that imported projects open in the visible editor and that the automation panel references the exact same editor ViewModel. The new emulator smoke test covers app launch and workspace navigation only.
- Manual brush quality, distinct multi-frame original artwork, cancellation recovery, full project save/reopen, stylus telemetry, and physical CMF Phone 1 behavior remain open acceptance gates.

- Actions #342 then failed during app Kotlin compilation: the redesigned header lacked explicit `Box`, `Modifier.size` and `Modifier.clip` imports, and the new Material 3 bottom sheet required an experimental API opt-in. The report artifact passed ZIP integrity and contained 274 XML reports / 1,080 upstream tests with zero failures/errors/skips; the app unit tests and emulator job did not run because compilation stopped first. These source corrections are applied in the next commit.

## Current engineering checkpoint

**Live source baseline before this combined integration update:** `316bd3f0f03096333ab16cd1c318aa10e3883a6a` on `main`.

- The Sflip-owned `NativeEditorActivity` and direct imported-project launch path have been added in commits `f34e29f`, `38e0ef1` and `316bd3f`. This is source-level integration only; same-session runtime behavior and device behavior are not yet verified.
- Native stroke dispatch is implemented through the visible editor's keyed `StudioViewModel` and `StudioIntent.Draw.BakeStroke`. It does not write directly to the live `FrameCacheManager`.
- Actions #337 passed earlier: 302 XML reports, 1,211 tests, zero failures/errors/skips; test and APK archives passed integrity checks.
- Actions #340 exposed compile errors in the editor-host wiring: the import-success callback used the wrong launch expression, and Sflip lacked a direct `:designsystem` dependency for `KinetiFrameTheme`. The run produced 274 XML reports with 1,080 tests and no reported test failures/errors/skips, but the app build failed before APK creation. The corrections are included in this combined integration update; the next CI run must verify them.
- This update removes the full-project `prepareProjectSave()` from each automation batch. Batches now wait for native drawing operations to settle and restore tool/frame/layer selection; durable persistence remains with the editor's normal save lifecycle.
- New Robolectric integration coverage exercises bounded batch validation, native stroke dispatch, linked-cel copy-on-write, undo/redo and save/reopen. These assertions remain pending the next CI result.
- Actions #341 failed one app unit test at runtime (the obsolete `ViewModelStore.put` call); the report archive is valid, with 1,212/1,213 tests passing. The failure is corrected in the follow-up test implementation.
- Actions #342 failed Kotlin compilation because the first UI polish commit omitted three Compose imports and the Material 3 bottom sheet opt-in. The 274 uploaded upstream XML reports parsed cleanly (1,080 tests, zero failures/errors/skips); Sflip app tests and emulator tests were not reached. The imports and opt-in are corrected in the next commit.
- This follow-up adds Android Emulator instrumentation for launcher startup and workspace navigation. Emulator results will be reported separately from physical-device validation.
- No physical CMF Phone 1 validation or visual acceptance of intended character artwork has been performed.

The editor-host and stroke-dispatch seam is therefore **implemented but not yet accepted**. Do not mark Phase 1 complete based on source code or CI alone.

## Immediate next steps

1. Inspect the next Actions run in full, including every step/log, all XML reports and archive integrity. Fix any compile or test regression before adding more source changes.
2. Confirm the new integration test proves actual pixel mutation on the target frame/layer, linked-cel copy-on-write, undo/redo and persisted reopen.
3. Validate the Sflip-owned host on the user's CMF Phone 1 through the user's own phone workflow; capture fresh evidence for project opening and the separate-layer native stroke test.
4. Connect pose/anatomy planning to structured stroke plans that create genuinely new editable raster drawings across multiple frames. Major silhouette or anatomy changes require newly authored strokes, not transforms or holds.
5. Add compact brush preset/dynamics controls and frame/exposure/onion-skin workflows only after the native host and drawing lifecycle are stable.
6. After every source commit, wait for GitHub Actions to finish and inspect all jobs, logs, XML reports and artifacts before the next source commit.

## Change log

- **2026-12-06:** Added the Sflip-owned editor host and direct imported-project launch route; added the native stroke dispatcher through the shared editor ViewModel. The combined follow-up removes per-batch full-project save preparation, fixes host compile wiring, and adds native stroke/history/linked-cel/disk-cache tests. A subsequent audit found one lifecycle test API mismatch and UI/navigation gaps; this follow-up corrects the test, removes duplicate project loading, refreshes navigation/automation UI, masks API keys and adds Android Emulator smoke testing. Verification is pending CI.
- **2026-12-06:** Established this native-only roadmap; incorporated selective Krita, Pencil2D and OpenToonz workflow lessons; explicitly excluded Mesh2Motion and 3D-first or motion-graphics scope.


## Authoritative product-direction update — 2026-12-06

Sflip's end-to-end workflow is script → scene/shot understanding → original character and environment construction → staging/timing → key poses/breakdowns/in-betweens → native editable drawing on every frame → continuity/anatomy/semantic checks and corrections → playable animation. The app, not a cloud image model, must author the artwork. This supersedes wording that implies Sflip can only arrange user-supplied artwork, requires image-generation providers, or cannot create complete animation from text and a blank project. A successful command, nonempty cel, pixel difference or procedural placeholder is not proof of intended artwork or visual quality. AI image generation remains disabled and prohibited for production artwork.


## Initial local script-drawing path (2026-12-06)
The Create screen now exposes a local-only ScriptSceneGenerator → KinetiFrameProjectImporter route. It produces per-frame vector strokes/fills from a bounded keyword-based script interpreter and imports them as editable raster cels. This is a working foundation, not the final autonomous engine: broader semantic parsing, arbitrary character/species construction, rich pose solving, per-frame native stroke dispatch, continuity correction and visual acceptance remain open work. No image-generation endpoint is used.
