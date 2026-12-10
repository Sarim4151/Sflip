> **2026-12-06 authoritative direction update:** Sflip must understand scripts and autonomously draw original 2D animation frame by frame using its native KinetiFrame drawing engine. It must construct characters/environments, plan poses and timing, create editable strokes/paths/fills/cels, validate continuity and correct errors. AI image-generation services are prohibited for production artwork; do not call image-generation endpoints or send prompts/references/user artwork to them. FlipaClip is not a production automation route. See [SCRIPT_TO_NATIVE_DRAWING_SPEC.md](SCRIPT_TO_NATIVE_DRAWING_SPEC.md). Older handoff entries below are historical records, not current product direction where they conflict with this update.

> **2026-12-08 cleanup:** FlipaClip automation is permanently removed. The last legacy accessibility-era gate sources (`service/DrawingCompletionGate.kt`, `service/DrawingPauseGate.kt`) and their tests were deleted; FlipaClip mentions below (including `DrawingCompletionGateTest`/`DrawingPauseGateTest` counts) are historical only.

# Sflip project handoff

**Last updated:** 2026-12-05  
**Repository:** https://github.com/Sarim4151/Sflip  
**Working branch:** `main`  
**Phone-only target:** CMF Phone 1, 6 GB RAM  
**Latest fully verified commit:** `6b5c126bfc93f026bcfef9c246dacf05b14b959a` (CI run `47521350291` / `#314` passed; 329 test suites, 1,426 tests, 0 failures, 0 errors, 0 skipped; debug APK and test report artifacts uploaded).

## Compose Pointer-Event Integration & NativeRasterPadDialog Hardening (2026-12-05)
- **Added [`NativeRasterPadComposeInputTest.kt`](app/src/test/java/com/sarim/frameoverlay/NativeRasterPadComposeInputTest.kt)** (Robolectric `@GraphicsMode(NATIVE)`, SDK 34, `createComposeRule()`, `isIncludeAndroidResources = true` + `app/src/test/resources/robolectric.properties` `sdk=34`).
- **What it proves (JVM / Robolectric only):**
  - Real Compose pointer input (`performTouchInput` + `MotionEvent` dispatch to the dialog root) reaches `pointerInteropFilter` -> `RasterDabBrushEngine` -> `FrameCacheManager` cel bitmaps without calling the engine directly.
  - Selected color, connected strokes (no gaps > brush radius), `ACTION_UP` pixel commit + `canvasVersion` update, `ACTION_CANCEL` clean reset, 20 rapid strokes matching `undoCount`, 520-sample diagonal stroke in bounded time, `64x64` & `1080x1920` coordinate mapping, `TOOL_TYPE_STYLUS` pressure width variation vs `TOOL_TYPE_FINGER` constant neutral pressure, exact SHA-256 Undo/Redo pixel restoration, Save + fresh-dialog reload, layer/frame isolation, secondary-finger ignoring, and serialized stroke/undo/save execution.
- **Defects exposed & fixed:**
  1. `NativeRasterPadDialog` canvas `Box` had no max-height bound inside `AlertDialog`, causing vertical clipping and view-to-stage coordinate drift on compact/portrait viewports; fixed with a height-bounded container (`heightIn(max = 180.dp)`) + `aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 1f)`.
  2. `RasterDabBrushEngine.renderStroke` `dirtyBounds` half-extent (`0.5f + 2f`) was too tight for rotated/bilinear-filtered tips, leaving stray pixels outside undo diffs; expanded to `0.75f + 4f` so Undo restores exact SHA-256 hashes.
  3. `NativeRasterPadDialog` previously opened a blank bitmap even when `cel.assetId` was already saved; added `NativeRasterCelSaver.loadExistingCelBitmap` so saved cels reload exact pixels into fresh dialog instances.
  4. Added `Mutex` serialization across stroke commit, Undo, Redo, and Save to prevent coroutine races, explicit `activePointerId` multi-pointer tracking + stylus takeover, and a provisional live stroke preview path overlay before `ACTION_UP`.
- **What it does NOT prove:** real CMF Phone 1 touch/stylus hardware telemetry, real screen-to-photon latency, thermal/frame-rate behavior, or visual aesthetics.

## Text-to-Original-2D-Animation Evolution — Phases A–F (2026-12-05)
- **Explicit user policy update:** AI image generation is now **permitted** for original character creation, reference/turnaround/expression sheets, environments, props, and frame-specific source artwork, using a modular provider architecture (`cloud` + honest `local` + `user-imported` + `procedural`) strictly separated from the offline-capable native editor. See `docs/AI_GENERATION_ARCHITECTURE.md`.
- **Phase A (Verified `f5e5a08b`, CI `#309`, 326 suites / 1,420 tests):** modular `ArtworkGenerationProvider`s, `ApiKeyVault` (Android Keystore AES-256-GCM), `SharedPrefsGenerationConsentStore`, `AiSecretScrubber`, `ArtworkGenerationRouter` cache, `AiScriptClient` `x-goog-api-key` header hardening.
- **Phase B (Verified `6899d853`, CI `#310`, 327 suites / 1,422 tests):** `CharacterIdentityLibrary.kt` (reference-conditioned front/3-4/side/expression/mouth/pose sheets, `CharacterPaletteExtractor`, `CharacterIdentityStore`, single-sheet regeneration) and `EnvironmentAndPropLibrary.kt` (separated `EnvironmentLayerRole`s, `EnvironmentMotionType`, interactive `PropSpec`s, style-anchored `EnvironmentCreationPipeline`, `EnvironmentLibraryStore`).
- **Phase C (Verified `f424681d`, CI `#312`, 328 suites / 1,424 tests):** `AnimationActionPlanner.kt` (natural-language brief → scenes/shots → full 8-pose Contact/Down/Passing/Up walk cycle + kneel/examine/react/reach/touch beats with anticipation, follow-through, secondary motion, and animated environment cycles → validated `AnimationProductionPlan` + 1,000-frame segmentation).
- **Phase D & E (Verified `6b5c126b`, CI `#314`, 329 suites / 1,426 tests):** `FrameByFrameCelMaterializer.kt` (character model sheet + previous-frame continuity reference conditioning, atomic per-cel checkpoints, single-cel regeneration) + multi-segment `NativeAnimationPipelineRunner.kt` (`slicePlanForSegment`, per-segment KinetiFrame import & continuity QA, checkpoint resume for >1,000-frame productions).
- **Phase F (current increment):** `NativeAiStudioCard.kt` wired into `MainActivity.kt` (Keystore API key vault, explicit cloud consent toggles, Character/Environment creation, Plan & Materialize Cels with cancel/resume, multi-segment pipeline resume) + One-Euro stroke stabilizer & pixel `SMUDGE_BLENDER` / `SOFT_BLUR` modes in `RasterDabBrushEngine.kt` + `RasterStabilizerSmudgeBlurTest.kt`.

## Phase 2 — Native Raster Engine, Automatic Frame-by-Frame Pipeline & Interactive UI Wiring (2026-12-05)
- **AI image generation completely removed** (`b3ffbcf6`, CI `#302`): removed `RemoteAiCelImageGenerator`, `materializePendingCels`, `buildCelArtworkPrompt`, and the AI Image UI button. Preserved non-image AI production planning and `ProductionPlanArtworkMaterializer.bindUserImageToCel` with SHA-256 provenance and atomic checkpoints.
- **Native raster dab engine + layer compositor + bounded undo** (`f59c1b42` CI `#303`, `7a5b9f50` CI `#304`): `RasterDabBrushEngine`, `RasterBrushTipCache`, `RasterBrushPresets`, world-space paper grain, stylus `tilt`/`orientation` elongation, `Alpha Lock` (`SRC_ATOP`), `RasterLayerCompositor` (W3C `NORMAL`/`MULTIPLY`/`SCREEN`/`OVERLAY`/`ADD` + `clipToBelow`), and `RasterUndoHistory` (24 MiB / 64 entries).
- **Automatic frame scheduler & 1,000-frame native segmentation** (`03c37237`, CI `#305`): `AutomaticFrameScheduler` (`ONES`/`TWOS`/`THREES`/`EASE_IN_OUT`, key poses, breakdowns, in-betweens, secondary-motion settles, exposure holds, missing-artwork requirements, and 1,000-frame segmentation matching KinetiFrame `CelExposureIndex`).
- **Resumable checkpoints, deterministic Continuity QA & Pipeline Runner** (`9e3acd0e`, CI `#306`): `SceneCheckpointStore`, `NativeContinuityQualityAnalyzer`, and `NativeAnimationPipelineRunner`.
- **Interactive UI wiring (current increment):** `NativeRasterPadDialog.kt`, `MainActivity.kt` Production Plan Card wiring (cadence chips, frame scheduling, Paint Next Cel raster pad, Import Cel Image document picker, Run Native Pipeline + separated QA status readout), and `NativeRasterPadBindingTest.kt`.
- **Verification status (kept strictly separate):**
  - Automated CI build & Robolectric `@GraphicsMode(NATIVE)` unit/integration tests: verified through `9e3acd0e` (`#306`: 324 suites / 1,415 tests passed); UI wiring increment pending CI.
  - Manual visual review & physical CMF Phone 1 validation: **NOT YET COMPLETED** (device testing required).

## Native Sflip / KinetiFrame Rigged-Actor & Performance Milestone (2026-12-04)
- **FlipaClip is paused.** Native Sflip/KinetiFrame automation is now the sole priority.
- **Pinned KinetiFrame dependency audited:** submodule commit `397376bbcb2431b4493fd7748c3f4f9cf65103eb` (`:core`, `:engine`, `:data`, `:media`, `:actors`, `:studio` are already exposed to `:app` via `:studio` `api(...)` dependencies with zero dependency changes).
- **Implemented (`443ab61a`, test SDK/diagnostic fix `623890ce`):**
  - Added `KinetiFrameRiggedActorAdapter` and `KinetiFrameRigDefinitionParser` (`schemaVersion = 1`) supporting `custom-v1` (arbitrary custom joint IDs, non-human subjects) and built-in templates, revisioned original raster artwork attachment (`ActorArtworkStore` + `RigAssetManager`), immutable `ActorRevision` updates (`createActorRevision`), native `PerformanceDocument` authoring (`ActorPoseKey`, `ActorArtworkKey` variant swaps, `RootMotionCurve`), and `ActorPlacementReference` timeline placement (`ActorPlacementPreparation` + `ActorFrameRenderer` validation).
  - Updated `KinetiFrameProductionPlanImporter` to import frame-by-frame, rigged-only, and mixed rigged + raster-cel scenes with save/reopen verification of actors, revisions, performances, placements, and renderability, plus clean actor/project rollback on failure.
  - Updated `KinetiFrameProductionPlanImporter.capabilityReport()` (`adapterVersion = "2"`): `RIGGED_ACTORS` = `SUPPORTED`, `MIXED_RIG_AND_DRAWN_SCENES` = `SUPPORTED`, `PERFORMANCE_CURVES` = `PARTIAL`, `SEMANTIC_VISUAL_QA` = `NOT_IMPLEMENTED`.
