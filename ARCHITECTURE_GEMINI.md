# Sflip Universal Script-to-2D-Animation Architecture (v2)

**Baseline commit in uploaded archive:** `1687cb1ba656c0c4879540ece5a366b2487c2d40` (`DISCREPANT` with prompt checkpoint `6b5bdf3c2aec058e4c9c945019d528090cba708b`; live GitHub branch inspection is `NOT ASSESSABLE` in this offline sandbox).
**Target device:** Nothing CMF Phone 1 (Android 16, 6 GB RAM, local CPU inference).
**Audio policy:** `VERIFIED` — `gradle/sflip-audio-policy.gradle.kts` is untouched; imported background music and SFX remain preserved; zero TTS, narration, voice-over, `RECORD_AUDIO`, or audio editing added.

## Hybrid Pipeline Overview

```
Natural-Language Script
  -> Optional Fast Deterministic Route (user toggleable, default ON for supported scenes)
       OR Warm LocalScriptBrain Engine (Qwen3.5-0.8B CPU, fresh Conversation per request)
  -> Compact Semantic Scene Card JSON (v1 schema, optional camera/attachment/morph fields)
  -> ActionSemanticsRegistry (negation-aware constraint extraction & declarative MotionKind contracts)
  -> AnimationSceneCardScriptNormalizer (color, aspect, background separation, axis & hold reconciliation)
  -> AnimationSceneCardPlanAssembler (SubjectConstructorRegistry + MotionGeneratorRegistry + AttachmentConstraint parenting)
  -> NativeScriptDrawingCompiler (joint transforms, depth-weighted 2D camera parallax, contour morphing)
  -> GeneratedAnimationVerifier (CRITICAL import-blocking checks vs WARNING advisories)
  -> KinetiFrameProjectImporter (native frameCache.holdDrawing exposures <= 1,000 frames; zero wasted copies)
  -> NativeEditorActivity (KinetiFrame editor with status-bar-safe Back to Sflip bar + LIFO BackHandler)
```

## Key Architectural Upgrades in v2

