# Sflip — Native Animation Continuity & Quality Assurance

**Status:** Deterministic baseline implemented in Commit E (`NativeContinuityQualityAnalyzer`).  
**Package:** `com.sarim.frameoverlay.pipeline`

---

## Strictly Separated Quality Statuses

`ContinuityQualityReport` keeps all four verification levels independent and never conflates them:

| Status Field | Set By | Meaning |
| :--- | :--- | :--- |
| `automatedTechnicalChecksPassed` | Automated QA | Project reopens cleanly; assets exist on disk; linked exposure holds decode; actor revisions, performances, placements, audio, and `ExportTimeline` math are valid. |
| `automatedVisualChecksPassed` | Automated QA | Objective pixel checks over rendered `ProjectFrameCompositor` frames detect no blank expected frames and no abrupt RGB palette flashes. |
| `manualVisualReviewCompleted` | **Human only** (always `false` from automated QA) | Human artist/director has visually reviewed rendered playback for character appeal, anatomy, and acting. |
| `physicalDeviceValidationCompleted` | **CMF Phone 1 test only** (always `false` from CI/automated QA) | Real hardware validation of touch/stylus input, RAM, thermals, playback, and MP4 export on CMF Phone 1. |

## Deterministic Checks Implemented
1. **Technical Integrity:**
   - `PROJECT_OPEN_FAILED`: project failed `ProjectOpener.open`.
   - `MISSING_OR_CORRUPT_ASSET`: referenced asset file missing or 0 bytes on disk.
   - `MISSING_AUDIO_ASSET` / `TIMING_DISCONTINUITY`: audio or actor placement references missing asset or exceeds timeline bounds.
   - `BROKEN_ACTOR_PLACEMENT` / `MISSING_PERFORMANCE_KEYS`: actor revision or performance failed to load, produced an `ActorFrameRenderer` diagnostic, or contains zero keys.
   - `BROKEN_EXPOSURE_HOLD`: a `linkedCels` entry has no decodable raster PNG on disk.
2. **Objective Visual Continuity (over actual `ProjectFrameCompositor` bitmaps):**
   - `BLANK_EXPECTED_FRAME`: frame rendered completely transparent despite active layers or actor placements.
   - `SUDDEN_PALETTE_SHIFT`: mean RGB channel delta exceeds `75` between consecutive non-cut frames.
   - `SUDDEN_DISPLACEMENT_OR_FLICKER` (warning): alpha-weighted foreground centroid jumps > `0.35` normalized stage units between consecutive non-cut frames.

## Explicit Limitations
- Objective pixel/palette/centroid checks **do NOT prove semantic character identity, facial consistency, or artistic quality**. They are a fast, zero-AI, deterministic defect detector that catches missing frames, broken holds, and severe flicker before human review.