- **Verification status (kept strictly separate):**
  - Build/test passed: CI run `47425123185` (#299) passed all 12 steps; 320 suites, 1,400 tests, 0 failures/errors/skips (`KinetiFrameRiggedActorAdapterTest` 4/4, `KinetiFrameProductionPlanImporterTest` 4/4).
  - Project data & native render verified in Robolectric (`@GraphicsMode(NATIVE)`): mixed raster sky cel + non-human rigged dragon (`custom-v1`, pose rotation, root motion, `roar` artwork variant swap) survived save/reopen and rendered distinct composited frames via `ProjectFrameCompositor`.
  - Visual continuity QA, human visual review, and physical CMF Phone 1 validation: **NOT YET COMPLETED**.
- **Next native priorities:**
  1. AI production-plan rig-definition generation & rigged-part artwork materialization (so AI briefs can produce valid `rigDefinitionAssetId` JSON + part/variant PNGs end-to-end).
  2. Native animation quality & continuity pipeline (Phase 3: rendered-frame continuity checks, character identity/palette/flicker/timing verification, separate status reporting).
  3. Scene-level resumable checkpoints and native MP4 export verification on CMF Phone 1.

## User direction change — remove narration (2026-12-03)
- The user explicitly no longer wants automatic narration. Remove the narration workspace, TTS engine/model download, voice selection/audition, speech generation, narration segmentation/timing, and automatic narration import.
- Keep only **background music and sound effects** as audio features. Import user-selected audio files into separate editable KinetiFrame timeline lanes; music uses lane 1 and sound effects use lanes 2–6.
- Do not generate, synthesize, or automatically insert speech. Historical narration implementation notes below are retained only as development history and are superseded by this instruction.
- Do not remove the native editor's general audio timeline; it is required for music/SFX editing.
- The embedded KinetiFrame manual voice-over recorder, recorder dialogs and microphone-capture entry points are disabled by Sflip's idempotent Gradle source overlay. Preserve imported music/SFX file selection, playback, mixing, mute/lock, trimming, fades and six audio lanes.


## Verified continuation checkpoint — 2026-12-03 (latest CI run 47151126739)

- Live `main` HEAD verified: `c08cdfd0d025c577ec2cf06f0beb75f5e21cfede`, commit `Track brush and bucket colors independently`.
- CI run `47151126739` completed successfully. All 19 workflow steps succeeded; `gradle verify :app:assembleDebug --stacktrace --no-daemon` and the combined APK build passed. The downloaded test report archive contains 306 XML reports and 1,309 tests: zero failures, zero errors and zero skipped tests. All XML files parsed successfully.
- The focused suites passed: `FlipaClipActiveColorCacheTest` (3), `FlipaClipDrawRequestValidatorTest` (6), `DrawingCompletionGateTest` (6), and `DrawingPauseGateTest` (3). The Sflip APK and FlipaClip Diagnostic APK archives and embedded APKs passed ZIP integrity checks; both manifests are present; Sflip contains 24 DEX files and the diagnostic APK contains 4. No emulator/device stage ran.
- Recovery safeguards now use a unique per-run completion callback token, so even a reused client callback object cannot let an older run own a newer run. Delayed frame/cel/tool/preset/color/brush/bucket/transform/stroke/fill/timeline continuations verify active-run ownership. Cancellation clears any saved pause continuation and completes once; late gesture callbacks are ignored.
- Commit `8c7efbac4db21e2db9b9458043dd4b522e0d0ad0` adds a fail-closed draw-request preflight. It rejects empty projects, non-positive 1-based starting-cel values, unknown/non-finite brush settings, invalid bucket thresholds, and explicit layer indices outside 1..128 before FlipaClip UI inspection or actions.
- Commit `c08cdfd` replaces the single shared active-color value with a cache keyed by FlipaClip tool. Brush and Bucket have independent color state, preventing a matching Brush color from incorrectly suppressing Bucket color selection.
- Audio remains music/SFX only. Automatic narration, TTS, Kokoro, voice selection/audition and speech generation are removed. User-selected background music and sound effects remain editable audio clips with waveform/provenance support; do not reintroduce narration.
- CI evidence is not live-app evidence. FlipaClip automation is still not validated on the user's phone. Exposure-hold editing has no verified semantic control/gesture contract. Transform move/drag/scale/rotate is not calibrated; only the existing selection and exact flip/delete action path is implemented. Do not guess controls, coordinates or drag/hold timing.
- The diagnostic companion app's reported launch problem is explicitly paused until the user supplies the promised screen recording/screenshots. Do not repeatedly request individual screenshots or change the diagnostic launch path without that evidence.
- Next Phase 1 work: complete safe source-level timeline/cel and recovery work where evidence supports it; when the user's evidence ZIP arrives, classify/index it under `docs/evidence/flipaclip-5.0.3/`. Then calibrate and verify exposure holds and transform gestures from fresh live evidence. Do not mark Phase 1 complete before live-device verification.

## Read this first in a new chat

1. Read this file completely.
2. Read `README.md`, `docs/HYBRID_INTEGRATION_PLAN.md`, and `docs/FLIPACLIP_HYBRID_AUTOMATION.md`.
3. Check the live GitHub `main` HEAD and latest Actions run before editing. This handoff can become stale.
4. Work only in `Sarim4151/Sflip`, branch `main`. Do not touch `Sarim4151/Studio`, `AnimeScienceStudio_Next`, or unrelated repositories.
5. The user works phone-only on a CMF Phone 1 (6 GB RAM). Do not require a laptop, PC workflow, Codex, or Mobilerun.
6. After every source commit, wait for its GitHub Actions run to finish, inspect workflow steps/logs and the complete test report. Verify the combined build succeeds and all tests pass. Never inspect or report APK size. Fix failures before another source commit. Never commit while CI is active.
7. Do not say a feature is done because it compiles. Device-level workflows require actual Android verification. State clearly what is tested in CI versus what remains unverified on-device.

## Product intent

Sflip is an Android-first, local-first **2D animation studio only**. Its focus is character, object and environment animation through frame-by-frame drawing and skeletal/mesh workflows. Do not expand the product into a motion-graphics studio or prioritize title cards, kinetic typography, infographics, templates or generic animated graphic compositions. FlipaClip is an optional companion; it must not be required to edit or export a Sflip project.

The user values genuinely appealing anime-quality artwork, expressive faces/hair/clothing, organic linework and natural motion. Do not present polygon/straight-line placeholders as finished art. Support real frame-by-frame drawing and animation plus rig/mesh workflows where available. Preserve temporal character/style consistency. Do not use copyrighted sounds.

## Hard workflow and safety constraints

- Free/open-source reuse preferred; inspect license and record attribution before integrating.
- No paid dependency required for core workflows; optional providers may be used when the user supplies access.
- Internet downloads are permitted for references/assets, with source/provenance/license metadata and clear substitution reporting.
- The user confirms an active FlipaClip Premium subscription. Do not impose the free-plan three-layer cap on this account; support requested layer counts and verify each created layer. Never bypass restrictions for accounts without the entitlement.
- Never blind-tap fixed coordinates for FlipaClip controls. Discover controls live, require unique actionable semantics, re-scan after changes and verify resulting state. If a custom-drawn control cannot be resolved safely, pause.
- Destructive actions need confirmation; preserve project identity and active layer identity. Use checkpoints, atomic saves, recovery and resumable work.
- Design for 6 GB phone RAM: bounded caches, memory-aware export, avoid unnecessary on-device image generation, background work and proxy assets where needed.
- Do not check or report APK size. Keep runtime RAM, storage and usability optimized without adding APK-size gates.
- No Mobilerun. No Codex. Phone-only workflow.
- Keep all plans, decisions, test state and next tasks in repository docs so future chats can resume.

## Current architecture

- Native animation editor: upstream KinetiFrame Android editor integrated as a submodule/build modules. It provides the core drawing/timeline/editor surface.
- Sflip app: AI/script provider routing, scene/asset workflows, app navigation and companion functions.
- FlipaClip companion: optional accessibility-based UI inventory and automation. It is not the native editor.
- CI: `.github/workflows/build-apk.yml`; JDK 17, Android SDK 37, Gradle 9.9.1; `gradle verify :app:assembleDebug --stacktrace --no-daemon`; uploads debug APK and test reports.

## Current implementation state

### FlipaClip UI discovery and planner
- `FlipaClipEditorModeDetector`: read-only layout detection from accessibility/OCR evidence; conflicts/uncertainty should produce Unknown.
- `FlipaClipEditorLayoutProfile`: mode-specific semantic roles; resolve only unique enabled actionable accessibility controls.
- `FlipaClipUiCatalog`: live FlipaClip UI inventory with labels, bounds, action IDs and hierarchy paths.
- `AutoDrawAccessibilityService`: checks package and fresh Studio mode before drawing, rechecks before strokes/fills, cancels on rejected/cancelled gestures, supports safe pause boundaries, More Tools and Brush/Bucket option-panel behavior. Classic layer setup accepts a requested count, creates missing numbered layers sequentially, verifies contiguous inventory after each addition and verifies panel closure. The drawing queue now accepts explicit 1-based layerIndex metadata on each stroke/fill and routes those items to their numbered FlipaClip layer; legacy projects without indices retain Background/Foreground → 1/2 behavior. The AI prompt requests stable roles 1=Background, 2=Midground, 3=Character, 4=Foreground, 5=Effects. Explicit-layer projects do not use implicit copy/paste reuse; they advance frames directly until verified duplication/exposure support is wired.
- Brush/Bucket settings behavior: double-tap the same parent tool to open options, choose a verified option, tap that same parent again to close, verify closure, then draw. This is not the More Tools menu.
- `FlipaClipHybridWorkflowPlanner`: planning-only workflow separates Classic layer setup, layer inventory, adding timeline frames, Studio transition, timeline capacity, drawing cels, explicit cel duplication, and extending/verifying exposure. Duplicate cels require an explicit earlier source on the same layer and matching drawing identity; identical IDs alone do not infer duplication. Duration × FPS is rounded up and overflow-safe. The planner itself does not perform UI side effects; duplicate execution is not yet wired.
- `FlipaClipUiSnapshotGuard`: shared two-second freshness/origin check for FlipaClip-only, non-truncated snapshots; rejects zero/future timestamps and invalid age parameters.
- `FlipaClipLayerRowMatcher`, `FlipaClipEditorLayoutProfile`, `FlipaClipMoreToolsMatcher` and `FlipaClipToolOptionMatcher`: shared freshness/origin guard, enabled click actions and ambiguity rejection are covered by passing CI tests.
- Commit `587ac75` replaces fixed-coordinate two-layer setup/selection with a Classic → ensure layer → Studio sequence and live action/state checks. Failed or uncertain steps cancel the drawing queue. This path is a first integration, not yet verified against a real FlipaClip device session; actual current UI may expose custom-drawn controls without accessibility labels. If so, improve perception and user-assisted calibration rather than reverting to blind coordinates.
- Legacy drawing model remains limited to BACKGROUND/FOREGROUND semantic roles and two-layer generation. It is not yet an arbitrary user-defined layer/cel model. Do not claim arbitrary-layer native generation exists.

### Official FlipaClip workflow facts to honor

See `docs/FLIPACLIP_HYBRID_AUTOMATION.md` for sources and fuller detail.

- Classic: stage, mini timeline, layer management.
- Studio: full per-layer timeline, audio tracks, groups, frame-range selection, trimming/splitting/retiming and exposure stretching.
- Drawing stage/tools work in both layouts.
- The layout-switcher label names the destination layout, not current layout.
- Distinguish layer creation, timeline frame creation, cel duplication, and exposure stretching/holding.
- Stretch a cel edge to hold a drawing; groups can be stretched for repeated loops.
- Current help says free plan has 3 layers and Plus has no layer limit. Respect subscription restrictions. Older help is stale on some limits and merge/delete behavior.
- Onion skin, grid, stabilizer and brush configuration must be discovered from current UI; do not assume old coordinates/menu positions.
- In-app "Take a quick tour" is available from the project More menu.
- External YouTube playback/transcripts were not consistently accessible. Some descriptions/transcript/chapters and official support docs were reviewed, but do not claim full video playback where it was blocked.

### Current audio decision and CI #159 — narration removed, music/SFX retained
- User explicitly reversed the temporary offline-narration request on 2026-12-03. Automatic narration, TTS, speech/voice generation, audition, segmentation and narration import are out of scope.
- Removed the Narration tab and Kokoro/TTS implementation files; removed the MediaPipe Tasks Audio dependency. The Audio tab now queues user-selected audio files only.
- Background music maps to native audio lane 1 (zero-based index 0). Sound effects can be placed on lanes 2–6 (zero-based indices 1–5), with a user-selected start frame. Overlapping effects can occupy separate lanes.
- Import copies original audio bytes into the new project's `project-assets/audio` directory without re-encoding, validates readable positive duration, registers AUDIO assets and editable AudioClipPlacement entries, and extends the timeline through the latest clip. Unsupported/unreadable files fail instead of creating silent placeholder clips.
- KinetiFrame retains its native audio timeline and existing clip volume/trim/fade/mute/lock controls. The Sflip handoff does not replace or remove those capabilities.
- CI run #159 (47067702835) for `81e602d4f0bc2ad797f1ab69024a18f0c9aa75a4` completed successfully: all job steps succeeded; full test XML contains 300 suites, 1,252 tests, zero failures, zero errors and zero skipped; Gradle `verify :app:assembleDebug` succeeded; debug APK and test-report artifacts uploaded. No emulator stage ran.
- CI #161 (47069873193) completed successfully for commit `2a656fbc9cca2d81d5a302aa46ee50bac9f908c1`: all workflow steps succeeded; 301 XML suites, 1,257 tests, zero failures/errors/skips; `gradle verify :app:assembleDebug` succeeded; debug APK artifact 15701242519 and test-report artifact 15702045002 uploaded. No emulator stage ran.
- CI validates build and unit tests only. Audio document-picker interaction, actual codec compatibility/playback, mix, timing, fade/trim and CMF Phone 1 behavior still need physical-device validation.
- The previous narration entries below are retained as historical records only and are superseded by this decision. Do not treat them as current requirements or roadmap items.

## Latest CI history

- Run #54 (`46718962763`) failed one planner test because a fixture's cel exposures exceeded the 25-frame test scene. This was a test fixture issue, not a production algorithm defect.
- Commit `471cd44` fixed the fixture and added overflow-safe/saturating frame count logic. Run #55 (`46722778707`) succeeded; 1,134 tests, no failures/errors; APK uploaded.
- Run #57 (`46724781990`) for commit `1308b29075997be5bbd5fb729aa674493b909c85` succeeded; all job steps and tests/build passed.
- Run #58 (`46725764870`) for commit `6705904501b8686d72fa6f4222f6f6072ee74b2b` succeeded. The layer matcher enforces a two-second snapshot age and fails closed on duplicate matches.
- Run #59 (`46726341817`) for commit `6a8930b449ba97311956bcf607730a1b18a737f2` succeeded; 1,142 tests passed with no failures/errors and the combined APK build completed.
- Run #60 (`46727157436`) for commit `bfd9e69504658fbffea68aa9a52635f053cbf114` failed compilation due to a duplicate `FlipaClipUiSnapshotGuard`; its partial report was not a complete test run.
- Commit `4733f009c66c0bd0784602b8558b7c5786a3ce53` removed the duplicate declaration and removed the APK-size gate. Run #61 (`46727832750`) passed the combined build and artifact uploads; full report: 1,145 tests across 287 suites, 1,145 passed, zero failures/errors/skips.
- Commit `bccbf2282f12c1e91b9b047962732e3e67386072` corrected the `toolPoint()` compilation regression and removed coordinate taps from More Tools and Brush/Bucket options. Run #63 (`46732793639`) passed all steps, combined build, and artifact uploads. Test report: 1,145 tests across 287 suites, zero failures/errors/skips.
- Commit `21eb11e656c14e8990de8ebcce42dca4b146a262` failed run #62 (`46731351935`) at Kotlin compilation because `toolPoint()` was removed while still referenced by `SelectToolOption`. The test artifact is partial and is not complete verification.

## Build and test verification policy

- The required CI check is `gradle verify :app:assembleDebug --stacktrace --no-daemon`.
- Accept a checkpoint only when the combined build succeeds and the complete test suite passes with zero failures/errors.
- Do not inspect, report, or enforce APK size. Artifact upload can remain for installation/testing, but size is not a success criterion.

## Roadmap and next actions

1. **Verify the current main HEAD and latest CI** before every editing session; this handoff may become stale.
2. Semantic color executor now opens the picker only through a unique live Color control, requires positive picker evidence, selects a unique named swatch, verifies selected/checked state, and verifies restoration of the original Color/Brush controls. Run #67 passed; this remains unit-tested, not live-device validated.
3. Connect `FlipaClipHybridWorkflowPlanner` to a real executor. The planner now represents explicit cel duplication separately from drawing, adding timeline frames and exposure holds, with validation of source layer/frame/drawing identity. Next implement live verified layer-count setup, then timeline capacity/frame actions and duplicate/exposure operations. Support arbitrary requested layers within FlipaClip's free/Plus limits, preserving order/visibility/lock/name only where exposed. No fixed coordinates.
5. Preserve active layer and project identity through Classic/Studio transitions; transition only at safe pause boundaries.
6. Expand FlipaClip drawing quality pipeline: detailed character design, brush/stabilizer/fill/color configuration, layers, frame navigation, onion skin, screenshot-based post-draw verification and retry/repair. Do not claim visual quality without inspecting output.
7. Evolve native Sflip model from two semantic layers to arbitrary layer metadata/tracks/cels/keyframes/exposure holds, with migrations and persistence tests. Keep old projects compatible.
8. Strengthen native drawing and animation quality, temporal consistency, rigging and genuine frame-by-frame workflows. Validate playback/export on device.
9. Later implement encrypted API-key vault (Android Keystore; no plaintext preferences/logs; exclude secrets from cloud backup) and stable release signing key strategy. Do not commit keys or private signing material.
10. Implement resumable long-form production, asset provenance, export integrity and device memory/thermal profiling.

## Commit/verification protocol

After each cohesive source commit:
1. Wait for GitHub Actions to complete.
2. Inspect all workflow steps and logs, not only the green badge.
3. Inspect test reports for totals/failures.
4. Do not inspect or report APK size; success means the combined build passes and all tests pass.
5. Fix failures before the next source commit.
6. Update this handoff with the new commit, CI run, test totals and remaining limitations.
7. Never claim on-device verification without an actual device test.

## Source documentation

- `docs/FLIPACLIP_HYBRID_AUTOMATION.md`: current FlipaClip workflows, tutorial research notes and automation safety contract.
- `docs/HYBRID_INTEGRATION_PLAN.md`: product architecture and phase roadmap.
- `docs/ENGINE_SELECTION.md`: editor engine decision.
- `docs/THIRD_PARTY_NOTICES.md`: licensing and attribution.


## Palette semantic discovery update
- Added `FlipaClipPaletteColorMatcher` as read-only semantic resolution for OUTLINE, SKY_BG, GROUND_PROP, CHARACTER and ACCENT swatches.
- A swatch must uniquely match an exact normalized semantic alias, belong to FlipaClip, be enabled, and expose ACTION_CLICK in a fresh ≤2-second snapshot. Duplicate aliases fail closed.
- Selection state is accepted only from selected/checked; focused alone is not evidence.
- This is discovery/test groundwork, not yet wired to automatic palette opening or color changes. Current FlipaClip palette open/close state must be captured and verified before enabling an executor path. No device-level validation is claimed.


## Color picker state evidence update
- Added `FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence`: requires a fresh ≤2-second, non-truncated FlipaClip snapshot with two distinct controls, one identifying Color Picker/Color Wheel/Eye Dropper and another supporting Presets/Color Wheel/Eye Dropper.
- This is deliberately positive-only; absence of labels is not proof that the picker is closed. It does not tap controls or authorize OCR/icon-only candidates.
- Added tests for wheel+presets, wheel+eyedropper, a lone toolbar Color button, a lone Presets label, combined single-control labels, stale/truncated snapshots and foreign packages.
- Official picker docs describe a color wheel, eyedropper, presets and custom presets. No universal hexadecimal text input is assumed.
- No live-device FlipaClip accessibility snapshot has yet been captured; this remains unit-tested discovery groundwork.


## Semantic color executor update
- Added `FlipaClipColorPickerTransitionMatcher`: the picker is considered dismissed only when the fresh FlipaClip snapshot no longer has positive picker-open evidence and the original unique actionable Color and Brush control identities have returned unchanged. Missing picker labels alone never prove closure.
- Wired `DrawStep.SelectColor` to a guarded executor sequence: baseline capture, semantic Color click, positive picker-open evidence, unique named swatch click, selected/checked confirmation, and verified restoration. If the picker remains open, it may be closed only through the live semantic Color control and the baseline must be restored.
- Requires the expected active tool and Studio mode. Any ambiguity, stale/truncated/foreign snapshot, missing label, missing action, unconfirmed selection, or unverified restoration cancels the drawing queue. No coordinate taps or OCR-only actions.
- CI run #66 for commit `2939392` passed: 1,154 tests across 288 suites, zero failures/errors/skips. This change is awaiting CI. No FlipaClip device session has been run; app-version-specific accessibility behavior remains unverified.


## Planner duplicate-cel contract (next implementation increment)
- `FlipaClipCelSpec.duplicateFromFrameIndex` is optional and explicit. If absent, the planner emits `DrawCel`; if present, it emits `DuplicateCel`.
- The source must be an earlier cel on the same layer with the same drawing ID. Missing, future, cross-layer, or mismatched sources are invalid; duplicate frame slots on one layer are rejected.
- `DuplicateCel` is a planning operation only. No executor action or successful FlipaClip duplication is claimed until a fresh semantic control and resulting cel state can be verified.
- The planner and tests were changed after run #67; that source change is awaiting its own CI run. Do not treat it as verified until CI passes.


## FlipaClip Premium entitlement and layer setup update (2026-12-02)
- User confirmed an active FlipaClip Premium subscription. Treat the account as entitled to unlimited layers; do not impose the free-plan three-layer cap.
- Run #68 for commit `bfa094766d4f23000fb944f26879862a172dbc0d` passed the combined build and complete tests: 1,159 tests, 288 suites, zero failures/errors/skips.
- Next source increment generalizes live Classic setup from a hard-coded second layer to `EnsureLayerCount(requiredCount)`. It opens the layer panel semantically, verifies numbered layers 1..N, creates missing layers one at a time through the unique live Add Layer action, rechecks the contiguous inventory after every creation, then closes and verifies the panel. Ambiguous, gapped, stale, truncated or non-actionable inventories fail closed.
- This setup does not yet route arbitrary semantic layers to independent drawing content. The current drawing queue still maps Background/Foreground to layers 1/2. Multi-role layer routing, reordering/rename/visibility and planner-to-executor integration remain follow-up work.
- Run #69 for commit `bd2b55a` passed: 1,161 tests across 288 suites, zero failures/errors/skips. No live-device FlipaClip session has been run.


## Explicit multi-layer drawing routing (next CI gate)
- `NormalizedStroke` and `FillTarget` now carry optional 1-based `layerIndex`; absent indices preserve existing serialized projects and two-group routing.
- JSON imports parse explicit layer indices. Quality gate accepts only 1..128 to bound accidental runaway layer creation and reject invalid model output.
- AI drawing prompt requests stable roles: 1 Background, 2 Midground/props, 3 Character, 4 Foreground overlap, 5 Effects; every stroke/fill must specify its index.
- Executor detects explicit routing, computes the highest required index across all frames, ensures the complete layer inventory in Classic, then switches to each numbered layer and draws only its assigned strokes/fills. Explicit routing bypasses legacy automatic background copy/paste; frames advance directly so layer-specific artwork is not accidentally flattened or copied.
- Legacy JSON with no `layerIndex` remains on the existing background/foreground path.
- This increment still needs CI verification. It is not live-device verified; FlipaClip accessibility may expose layer controls differently than expected.

- Explicit layer-index drawing: stroke/fill `layerIndex` is optional, 1-based and limited to 1..128. The executor groups each frame's artwork by resolved index, switches to each layer and draws/fills there. Missing indices use the legacy array group (background=1, foreground=2). Explicit mode disables automatic copy/paste and advances frames normally.


## Explicit layer-routing CI failure and correction (2026-12-02)
- Commit `2815105352fa3b5b593e97e33efbe0708565afae` (run #70) added optional explicit 1-based layer indices to strokes/fills, JSON parsing, quality-gate validation (1..128), layer grouping and queue routing.
- Run #70 compiled and reached unit tests, then failed exactly 3 tests in `FrameLoaderLayerRoutingTest`; 1,170 tests total across 290 suites, 3 failures, 0 errors, 0 skipped.
- Root cause: the new tests directly invoked Android's `org.json.JSONObject` from a plain local JUnit runner; Android's stub implementation throws "Method optString ... not mocked". This is a test runner setup issue. No other test failed.
- Correction: run `FrameLoaderLayerRoutingTest` with `RobolectricTestRunner`, already present as `testImplementation(libs.robolectric)`. The fix is awaiting CI; no source change is considered verified until the full build/test workflow passes.
- Important: the explicit multi-layer routing executor is not live-device validated. Its live Studio layer row discovery/selection and actual FlipaClip stroke placement still require a device session. Do not claim end-to-end artwork placement is proven by unit tests.


## KinetiFrame native-editor multi-layer import (next CI gate)
- Run #71 for commit `4918799aa69ea37dd5387765c4e6fbb272a077e3` passed: 1,170 tests across 290 suites, zero failures/errors/skips. Robolectric now runs the Sflip JSON parser tests that need Android's real JSON implementation.
- Audit found that `KinetiFrameProjectImporter` still flattened every generated Sflip frame into one `Main Layer`, even when strokes/fills had explicit FlipaClip layer indices. This contradicted the multi-layer native-editor goal.
- The next increment preserves explicit layer indices as separate KinetiFrame raster layers, adds a separate white Paper/background layer, writes transparent per-layer frame bitmaps through the existing 24 MiB disk-backed cache, and records sparse populated-frame sets. Layer z-order follows the explicit 1-based Sflip layer index.
- Legacy projects without explicit indices retain the original single-main-layer import path.
- Added Robolectric tests for independent transparent layer rendering, layer stack/z-order and sparse frame occupancy, and legacy import compatibility. This increment is awaiting CI; no live phone/editor validation is claimed.


## Verified checkpoint and importer preflight hardening (2026-12-02)
- Verified actual `main` HEAD remains `4eec7d58b7ebe55c13571f650f5d5c0eca827183` (`Preserve explicit layers in native editor imports`).
- Run #72 (`46757127312`) completed successfully: combined build and all workflow steps passed. Parsed the uploaded XML test reports: **1,173 tests across 290 suites, 0 failures, 0 errors, 0 skipped**. APK size was not inspected or used as a gate.
- Next importer hardening: validate the project and construct its layer stack before creating a native project. `AnimationProjectQualityGate.requireValid` now runs at the layer-stack boundary, so invalid stroke/fill layer indices outside 1..128 are rejected instead of silently disappearing. Tests cover indices 0 and 129 for both strokes and fills. This change is awaiting CI.
- Audio product decision (user-confirmed 2026-12-02): add background music and sound effects/audio effects only. No narration, voiceover, spoken dialogue, or text-to-speech. Asset/audio provenance and licensing must be tracked; no copyrighted sounds.
- Asset purpose: reusable visual and audio building blocks for scenes—character artwork/poses, backgrounds, props, effects, textures, fonts, music and SFX. Assets accelerate production, support visual consistency, create depth/parallax and scene composition, and provide event-synchronized sound. They are not substitutes for editable drawing/animation; characters and major artwork must remain editable where practical. Track source, author, licence, attribution, modifications and local cache identity; disclose fallbacks.
- Do not add narration controls or narration-generation steps to the production pipeline. Audio tracks should support music beds and timed effects with independent gain, trim, fade, looping/ducking where useful, and timeline synchronization.


## FlipaClip automation continuation — strict layer selection (2026-12-02)
- Run #73 for commit `e6e3059a39771dfbbb8d343f02cc16c21c2b75b5` completed successfully; combined build and test workflow passed.
- FlipaClip remains the immediate priority; other feature work is paused while its automation is completed.
- Strengthened Studio layer selection: a drawing step is accepted only when the requested numbered layer is the sole selected numbered row in the fresh FlipaClip accessibility inventory. Duplicate rows, multiple selected layers, missing targets, stale/truncated snapshots and foreign controls fail closed.
- Added matcher tests for the unique-selected-layer contract and wired it into both the pre-click and post-click selection checks.
- First CI attempt (Run #74) exposed a test-source placement error: the two new test methods had been appended outside the test class. Production code compiled; `compileDebugUnitTestKotlin` failed on unresolved test helpers. Corrected by moving both methods inside the class. Not live-phone validated; screenshots/accessibility behavior and actual layer placement still require a FlipaClip device session.
- Next FlipaClip work: connect planner operations to a safe executor; distinguish and verify adding timeline frames, duplicating cels and extending exposures; improve frame navigation and post-draw visual verification. No motion-graphics scope is being added.

- Run #74 failure was inspected from the GitHub job log; root cause was confined to test class braces/scope. This is being corrected before continuing.

- Run #75 caught a malformed test-file splice: duplicated test methods remained outside the class. The test file is now being rebuilt from the known-good class body with each new method included exactly once; no production code change is implicated by these test compilation errors.


## FlipaClip Add Frame / Next Frame semantic separation (2026-12-02)
- Run #76 for commit `fe00c6c35c575e239cf68d830d823e65c91c4720` passed. Parsed the uploaded XML test reports: **1,176 tests across 290 suites, 0 failures, 0 errors, 0 skipped**. Combined build succeeded; APK size was not inspected.
- Source audit found a semantic collision: `ADD_FRAME`, `NEXT_FRAME`, and `NEW_FRAME` labels were all aliases for `NEXT_FRAME`, while drawing-queue steps used that role to create the next cel/frame.
- Corrective change: introduced a distinct `ADD_FRAME` role, matched only by exact normalized `Add Frame` / `New Frame` labels. `NEXT_FRAME` now matches only `Next Frame`. All three queue frame-creation actions (including copy → add frame → paste) now request `ADD_FRAME`; navigation remains a separate role and is not used for frame creation.
- Added a regression test proving each visible label resolves to its own role and never to the other. Updated the FlipaClip automation contract and queue progress labels.
- This is source-level/unit-test hardening, not live-device validation. The live FlipaClip UI must still confirm its accessibility labels and that the selected frame/timeline signature changes as expected after Add Frame.


- Documentation consistency follow-up: explicit layer-routing guidance now names `Add Frame` as the frame-creation action; `Next Frame` is reserved for navigation and is not used to create a cel.


## Timeline transition verification hardening (2026-12-02)
- Run #78 for documentation-only commit `95b92f7ab1a754daf4ce4a0c7d9dfbc4982c361d` completed successfully: 1,177 tests, 0 failures, 0 errors, 0 skipped; combined build and artifact uploads succeeded.
- Tightened the executor's postcondition for Add Frame: it now requires exactly one new sequential numbered frame in a fresh accessibility snapshot, preservation of the previous frame inventory, and selected/checked state on the new frame.
- Next Frame navigation now requires a changed selected frame identity without a frame-inventory change. Focus-only evidence is not accepted.
- Paste retains the generic timeline signature check; this is not proof of pasted artwork pixels. If the installed FlipaClip accessibility tree does not expose the required frame labels/selection state, the queue cancels safely. Live-device verification remains outstanding.


## Timeline transition test-fixture correction (2026-12-02)
- Run #79 for commit `59c073b2cdc916a4838dce08c5d086f9a9589e66` failed in one newly added unit test: 1,181 tests were executed in the Sflip app module; `addFrameRequiresOneNewSequentiallySelectedFrame` failed while the other six tests in `FlipaClipTimelineStateMatcherTest` passed. The combined workflow therefore stopped before APK packaging.
- Root cause: the positive Add Frame test fixture started with frames 1 and 2 already present but expected frame 2 to be the newly added sequential frame. The production matcher correctly rejected that contradictory state.
- Correction: make the positive fixture start with only selected frame 1, then assert that Add Frame produces and selects frame 2. Negative fixtures remain unchanged. This is a test-only correction; no production matcher relaxation is intended.
- The correction is awaiting a fresh full CI run. Do not proceed with additional source changes until the combined build and all tests pass. No live FlipaClip device validation is claimed.


## Brush slider discovery groundwork (2026-12-02)
- Run #80 for commit `d563beaaa2c56102eb496817a9dfdbdd2115d9f4` completed successfully: combined build and artifact uploads passed; parsed reports show **1,181 tests across 290 suites, zero failures, zero errors and zero skipped**.
- Added numeric range metadata to the read-only FlipaClip accessibility catalog and a strict brush-property matcher for Stabilizer, Thickness/Brush Size and Brush Opacity. It requires fresh FlipaClip origin, unique enabled brush-property control, `ACTION_SET_PROGRESS`, finite valid range metadata and in-range requested values.
- This increment is discovery/validation groundwork only. It does not change slider values and does not claim Brush settings automation is complete. Next: wire a bounded `ACTION_SET_PROGRESS` executor that snapshots before/after and verifies the actual value changed to the requested target, then add bucket-specific setting support. Keep all settings fail-closed when labels/ranges/actions are missing.
- Run #79's stale failed-test note remains historical; the fixture correction in Run #80 fixed it. The correction commit is now verified.
- Duplicate-cel and exposure-stretch planner operations remain planning-only; do not map them to generic Copy/Paste or Add Frame without operation-specific postcondition evidence. No live FlipaClip device validation has occurred.


## Brush slider compile failure and correction (2026-12-02)
- Run #81 for commit `667b7cf850ebb363c3f70c196c4166b771f40ae4` failed in `compileDebugKotlin`: unresolved reference `ACTION_SET_PROGRESS`. The matcher and test fixture incorrectly referenced it directly on `AccessibilityNodeInfo`.
- Android exposes this action as `AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id`. Updated both production matcher and test fixture to use that public action ID.
- Run #81 failed before tests executed, so it provides no new test-count evidence. The corrected source is not verified until the next complete GitHub Actions run passes the combined build and all tests.
- No slider mutation/executor has been wired yet. The matcher remains read-only groundwork. Do not proceed to further source changes until the corrective commit passes CI.


## Run #82 test failure and correction (2026-12-02)
- Run #82 for `b19c506efcdb9d5abf3402453a5fe76397ea5e59` reached `:app:testDebugUnitTest`; the four new `FlipaClipBrushPropertyMatcherTest` tests all failed at fixture line 17 with a NullPointerException because the local JVM Android stub returns null for `AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS`.
- The uploaded XML report confirms 4 failures, 0 errors in that test class. This is a test-environment framework-singleton issue, not evidence that the slider matcher assertions themselves failed.
- Corrected production and test code to compare the documented public Android action ID `0x01020001` without dereferencing the framework singleton. Full CI must pass before any next implementation step. No slider executor has been added.


## Guarded numeric Brush settings executor (2026-12-02; awaiting CI)
- Run #83 for commit `d7f22e320d0cfc4638a3e8e5e1eb8c5f2b6f289d` passed the combined build and workflow. Parsed XML: **1,185 tests across 291 suites, zero failures, zero errors, zero skipped**. APK and test-report artifacts uploaded; APK size was not inspected.
- Added optional `FlipaClipDrawConfig.brushProperties` config keys: `stabilizer`, `thickness`, `opacity`. Defaults remain empty; unknown keys and non-finite values reject queue construction. This is API configuration, not yet exposed in the app settings UI.
- Added a once-per-job `SetBrushProperty` operation after Brush selection. It uses the documented Brush double-tap to open options, uniquely resolves a fresh Brush-property slider (never a generic/layer slider), validates its live numeric range and progress action, re-resolves path/bounds before mutation, applies `ACTION_SET_PROGRESS`, and verifies the same slider's resulting value and stable range.
- Closes through the same Brush parent and verifies the original Brush control returns and the property slider disappears. Ambiguous, stale, foreign, missing, out-of-range or unverified state cancels the queue.
- Added matcher tests for explicit config keys and stable before/after slider transitions. This increment is **awaiting CI** and is not live-device validated; actual FlipaClip labels, range exposure and action behavior remain unknown until a phone session.
- Next after CI: inspect full test report; if green, proceed with bucket-specific settings and timeline executor only where UI state can be proven. Do not claim duplicate-cel/exposure automation until resulting timeline/cel state is verified.


## Paint Bucket fill-threshold discovery (2026-12-02; CI pending)
- Run #84 for commit `bdc02479f65d8ba3f8ab159701bf2eb26fe80283` passed all workflow steps. Parsed XML: **1,187 tests across 291 suites, zero failures, zero errors, zero skipped**. APK and test-report artifacts uploaded; APK size was not inspected.
- Official FlipaClip help says fill threshold is controlled by holding the percentage indicator beneath the Bucket color picker and moving vertically to increase/decrease fill spread: https://support.flipaclip.com/article/87-using-the-threshold-setting
- Added a dedicated `BUCKET_PROPERTY` catalog kind and read-only `FlipaClipBucketThresholdMatcher`. It requires a fresh FlipaClip snapshot, exactly one selected Bucket tool, a unique exact threshold/percentage label and either an explicit long-press action or a valid numeric range with progress action.
- This increment intentionally does not change the threshold. The official gesture's distance-to-value mapping and installed-version accessibility tree are unknown; no guessed drag or generic percentage control is safe. Live phone inspection is required before adding an executor.
- Added unit tests for selected Bucket context, long-press and range-based discovery, ambiguity, disabled controls, layer/brush opacity exclusion, stale/truncated/foreign snapshots and duplicate Bucket controls. This source increment is awaiting CI.


## FlipaClip continuation — Run #85 and safe planner hardening (2026-12-02)
- Run #85 for `ff5cd98ba86ff486cb853b088a53256c9cb4ac14` completed successfully. The combined build and test workflow passed; the APK and test-report artifacts were uploaded. Parsed XML reports: **1,192 tests across 292 suites, 0 failures, 0 errors, 0 skipped**. APK size was not inspected.
- The user will provide a screen recording of FlipaClip interactions. Defer implementation or claims that depend on live UI observation, accessibility-tree shape, gesture calibration, or visual postcondition verification until that recording is available. Continue independent source-level hardening and tests in the meantime.
- Bucket threshold interaction is now explicitly understood as one continuous held gesture: touch down on the threshold percentage control, keep the same pointer down while dragging vertically, observe the changing percentage during the drag, then release at the target. Do not implement this as a long-click followed by a separate drag, and do not guess gesture distance or percentage mapping before reviewing the recording.
- Next independent planner hardening: reject overlapping exposure intervals on the same layer so a cel hold cannot cover a later cel. Adjacent intervals (previous exposure ends at frame N and next cel starts at N+1) remain valid. This is planning validation only; it does not claim live exposure automation.


## Historical intermediate narration research — superseded on 2026-12-03
- Historical record only: on 2026-12-02, an intermediate user direction briefly requested offline narration. The user reversed that direction on 2026-12-03. This research and every TTS requirement below are superseded; do not restore narration, voiceover, speech synthesis or TTS to Sflip.
- Narration content should be grounded in the user's supplied script and/or project scene/storyboard metadata. If automatic script drafting from animation is offered, it must use a local model and must not invent unseen events or unsupported facts; distinguish inferred descriptions from user-authored facts and allow review/editing before synthesis.
- Candidate Android inference runtime: Sherpa-ONNX, with model adapters rather than a hard-coded single voice. Evaluate Kokoro multilingual for expressive quality and Piper/VITS for lightweight/fast fallback. Models are downloaded/imported once with user consent, verified by checksum, stored locally, and remain usable in airplane mode. Record model, voice, language, model revision, licence and checksum in project provenance.
- TTS must produce editable sentence/phrase chunks and timing metadata. Preserve each generated chunk's source text, audio duration, sample rate, voice/model identity and associated scene/frame range. Align chunks against actual imported animation timing (FPS, frame indices, scene boundaries), not guessed wall-clock estimates.
- Word-level timing must be derived from reliable model phoneme/duration outputs or an offline forced-alignment stage; do not claim word-accurate sync from sentence duration alone. When confidence is low, mark the alignment for review and expose waveform/word timing for correction.
- Keep original narration chunks non-destructively editable. Provide retiming/trim/gap controls, sentence/word offsets, and re-generation of an individual segment without rebuilding the entire track. Avoid pitch-shifting as a default speed correction; preserve natural voice quality.
- Animation import must retain frame rate and exact frame count/timebase. For FlipaClip imports, map audio alignment to the imported animation's actual duration and frame timeline. Audio must not silently stretch, truncate or shift picture.
- Background music and sound effects remain supported as separate tracks. Narration, music and SFX each need independent gain and timing; optional ducking may lower music under speech. No cloud narration, and no requirement for recorded voice input.
- This feature is an architectural requirement, not yet implemented or device-verified. Keep FlipaClip live UI/gesture-dependent tasks deferred until the user's screen recording arrives; offline narration research and isolated model/runtime tests can proceed independently.


## Amphion English narration implementation direction (2026-12-02)
- User confirmed English-only narration and explicitly authorized non-commercial model checkpoints, including Amphion checkpoints. Do not keep Hindi as a target-language acceptance requirement.
- Primary quality target: Amphion MaskGCT English zero-shot TTS, conditioned on a stable narrator reference recording and its exact transcript. Evaluate Vevo-TTS as a secondary style/timbre-control research candidate, not as a replacement until measured.
- MaskGCT's upstream inference builds a semantic speech model, semantic codec, acoustic codec encoder/decoder, text-to-semantic model and semantic-to-acoustic models; upstream example uses CUDA. It is not directly Android-ready. Do not claim native-phone generation until a verified Android-compatible conversion/runtime exists.
- Implementation must proceed in evidence-based stages: (1) native frame/sample timing and narration segment contracts, (2) inspect/export each MaskGCT component and validate operators/shapes, (3) run converted models in a supported Android runtime, (4) benchmark on CMF Phone 1, (5) integrate UI/model manager and offline chunked synthesis. If MaskGCT cannot meet phone memory/latency, investigate quantization, chunked/streamed inference and a smaller Amphion-derived fallback; do not silently substitute cloud TTS.
- Run #87 for commit 015a359b7e6d8d8558221760c29f8cb822361683 passed: 1,194 tests, 292 suites, 0 failures, 0 errors, 0 skipped. Build and test-report artifacts uploaded.


## Lightweight English offline narration decision (2026-12-02)
- User asked to search for a lighter alternative to Amphion MaskGCT before continuing. Research found a much more phone-feasible choice: Kokoro-82M LiteRT-LM (kokoro_int8_gpu_fp16.litertlm, ~295 MB), with an official MediaPipe Tasks Audio Android/Kotlin API and runnable Android sample.
- Primary narration direction is now Kokoro-82M, not MaskGCT. Use one stable English preset voice per project; initial audition candidate af_heart. Do not claim arbitrary voice cloning.
- Kokoro returns 24 kHz mono PCM, streams sentence/clause chunks, and provides optional word-timing estimates. Treat those as estimates until validated; don't claim exact sync based on heuristic timing.
- Preferred model for a supported phone GPU: GPU bundle, about 295 MB and roughly 0.35–0.5 GB reported peak memory on other tested phones. These are upstream measurements, not CMF Phone 1 results. The CPU-compatible bundle is similarly sized but uses more memory; use it only as CPU fallback.
- Smaller alternatives were found: KittenTTS Nano INT8 (~25 MB, community Android/ONNX implementation; fallback candidate, not presumed equal naturalness) and Pocket TTS English LiteRT (~163 MB; voice cloning but less established native Android path). Pocket TTS and Kitten may be benchmarked later if storage or voice cloning becomes important.
- Amphion MaskGCT remains a future high-quality benchmark only, not the default implementation target. Its multi-component checkpoint stack including W2V-BERT is around 8.9 GB.
- Official Android sample uses com.google.mediapipe:tasks-audio, model kokoro_int8_gpu_fp16.litertlm, GPU delegate, PCM output, streaming and voice enumeration. Model is downloaded separately, not bundled in APK/CI.
- Model source: litert-community/Kokoro-82M; GPU file 294,750,530 bytes; CPU file 294,783,298 bytes. Official sample pins CPU SHA-256 e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1; GPU checksum still needs a trusted pin.
- Run #88 for c550b6ec17da1f8105b3f38cfca679e9fda58fa5 passed: 1,200 tests / 293 suites / zero failures, errors or skipped tests.


## Kokoro API compatibility correction (2026-12-02)
- Run #89 for commit 6a77dd994263e00e3c4986b56c59897d17789a6a failed at Kotlin compilation only: MediaPipe Tasks Audio 1.2.2 exposes the constructor parameter as cacheDirectory, not cacheDir. The build log identified one compiler error in KokoroNarrationEngine.kt.
- Correct the named argument to cacheDirectory to match the pinned dependency and official Android sample. No tests ran to completion in the failed run; full CI must pass after correction.


## Kokoro Android runtime verification and preview UI (2026-12-02)
- Run #90 for commit 21ec5c8b0e4c2fc11d1b9e92201f4c5cb5a8c128 succeeded: 1,202 tests across 294 suites; zero failures, errors or skipped tests. Combined build succeeded; APK and test-report artifacts uploaded.
- Run #89 exposed one MediaPipe 1.2.2 constructor mismatch; corrected cacheDir to cacheDirectory in commit 21ec5c8. No other compiler diagnostics remained in the failed run.
- Current implementation includes the pinned MediaPipe dependency, Kokoro model downloader/store, GPU and CPU variants, offline synthesis adapter and provisional word-timing estimates. Model itself is not bundled in the APK.
- Next UI stage adds an explicit model download/load flow, voice selection, editable narration text seeded from Studio's script, WAV preview and timing-estimate display. It does not yet integrate the generated audio into the animation's final timeline.


## Kokoro narration timeline integration (2026-12-02)
- Run #91 for commit 95ccccacb7017ddc0ec18438e250fc0e089997b9 succeeded on retry (attempt 2): 1,204 tests / 295 suites, zero failures/errors/skipped; combined APK and test-report artifacts uploaded. First attempt failed only because Robolectric could not fetch its Android-all-instrumented test SDK from Maven; rerunning the unchanged job passed.
- The Narration tab now reports a generated WAV artifact back to the main Studio screen. Editing the source script or changing the model variant invalidates the prior artifact so stale narration cannot be silently imported.
- Sending the animation to Full Studio now copies generated PCM16 WAV into the new project's own project-assets/audio directory, creates an AUDIO ProjectAsset and editable AudioClipPlacement on track 0 at frame 0, stores waveform peaks, and extends the project timeline to cover the narration if it is longer than the visual frame sequence.
- WAV metadata inspection validates the generated RIFF/PCM16 mono file before import. The source preview remains separate in Sflip; Full Studio owns a copied project asset.
- This is continuous narration-track placement at frame zero, not automatic word-to-mouth lip-sync. Word timestamps remain provisional estimates and require independent verification before frame-accurate use.


## Narration timeline import test compile correction (2026-12-02)
- Run #92 for commit a74917daf425f6fea39e93b5dc3a0f316e2ca25d compiled the main application sources, then failed while compiling unit-test sources because the new narration import test referenced java.io.File without importing it.
- Add the missing java.io.File import. This is a test-source compile fix; the new importer and screen implementation had no main-source Kotlin compiler errors in this run. Full CI must pass after correction.


## Model word timestamps mapped to animation frames (2026-12-02)
- Run #93 for commit 33104e72e95e5519242d212f8d3c7812a3e76544 succeeded: 1,207 tests / 295 suites, zero failures/errors/skipped; combined APK and test reports uploaded.
- Narration screen now receives the active animation FPS and frame count. MediaPipe's returned word timestamps are converted from seconds to PCM sample offsets and mapped to frame intervals using the existing sample-accurate NarrationFrameMapper.
- The preview extends the alignment range to cover the entire generated narration rather than truncating words when audio exceeds the current visual sequence. Invalid, overlapping, or out-of-range model timestamps fail the alignment preview with a visible warning; they do not discard the generated audio.
- The UI explicitly describes these as provisional model-provided timestamps and does not claim automatic mouth/viseme animation.


## Kokoro voice audition workflow (2026-12-02)
- Run #94 for commit 5aea5f6e2a3e247219e7f085bc0c9473ce513ec9 succeeded: combined build passed, APK and test reports uploaded; XML report totals are 1,209 tests across 295 suites, zero failures/errors/skipped.
- Add a dedicated short voice-audition action for the selected English voice. It synthesizes a fixed, neutral sample sentence and saves it separately under narration/auditions; it does not set or replace the project's generated narration artifact.
- Changing voice clears the previous audition file and stops playback. This lets the user compare voices before generating the full script and avoids accidentally importing the audition sample as narration.


## Kokoro voice audition verification and model comparison update (2026-12-02)
- Run #95 for commit 861b24b960ea2073cec5114b5704d2b3013a3d35 completed successfully. Combined build and APK upload succeeded; report totals are 1,209 tests across 295 suites, zero failures/errors/skipped.
- Voice audition now uses a fixed short English sample, saves under narration/auditions, and never registers the audition WAV as the project narration artifact.
- A newer lightweight candidate was verified directly from its Hugging Face model repository: KittenTTS 2 Nano English ONNX is 17.36 MB int8 or 8.83 MB int4. Its English voice pack is 5.22 MB; English CMU lexicon is 3.42 MB; BART G2P model is about 3.01 MB, plus small config/vocab assets. Practical complete English package is roughly 29 MB int8 or 20.5 MB int4.
- KittenTTS 2 Nano is CPU/ONNX-first and has a Python package implementation; it does not have the same direct MediaPipe Android TextToSpeech integration. The English G2P fallback currently loads a small BART model through PyTorch/Transformers, so a native Android port needs additional frontend/runtime work.
- Its published metrics compare int8/int4 quantization to its own FP32 model, not subjective naturalness against Kokoro. Keep Kokoro as the primary Android implementation because its official MediaPipe Android integration is already in place and natural voice quality is the priority. Keep KittenTTS 2 Nano as the small-footprint challenger if Kokoro proves too heavy or slow on CMF Phone 1; don't switch based on file size alone.


## Verified continuation — 2026-12-02 (Run #96)

- Current `main` HEAD: `42f8e8320f782b8c05aecf02278d52cc0dca22ec` — “Guard Kokoro voice audition state and record smaller TTS candidate”.
- Run #96: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46841594847) completed successfully. Build, test, debug APK upload and test-report upload steps all succeeded.
- Complete XML report: **1,209 tests / 295 suites / 0 failures / 0 errors / 0 skipped**.
- Debug APK and test-report artifacts were both uploaded. Do not inspect or report APK size.
- Kokoro voice selection now invalidates audition and generated narration previews when the selected voice changes; engine reload invalidates prior audio and stops playback. Loading is guarded against concurrent synthesis/audition, and voice/model controls are disabled during incompatible operations.
- These changes are CI-verified only. Actual Kokoro sound quality, initialization, memory, thermal behavior and offline synthesis still require installation/testing on the CMF Phone 1.
- KittenTTS 2 Nano is documented as a smaller challenger (~20.5–29 MB complete English asset set); it is not selected over Kokoro without comparative listening and Android integration evidence.
- FlipaClip gesture calibration and live UI verification remain paused until the user's screen recording arrives. Do not guess gesture coordinates or implement the threshold hold-drag without that evidence.


## Verified continuation — 2026-12-02 (Run #98)

- Current `main` HEAD: `3aa63ce188dfa703792a6aba3911ff6befa980a1` — “Clarify Sflip as an animation-only studio”.
- Run #98: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46844334614) completed successfully. Checkout, JDK/SDK/Gradle setup, tests/build, debug APK upload and test-report upload all succeeded.
- Full downloaded XML test report inspected: **1,209 tests / 295 suites / 0 failures / 0 errors / 0 skipped**.
- Both `Sflip-debug-apk` and `Sflip-test-reports` artifacts were uploaded. Do not inspect or report APK size.
- README and product roadmap now consistently define Sflip as an animation-only 2D studio: frame-by-frame drawing, rigged/mesh animation, expressive character acting, scene backgrounds/props/effects, and optional FlipaClip. Motion-graphics templates and generic animated graphic compositions are explicitly out of scope.
- This documentation change does not alter the narration implementation. Kokoro-82M remains integrated for offline English TTS, voice audition, WAV preview and editable timeline import; provisional word/frame timing still needs accuracy validation. Custom voice cloning and automatic lip-sync/viseme generation are not implemented. CMF Phone 1 runtime, memory, thermal and sound-quality validation remain pending.


## Sentence-level offline narration clips — verified CI #104 (2026-12-02)

- Current source commit: `b467016f9b84999327dff51b092efdb25ed3e864` — “Preserve legacy narration clip label”.
- Run #104: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46850650743) completed successfully. All checkout, toolchain, test/build, APK upload, test-report upload and cleanup steps succeeded.
- Full downloaded XML report: **1,214 tests / 296 suites / 0 failures / 0 errors / 0 skipped**. Debug APK and test-report artifacts were both uploaded. Do not inspect or report APK size.
- Narration workspace now includes sentence/phrase segmentation. Long sentences split at whitespace boundaries; generated sentence clips are stored as independent PCM16 WAV files, each can be previewed and regenerated separately.
- Full Studio import accepts multiple narration segments, copies each to a project-owned audio asset and creates a separate editable narration clip. Each clip receives its full source duration rounded up to the next animation frame and is placed contiguously; the integer frame grid can add less than one frame per segment. A legacy single-file importer helper preserves the original “Narration” clip label.
- Regression tests cover sentence segmentation, long-sentence splitting, independent adjacent audio clips and fractional-duration clips. All passed in run #104.
- CI evidence only. No emulator session has been run yet because the user has reached their upload limit and will attach the APK later. CMF Phone 1 listening quality, runtime stability, model initialization, memory, thermal behavior, actual offline generation and timeline playback remain pending. Model-provided word timings are still provisional; automatic lip-sync/viseme generation and custom voice cloning remain unimplemented.
- Run #101 first exposed a nullable-list assignment in MainActivity; run #102 exposed a missing Material3 divider import; run #103 exposed the legacy single-clip label regression. All were fixed before the passing #104 checkpoint. The failed-run reports are partial and are not counted as successful verification.
- Next narration work: improve chunk editing and persistence, ensure the existing full-script preview and sentence-chunk generation cannot run concurrently, add cleanup for superseded generated chunk files, and evaluate offline forced alignment before claiming word-accurate timing. Keep actual device validation pending until the APK is installed on the CMF Phone 1.


## Android emulator smoke verification — CI #114 (2026-12-02)

- Current verified source commit: `9bcbcb25b2628b38f1d07d154a83c510748c3002` — “Correct emulator tab bounds matcher”.
- Run #114: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46859877033) completed successfully. Every workflow step passed, including the combined build, test-report upload, Android 35 emulator image setup, APK installation/launch, UI smoke check and artifact uploads.
- Full downloaded XML report independently parsed: **1,215 tests / 296 suites / 0 failures / 0 errors / 0 skipped**.
- The emulator test installs the debug APK on an Android 35 Google APIs x86_64 AVD, starts `com.sarim.frameoverlay/.MainActivity`, confirms the process remains alive and no AndroidRuntime fatal exception is logged, captures the Studio home screen, discovers the Narration tab from the live accessibility hierarchy, taps its clickable parent, then verifies the Narration screen title (“Offline English Narration”) and “Download Kokoro model” action are present. It captures a second screenshot of the Narration screen.
- The uploaded emulator evidence was inspected: the Narration tab is selected and the model-download action is visible. This is an emulator launch/navigation smoke test, not a complete functional test of model download, inference, voice quality, playback or timeline import.
- The home-screen preview captured by the emulator still displays simple stroke/dot geometric sample artwork. Do not treat that screenshot as proof of the required detailed anime-quality character/artwork generation; inspect and improve the actual animation drawing pipeline separately. Do not present geometric placeholder artwork as final art.
- Emulator test harness history: #108 first failed because the AVD path and adb path were not configured; #109 fixed those paths but did not yet reach a successful launch. #110 passed app installation/launch and crash check. #111/#112 added Narration navigation but failed before the second screen capture. #113 diagnostics isolated an over-escaped Python bounds regex. #114 corrected it and passed the full launch + Narration UI check. The failures were CI harness defects, not evidence of an Sflip runtime crash.
- Debug APK and test-report artifacts were uploaded in run #114. Do not inspect or report APK size.
- **Still pending on the CMF Phone 1:** installation and first-run permissions; Kokoro model download/checksum; GPU initialization and CPU fallback; actual English voice audition and quality; chunk synthesis/regeneration; WAV playback and multiple clip timeline import; RAM, thermal and offline operation. Emulator success does not substitute for this phone validation.
- Next work: preserve this smoke evidence in CI and continue independent source-level improvements. When the user can install the APK, run the phone acceptance checklist above. Keep FlipaClip gesture-dependent validation paused until the promised screen recording is available.


## Narration operation lifecycle guards — CI #116 (2026-12-02)

- Source commit: `282af7093e3f9faad6ccf8e5b2db8338fe9f457a` — “Guard narration operations against navigation and model switches”.
- Run #116: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46862168726) completed successfully. Build, test, APK upload, test-report upload, Android emulator setup, APK install/launch, Narration navigation, smoke evidence upload and cleanup all succeeded.
- Full downloaded XML report independently parsed: **1,221 tests / 297 suites / 0 failures / 0 errors / 0 skipped**.
- Emulator evidence independently inspected: the app launched and the Narration screen screenshot shows the GPU model choice, CPU fallback, “Model not installed” state, “Download Kokoro model” button, and the beginning of narrator selection. The navigation debug log confirms the live accessibility bounds were used and both required UI strings were found.
- New interaction policy centralizes when the model can be switched and when the user can leave Narration. Both GPU and CPU choices now share the same busy gate; model changes are blocked during download, engine initialization, audition, synthesis, chunk generation and import.
- Narration reports long-operation busy state to MainActivity. Navigation to other Sflip tabs / Animation Studio and timeline import are disabled while narration work or Studio import is active.
- Engine close on model change and deferred disposal now serialize through the same mutex as inference, preventing teardown from racing an active synthesis operation.
- Six unit tests cover idle availability and blocked model switching/navigation conditions.
- This is emulator UI smoke coverage, not an end-to-end Kokoro test. Model download, LiteRT initialization, actual inference/voice quality, playback, and timeline import remain to be verified on the CMF Phone 1.
- Sentence/phrase chunk generation, individual chunk playback/regeneration and adjacent editable timeline clips already exist in source. This earlier roadmap sentence was stale; do not duplicate the feature.



## Verified continuation and animation-generation audit — CI #117 (2026-12-02)

- Documentation base commit: `e4f92675cd887fbcbecedfa6e9de3b29338be8a3`; CI #117: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46863153172) completed successfully.
- Every workflow step succeeded: checkout, toolchain setup, tests/build, APK upload, test-report upload, emulator image installation, APK install/launch, Narration UI smoke, evidence upload and cleanup.
- Complete downloaded XML report independently parsed: **1,221 tests / 297 suites / 0 failures / 0 errors / 0 skipped**. Debug APK archive contains `app-debug.apk`; test-report and emulator-smoke artifacts were downloaded and inspected.
- Android 35 emulator launched Sflip and navigated to Narration using the discovered clickable tab. The screenshot shows the Offline English Narration screen, Kokoro GPU/CPU choices, model-not-installed state and Download Kokoro model action. This remains a launch/navigation smoke test, not a model download, inference, audio-quality or CMF Phone 1 test.
- Correct the earlier roadmap assumption: sentence/phrase chunking is already implemented. Existing code splits scripts into chunks, synthesizes sequentially, supports individual chunk playback/regeneration, and imports separate adjacent editable audio clips. Do not duplicate this work.

### AI-assisted drawing pipeline audit (source review at `e4f9267`)

- No genuine neural/image-generation or AI-assisted frame-by-frame drawing engine is currently wired into Sflip's generation path.
- The current “Generate w/ AI” action calls `AiScriptClient.generateWithModel`, which sends a text prompt to a remote text/chat model and expects JSON containing normalized vector strokes and fill points. It does not request or receive generated image frames, diffusion outputs, pose-conditioned drawings or neural animation.
- The JSON is parsed by `FrameLoader.parseJson` and becomes editable vector strokes/fills. Prompt instructions ask for organic anime detail and consistency, but these are model instructions, not a perceptual quality guarantee.
- “Generate Offline” uses `ScriptSceneGenerator`, a deterministic hand-authored parametric vector generator with preset character features and formula-driven movement. It is useful as a procedural preview/fallback, not detailed anime-quality AI drawing.
- `ImageToStrokesConverter` is a single-image Sobel edge/contour tracer (downscaled image, simplified edge chains, capped at 45 strokes); it is not image synthesis and does not create temporally consistent new drawings.
- `AnimationProjectQualityGate` currently validates project structure, numeric coordinates, stroke/fill counts, point counts, durations and layer-index bounds. It does not measure visual quality, character identity consistency, anatomy, pose readability or temporal coherence. `AnimePromptQualityTest` tests prompt content, not rendered-art quality.
- Generated projects can be imported into Full Studio through `KinetiFrameProjectImporter`, but this import bridge does not itself create neural artwork. The current AI generation route is therefore text-to-vector-specification, not AI frame drawing.
- Required next engineering phase: design a real AI-assisted frame-by-frame drawing pipeline that produces new raster/painted frames or detailed vector paths, preserves character/style references across frames, supports shot-level keyframes and controlled in-betweening, and imports those results into the native editor without silently falling back to polygons. Keep procedural generation clearly labeled as preview/fallback. Add objective image-based gates (identity/style similarity, frame difference/temporal stability, subject completeness and artifact checks) and explicit provenance/licensing metadata for downloaded models/assets. Evaluate free/open and phone-feasible inference/download approaches before selecting a runtime; do not add an unverified heavy on-device model to the 6 GB phone.
- This audit is source-level evidence only. It does not certify finished anime artwork or on-device generation performance.



## Verified continuation — CI #118 (2026-12-02)

- Documentation commit: `7a1d7588a6aa4f819f4b0bb29351030544ba3f99`; run #118: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46865598960) completed successfully.
- Every workflow step passed, including combined build/tests, debug APK and test-report uploads, Android 35 emulator setup, APK install/launch, Narration UI navigation, smoke evidence upload and cleanup.
- Complete downloaded XML report independently parsed across all Gradle test tasks: **1,221 tests / 297 suites / 0 failures / 0 errors / 0 skipped**.
- APK archive contains `app-debug.apk`. Emulator screenshot confirms the Narration screen and Download Kokoro model action; navigation log confirms the tab was discovered and tapped. Logcat contains no AndroidRuntime fatal exception. This is emulator smoke coverage, not Kokoro inference or CMF Phone 1 acceptance.
- The home screenshot visibly shows simple polygon/stroke preview art under the misleading title “Universal Anime”. The next source increment renames this to “Procedural Preview”, changes the button labels to “Generate Procedural Preview” and “AI Vector Draft”, and displays an explicit notice that the current AI output is vector strokes/fills rather than new raster character drawings. This is a transparency fix, not the missing AI-art implementation.

### Native editor capabilities confirmed

- The pinned KinetiFrame engine already contains raster drawing, drawn-figure artwork, arbitrary skeleton templates, actor artwork storage, mesh skinning, actor rendering and actor-sketch binding workflows.
- Sflip's current `KinetiFrameProjectImporter` renders Sflip stroke/fill data into per-frame raster layers and writes `ProjectDocument` / `frameLayers`; it does not create a reusable rigged actor document from generated character artwork.
- Keep both native frame-by-frame drawing and reusable skeletal/mesh actor workflows. Do not replace either with motion-graphics templates or polygon-only placeholders.

### Remote image-generation feasibility research

- Hugging Face's official [ZeroGPU documentation](https://huggingface.co/docs/hub/main/spaces-zerogpu) currently lists **300 seconds/day** for free accounts, with shared GPU queueing. Its [Spaces API documentation](https://huggingface.co/docs/hub/spaces-api-endpoints) describes a queue-based Gradio REST API. This is a possible optional cloud route, not a guaranteed production service.
- Current [Inference Providers pricing](https://huggingface.co/docs/inference-providers/main/pricing) lists no included monthly credits for free users; do not treat that API as free.
- Candidate: `phrographica/Qwen-Image-Edit-2511-Lora-Sheet` is a running public ZeroGPU Space that creates 11 character views / 360° turnarounds from one reference image. Its README reports an approximately 53.8 GB model stack requiring `xlarge`, with an estimated 134 seconds of free-account quota for all 11 views. It may help produce character reference sheets for rigging, but it is not a frame-by-frame animation engine. The Space and every upstream model/LoRA license must be checked before integration.
- Candidate: `YupengZhou/StoryDiffusion` can generate multiple story images with reference-based identity consistency, but its Space metadata declares CC-BY-NC-4.0. Treat it as non-commercial research only, not a default production dependency.
- Neither Space has been invoked and no user quota was consumed. These are research candidates only. Prefer a configurable provider adapter with visible quota, attribution, license and failure/fallback reporting over hard-coding a third-party Space as a required dependency.



## CI #119 and renewed FlipaClip / artwork audit — 2026-12-02

- Source commit: `c8f6fa1bc093153c9d73dbb14b85ffe3cf6d4762`; CI #119: [GitHub Actions](https://github.com/Sarim4151/Sflip/actions/runs/46866577294) completed successfully.
- Every workflow step passed: checkout, JDK/SDK/Gradle setup, combined tests/build, APK and test-report upload, Android emulator image setup, APK installation/launch, UI smoke evidence upload and cleanup.
- The complete downloaded XML report was parsed across all Gradle test tasks: **1,221 tests / 297 suites / 0 failures / 0 errors / 0 skipped**.
- The APK artifact archive contains `app-debug.apk`. Emulator evidence was downloaded and inspected. Sflip launched, remained alive, and navigated to the Narration screen; the navigation log confirms the screen title and model-download action were found. The captured home screen explicitly labels the generated scene as a procedural preview and warns that it must be replaced with finished artwork before export. The visible sample remains geometric placeholder art; it is not a quality pass. The narration screenshot shows the Kokoro model-not-installed/download-required state. No CMF Phone 1 or FlipaClip drawing session was performed.
- The latest main HEAD remains `c8f6fa1bc093153c9d73dbb14b85ffe3cf6d4762` at this checkpoint.

### FlipaClip automation: verified source capability versus remaining gap

- The current `AutoDrawAccessibilityService` uses fresh FlipaClip accessibility snapshots, package checks, semantic control matching, selected-layer/tool checks, mode checks, guarded layer creation, color-picker transitions, brush numeric properties where exposed, and Add Frame postconditions. It supports pause/resume/cancel at queue boundaries.
- Brush/Bucket option handling must retain the established double-tap behavior: open the parent tool options, select the requested option, tap the same parent tool again to close, then verify closure. Do not conflate this panel with More Tools.
- Stroke execution currently turns each supplied normalized point list into a sequence of straight path segments and dispatches it as one Android accessibility gesture. Bucket fills are separate tap actions. The executor does not synthesize detailed character artwork from a text description.
- The current screenshot capture, icon-template recognizer and ML Kit OCR are diagnostic/read-only. OCR and visual matches are not action authorization. The executor does **not** yet compare the completed canvas/cel against an expected rendered frame, prove that every stroke/fill visibly landed, or perform visual repair/retry after drawing.
- The current model still represents drawing primarily as normalized polylines and fill points with legacy background/foreground roles plus optional numbered FlipaClip layer routing. It is not a full cel-image/raster import pipeline or a complete human-like frame-by-frame drawing model.
- Consequently, unit tests for UI matchers and gesture dispatch are not evidence of human-quality animation. Do not describe FlipaClip automation as perfect or visually verified until real output is inspected frame-by-frame on the user's installed FlipaClip build.
- The user has previously said a screen recording would be supplied for gesture calibration. Continue source-level work that does not depend on it, but do not guess the Bucket threshold hold-drag path, touch-down/move/release timing, custom icon hit areas, or other uncalibrated gestures. A live screen recording remains necessary before enabling those gesture-dependent paths.

### Animation quality direction — no heavy phone model

1. Preserve FlipaClip as an optional companion and KinetiFrame as the native Android editor; do not bundle multiple full editor engines or introduce a large on-device image model just to claim more features.
2. Keep procedural geometry as an explicitly labelled preview/fallback only. It must never satisfy the finished-art gate.
3. Build a reference-led character bible and shot plan: canonical approved character views, proportions, costume/accessory details, palette, line treatment, scene references, action beats and per-shot pose/acting intent.
4. Generate or author each required frame deliberately. Reuse identity/style references and pose continuity constraints; use key poses plus reviewed in-betweens only when interpolation preserves the drawing. Never silently duplicate a cel and call it a newly drawn frame.
5. Add a high-fidelity frame representation and a tested bridge into both native frame-by-frame cels and reusable actor artwork/rig documents. The current raster-layer importer alone does not create a reusable rigged actor.
6. Add frame/cel visual evidence: capture before/after state, verify the expected cel and layer, compare the rendered result to the approved target, flag missing/blank/corrupt/duplicate frames, and require review for uncertain results. Visual scores must be measured against actual rendered pixels; prompts and structural JSON checks are not visual QC.
7. Improve FlipaClip stroke quality and executor reliability together: natural curve sampling, pressure/width-aware strokes where supported, bounded gesture timing, calibrated canvas mapping, tool/stabilizer/fill/color setup, verified frame/layer/cel transitions, pause/resume checkpoints and recovery. Preserve human-drawn/painted texture; do not replace artwork with geometric primitives.
8. Use lightweight native image processing and cached reference assets on the phone. Optional cloud drawing providers may create key drawings/model sheets only with explicit opt-in, clear quota/cost and failure status, license/provenance, and an exportable result. Do not consume free GPU quotas or require paid providers as a default path.
9. Every animation acceptance sample must be reviewed as a sequence, not only as isolated images: identity consistency, anatomy, silhouette, line/colour stability, motion arcs, timing, arcs/spacing, holds, secondary action and absence of flicker/warping.

### Repository candidate review (not integrated)

- KinetiFrame remains the best compatible native Android editor foundation for this repo: frame-by-frame drawing and rig/mesh actors coexist in one Kotlin/Android project under Apache-2.0. Keep the pinned submodule and improve its bridge rather than adding another complete editor.
- OpenBone (MIT) has capable 2D mesh deformation, IK, constraints and runtimes, but its desktop/web editor and extra runtime/project format make it a poor immediate replacement for the Android-native KinetiFrame editor. Revisit only for a measured rig feature gap and a small compatible runtime slice.
- Rigby2D (MIT OR Apache-2.0) is an interesting skeletal/mesh editor with multiple runtimes, but it duplicates rig authoring/runtime responsibilities and is not a drop-in FlipaClip automation or frame-drawing solution.
- Google ARTEMIS is an Android UI automation research project, not a small on-device drawing model or an installable FlipaClip control SDK. Its automation stack is not being added to the 6 GB phone app. Continue with lightweight Android Accessibility APIs, semantic snapshots, screenshot diagnostics and calibrated gestures.
- Do not add a repository/plugin solely because it is popular. Require license review, Android compatibility, maintenance status, memory/thermal cost, project-format interoperability and a concrete feature gap first.

### Next implementation sequence

1. Frame/cel execution contract is verified by CI #122 retry: exact selected frame/layer checks, stable per-action drawing IDs, action outcomes and explicit NOT_IMPLEMENTED visual-verification state. The retry completed 1,227 tests / 298 suites with zero failures/errors/skips. Screenshot comparison remains a later step.
2. Add a deterministic stroke geometry/timing improvement with unit tests, preserving endpoints and closed contours; do not claim this alone creates finished artwork.
3. Build a separate reference-driven artwork input path that can accept detailed approved frame images and preserve them per cel, without loading a diffusion model on the phone. Verify supported FlipaClip import behavior before wiring automatic image insertion.
4. Add per-cel screenshot capture/visual comparison and a review/retry workflow. OCR/icon detections remain advisory, never taps.
5. Connect the hybrid workflow planner to the live executor for frame creation and cel duplication/exposure only after live UI semantics are established. Keep duplicate/exposure separate from drawing.
6. When the user supplies the FlipaClip screen recording, calibrate the actual installed build's controls and continuous gestures. Until then, keep gesture-dependent threshold automation disabled.
7. Maintain CI after each cohesive commit and separately track emulator smoke, FlipaClip live-session evidence and CMF Phone 1 acceptance. Never merge those evidence categories.



## Frame/cel execution contract implementation — verified by CI #122 retry (2026-12-02)

- CI #120 verified docs commit `fdfa11235dc0473e77ebbb6662b9622b4e85e132`: **1,221 tests / 297 suites / 0 failures / 0 errors / 0 skipped**, emulator launch and Narration smoke succeeded, APK and smoke evidence inspected.
- Added deterministic per-action contracts for every FlipaClip stroke and bucket fill: zero-based project frame index, expected one-based FlipaClip frame number, numbered layer index, stable drawing ID and action type. Background/foreground IDs remain distinct even when both use Layer 1.
- Before dispatching each stroke/fill, the executor first rechecks the Studio session and then requires a fresh FlipaClip snapshot proving the exact selected frame and exactly one selected numbered layer. Ambiguous, stale, missing or mismatched evidence blocks the action and stops the queue.
- The initial selected FlipaClip frame must match `startFromFrame + 1`; the legacy single-layer path explicitly selects Layer 1. Background/foreground fill-only frames explicitly select the correct layer too.
- Each action records a distinct outcome (pending, gesture completed, blocked, dispatch rejected, cancelled or skipped) and a separate post-draw visual-verification state. A completed Android gesture is explicitly marked **NOT_IMPLEMENTED** for visual verification; it is not represented as verified artwork. The floating overlay reports gesture counts and outstanding visual review instead of saying only “Done”.
- Screenshot-based before/after cel comparison, automated repair and true visual verification remain unimplemented. This increment does not enable uncalibrated hold/drag gestures and does not claim anime-quality drawing.
- Added contract/target-verifier tests and duplicate-selected-frame rejection. CI #121 must validate all tests, APK build, emulator launch, Narration navigation and cleanup before another source commit.



### CI #121 result and corrective follow-up

- Run [CI #121](https://github.com/Sarim4151/Sflip/actions/runs/46869835136) for commit `a2b7ac6da52c4e13161a1f8dd0ce086b7b0cd1ab` failed at `:app:compileDebugUnitTestKotlin`: `FlipaClipTimelineStateMatcherTest.kt` declared `selectedFrameIndexRejectsDuplicateSelectedFrameNodes()` twice. This is a test-source compile error; no application-source compile error was reported.
- The uploaded XML contains 1,080 tests across 274 suites with zero reported failures/errors/skips, but the run stopped before the complete app test/build sequence. APK upload and emulator launch were skipped; do not count this as a passing CI run.
- Corrective source follow-up removes the duplicate import/test, tests that duplicate accessibility nodes agreeing on one frame are accepted while conflicting selected frame numbers are rejected, restores `.distinct()` in selected-frame extraction, and moves fill-only SwitchLayer steps before bucket tool selection.
- CI #122 first attempt failed transiently when two Robolectric tests could not fetch the Maven artifact `org.robolectric:android-all-instrumented:7.0.0_r1-robolectric-r1-i7`. Rerunning only the failed job succeeded; the final retry has 1,227 tests / 298 suites / zero failures/errors/skips, a verified APK artifact, and successful emulator install/launch plus Narration navigation. The smoke logcat is empty of fatal exceptions.
- This emulator smoke validates app launch and Narration navigation only; it does not exercise FlipaClip drawing on a physical device. The frame/layer execution contract is source- and unit-tested, not live-device certified.
- Deterministic cubic stroke geometry and path-length-aware timing are verified by CI #124. Next: reference-driven artwork input, then screenshot-based post-draw visual verification.



### CI #122 final retry evidence

- Run: [CI #122](https://github.com/Sarim4151/Sflip/actions/runs/46870404293), retry job `143423939046`, commit `3f916587611dee9c03646f74f06291202c7ede20`.
- All 23 job steps completed successfully, including Gradle test/build, APK and report upload, Android emulator image installation, APK install/launch, smoke evidence upload and cleanup.
- Complete XML report: **1,227 tests / 298 suites / 0 failures / 0 errors / 0 skipped**.
- APK archive verified to contain `app-debug.apk`.
- Smoke evidence inspected: `sflip-narration.png` shows the Offline English Narration screen, Kokoro-82M model card, GPU/CPU selection and Download Kokoro model action; navigation log confirms the Narration title and download action. `sflip-logcat.txt` is empty.
- The initial attempt's two Robolectric Maven fetch failures were environmental and disappeared on retry; no code change was made between attempts.



## Deterministic stroke curves and timing — verified by CI #124 (2026-12-02)

- CI #123 verified the handoff commit `3a917d8581016e86b93bdcdba02008911c4e1cdb`: 1,227 tests / 298 suites / 0 failures / 0 errors / 0 skipped; APK archive, emulator install/launch, Narration navigation, smoke evidence and cleanup all passed.
- Replaced straight polyline gesture paths with uniform Catmull-Rom-to-cubic-Bezier segments. Original stroke endpoints remain exact; consecutive duplicate points are removed; closed contours are detected using the existing 0.02 normalized tolerance, loop back to the start, and retain the small 25% first-segment seal overlap used for bucket boundaries.
- Cubic control points are clamped to the normalized canvas to prevent off-canvas gestures. Two-point strokes remain straight; degenerate repeated-point strokes are explicitly skipped.
- Stroke duration now uses sampled cubic path length in screen pixels together with the requested duration and configured speed scale, bounded to 220–1,600 ms. This aims for more consistent drawing speed across short and long strokes; it does not prove natural acting or anime-quality artwork.
- Added pure unit tests for endpoint preservation, segment continuity, closed contour/seal behavior, two-point and degenerate strokes, canvas clamping, and path-length/speed timing.
- CI #124 must pass the complete test suite, APK build and emulator smoke before further source changes. FlipaClip automation remains untested on a physical device; screenshot-based artwork verification is still NOT_IMPLEMENTED.



### CI #124 final verification

- Run [CI #124](https://github.com/Sarim4151/Sflip/actions/runs/46872469591), job `143429956354`, commit `389429e4614c7833a4197e61c4d4fbc4bb6cf93b`.
- All 23 workflow steps passed, including Gradle tests/build, APK/report uploads, Android emulator image setup, APK install/launch, Narration navigation, smoke evidence upload and cleanup.
- Complete XML report: **1,232 tests / 299 suites / 0 failures / 0 errors / 0 skipped**.
- APK archive verified to contain `app-debug.apk`.
- Emulator screenshot inspected: Offline English Narration screen with Kokoro-82M, GPU/CPU selection and Download Kokoro model action. Navigation log confirms the Narration title and download action; logcat empty.
- This does not certify live FlipaClip gestures on the user's CMF Phone 1. The cubic geometry and timing helpers are unit-tested and app-build verified, but actual brush feel, timing and line quality still require physical-device acceptance.



## Next source task after CI #124

- Research and implement a reference-driven artwork/stroke input path that can use imported or downloaded image references and retain source/provenance metadata. Keep Sobel tracing and procedural strokes explicitly labeled as preview/fallback; they are not final anime-quality character art.
- Then implement screenshot-based post-draw verification: capture the edited cel, compare against the expected reference/target, classify missing/extra strokes or fill leaks, and only then consider bounded repair actions. Until this exists, `postDrawVisualVerificationState` must remain `NOT_IMPLEMENTED` after a completed gesture.
- Keep gesture-dependent FlipaClip automation paused for hold/drag calibration until the user provides a screen recording. No coordinate guessing or claims of physical-device certification.



## FlipaClip per-stroke canvas verification — awaiting next CI

- Added before/after screenshot comparison around each brush gesture. The check samples only the active canvas region and records VERIFIED only when a measurable pixel change is observed.
- This is a narrow visible-write check, not a semantic drawing/quality verifier. Inconclusive screenshot comparisons are UNAVAILABLE, never silently marked as successful.
- Added pure unit tests for canvas-region filtering, antialiasing noise and invalid image dimensions.
- Next: physical CMF Phone 1 acceptance for screenshot availability/mapping, then semantic artwork QA and repair. Do not claim FlipaClip is "perfect" or anime-quality merely because gestures and canvas pixel changes are verified.


## Brush-painted coloring and Narration contrast — awaiting CI #128 (2026-12-02)

- CI #127 passed for `46b0bf7b5b69bf18705d47f0ce08888ab9b6773c`: 1,236 tests / 300 XML suites / 0 failures / 0 errors / 0 skipped; APK archive verified; emulator launch and Narration navigation/download-action smoke passed; logcat empty; all workflow steps and cleanup succeeded.
- Screenshot review confirms the home Liquid Glass shell is readable, but the Narration heading and introductory paragraph remain black on the dark backdrop. CI #128 adds explicit Scaffold and Narration-screen content colors; its screenshot must verify the correction.
- FlipaClip drawing now defaults to brush-painted coloring, with automatic semantic swatch selection enabled and Bucket Fill off by default.
- Added a closed-contour brush colorizer. Each fill seed must lie inside a matching closed contour on the same semantic layer; it generates clipped interior brush passes and then redraws the original linework above them. Concave contours are handled by paired scanline intervals.
- Optional Bucket Fill remains only as an explicitly enabled fallback for unmatched fills. The colorizer does not guess when no closed contour contains a fill seed.
- Current color roles remain broad (outline, sky/background, ground/props, character, accent), and color selection still depends on FlipaClip exposing uniquely labeled, selected accessibility swatches. Rich per-material palettes (skin, hair, fabric, foliage, metal, shadows, highlights) and arbitrary custom color entry are not yet implemented or live-device validated. Do not claim arbitrary hex colors are selectable.
- CI #128 must pass before any further source commit. Actual brush color rendering and swatch selection still require FlipaClip phone testing.

---

## Current continuation checkpoint — CI #130 verified (2026-12-02)

This section supersedes the earlier “awaiting CI #128” status above. Historical entries remain for audit; use this checkpoint for current work.

- Repository: `Sarim4151/Sflip`, branch `main`.
- Verified HEAD: `763a5befa87518790b4032d3fa826ed873085539` — “Run brush colorizer geometry tests with Robolectric”.
- CI #130: [GitHub Actions run 46882158022](https://github.com/Sarim4151/Sflip/actions/runs/46882158022), completed successfully. All 15 build steps passed: Gradle tests/build, debug APK and test-report uploads, Android emulator image setup, APK install/launch, smoke evidence upload and cleanup.
- Full XML test report: **1,241 tests / 301 suites / 0 failures / 0 errors / 0 skipped**.
- Artifacts verified: `Sflip-debug-apk`, `Sflip-test-reports`, and `Sflip-emulator-smoke`.
- Emulator smoke screenshots were inspected. The Narration heading and explanatory paragraph now render white and readable against the dark background; this fixes the earlier black-on-dark contrast issue. The home screen still shows rough geometric preview art and correctly warns: “Procedural preview only — replace with finished artwork before final export.” This remains a preview, not accepted final artwork.
- CI #128 failed two `FlipaClipBrushStrokeColorizerTest` assertions (closed-contour brush passes and concave contour intervals). CI #129 still failed two colorizer assertions after the first contour fix. CI #130 passes after the test class was run with Robolectric; all four current colorizer tests pass as part of the 1,241-test suite. Keep the Robolectric runner and regression tests.
- Current colorizer behavior: closed contour + matching layer + fill seed containment are required; it emits clipped scanline brush strokes and then redraws original contour linework. Bucket Fill is disabled by default and only an opt-in fallback for unmatched fills. This is a deterministic brush-painting approximation, not textured hand-painted shading or proof of good color quality.
- Current color vocabulary remains only `OUTLINE`, `SKY_BG`, `GROUND_PROP`, `CHARACTER`, `ACCENT`. FlipaClip picker matching currently relies on labeled preset swatches; no arbitrary hex entry or detailed skin/hair/fabric/foliage/metal/glass/water/light/shadow/highlight palette is implemented. Do not claim richer palette support or live color-picker verification.
- User's FlipaClip screen recording has now been supplied and inspected (2m55s, 720x1600, ~79fps). It showed brush library presets, color wheel/presets/modes, eraser, lasso/transform, More Tools (Smudge/Blur), Studio/Classic mode switching, Classic frame strip/layers/timeline expansion/multi-frame selection/context actions, and Bucket threshold/color controls. The recording is useful UI evidence, but it does not establish calibrated screen coordinates or reliable hold/drag timing. Do not blindly enable uncalibrated gesture paths; use fresh UI discovery and state verification, and fail closed on ambiguity.
- FlipaClip's current before/after screenshot verifier only detects measurable pixel change inside the canvas. It does not prove that the intended stroke landed in the intended location, that coloring stayed inside the semantic object, or that the artwork meets anime-quality standards. Keep verification labels narrowly scoped.
- Physical CMF Phone 1 testing and actual FlipaClip brush/color/layer/frame execution are still not certified by CI. Emulator smoke validates app launch and Narration navigation only.
- Next work: (1) inspect and improve semantic color planning without guessing FlipaClip picker controls; expand from five broad roles into per-material base/shadow/highlight intent only with backward-compatible parsing and a verified way to select actual colors; (2) make brush-painted fills less mechanical and preserve linework, with geometry tests for concave/convex shapes and stroke bounds; (3) implement semantic artwork quality checks beyond simple canvas pixel change; (4) improve reference-driven image/cel input and source provenance; (5) keep native KinetiFrame actor/raster bridge and frame-by-frame workflow coherent. Do not treat geometric preview output as final art.
- User's operating constraints remain: Sflip/main only; phone-only CMF Phone 1 (6GB); no Codex, laptop/PC setup or Mobilerun; never touch Studio or AnimeScienceStudio_Next; preserve user commits; after each source commit wait for all CI steps and inspect full XML, artifacts and smoke evidence before another source commit; do not inspect or report APK size.


---

## 2 December 2026 — procedural preview retired; project references consolidated

- User asked to remove the preview if it provides no value and add references plus all prior Sflip discussions to repository documentation.
- Verified the old home screen started with `ScriptSceneGenerator.generateFromScript(DEFAULT_SCRIPT)`, creating a “Procedural Preview” with geometric placeholder art. CI #131 screenshot confirmed the crude polygon-style character/environment was not useful as animation-quality evidence.
- Decision implemented: new projects start as an empty `Untitled Animation`; removed the home-screen procedural-preview action and canvas preview player; removed the redundant procedural generator call before AI generation. Genuine native KinetiFrame drawing, playback, editing and export remain. AI vector output remains a draft and is not represented as finished anime artwork.
- Added `docs/PROJECT_REQUIREMENTS.md` and `docs/REFERENCES.md`; README links both. The references index covers FlipaClip official help/tutorials and user recording observations, KinetiFrame and evaluated editors, Lottie/GSAP, Kokoro/MediaPipe, Android automation and asset licensing/provenance.
- CI #131 for parent `88f78676e42cb370750abff8ca93bea3ebb0ec70` passed all steps. Full XML: 301 suites, 1,241 tests, zero failures/errors/skips. Emulator installed/launched app; Narration title/download action detected; screenshots inspected; no fatal logcat exceptions. Emulator-only evidence, not CMF Phone 1 or live FlipaClip certification.
- This source+documentation update needs its own CI. Wait for all steps, inspect full XML, artifacts and emulator evidence before another commit. Do not inspect/report APK size.

---

## 2026-12-02 — dual-editor automation is now a governing requirement

User explicitly clarified that **automatic animation in the native Sflip/KinetiFrame editor is equally important to FlipaClip automation**. Do not make Sflip a FlipaClip-only automation project. Both are first-class production routes, with a shared animation director/production plan and editor-specific adapters.

### Documentation updates
- `docs/HYBRID_INTEGRATION_PLAN.md` now contains the dual-editor automation architecture, native command families, FlipaClip adapter contract, shared visual/recovery evidence contract, ordered implementation sequence and immediate dependency audit.
- `README.md` now explains both first-class routes and accurately distinguishes the existing native import bridge from the not-yet-complete native AI animation controller.
- Documentation commit: `ce3a705db09c2d1233f3fbc2adce3bd29afa7df2` — “Define first-class native and FlipaClip animation automation routes”.
- README follow-up documentation commit: `52c79721f5de3114c6e38aebfbb98377ae955263` — “Document native and FlipaClip automation routes in README”.
- These are documentation-only commits. The available combined-status lookup returned no status checks for the dual-route documentation commit; this is not evidence of a source/build failure or a CI pass.

### Live source audit — native route
- `MainActivity.kt` launches the embedded KinetiFrame `MainActivity` directly.
- `KinetiFrameProjectImporter.kt` creates a native project via the KinetiFrame application container, creates a disk-backed `FrameCacheManager` (24 MiB RAM cache), rasterizes Sflip vector stroke/fill frames into editable raster cels, preserves supported layer separation, saves a `ProjectSaveDocument`, and imports user-selected background music and sound effects as editable timeline audio clips. It caps one import at 10,000 frames and rolls back only the newly created incomplete project on failure.
- This is a meaningful native import bridge, not a complete native animation controller. Sflip currently lacks a verified end-to-end AI command path for native actor/rig creation, actor revisions, performances, pose/artwork keys, actor placements, and mixed rigged + hand-drawn scene assembly.
- Sflip's current `AnimationProject` model remains mainly frame/stroke/fill based. Its fixed human hair/outfit/eye presets are not a species-agnostic rig/character system.
- The native automation route should use direct native project/domain commands and storage/render APIs, not accessibility taps against Sflip's own editor. Keep the current importer compatible while building the command bridge.

### KinetiFrame revision evidence blocker
- `docs/THIRD_PARTY_NOTICES.md` records KinetiFrame pin `397376bbcb2431b4493fd7743c8f4f9cf65103eb`.
- A live GitHub API lookup of `DonnC/kinetiframe` returned “No commit found for SHA” for that exact pin; a commit search for the hash also returned no result.
- The current public upstream branch exposes richer project, actor revision, performance and placement models, but its observed source SHA differs from Sflip's recorded pin. Those current-branch APIs are research evidence only and must not be assumed compatible with the embedded revision.
- Before actor/rig source integration, verify the actual `KinetiFrame` gitlink SHA in Sflip's current tree and establish that CI can fetch/build that exact revision. Do not silently change the submodule pin or code against unpinned upstream `main`.

### FlipaClip route remains separate
- `AutoDrawAccessibilityService.kt` is explicitly FlipaClip-scoped (package `com.vblast.flipaclip`) and uses accessibility snapshots, screenshots, state matchers and calibrated gesture execution.
- Existing FlipaClip frame/layer contracts, cubic stroke timing, brush-painted fill colorizer and canvas pixel-change verifier remain editor-specific. Pixel change is not semantic artwork verification; live CMF Phone 1 drawing/coloring is not certified.
- The shared production plan must map to FlipaClip actions without making FlipaClip a runtime dependency for native Sflip projects.

### Current repository and CI checkpoint
- Latest main documentation commit at this checkpoint: `52c79721f5de3114c6e38aebfbb98377ae955263`.
- Latest source commits after the last documented CI #131 are `34fa86c19fabb12d380ab25422bb07feebcf7341` (procedural preview retirement) and `cdf567a83e60457fe544eea298e56e1d71775e14` (stale preview-state cleanup).
- CI #131 for parent `88f78676e42cb370750abff8ca93bea3ebb0ec70` is documented as passing 1,241 tests / 301 suites with successful emulator launch/Narration smoke. The current GitHub connector's commit-workflow lookup only returns PR-triggered runs; combined-status queries for `cdf567...` and the later documentation commits returned no status checks. Therefore CI for the post-#131 source commits is **NOT CONFIRMED in this checkpoint**. Do not report it as passed or failed; retrieve the relevant push workflow run, full XML, APK/test artifacts and emulator evidence before the next source commit.
- No source changes were made in the dual-route documentation updates.

### Next step — one bounded increment at a time
1. Resolve the exact KinetiFrame gitlink/pin and post-#131 source-commit CI evidence.
2. Define a versioned editor-independent animation production plan and capability report, with stable IDs, frame timing, character/asset identities, original-artwork references, action outcomes and resumable checkpoints.
3. Implement the native KinetiFrame frame/cel command adapter first, preserving the existing importer and proving layer/frame/hold/timing/save/reopen/rollback behavior with tests and visual render evidence.
4. Extend native automation to rigged actors and performances only against verified pinned APIs.
5. Continue FlipaClip automation as its own adapter, mapping the same production plan to verified FlipaClip actions.
6. Connect original artwork generation, Reference Library + Animation Knowledge, semantic continuity QA, scene assembly, background music/SFX timing and long-form recovery to both routes. Do not reintroduce narration or TTS.

All standing Sflip restrictions remain unchanged: only `Sarim4151/Sflip` on `main`; phone-only CMF Phone 1 workflow; no Codex, laptop/PC setup or Mobilerun; never touch Studio or AnimeScienceStudio_Next; animation-only 2D scope; preserve user commits; wait for and inspect CI after each source commit; never claim unverified functionality or inspect/report APK size.

---

## 2026-12-02 — shared animation production contract implemented; CI #141 verified

### CI #141 predecessor verification
- Documentation checkpoint f23128c2e84b3bbdd50daccdc810d41f107e0d03 completed GitHub Actions run #141 (46912814022) with all 23 job steps successful.
- KinetiFrame submodule checkout log explicitly records: Submodule path 'KinetiFrame': checked out '397376bbcb2431b4493fd7748c3f4f9cf65103eb'. The exact pinned dependency is fetchable/buildable in CI. Earlier GitHub REST/raw 404 responses are a browsing limitation; do not change the pin.
- Full test XML: 301 suites, 1,242 tests, 0 failures, 0 errors, 0 skipped. Sflip-test-reports and Sflip-debug-apk artifacts uploaded; APK archive contains app-debug.apk.
- Emulator smoke completed: Android emulator booted, installed/launched Sflip and navigated to Narration. Home screenshot shows no procedural preview card or geometric placeholder art; AI output is explicitly labelled a vector draft and visual review is required. Narration screenshot shows readable high-contrast text, Kokoro model selection and download action. Navigation log confirms title and download action; logcat file is empty; all cleanup steps passed.
- This is CI/emulator evidence only. It does not certify the CMF Phone 1, live FlipaClip drawing, semantic artwork quality or full animation automation.

### Native and FlipaClip source audit findings
- Native Sflip/KinetiFrame import is a direct project API path: KinetiFrameProjectImporter creates a native project, rasterizes Sflip stroke/fill frames into editable raster cels, preserves supported layer separation, imports user-selected background music and sound effects as timeline clips and saves through the native project saver.
- Current importer hardcodes StageDimensions.LandscapeHd; Sflip's legacy AnimationProject has no stage width/height. Native automation must preserve requested portrait/square/landscape stage rather than silently forcing landscape.
- Import currently writes frame images individually; held exposures and deduplicated cel reuse are not represented by the legacy Sflip model.
- AiScriptClient still requests only frame/scene titles, vector strokes/fills, normalized points and five broad color roles. Its prompt specifies 24 fps even though the UI allows 12 or 24 fps. It has no native actor revisions, rig graph, arbitrary joint IDs, performance curves, artwork keys or actor placements.
- CharacterSheet still uses fixed human hair/outfit/eye presets. This is not an acceptable foundation for arbitrary species; the new shared plan uses open subject kinds/species and arbitrary joint IDs.
- AnimationProjectQualityGate is a structural input validator, not semantic visual QA. Rendered-frame and playback review remain separate mandatory gates.
- FlipaClip remains a separate AccessibilityService route; pixel-change verification is not proof of correct drawing.

### Shared contract source increment
- Added AnimationProductionPlan.kt with versioned project/stage metadata, scenes/shots, species-agnostic subjects, FRAME_BY_FRAME/RIGGED/HYBRID methods, arbitrary joint-key transforms, cels with half-open exposure ranges, layers, audio clips, asset provenance/AI disclosure and explicit per-route capability reports.
- Added AnimationProductionPlanValidator for schema/FPS/stage/timeline, stable IDs, scene/shot/action/cel ranges, cross-references, subject-method compatibility, arbitrary joint transforms, reference-only protection, safe relative paths, URLs, checksums and provenance warnings/errors.
- Added focused unit tests for valid mixed drawn/rigged plans, custom joint IDs, held exposures, invalid ranges/references, provenance, reference-only rejection and capability reports.
- This is a shared contract and validator only. It is not yet connected to AI generation, the native KinetiFrame importer or FlipaClip execution. Do not claim either adapter is now fully automated.

### Next step
1. Implement the native KinetiFrame frame/cel adapter consuming the shared plan; first preserve stage dimensions, layer separation, transparent cels, exposure holds, audio and save/reopen/rollback.
2. Implement the FlipaClip plan adapter as a separate executor using its verified state/action contracts.
3. Extend native rig/actor creation and performance authoring against the verified pinned APIs.
4. Connect original artwork generation and Reference Library + Animation Knowledge to both adapters, then add semantic visual QA and cross-route golden projects.

The new source commit must complete CI #142 before any further source commit. Inspect full XML reports, APK/test artifacts, emulator screenshots/navigation/logcat and every cleanup step. Preserve all standing Sflip constraints.

---

## CI #142 correction — shared plan validator test assertion

- CI #142 run 46914400857 for commit 42a750c395cfd68f19cba1646ca774cf98f891e7 failed in Gradle verify/build due one test assertion error; this was not a Kotlin compilation failure.
- Full XML report: 302 suites, 1,252 tests, 1 failure, 0 errors, 0 skipped.
- The sole failure was AnimationProductionPlanValidatorTest.rejectsOutOfRangeCelActionAndKeyPoseFrames. The test expected ACTION_OUTSIDE_SCENE but used action endFrameExclusive=25 while its scene ended at frame 48.
- Corrected the test action end and key-pose frame to 49. This now exercises the intended out-of-timeline action, scene/shot boundary violation and key pose outside its action.
- Test reports were uploaded and inspected. APK upload was skipped because Gradle failed; emulator setup and smoke were skipped. No emulator or APK evidence exists for CI #142.
- The correction commit must complete CI #143. Inspect the full XML, APK artifact, emulator screenshots/navigation/logcat and cleanup before another source commit.

---

## 2026-12-02 — first native Sflip animation-plan executor added

### CI #143 predecessor verification
- Corrective commit 8487efb87ac7c2e324592927384facdb76f88137 completed CI #143 (run 46914970436) successfully; all 23 workflow steps green.
- Full test XML: 302 suites, 1,252 tests, 0 failures, 0 errors, 0 skipped.
- APK artifact contains app-debug.apk; emulator boot/install/launch and Narration navigation smoke passed. Screenshots show no procedural placeholder preview, clear vector-draft warning, readable Narration/Kokoro UI; navigation log confirms title and download action; logcat empty; cleanup passed.
- KinetiFrame submodule checkout was verified at exact pinned commit 397376bbcb2431b4493fd7743c8f4f9cf65103eb.

### Native frame/cel executor source increment
- Added KinetiFrameProductionPlanImporter as a direct native project adapter consuming AnimationProductionPlan; it does not automate Sflip's own editor by screen-coordinate tapping.
- Supports original raster cel assets (PNG/JPEG/WebP), transparent aspect-preserving stage fit, arbitrary plan stage dimensions, ordered native raster layers, frame ranges and native linked-cel exposure holds.
- Supports PCM16 mono WAV audio clips with explicit track placement and source-duration validation.
- Copies incorporated assets into the project, saves a full Sflip animation-plan/provenance sidecar, and verifies stage/FPS/frame count/holds/audio by reopening the saved native project.
- Uses a disk-backed 24 MiB frame cache, limits one import to 10,000 frames and a stage to 4K-class pixel count, and rejects unsupported FPS/asset formats without silent clamping.
- Capability report: frame-by-frame cels and exposure holds SUPPORTED; audio PARTIAL; rigged actors, performance curves and semantic visual QA NOT_IMPLEMENTED; mixed rig/drawn scenes and scene checkpoints PARTIAL.
- Rigged/hybrid actions fail closed before project creation. No silent conversion of rigged animation into static raster cels.
- AppPrivateAnimationAssetResolver confines source resolution to app-private filesDir/animation-assets and rejects canonical path traversal/symlink escapes.
- Strengthened shared plan validation: safe stable IDs, production rig-definition references for rigged subjects, no overlapping cels on one layer, image-only cel/key-pose assets and audio-only audio placements.
- Added Robolectric integration coverage for portrait stage, raster cels/holds, audio placement, save/reopen, asset path traversal, aspect-preserving transparent image fit and rigged-action fail-closed behavior.
- This source increment is awaiting CI verification; do not claim native automation is build/device certified until the next Actions run completes.

### Next step
1. Complete CI for this native executor commit and inspect full XML, APK, emulator screenshots/navigation/logcat and cleanup.
2. Wire the native plan importer into the Sflip AI/script workflow and replace the legacy stroke-only prompt with a shared production-plan output that preserves selected FPS/stage and original artwork assets.
3. Add a FlipaClip plan adapter using the same production plan and verified UI action contracts.
4. Extend native rigged actors/performance authoring against the pinned KinetiFrame APIs, then add semantic rendered-frame/playback QA and cross-route golden projects.

All standing repository, phone-only, animation-only and CI gates remain unchanged.


### CI #144 failure and correction
- CI #144 (run 46917234822) failed at Kotlin compilation in KinetiFrameProductionPlanImporter: pinned FrameCacheManager.holdDrawing API uses parameter names `first` and `last`, not `firstFrame` and `lastFrameInclusive`.
- Confirmed against the exact pinned KinetiFrame source commit 397376bbcb2431b4493fd7748c3f4f9cf65103eb.
- Corrected the named arguments to `first` and `last`; range remains inclusive through `endFrameExclusive - 1`.
- Removed an unnecessary persistAllToDisk call before any cel frames are populated; retain the final disk persistence after cels and holds are written.
- This corrective source commit is awaiting CI. Do not start another source commit until the complete workflow and artifacts are inspected.


---

## 2026-12-03 — active-run recovery, request preflight and per-tool color cache

### Source changes and CI evidence
- Commit `b0a8749`: guarded delayed frame/cel/tool/preset continuations against stale drawing runs.
- Commit `b2d82bd`: cleaned up guard formatting and preserved cancellation cleanup.
- Commit `f1fabcd` initially introduced unique completion callback wrappers but its regression test incorrectly compared the caller callback instead of the returned per-run token; CI failed on that test. The test was corrected in `ec86bcd`; CI run `47148715127` passed 1,300 tests across 304 XML reports, zero failures/errors/skips.
- Commit `8c7efba`: added `FlipaClipDrawRequestValidator` and six tests. CI run `47150070978` passed 1,306 tests across 305 XML reports, zero failures/errors/skips. Invalid start cel, brush config, bucket threshold and explicit layer index inputs now stop before FlipaClip UI inspection/actions rather than silently yielding an empty queue.
- Commit `c08cdfd`: added per-tool active color cache and three regression tests. CI run `47151126739` passed 1,309 tests across 306 XML reports, zero failures/errors/skips. Both APK archives and embedded APKs passed ZIP integrity checks; manifests and DEX entries were verified.
- These runs provide build/unit-test evidence only. They do not prove physical FlipaClip UI operation, visual artwork quality, diagnostic companion launch on the phone, or live exposure/transform gesture behavior.

### Remaining FlipaClip Phase 1 gates
1. Live screenshot/accessibility catalogue review for the user's FlipaClip 5.0.3 install.
2. Exposure-hold/stretch contract and execution. The static APK analysis confirms timeline/exposure surfaces exist but does not establish a safe gesture or exact live control.
3. Transform move/scale/rotate/drag lifecycle; current source only covers lasso selection and exact flip/delete actions. Do not add guessed coordinates or gesture timing.
4. Device verification for Brush, Eraser, Bucket, Smudge, Blur, Color Picker, Lasso, Transform, layers, frame/cel selection, panel transitions, cancellation, pause/resume and recovery.
5. The diagnostic companion launch failure remains paused pending the user's screen recording/screenshots.

Do not commit another source change while a CI run is active. After every commit, wait for all workflow steps, inspect complete logs, all XML reports, and all APK artifacts before continuing. Never report CI success as device validation.

---

## 2026-12-04 — wire shared AnimationProductionPlan into AI/script workflow and native importer

### Predecessor verification
- Live `main` HEAD verified at `64bda069800574747a965762c04ff7497964478e` (`Expose FlipaClip draw diagnostics and reject empty AI drafts`), with GitHub Actions run `47350917929` completed (`success`). Earlier commits on `main` through `ef1f339` (run `47340101885`, `success`) and `72466c4` (run `47326100221`, `success`) added live FlipaClip canvas detection, guarded lasso transform gestures, verified exposure stretching, layer rename, final-frame duplication, draw diagnostics and empty-AI-draft rejection.

### Source increment
- Added `AnimationProductionPlanJsonParser` (`isProductionPlanJson`, `parse`, `toJson`, `summarize`) with strict fail-closed `AnimationProductionPlanValidator.requireValid` enforcement and native-import readiness reporting (`KinetiFrameProductionPlanImporter.validateSupportedFeatures`).
- Upgraded `AiScriptClient`:
  - `generateWithModel` / `buildAnimePrompt` now accept and preserve the user-selected `fps` instead of hardcoding 24 fps.
  - Added `generateProductionPlanWithModel` / `buildProductionPlanPrompt` producing validated `schemaVersion = 1` `AnimationProductionPlan` JSON with the user's selected `fps` and `AnimationStage` (`widthPx`, `heightPx`), species-agnostic subjects, half-open cel exposure ranges, organic artwork briefs, and explicit exclusion of narration/TTS and fake asset paths.
- Updated `FrameLoader` (`currentProductionPlan`, `loadDocumentFromUri`) so JSON imports automatically detect and validate `AnimationProductionPlan` documents alongside legacy `AnimationProject` / QuickDraw / SVG files.
- Updated `KinetiFrameProjectImporter.importProject` to accept an explicit `StageDimensions` parameter (defaulting to `LandscapeHd` for backward compatibility).
- Updated `MainActivity` Script/AI workspace with stage presets (`Landscape 16:9`, `Portrait 9:16`, `Square 1:1`), `Generate AI Production Plan`, a Production Plan summary/readiness card (reporting ready raster cels vs pending artwork briefs, warnings, and any fail-closed block reason), and `Import Production Plan to Full Studio` wired to `KinetiFrameProductionPlanImporter.importPlan`.
- Added Robolectric and unit coverage in `AnimationProductionPlanJsonParserTest` and `AnimePromptQualityTest`.
- **Verified in CI #294 (`47357730774`)** for `c775d60c4b93ece57f9f09ff8e6a513546b3a801`: all 12 job steps passed; 317 XML test reports, 1,386 tests, 0 failures, 0 errors, 0 skipped (`AnimationProductionPlanJsonParserTest`: 4, `AnimePromptQualityTest`: 5); `Sflip-debug-apk` (`15851498574`) and `Sflip-test-reports` (`15853351478`) uploaded.

---

## 2026-12-04 — FlipaClip AnimationProductionPlan adapter implemented

- Added `FlipaClipProductionPlanAdapter` (`capabilityReport`, `validateSupportedFeatures`, `planWorkflow`, `compileForQueue`, `compileFromAssets`) translating validated `AnimationProductionPlan` documents into `FlipaClipHybridWorkflowPlanner` operations (`EnsureLayer`, `AddTimelineFrames`, `DrawCel`, explicit `DuplicateCel` for repeated layer cel assets, and `ExtendExposure`/`VerifyCelExposure`) and multi-layer scene-tagged `AnimationProject` queue compilations.
- Fails closed on rigged/hybrid actions, pending `artworkBrief` cels, and `audioClips` (never silently dropping audio or rigging).
- Updated `ImageToStrokesConverter` (`extractStrokesFromBitmap`, `extractStrokesFromFile`) to alpha-composite transparent PNG cels onto white before Sobel contour detection so transparent character/effect layers trace cleanly without losing dark linework.
- Extended `ProductionPlanSummary` and `MainActivity`'s Production Plan card with FlipaClip readiness/block reporting and `Compile Plan to FlipaClip Queue` (with explicit contour-tracing and frame-replay disclosures).
- Added 5 Robolectric tests in `FlipaClipProductionPlanAdapterTest` and updated `AnimationProductionPlanJsonParserTest`.
- **Verified in CI #295 (`47360349717`)** for `6a90715e6f9bb3eb4e04b8cd9852020775a24096`: all 12 workflow steps passed; 318 XML test reports, 1,391 tests, 0 failures, 0 errors, 0 skipped (`FlipaClipProductionPlanAdapterTest`: 5); `Sflip-debug-apk` (`15853328462`) and `Sflip-test-reports` (`15854925576`) uploaded.

---

## 2026-12-04 — original artwork cel materializer with SHA-256 provenance and resumable checkpoints

- Added `ProductionPlanArtworkMaterializer` (`materializePendingCels`, `bindUserImageToCel`, `buildCelArtworkPrompt`) and `RemoteAiCelImageGenerator` (supporting Gemini image generation, OpenAI `images/generations`, and OpenRouter image modality, while failing closed on text-only Local Ollama).
- Materialized cel images are validated as real decodable bitmaps, written atomically under app-private `filesDir/animation-assets/generated/<planId>/`, hashed with SHA-256, and registered as `AI_GENERATED` assets with explicit provider/model + human-review-required `aiDisclosure`. Never generates synthetic geometric placeholder pixels.
- Writes a resumable `plan-checkpoint.json` after each cel so partial runs preserve completed cels and resume only remaining pending briefs.
- Wired `Materialize Pending Cel Briefs (AI Image)` into `MainActivity`'s Production Plan card and added 5 Robolectric integration tests in `ProductionPlanArtworkMaterializerTest` (including end-to-end import of materialized cels through `KinetiFrameProductionPlanImporter`).
- **CI #296 (`47362944678`) failure and correction:** commit `e1e512d` compiled cleanly and passed 1,395 of 1,396 tests across 319 XML reports, failing only `ProductionPlanArtworkMaterializerTest.rejectsCorruptNonImageBytesWithoutMutatingPlan` because Robolectric's shadow `BitmapFactory.decodeFile(..., inJustDecodeBounds=true)` fabricates positive dimensions for arbitrary non-empty files. Strengthened `ProductionPlanArtworkMaterializer.writeVerifiedImageAtomically` to validate PNG (8-byte magic + positive `IHDR` dimensions), JPEG (`FF D8 FF`) and WebP (`RIFF....WEBP`) headers before `BitmapFactory` bounds decoding. Awaiting corrective CI run.

