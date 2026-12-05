# Sflip — Automatic Frame-by-Frame Animation Pipeline

**Status:** Commits D & E implemented (Automatic Frame Scheduler, 1,000-Frame Native Segmentation, Resumable Scene Checkpoints, Deterministic Continuity QA, and End-to-End Pipeline Runner).  
**Package:** `com.sarim.frameoverlay.pipeline`

---

## Implemented in Commit D (Verified: `03c37237`, CI `#305`)

1. **Key Poses, Breakdowns, In-Betweens & Secondary Motion (`AutomaticFrameScheduler.schedule`):**
   - Translates `AnimationActionPlan` + `AnimationKeyPosePlan` into per-frame `ScheduledFrameSlot`s with explicit roles: `KEY_POSE`, `BREAKDOWN`, `IN_BETWEEN`, `SECONDARY_MOTION`, and `HOLD`.
   - Supports variable timing cadences (`ONES`, `TWOS`, `THREES`, `EASE_IN_OUT`), automatically placing midpoint breakdowns (`gap >= 4`) and trailing secondary-motion settle frames when room exists in the action.
   - Coalesces consecutive `HOLD` frames onto their source drawing as half-open `[startFrame, endFrameExclusive)` `AnimationCelPlan`s compatible with KinetiFrame's `FrameCacheManager.holdDrawing`.
2. **Strict Missing-Artwork Contract (Zero Image Generation):**
   - Every scheduled drawing without a bound `artworkAssetId` is reported in `FrameScheduleResult.missingArtworkRequirements` with its `celId`, `layerId`, `frameIndex`, `subjectId`, `role`, and `brief`.
   - Missing artwork is never silently replaced with generated images or geometric placeholders.
3. **1,000-Frame Native Limit Alignment & Safe Long-Form Segmentation:**
   - Aligned `KinetiFrameProductionPlanImporter.MAX_IMPORT_FRAMES` to `1_000` to match KinetiFrame's verified `CelExposureIndex.validate(links, totalFrames)` (`1..1000`) ceiling so oversized imports fail closed upfront.
   - Added `AutomaticFrameScheduler.planTimelineSegments` and `extractSegmentPlan` to partition long-form productions (> 1,000 frames) at scene boundaries into independently importable, memory-bounded `<= 1,000`-frame native projects.

## Implemented in Commit E (CI pending)

4. **Resumable Per-Scene Checkpoints (`SceneCheckpointStore`):**
   - Persists atomic JSON checkpoints per scene/stage (`PLANNING`, `ASSET_BINDING`, `CEL_SCHEDULING`, `RIG_ASSEMBLY`, `PROJECT_IMPORT`, `CONTINUITY_QA`, `EXPORT_VERIFICATION`) under app-private `animation-assets/checkpoints/<planId>/`.
   - A failed scene never destroys already-completed scenes or their persisted native project IDs.
5. **Deterministic Continuity QA (`NativeContinuityQualityAnalyzer`):**
   - Reopens the native project, verifies assets, exposure holds, actor revisions, performances, placements, audio, and `ExportTimeline` duration math, and composites every frame through `ProjectFrameCompositor` to detect blank expected frames, sudden palette shifts, and abrupt centroid jumps/flicker.
   - Strictly separates `automatedTechnicalChecksPassed`, `automatedVisualChecksPassed`, `manualVisualReviewCompleted` (`false`), and `physicalDeviceValidationCompleted` (`false`).
6. **Integrated End-to-End Orchestrator (`NativeAnimationPipelineRunner`):**
   - Connects scheduling → missing-artwork gate → native import (raster cels + rigged actors + WAV audio) → continuity QA → per-scene checkpoints in a single testable pipeline.