1. **Single Source of Truth for Action Semantics (`ActionSemanticsRegistry.kt`)** — `VERIFIED`
   - Declares `ActionSemanticsContract` for all **28** `MotionKind` entries (`allowsImplicitHorizontalTravel`, `forbidHorizontalWhenUnqualified`, `requiresVerticalOscillation`, `requiresRotation`, `requiresScaleChange`, `requiresSecondaryArticulation`, `requiresGroundedContact`, `defaultPhases`).
   - Strips negated motion clauses (`do not move left to right`, `without sliding horizontally`, `never roll across`, `no horizontal movement`) before direction extraction, eliminating the negation trap where forbidding horizontal travel caused regexes to enable horizontal travel.
   - Shared by both `AnimationSceneCardScriptNormalizer` and `GeneratedAnimationVerifier` (`allowsHorizontalTravelForBounce`), ensuring reconciliation and pre-import QA agree on in-place bounces vs. table-drop/hill-roll bounces (fixing Test A's regression in `1687cb1b`).

2. **Extended Semantic Scene Graph (`SemanticSceneGraph.kt`)** — `VERIFIED`
   - Added `AttachmentConstraint` (temporary parent-child parenting for pick-up, carry, and place interactions).
   - Added `CameraShotKeyframe` and expanded `CameraIntentKind` (`FIXED`, `PAN_LEFT`, `PAN_RIGHT`, `ZOOM_IN`, `ZOOM_OUT`, `WIDE_SHOT`, `CLOSE_UP`, `FOLLOW`).
   - Added `SceneTransitionKind` (`CUT`, `FADE`, `HOLD`), `SubjectStateTag`, and `MorphTargetSpec`.

3. **Expanded Universal Constructors (`SubjectConstructorRegistry.kt`)** — `VERIFIED`
   - Added articulated `butterfly` (`left_wing`/`right_wing`), `sofa`/`couch`, `rain` (12 diagonal streaks), `water`/`pond`/`river` (rippling wave contour), `branch` (tree limb + leaf tip), and `spark`/`particle` radial burst.
   - Added facial expression support on `HUMAN` (`neutral`, `happy`, `surprised`, `talking`, `sad`).
   - Added `facingLeft` local-space X mirroring (`1f - x` on points, fillSeeds, and joint `bindX`) so `AnimationTransform2D.scaleX` always remains positive.
   - Added arc-length-parameterized closed contour resampling and morphing (`canonicalMorphContour`, `resampleClosedContour`, `morphContours`).

4. **Expanded Motion Engine (`MotionGeneratorRegistry.kt`)** — `VERIFIED`
   - Added 7 universal motion kinds: `CHASE`, `PICK_UP`, `PLACE`, `CONVERSE`, `REACT`, `FALL_RAIN`, and `MORPH`.
   - Fixed the 3-keyframe trailing-hold bug: 3-keyframe sequences whose last 2 keys form a flat hold on physics/articulation kinds (`BOUNCE`, `JUMP`, `FALL`, `WALK`, `RUN`, `CHASE`, `FLY`, `SWIM`, `WAVE`, `SWAY`, `OPEN_CLOSE`, `GROW`, `PICK_UP`, `PLACE`, `CONVERSE`, `REACT`, `FALL_RAIN`, `MORPH`, `SQUASH_AND_STRETCH`, `ANTICIPATION_FOLLOW_THROUGH`) now route through their dedicated procedural generators with exact `holdFraction`, while `SLIDE`/`MOVE`/`ROLL`/`ROTATE`/`SCALE` retain exact 3-keyframe segment timing.
   - Added `applyAttachmentConstraint` so carried props move smoothly with a parent actor across `[startProgress..endProgress]` and rest at the drop point after release.

5. **2D Camera Parallax & Shape Morphing (`NativeScriptDrawingCompiler.kt`)** — `VERIFIED`
   - Applies depth-weighted camera framing (`PAN_LEFT`, `PAN_RIGHT`, `ZOOM_IN`, `ZOOM_OUT`, `WIDE_SHOT`, `CLOSE_UP`, `FOLLOW`) while keeping `FIXED` camera a strict zero-op.
   - Interpolates closed base contours frame-by-frame when a subject declares a `morph:<SHAPE>` continuity lock.

6. **Severity-Tiered Pre-Import Quality Gate (`GeneratedAnimationVerifier.kt`)** — `VERIFIED`
   - Introduces `VerificationSeverity` (`OK`, `WARNING`, `CRITICAL`).
   - `CRITICAL` failures block `KinetiFrameProjectImporter.importProject` inside `MainActivity.kt`.
   - `WARNING` advisories (`scale_variation_*`, `stationary_stability_*`, `multi_scene_continuity`, `palette_roles_present`) are logged to `SflipDiagnostics` without blocking import.
   - Accepts optional `sourceScript` for negation-aware direction agreement and explicit horizontal-prohibition checks.

7. **Warm Model Lifecycle & Compact Prompt (`LocalScriptBrain.kt`)** — `VERIFIED` (code structure); device speedup `UNVERIFIED`
   - Keeps `Engine` warm across calls instead of tearing down after every self-test and script run (avoids repeated ~15.7–16.4 s cold loads observed in `sflip-diagnostics-1796590741791.txt`).
   - Creates a **fresh `Conversation`** per call and closes only the `Conversation` in `finally` (never `Conversation.clone()`), aligned with [LiteRT-LM issue #4641](https://github.com/google-ai-edge/LiteRT-LM/issues/4641) showing flat native CPU heap (`872 -> 836 MB`).
   - Automatically evicts an idle warm engine via `onTrimMemory(level)` and exposes a manual **Unload Model from RAM** button in `MainActivity.kt`.
   - Shrinks `buildSceneCardPrompt()` from 5,318 chars (Run 3 diagnostic) to 2,790 chars on a 40-char script (~3,078 chars on Run 3's 328-char script, a 42.1% reduction) and removes all literal numeric copy-bait (`0.20`, `0.80`, `0.24`, `0.15`).
   - Records `System.nanoTime()` stage timings (`modelLoadMs`, `conversationCreateMs`, `inferenceMs`, `jsonExtractMs`, `decodeMs`, `reconcileMs`, `assembleMs`).

8. **Native Exposure-Hold Studio Importer (`KinetiFrameProjectImporter.kt`)** — `VERIFIED` (code structure); device speedup `UNVERIFIED`
   - For timelines `<= 1,000` frames (matching KinetiFrame's `CelExposureIndex` limit), uses `frameCache.holdDrawing(...)` and `linkedCels = frameCache.exposures()` (matching `KinetiFrameProductionPlanImporter.kt`).
   - White `Paper` layer renders **1** bitmap instead of 48; static background renders **1** bitmap instead of 48; trailing holds render **1** bitmap instead of repeating full-res PNG copies.
   - For `> 1,000` frame fallback imports, peeks ahead so `.copy()` is invoked only when the next frame actually matches.

9. **Navigation & State Preservation (`NativeEditorActivity.kt`, `MainActivity.kt`)** — `VERIFIED` (code structure); Android 16 physical-device gesture verification `UNVERIFIED`
   - `NativeEditorActivity` adds `Modifier.statusBarsPadding()`, a `Surface` header with `ArrowBack` + `Back to Sflip` + frame/FPS readout, `BackHandler` during loading/error states, and registers `BackHandler(enabled = true, onBack = onExit)` **after** `EditorScreen(...)` for top LIFO precedence in Compose.
   - `MainActivity` migrates script text, tab selection, FPS, stage width/height (`stageWidthPx`/`stageHeightPx`), default duration, local model display name, fast-route toggle, status message, and last timing summary to `rememberSaveable`.
