# Sflip — Phase 2 Implementation Plan

**Repository:** `Sarim4151/Sflip` (`main`)  
**Target Device:** CMF Phone 1 (MediaTek Dimensity 7300, Mali-G615 MC2, MediaTek NPU 655, 6 GB RAM, Android 16)  
**Pinned KinetiFrame Submodule:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb`  
**Scope:** Native Android 2D Animation Studio (FlipaClip paused; no 3D/motion-graphics; no narration/TTS; **no AI image generation**)

---

## Commit Sequence & Live Status

| Increment | Scope | Status |
| :--- | :--- | :--- |
| **Commit A** | **Remove AI image generation**: remove `RemoteAiCelImageGenerator`, `materializePendingCels`, `buildCelArtworkPrompt`, and the AI Image UI button in `MainActivity.kt`. Preserve `ProductionPlanArtworkMaterializer.bindUserImageToCel`, SHA-256 provenance, magic-header validation, and atomic imported-artwork checkpoints (`loadCheckpointPlan`, `pendingArtworkBriefs`). | **Verified (`b3ffbcf6`, CI `#302`, 320 suites / 1,398 tests passed)** |
| **Commit B** | **Raster dab engine foundation**: cached bitmap alpha-mask tips (`RasterBrushTipCache`), deterministic dab spacing & pressure/velocity dynamics (`RasterDabBrushEngine`), soft alpha-aware `DST_OUT` erasing, dirty-rect tracking, and Robolectric `@GraphicsMode(NATIVE)` pixel & save/reopen persistence tests. | **Verified (`f59c1b42`, CI `#303`, 321 suites / 1,403 tests passed)** |
| **Commit C** | **Brush & layer quality**: world-space paper grain, stylus `tilt`/`orientation` footprint elongation, `Alpha Lock` (`SRC_ATOP`), deterministic `RasterLayerCompositor` blend modes (`Multiply`, `Screen`, `Overlay`, `Add`) + `clipToBelow` clipping masks, and bounded cross-layer/frame dirty-rect `RasterUndoHistory`. | **Verified (`7a5b9f50`, CI `#304`, 322 suites / 1,408 tests passed)** |
| **Commit D** | **Automatic frame scheduler**: `AutomaticFrameScheduler` for key poses, breakdowns, in-betweens, secondary-motion settle frames, exposure holds, variable timing (`ONES`, `TWOS`, `THREES`, `EASE_IN_OUT`), missing-artwork materialization reporting, and safe 1,000-frame native timeline segmentation resolving the `CelExposureIndex` mismatch. | **Verified (`03c37237`, CI `#305`, 323 suites / 1,412 tests passed)** |
| **Commit E** | **Full pipeline integration & deterministic Continuity QA**: `SceneCheckpointStore`, `NativeContinuityQualityAnalyzer` (`ProjectFrameCompositor` + `ExportTimeline` + injected-defect detection + separated quality statuses), `NativeAnimationPipelineRunner`, and end-to-end mixed-scene integration tests. | **Verified (`9e3acd0e`, CI `#306`, 324 suites / 1,415 tests passed)** |
| **Commit F** | **Interactive UI wiring (`MainActivity.kt` + `NativeRasterPadDialog.kt`)**: wires `AutomaticFrameScheduler` cadence selector & scheduling, `NativeRasterPadDialog` (real `MotionEvent` `pointerInteropFilter`, `RasterDabBrushEngine`, `RasterBrushPresets.ALL`, `Alpha Lock`, `RasterUndoHistory`, `NativeRasterCelSaver`), Android `OpenDocument` cel image import (`bindUserImageToCel`), and `NativeAnimationPipelineRunner` + separated QA status reporting directly into the Production Plan UI, plus `NativeRasterPadBindingTest`. | **Implemented in this increment (CI pending)** |

---

## AI Policy (Verified & Enforced)
- **Removed & prohibited:** Text-to-image, image-to-image, Stable Diffusion / video diffusion, remote image-generation endpoints (`images/generations`, Gemini image modality, OpenRouter image modality), and AI-generated characters/backgrounds/props/cels.
- **Preserved:** Non-image AI script/production planning (`AiScriptClient.generateProductionPlanWithModel`), user-imported raster artwork (`bindUserImageToCel`) with SHA-256 provenance, and offline-first studio operation with zero AI models installed.
- **Under future hardware-gated investigation (not yet implemented):** Optional non-generative mobile animation assistance (e.g., RIFE-lite via `ncnn` Vulkan or lightweight LiteRT/NeuroPilot line-art cleanup) that outputs editable raster cels and is independently benchmarked on CMF Phone 1.

## Submodule Maintenance Strategy (for Commits B–C)
- Pinned KinetiFrame (`397376bbcb2431b4493fd7748c3f4f9cf65103eb`) is never silently bumped.
- New Sflip-owned native raster dab engine, automatic frame scheduler, checkpoint manager, and continuity QA modules will live cleanly in Sflip (`:app`), with any required KinetiFrame core/studio extensions documented explicitly (via Sflip's deterministic Gradle source overlay or an explicitly reviewed submodule branch) before editing.
