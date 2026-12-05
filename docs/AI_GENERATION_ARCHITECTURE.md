# Sflip — AI Generation Architecture, Hardware Feasibility & Phased Plan

**Last updated:** 2026-12-05  
**Repository:** `Sarim4151/Sflip` (`main`)  
**Audited Baseline Commit:** `b70e1c307e12af9077a107b37088bfef3bd7e51c` (CI `#307`: 325 suites, 1,416 tests, 0 failures/errors/skips)  
**Pinned KinetiFrame Submodule:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb`  
**Target Device:** CMF Phone 1 (MediaTek Dimensity 7300, Arm Mali-G615 MC2, MediaTek NPU 655, 6 GB RAM, Android 16)

---

## 1. Live Repository Audit Summary (Baseline `b70e1c30`)

### Verified Existing Capabilities
- **AI Planning:** `AiScriptClient.generateProductionPlanWithModel` (Gemini, OpenAI, OpenRouter, Ollama) producing validated `AnimationProductionPlan` JSON.
- **Native Raster Brush Engine (`app/.../brush/`):** `RasterBrushModels`, `RasterBrushTipCache`, `RasterDabBrushEngine` (pressure/velocity/tilt/orientation, world-space paper grain, Alpha Lock, soft `DST_OUT` erase, dirty-rect tracking), `RasterLayerCompositor` (`NORMAL`/`MULTIPLY`/`SCREEN`/`OVERLAY`/`ADD` + `clipToBelow`), `RasterUndoHistory` (bounded 24 MiB / 64 entries), and `NativeRasterPadDialog.kt` wired into `MainActivity.kt`.
- **Automatic Frame Scheduler & Continuity QA (`app/.../pipeline/`):** `AutomaticFrameScheduler` (key poses, breakdowns, in-betweens, secondary-motion settles, holds, `ONES`/`TWOS`/`THREES`/`EASE_IN_OUT`, 1,000-frame segmentation), `SceneCheckpointStore`, `NativeContinuityQualityAnalyzer`, and `NativeAnimationPipelineRunner`.
- **Pinned KinetiFrame Integration:** `KinetiFrameProductionPlanImporter` + `KinetiFrameRiggedActorAdapter` (`AppContainer`, `ProjectRepository`, `FrameCacheManager`, `CelExposureIndex`, `ActorRepository`, `ActorRevision`, `ActorArtworkStore`, `PerformanceDocument`, `ActorPlacementReference`, `ProjectFrameCompositor`, `ExportTimeline`).

### Verified Gaps Against Text-to-Original-2D-Animation Goal
1. **No AI artwork generation providers** (previously removed; now re-authorized under a modular, consented, provenance-tracked architecture).
2. **No original character creation / identity library** (reference sheets, turnaround views, expression/mouth sheets, palette locks, reusable `CharacterIdentityRecord` store).
3. **No layered environment & prop generation pipeline** (separated sky/distant/midground/ground/foreground/atmosphere layers with animated motion plans).
4. **No automated frame-by-frame artwork materialization** (converting scheduled key poses, breakdowns, and in-betweens into reference-conditioned editable raster cels).
5. **Known `NativeAnimationPipelineRunner` limitation:** currently hardcodes `segmentIndex = 0` and imports `schedule.updatedPlan` once rather than executing each `TimelineSegmentPlan` segment-by-segment with per-segment resume.
6. **Raster brush gaps:** smudge/blur tools, stroke stabilizer (One-Euro / Catmull-Rom), and deeper integration into KinetiFrame's main studio editor surface.
7. **Security gaps fixed in Phase A:** `AiScriptClient` previously sent Gemini API keys in URL query parameters (`?key=...`), did not scrub leaked keys from HTTP error strings, and stored keys only in ephemeral Compose state without encryption or explicit cloud consent.

---

## 2. Local vs. Cloud AI Feasibility on CMF Phone 1

| Dimension | Local On-Device (CMF Phone 1: Dimensity 7300, Mali-G615 MC2, NPU 655, 6 GB RAM) | Cloud Generation (Gemini / OpenAI / OpenRouter) |
| :--- | :--- | :--- |
| **RAM Envelope** | Android 16 OS + Compose + KinetiFrame canvas leave ~2.0–2.8 GB safe headroom. SDXL (6+ GB FP16 / 3+ GB INT8) and Flux **cannot run safely** without OOM/LMK kills. | ~24 MB client memory overhead (JSON + Base64 decode + disk write). |
| **Accelerator Reality** | **MediaTek NPU 655 + Mali-G615 MC2 (Vulkan/OpenCL)** — Qualcomm QNN/Hexagon delegates **do NOT run** on MediaTek. Practical local runtimes are MediaTek NeuroPilot / LiteRT GPU/NPU delegates or `ncnn` Vulkan. | Provider-side GPUs/TPUs; zero device thermal throttling. |
| **Practical Local Scope** | Lightweight non-generative or small specialized models only (e.g., RIFE-lite interpolation, line-art cleanup, segmentation/matting <150 MB INT8/FP16) — **not yet bundled or benchmarked on-device**. | Full-quality original character sheets, reference-conditioned poses, turnarounds, expressions, layered environments, and props. |
| **Thermal / Battery** | Sustained on-device diffusion (30–90s/frame) causes severe thermal throttling and battery drain on a passive-cooled mid-range SoC. | Minimal device heat; bounded by network bandwidth and user API quota. |
| **Honest Policy** | `LocalOnDeviceGenerationProvider` fails closed (`LOCAL_RUNTIME_UNAVAILABLE`) until a MediaTek-compatible runtime + quantized model is verified on CMF Phone 1. | Optional, user-consented, API-key-protected, clearly separated from the offline-capable native editor. |

---

## 3. Security, Privacy & Provenance Architecture (Phase A)

1. **Encrypted API Key Storage (`ApiKeyVault`):** Stores per-provider keys encrypted with Android Keystore AES-256-GCM (`AndroidKeystoreSecretCipher`) in app-private `SharedPreferences`. Plaintext keys are never written to disk, checkpoints, or logs.
2. **Header-Only Authentication:** Gemini uses `x-goog-api-key` HTTP header (never `?key=...` query strings); OpenAI and OpenRouter use `Authorization: Bearer ...`.
3. **Secret Scrubbing (`AiSecretScrubber`):** Strips `AIza...`, `sk-...`, `sk-or-v1-...`, `Bearer ...`, `?key=...`, and explicit known secret strings from all network/HTTP error messages before surfacing them to UI or checkpoints.
4. **Fail-Closed Explicit User Consent (`GenerationConsentPolicy`):**
   - Cloud generation requires explicit `consented = true` for that provider (`CONSENT_REQUIRED`).
   - Sending local character/scene reference images requires explicit `allowReferenceImageUpload = true` (`REFERENCE_UPLOAD_CONSENT_REQUIRED`).
   - Consent can be revoked at any time via `revokeAll()`.
5. **Content-Addressed Provenance Cache (`ArtworkGenerationRouter`):**
   - Verifies PNG/JPEG/WebP magic headers (`detectRasterImageMime`) before accepting any provider payload (`INVALID_IMAGE_PAYLOAD` on corrupt/HTML responses).
   - Stores cached outputs in app-private `filesDir/animation-assets/generated-cache/<cacheKey>.<ext>` + `<cacheKey>.json` with `sha256`, `providerId`, `modelId`, and `aiDisclosure`.
   - Re-verifies SHA-256 on every cache hit.

---

## 4. Phased Implementation Roadmap

- **Phase A (Implemented in this commit):** Modular `ArtworkGenerationProvider` abstraction, `ApiKeyVault`, `GenerationConsentPolicy`, `AiSecretScrubber`, `ArtworkGenerationRouter` provenance cache, `AiScriptClient` header hardening, and unit tests.
- **Phase B:** Original Character Creation & Reusable Identity Library (`CharacterIdentityRecord`, reference/turnaround/expression/mouth sheets, palette extraction) + Layered Environment & Prop Creation (`EnvironmentSceneKit`, animated element plans).
- **Phase C:** Enhanced Brief Parser & Action/Motion Planner (walk/run/kneel/reach/react beat decomposition, environment motion plans, multi-scene/shot segmentation).
- **Phase D:** Reference-Conditioned Frame-by-Frame Cel Materializer (key poses → breakdowns → in-betweens → editable raster cels + rig/drawn hybrid assembly).
- **Phase E:** Segment-by-Segment `NativeAnimationPipelineRunner` (processing every `TimelineSegmentPlan` with per-segment checkpoints, retry/resume, KinetiFrame import, and export verification) + Studio UX integration (API key & consent UI, character/environment libraries, frame preview/regeneration).
- **Phase F:** Deeper Continuity & Visual QA, smudge/blur + stroke stabilizer in `RasterDabBrushEngine`, memory/large-scene stress tests, and CMF Phone 1 physical-device verification checklist.

---

## 5. Verification Status (Strictly Separated)
- **Automated unit/integration tests (CI):** Phase A tests cover provider contracts, header auth, consent gating, secret scrubbing, cache provenance, invalid payload rejection, and encrypted key storage.
- **Live cloud artwork generation quality:** Not verified by mock-transport CI tests; requires user API key + human visual review.
- **Physical CMF Phone 1 validation:** Not yet performed.
