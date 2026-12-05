# Sflip — Automatic Frame-by-Frame Animation Pipeline

**Status:** Commit D implemented (Automatic Frame Scheduler & 1,000-Frame Native Segmentation); Commit E planned (Scene Checkpoints, Deterministic Continuity QA, and Export Verification).  
**Package:** `com.sarim.frameoverlay.pipeline`

---

## Implemented in Commit D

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

## Planned for Commit E (Not Yet Implemented)
- Scene-level resumable pipeline checkpoints across planning, asset binding, cel scheduling, rig assembly, continuity QA, and export.
- Deterministic `NativeContinuityQualityAnalyzer` over composited `ProjectFrameCompositor` frames.
- End-to-end native export metadata and frame-count verification.
