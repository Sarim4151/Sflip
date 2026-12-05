# Sflip — Native Raster Brush Engine & 2D Animation Studio Audit

**Repository:** `Sarim4151/Sflip`  
**Branch:** `main`  
**Audited Baseline SHA:** `a5aba7c30042eb8dbdd756a4de1a751b07d77226`  
**Pinned KinetiFrame Submodule Revision:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb`  
**Target Device:** CMF Phone 1 (MediaTek Dimensity 7300, Arm Mali-G615 MC2 GPU, MediaTek NPU 655, 6 GB RAM, Android 16)  
**Product Scope:** Android-first, local-first **2D Animation Studio only** (FlipaClip paused; no 3D/motion-graphics; no narration/TTS/voice recording; no AI image generation)

> **Epistemic Hygiene Convention:** Throughout this audit, statements are explicitly tagged as **Verified Fact** (directly observed in repository source, CI reports, or primary upstream repositories), **Recommendation** (engineering decision), **Hypothesis** (plausible behavior not yet benchmarked on CMF Phone 1), or **Unknown** (requires hardware profiling or further upstream verification).

---

## 1. Verified Current Architecture

**Verified Facts (inspected from `settings.gradle.kts`, `app/build.gradle.kts`, `kinetiframe-app/build.gradle.kts`, and `KinetiFrame/modules/studio/build.gradle.kts`):**

- **Multi-module Gradle topology:**
  - `:app` (`com.sarim.frameoverlay`, `compileSdk = 37`, `targetSdk = 36`, `minSdk = 29`, Java 17, Jetpack Compose) — Sflip shell, AI/script planner, production-plan parser/validator, native KinetiFrame importers, and paused FlipaClip companion code.
  - `:kinetiframe-app` (`com.donnclab.kinetiframe`) — thin Android library wrapper compiling `KinetiFrame/app/src/main/java` (including `KinetiFrameApplication`, `AppContainer`, and `MainActivity`).
  - Pinned KinetiFrame library modules included directly in `settings.gradle.kts`: `:core`, `:engine`, `:data`, `:media`, `:actors`, `:studio`, `:presentation`, `:designsystem`.
  - `:studio` exposes `:core`, `:engine`, `:data`, `:media`, and `:actors` via `api(...)`, so Sflip's `:app` module already has direct compile-time access to all native KinetiFrame domain, rigging, rendering, storage, and export APIs without adding new dependencies.
- **Native production pipeline (current state):**
  1. `AnimationProductionPlan.kt` & `AnimationProductionPlanJsonParser.kt`: versioned (`schemaVersion = 1`) editor-independent schema for scenes, shots, species-agnostic subjects, assets with provenance, ordered layers, half-open cel exposures, actions/key poses (arbitrary joint IDs), and WAV audio placements.
  2. `AiScriptClient.kt`: generates validated `AnimationProductionPlan` JSON from user prompts via configured remote/local LLM providers.
  3. `ProductionPlanArtworkMaterializer.kt` (`RemoteAiCelImageGenerator`): **currently contains remote AI image generation** (Gemini, OpenAI Images, OpenRouter) to materialize pending cel briefs into PNG/JPEG/WebP files with SHA-256 checkpoints. *(Must be removed per Section 9 below while preserving user-provided/imported raster asset binding and checkpointing.)*
  4. `KinetiFrameProductionPlanImporter.kt` + `KinetiFrameRiggedActorAdapter.kt`: imports validated plans into native KinetiFrame projects via `AppContainer`, creating multi-layer raster cels, linked exposure holds, custom/template rigged actors (`ActorRepository`, `ActorArtworkStore`), immutable actor revisions, performances (`PerformanceRepository` with `ActorPoseKey`, `ActorArtworkKey`, `RootMotionCurve`), timeline placements (`ActorPlacementReference`), and PCM16 mono WAV audio placements, with save/reopen verification and rollback on failure.
  5. `ProjectSaver` / `ProjectOpener` / `ProjectRepository`: atomic JSON persistence (`manifest.json`, `document.json`, `snapshot.json`) plus disk-backed frame PNGs (`frames/frame_v2_*.png`).
  6. `ProjectFrameCompositor` + `ProjectExporter`: headless per-frame flattener (background → raster layers → scene video → rigged actors → text) feeding `MediaCodec` (`VideoEncoder` H.264/AVC + `AudioEncoder` AAC) and `MediaMuxer` for MP4 export.
- **Audio compliance (Verified Fact):** Automatic narration, TTS, voice generation, and KinetiFrame's manual voice-over recorder are already disabled/removed (`gradle/sflip-audio-policy.gradle.kts`). Background music (lane 0) and sound effects (lanes 1–5) remain supported.

---

## 2. Exact KinetiFrame Dependency Version and Revision

**Verified Facts:**
- **Submodule path:** `KinetiFrame`
- **Pinned Git commit SHA:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb`
- **Build toolchain:** Gradle `9.9.1`, JDK `17` (Temurin), Android SDK `37`, Kotlin Compose compiler plugin, Kotlinx Serialization, Room (`AppDatabase`), Robolectric (unit tests with `@GraphicsMode(NATIVE)` on SDK 34).
- **Storage layout (`DocumentFileStore`):** App-private `filesDir/actor-studio/` containing `projects/<id>/` (document, manifest, snapshot, `frames/`, `performances/`, `vault/`), `actors/<id>/` (manifest, immutable `revisions/<revId>.json`, `revisions/<revId>/artwork/<assetId>.png`), and `library/`.

---

## 3. Actual Raster Drawing and Brush Capabilities

### Does KinetiFrame produce genuine editable raster brush strokes?
**Verified Fact: YES — strokes are baked to real `ARGB_8888` raster pixels per layer/frame, NOT stored as permanent vector-only primitives.**
However, **the brush rendering quality and dynamics are currently basic procedural Android `Canvas` primitives**, not a studio-grade textured raster paint engine.

### End-to-End Drawing Pipeline Audit (Verified Facts)

| Pipeline Stage | Source Files | Verified Behavior |
| :--- | :--- | :--- |
| **Touch & Stylus Input** | `CanvasInputLayer.kt`, `FreehandStrokeInput.kt` | Uses Compose `pointerInteropFilter` over raw Android `MotionEvent`. Reads `event.historySize` batched samples (`getHistoricalX/Y/Pressure/EventTime`, `getHistoricalAxisValue(AXIS_TILT)`, `getHistoricalAxisValue(AXIS_ORIENTATION)`). Distinguishes `TOOL_TYPE_STYLUS` and `TOOL_TYPE_ERASER`, implements stylus palm rejection (ignores finger pointers when stylus is active), and cancels provisional finger marks on stylus takeover. |
| **Pressure & Tilt Honesty** | `PressureResponse.kt`, `NaturalStrokeInput.kt` | `PressureResponse.contactPressure(pressure, isStylus)` uses real pressure **only** for stylus/eraser contacts and returns constant `1f` for fingers — never fabricates pressure. `NaturalStrokeInput` applies a causal One-Euro filter with a `0.65 dp` soft radial dead-band and a time-domain exponential pressure filter (`tau = 0.037s`). **Gap:** `tilt` and `orientation` are captured and interpolated in `StrokeGeometry.kt`, **but zero brush renderers read them.** |
| **Stroke Geometry** | `StrokeGeometry.kt`, `CatmullRomSolver.kt`, `CubicStrokeSampler.kt` | Catmull-Rom cubic interpolation (`MAX_RENDER_STEP_LENGTH = 4f`, max 32 steps/segment). `calculateDynamicWidth` combines pressure (`0.45..1.20x`) and velocity taper (`-30%` above `3000 px/s`). |
| **Brush Renderers (18 IDs + 4 Tools)** | `Brushes.kt`, `BrushProfiles.kt`, `LineBrushRenderers.kt`, `TexturedBrushRenderers.kt`, `PenStrokeRenderer.kt`, `PressureStrokeRenderer.kt`, `DrawCommandRenderer.kt` | **Pen:** fixed-width midpoint quadratic `Canvas.drawPath`. **Ink:** variable-width filled polygon ribbon. **Calligraphy:** hardcoded `-45°` nib angle (ignores stylus orientation/tilt). **Highlighter:** `42%` alpha stroked path. **Pencil / Crayon / Spray / Stipple / Grain / Sketch:** procedural `canvas.drawCircle` scatter loops (no bitmap dab textures or paper grain). **Paint (`SoftBrushRenderer`):** 3 concentric flat-alpha circles (visible banding). **Airbrush:** `RadialGradient` circle stamp (`11%` alpha). **Hair / Fur:** 3–5 offset stroked `Path` strands. **Rough Pen / Dash / Gear / Saw:** procedural line/pattern renderers. **Blur & Smudge (`ManipulationTools.kt`):** real local-patch `getPixels`/`setPixels` pixel manipulation with `PorterDuff.Mode.SRC`. **Fill (`FloodFill.kt`):** real pixel flood fill. **Eraser:** `PorterDuff.Mode.CLEAR` (hard-clears alpha; ignores brush opacity/softness; also supports stroke-level hit-test erase within the active 20-step session). |
| **Raster Persistence** | `DrawingManager.kt`, `FrameCacheManager.kt` | `DrawingManager.bakeStroke` replays `HistoryItem`s onto a mutable `ARGB_8888` bitmap via `DrawCommandRenderer`, stores it in `FrameCacheManager` (LRU RAM budget `min(48 MiB, maxMemory/8)`), and writes lossless PNGs (`frame_v2_<layer>_frame_<n>.png` or `frame_v2_<layer>_linked_<cel>.png`) via atomic `DurableFile`. |
| **Layer Compositing** | `LayerMatrix.kt` (`LayerCompositor`), `ProjectFrameCompositor.kt` | Composites visible layers sorted by `zIndex` with per-layer `opacity` (`0f..1f`). **Gap:** No blend modes (`Multiply`, `Screen`, `Overlay`, `Add`), no Alpha Lock, no Clipping Masks. |
| **Undo / Redo** | `DrawingManager.kt`, `HistoryItem.kt`, `HistoryItemPainter.kt` | Replays up to `maxHistory = 20` items (`Stroke`, `StrokeBatch`, `SelectionEdit`, `RasterSelection`, `ClearArea`, `ObjectEdit`) onto a base bitmap (`selectionHistoryBudget <= 24 MiB`). **Gap:** `prepareLayerSession` clears both undo and redo stacks whenever the user switches layers or frames. |
| **Playback & Export** | `PlaybackManager.kt`, `ProjectFrameCompositor.kt`, `ProjectExporter.kt` | Live playback and headless export share `ProjectFrameCompositor` and `ActorFrameRenderer`. Export encodes H.264 MP4 + optional AAC audio via `MediaCodec`/`MediaMuxer`. |

---

## 4. Existing Animation and Timeline Capabilities

**Verified Facts:**
- **Frame-by-frame animation:** Individual frame drawing, multi-layer raster stacks, frame insertion/deletion/duplication/reordering (`FrameManager.kt`), linked exposure holds (`CelHoldManager.kt`, `CelExposureIndex.kt`), configurable FPS (`1..30` in `ProjectDocument`), live playback (`PlaybackManager.kt`, `PlaybackClock.kt`).
- **Onion skinning:** Implemented in `StudioState.kt` (`OnionSkinState`), `BufferedDrawingCanvas.kt`, and `CanvasDrawingLayer.kt` with configurable previous/next frame counts (`0..4`), custom before/after tint colors, configurable opacity with distance falloff, and active-layer-only toggle.
- **Rigging, mesh deformation & performances:** Full skeletal hierarchy (`SceneGraph`, `BoneNode`, `HumanSkeleton`, `FourLeggedSkeleton`, `ScratchSkeleton`/`custom-v1`), 2-bone IK & FABRIK (`TwoBoneIk.kt`, `Fabrik.kt`), cutout mesh skinning (`ArtworkSkin`, `SkinDeformation.kt`, up to 4 bone influences per cutout, 16,384 vertex budget), artwork variant swaps (`ActorArtworkKey`), pose keys (`ActorPoseKey`), rotation curves (`RotationCurve`), root motion (`RootMotionCurve`), camera shots including actor-follow (`CameraShot`, `ActorFollowCamera`), and mixed rigged + raster compositing (`ProjectFrameCompositor`).
- **Sflip native automation bridge:** `KinetiFrameProductionPlanImporter` + `KinetiFrameRiggedActorAdapter` now support importing frame-by-frame, rigged-only, and mixed rigged + raster scenes with custom joint IDs, immutable revisions, and save/reopen verification (CI run `47425123185`, 320 suites, 1,400 tests passed).

---

## 5. Missing Features and Limitations

**Verified Facts (from source inspection):**
1. **Painterly brush quality gaps:** No bitmap tip stamping, no paper/canvas grain modulation, no watercolor wet-edge/pigment-mixing brush, no charcoal/dry-media tooth brush, no pressure-to-opacity/flow dynamics, no user-editable brush studio parameters (spacing, scatter, taper in/out, hardness, pressure/tilt curves).
2. **Unused stylus telemetry:** `TouchPoint.tilt` and `TouchPoint.orientation` are captured from `MotionEvent` but ignored by all 18 brush renderers.
3. **Alpha-aware soft erasing:** `DrawCommandRenderer` forces `PorterDuff.Mode.CLEAR` with `alpha = 0`, preventing soft/textured/partial-opacity erasing.
4. **Layer compositing limitations:** No blend modes (`Multiply`, `Screen`, `Overlay`, `Add`), no Alpha Lock, no Clipping Masks, no layer folders/groups.
5. **Undo/redo fragility:** Capped at 20 steps and wiped on every frame or layer switch (`DrawingManager.prepareLayerSession`).
6. **Timeline / X-sheet ceiling mismatch:** `CelExposureIndex.validate` enforces `totalFrames in 1..1000`, which conflicts with `KinetiFrameProductionPlanImporter.MAX_IMPORT_FRAMES = 10_000` for any linked-cel project exceeding 1,000 frames. No vertical X-sheet view, no animation keyframes/breakdowns/in-between tags, no easing curve editor for timeline layers.
7. **Input latency:** Compose `Canvas` redraws on the standard UI frame pipeline; `predictedTouchPoint` is disabled (`FreehandStrokeInput.kt:100`) because raw unconditioned prediction caused nib jitter. No Android front-buffered low-latency rendering path.
8. **AI image generation still wired in Sflip:** `ProductionPlanArtworkMaterializer.kt` (`RemoteAiCelImageGenerator`) and its button in `MainActivity.kt` still perform remote text-to-image cel generation and must be removed in Phase 2.
9. **No automated visual continuity QA:** `SEMANTIC_VISUAL_QA` is `NOT_IMPLEMENTED`.
10. **No physical CMF Phone 1 validation:** All current test evidence is CI JVM/Robolectric; real touch/stylus latency, Mali-G615 rendering, 6 GB RAM pressure, thermal throttling, and MP4 export on CMF Phone 1 remain unverified.

---

## 6. Brush-Engine Technology Comparison

| Criterion | `libmypaint` (C) | `Nanquim` (C++17 / GLES 3.1 / Vulkan) | `ProCraft` (Rust / GPU) | `AndroidX Ink` (Jetpack) | **Enhanced Native KinetiFrame Engine (Kotlin + Optional C++/GLES Tile Backend)** |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **License (Verified)** | **ISC** (permissive) | **MIT** (permissive) | **MIT OR Apache-2.0** (permissive) | **Apache-2.0** (permissive) | **Apache-2.0** (matches KinetiFrame) |
| **Raster Painting Quality** | Excellent organic dab math (watercolor, dry, smudge, color dynamics); no built-in GPU renderer. | Very high: tiled GPU canvas, stamps, textures, charcoal, airbrush, smudge, fill, `.brush`/`.brushset` import. | High: GPU-accelerated raster painting, pressure/tilt brushes. | **Vector/triangle-mesh strokes internally**; great for crisp ink/handwriting, not a wet-pigment/smudge raster paint engine. | Currently basic procedural circles/paths; can reach high quality by adding bitmap tip stamps, paper grain, pressure/tilt/opacity dynamics, and tiled GPU/Skia rendering. |
| **Pressure & Tilt Handling** | Native pressure, x/y tilt, speed, direction, barrel rotation. | Native Android stylus pressure, tilt, orientation. | Native pressure & tilt. | Native pressure, tilt, orientation, low-latency prediction. | Pressure/tilt/orientation already captured in `FreehandStrokeInput.kt`; only brush renderers need to consume them. |
| **Android Integration** | Requires Android NDK + CMake + cross-compiling `json-c` + custom JNI surface/tile renderer. | Native Android app (NDK 28 + CMake + Compose + Kotlin JNI facade), but structured as a standalone app, not a drop-in library. | Requires Rust `cargo-ndk` toolchain + JNI bridge; high build complexity on CI & phone-only workflow. | Trivial Gradle dependency; official Jetpack low-latency support. | Zero new native toolchains required for Phase 2 (pure Kotlin + Android Skia/Hardware `Canvas`/`RuntimeShader` AGSL on API 33+, Android 16). |
| **Performance & Memory (CMF Phone 1, 6 GB RAM)** | Fast CPU C math; memory depends on host tile manager. | Tiled GPU canvas is memory-efficient for large canvases; requires GLES/Vulkan context management. | Fast Rust GPU engine; adds Rust runtime + native binary complexity. | Very fast for ink strokes; vector mesh memory grows with stroke count unless rasterized to cels. | Bounded by `FrameCacheManager` (48 MiB LRU); adding dirty-rect incremental baking + cached stamp bitmaps keeps RAM low and avoids full-bitmap history replays on every stroke. |
| **Compatibility with KinetiFrame** | Medium: requires bridging `MyPaintSurface` to KinetiFrame's per-frame `FrameCacheManager`, `HistoryItem`, and `ProjectFrameCompositor`. | Low as drop-in (separate document/layer/engine architecture), **High as architectural reference** for tiled C++/Vulkan rasterization & brush-editor design. | Low as drop-in (Rust app engine), Medium as reference. | High for low-latency ink preview only; poor fit for smudge/blur/watercolor/textured raster cels. | **Direct native fit**: preserves KinetiFrame's `FrameCacheManager`, `CelExposureIndex`, `ActorArtworkStore`, `ProjectFrameCompositor`, and Robolectric testability. |

### Recommended Brush-Engine Architecture (**Recommendation**)
**Do NOT blindly integrate `ProCraft`, `Nanquim`, or `libmypaint` as monolithic dependencies right now.**
Instead, adopt a **two-stage pragmatic architecture** tailored to KinetiFrame and CMF Phone 1 (Android 16):

1. **Stage A (Immediate, Phase 2–3 — Pure Kotlin + Android Skia / AGSL `RuntimeShader` inside KinetiFrame's drawing layer):**
   - Introduce a unified **Stamp/Dab Raster Brush Engine** (`RasterDabBrushEngine`) operating on `ARGB_8888` cel bitmaps with dirty-rect invalidation:
     - **Bitmap Brush Tips & Paper Grain:** Pre-baked alpha-mask dab textures (pencil graphite tooth, charcoal dry grain, bristle cluster, soft Gaussian falloff, watercolor edge/bloom mask, custom stamps) modulated by world-space tileable paper grain (`BitmapShader` / `ComposeShader`).
     - **Full Stylus Dynamics:** Wire the already-captured `TouchPoint.tilt`, `TouchPoint.orientation`, `pressure`, and `velocity` into per-dab size, opacity/flow, scatter, rotation, aspect ratio (tilt-flattening for pencil/charcoal/calligraphy), and start/end tapering.
     - **Alpha-Aware Soft Erasing:** Replace hard `PorterDuff.Mode.CLEAR` with `PorterDuff.Mode.DST_OUT` modulated by dab alpha/opacity so any brush tip (soft airbrush, textured pencil, hard ink) works as an alpha-aware eraser.
     - **Incremental Dirty-Rect Baking & Layer Blend Modes:** Bake strokes incrementally onto the active cel bitmap instead of replaying 20 full strokes on every pen-up, and add `BlendMode` (`SRC_OVER`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `PLUS`), `alphaLock`, and `clippingMask` to `Layer` and `LayerCompositor`.
     - **Persistent Per-Session Undo Snapshots (Tile/Dirty-Rect Diffs):** Store compressed dirty-rect pixel diffs (bounded by RAM budget) so undo survives layer/frame switches.
2. **Stage B (Optional Future Upgrade if CPU/Skia Bottlenecks on 4K Canvases — Inspired by `Nanquim` & `libmypaint`):**
   - If real CMF Phone 1 profiling shows CPU/Skia dab-stamping frame drops at 1080p/4K with large brushes (>150 px), introduce an optional NDK C++17 / Vulkan (or GLES 3.1) tiled dab rasterizer (referencing `Nanquim`'s tiled canvas architecture and `libmypaint`'s ISC-licensed dab dynamics math) behind the same Kotlin `BrushRenderer` interface — without changing KinetiFrame's project/cel/compositor contract.

---

## 7. Animation Architecture Recommendations

**Recommendations (building on verified KinetiFrame foundations):**
1. **Fix the 1,000-frame `CelExposureIndex` ceiling:** Lift or segment `CelExposureIndex.validate`'s `1..1000` cap (or formalize scene-segment stitching) so long-form projects match the timeline capacity cleanly without runtime failure.
2. **True X-Sheet & Keyframe Semantics:** Add frame-role tags (`KEY`, `BREAKDOWN`, `INBETWEEN`, `HOLD`) to timeline metadata so animators (and future in-between assistance) can distinguish keys from breakdowns and holds without altering pixel storage.
3. **Frame-by-Frame + Rigged Hybrid Ergonomics:** Keep rigging complementary to drawn art: allow baking a rigged actor's silhouette/guide onto a reference layer for hand-drawn Sakuga/FX overlays (smoke, fire, water, cloth secondary motion) while keeping the actor placement live and editable.
4. **Layer Compositing Upgrades:** Add layer blend modes, Alpha Lock, and Clipping Masks directly in `core/document/AnimationModels.kt` (backward-compatible default `NORMAL` / `false`) and `LayerCompositor` + `ProjectFrameCompositor` so live preview and MP4 export stay 100% identical.
5. **Memory-Safe Long-Form Checkpoints:** Implement scene-level checkpoints (manifest + cel checksums + actor revision pins) so multi-scene productions on 6 GB RAM never hold more than one active scene in RAM.

---

## 8. AI Animation Technologies and Mobile Feasibility

All four requested technologies were audited against primary repositories and literature. **Every model is evaluated strictly as an opt-in assistive tool for editable native artwork — never a replacement for hand-drawn cels or rigging.**

| Technology | Primary Function | License (Verified) | Model Size / Footprint | Desktop VRAM / Compute | CMF Phone 1 Feasibility (Dimensity 7300 / 6 GB RAM) | Verdict |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **RIFE** (`Soooda/RIFE`, `hzwer/Practical-RIFE`, `nihui/rife-ncnn-vulkan`) | Optical-flow intermediate frame interpolation (in-between preview / smooth timing assist) | **MIT** | ~50–200 MB (FP32); compact FP16/NCNN models (~10–40 MB depending on v4.x lite variant) | 4–8 GB desktop GPU (FP32 1080p); **already runs on mobile Vulkan via `ncnn`** | **VIABLE (Recommended candidate).** Runs on Arm Mali-G615 MC2 via Vulkan (`ncnn`) or LiteRT/NeuroPilot (NPU 655) at 540p–720p for single-pair in-between drafts on user-drawn cels. Outputs editable raster cel bitmaps. | **Investigate & prototype in Phase 4+ (opt-in downloadable model)** |
| **SAIN** (`none-master/SAIN`, ACM MM 2024) | Sketch-aware 2D animation line-art in-betweening (U-Transformer + region/stroke cues) | **MIT** | ~Hundreds of MB to 1–2 GB (research PyTorch checkpoint) | ~4–6 GB VRAM (FP32 inference) | **PARTIAL / RESEARCH ONLY.** Not Android-ready out of the box; requires ONNX→LiteRT conversion, INT8/FP16 quantization, and 512px tiled inference testing on NPU 655 / Mali-G615 before viability can be claimed. | **Defer until quantized LiteRT/ONNX export is proven** |
| **AniDoc** (`yihao-meng/AniDoc` / `robbyant-research/AniDoc`, CVPR) | Reference-guided sketch colorization & in-betweening built on **Stable Video Diffusion (`img2vid-xt`)** + ControlNet + CoTracker | **Apache-2.0 code** (underlying SVD weights carry separate restrictive/non-permissive terms) | Multi-GB diffusion checkpoints (SVD + ControlNet + CoTracker) | **~14 GB VRAM** inference | **NOT VIABLE & EXCLUDED.** Exceeds CMF Phone 1's 6 GB total shared RAM by >2x, AND relies on Stable Video Diffusion (generative image/video diffusion). | **Reject** |
| **ToonCrafter** (`Doubiiu/ToonCrafter`) | Generative cartoon video diffusion interpolation between two keyframes | **Apache-2.0** | **~10.5–12.2 GB** (`model.ckpt` ~10.5 GB + `sketch_encoder.ckpt` ~1.46 GB) | **12–24 GB VRAM** (512×320, 16 frames) | **NOT VIABLE & EXCLUDED.** Impossible on 6 GB RAM phone (storage + RAM OOM), AND is a generative diffusion model. | **Reject** |

### Other Lightweight, Non-Generative AI Assistants Worth Evaluating (Hypotheses — Require Prototyping)
- **Line-art cleanup & gap-closing (classical CV + tiny U-Net <20 MB, LiteRT/NPU 655):** Morphological thinning, anti-alias normalization, and small-gap closure to improve `FloodFill` flatting on hand-drawn sketch layers.
- **Region-correspondence flat-coloring assist (classical superpixel/optical-flow tracking or lightweight <30 MB LiteRT correspondence model):** Propagates user-painted flat colors from Frame $N$ to Frame $N+1$ onto an editable color layer (no diffusion, deterministic fallback).
- **Automated animation continuity & visual QA (non-generative):** Classical perceptual metrics (SSIM/LPIPS-lite, palette histogram drift, bounding-box/centroid flicker, alpha/exposure-hold verification) running on `ProjectFrameCompositor` outputs — zero heavy model required, works 100% offline.

---

## 9. Explicit Exclusion of AI Image Generation

**Policy (Verified & Mandatory):**
- Sflip **must NOT** implement, integrate, download, bundle, or depend on:
  - Local or remote AI image generation (text-to-image or image-to-image).
  - Stable Diffusion, Stable Video Diffusion, Flux, or equivalent generative image/video models (`AniDoc`, `ToonCrafter`, etc.).
  - AI-generated characters, model sheets, poses, backgrounds, props, or finished cel artwork.
- **Required cleanup identified in current codebase (Verified Fact):**
  - `app/src/main/java/com/sarim/frameoverlay/parser/ProductionPlanArtworkMaterializer.kt` currently contains `RemoteAiCelImageGenerator` (calling Gemini, OpenAI Images, and OpenRouter image-generation endpoints).
  - `app/src/main/java/com/sarim/frameoverlay/MainActivity.kt` currently exposes the `"Materialize Pending Cel Briefs (AI Image)"` button.
  - **Action for Phase 2:** Remove `RemoteAiCelImageGenerator` and the AI image-generation UI button completely, while preserving `bindUserImageToCel` (user-created/imported original raster artwork with SHA-256 provenance and checkpoints) and keeping the app 100% functional with zero AI models installed.

---

## 10. CMF Phone 1 Hardware Compatibility Assessment

**Target Hardware (Verified Specs):**
- **SoC:** MediaTek Dimensity 7300 (4× Cortex-A78 + 4× Cortex-A55)
- **GPU:** Arm Mali-G615 MC2 (supports Vulkan 1.3 and OpenGL ES 3.2)
- **NPU:** MediaTek NPU 655 (6th-gen APU, mixed-precision INT8/INT16/FP16)
- **RAM:** 6 GB LPDDR4X/5 shared across Android 16 OS + Compose UI + frame caches + ML runtime
- **OS:** Android 16

| Dimension | Assessment for Sflip on CMF Phone 1 | Status |
| :--- | :--- | :--- |
| **Android ML Runtimes** | **LiteRT (formerly TFLite) + MediaTek NeuroPilot Accelerator** is the primary NPU 655 acceleration path; **ncnn + Vulkan** or **LiteRT GPU delegate** targets Mali-G615 MC2; **XNNPACK** provides CPU fallback. Do **not** assume Qualcomm QNN/Hexagon delegates work. | Verified Fact (ecosystem) / Unknown (on-device perf) |
| **RAM & Peak Memory** | With 6 GB total RAM, app RSS should stay **≤ 1.2–1.5 GB** to avoid Android LMK kills. A single 1920×1080 `ARGB_8888` bitmap is ~8.3 MB. Keep `FrameCacheManager` ≤ 48 MiB, `ActorFrameRenderer` cache ≤ 24 MiB, and any optional ML model runtime peak ≤ 250–400 MB (unloaded immediately after inference). | Verified Math / Hypothesis |
| **Model Storage Budget** | Core APK must bundle **0 MB** of AI models. Optional downloadable assistive models (e.g., RIFE-lite or line-cleanup U-Net) should be **≤ 50–100 MB** each, stored in app-private storage with SHA-256 verification and user-triggered delete. | Recommendation |
| **Inference Speed & Thermals** | Sustained NPU/GPU inference during batch interpolation will heat a thin mid-range phone. Run assistive inference strictly **on-demand per frame pair** (or background chunked with thermal-status polling via `PowerManager.getCurrentThermalStatus()`), never continuously during drawing. | Recommendation / Unknown (needs device profiling) |
| **Battery & Offline Operation** | Core drawing, timeline, rigging, playback, and MP4 export must work 100% offline with zero AI models installed and minimal wake/GPU overhead. | Mandatory Requirement |

---

## 11. Licensing and Dependency Risks

| Component / Candidate | License | Risk Level | Notes |
| :--- | :--- | :--- | :--- |
| **KinetiFrame (pinned submodule)** | Apache-2.0 | Low | Already integrated; preserve SPDX headers and `THIRD_PARTY_NOTICES.md`. |
| **RIFE (`hzwer/Practical-RIFE`, `nihui/rife-ncnn-vulkan`)** | MIT (code) / BSD-3 (`ncnn`) | Low–Medium | Verify exact license of any specific pre-trained RIFE v4.x weight file before bundling/downloading. |
| **SAIN** | MIT | Medium | Verify dataset/weight redistribution terms before any deployment. |
| **AniDoc** | Apache-2.0 (code) + SVD weights | **High (Rejected)** | SVD weights carry non-permissive commercial/redistribution restrictions and fail hardware + no-diffusion policy. |
| **ToonCrafter** | Apache-2.0 | **High (Rejected)** | Fails hardware (12–24 GB VRAM) and no-diffusion policy. |
| **`libmypaint` (if ever used in Stage B)** | ISC | Low | Permissive; `json-c` is MIT; must avoid GPL-licensed third-party `.myb` brush packs unless cleanly separated. |
| **`Nanquim` (architectural reference)** | MIT | Low | Safe reference; retain attribution if any code is adapted. |
| **MediaTek NeuroPilot / LiteRT** | Apache-2.0 (LiteRT) / MediaTek SDK terms | Medium | Use Google's public LiteRT NeuroPilot Accelerator distribution rather than proprietary NDA-gated blobs. |

---

## 12. Prioritized Implementation Roadmap

1. **Phase 2 — Core Raster Brush Engine Upgrade & AI Image-Gen Removal (Highest Priority):**
   - Remove `RemoteAiCelImageGenerator` and the AI image-generation UI button from Sflip while keeping user asset import and provenance intact.
   - Upgrade KinetiFrame's brush engine: wire `TouchPoint.tilt` and `TouchPoint.orientation` into brush dynamics, add bitmap tip textures + world-space paper grain (Pencil, Charcoal, Ink, Hard/Soft Paint, Watercolor-like wet-edge, Airbrush grain, Stamp), add pressure-to-opacity/flow and taper controls, and upgrade Eraser to alpha-aware `DST_OUT` soft/textured erasing.
   - Add automated brush rasterization, dynamics, alpha-erase, and save/reopen pixel tests.
2. **Phase 3 — Layer Compositing, Persistent Undo & Timeline/X-Sheet Hardening:**
   - Add layer `BlendMode` (`Multiply`, `Screen`, `Overlay`, `Add`), `Alpha Lock`, and `Clipping Mask` to `Layer`, `LayerCompositor`, and `ProjectFrameCompositor`.
   - Replace session-wiped 20-step history with bounded dirty-rect pixel diffs that survive layer/frame switches.
   - Resolve the `CelExposureIndex` 1,000-frame limit and add X-sheet key/breakdown/in-between tags.
3. **Phase 4 — Native Animation Quality & Continuity QA Pipeline (Non-Generative):**
   - Implement `NativeAnimationQualityAnalyzer` over `ProjectFrameCompositor` frames: check character palette/identity drift, frame-to-frame flicker/displacement, exposure timing, missing assets, and layer/cel integrity, with strictly separated outcome statuses.
4. **Phase 5 — Opt-In Mobile AI Assistance Evaluation (CMF Phone 1 Hardware-Gated):**
   - Prototype an optional, downloadable, non-generative **RIFE-lite (`ncnn` Vulkan)** single-pair in-between preview generator outputting editable raster cels, gated on thermal/memory checks and verified on physical CMF Phone 1 hardware.
   - Evaluate lightweight (<30 MB) line-art gap-closure / flat-coloring assistance on LiteRT + NPU 655.
5. **Phase 6 — Physical CMF Phone 1 Validation & Production Polish:**
   - Measure real touch/stylus latency, frame-rate stability, 6 GB RAM headroom, thermal throttling, save/recovery, and H.264/AAC MP4 export on CMF Phone 1.

---

## 13. Tests Required to Prove Functionality

Every automated test runs in CI (`gradle verify :app:assembleDebug --stacktrace --no-daemon`) with Robolectric `@GraphicsMode(NATIVE)` where bitmap/canvas verification is required. **Automated CI tests prove algorithmic and persistence correctness; they are NEVER claimed as physical CMF Phone 1 validation.**

1. **Genuine raster pixel output:** Assert that drawing with each brush type (`Pencil`, `Ink`, `Soft Paint`, `Watercolor`, `Charcoal`, `Airbrush`, `Stamp`) modifies actual `ARGB_8888` pixels on the target cel bitmap with non-uniform textured alpha/luminance (not blank or flat-solid geometric placeholders).
2. **Brush dynamics (pressure, tilt, orientation, opacity, size, taper):** Feed synthetic `TouchPoint` streams with real varying pressure (`0.1..1.0`), tilt (`0..1.2 rad`), orientation, and velocity; assert resulting stroke width, opacity, and tilt-flattened footprint respond deterministically, and finger contacts (`isStylus = false`) never fabricate pressure.
3. **Alpha-aware erasing:** Draw opaque/semi-transparent pixels, erase with partial-opacity soft eraser (`DST_OUT`), assert alpha decreases proportionally without zeroing untouched pixels or corrupting lower layers.
4. **Raster persistence across save/reopen:** Bake strokes to `FrameCacheManager`, save via `ProjectSaver`, reopen via `ProjectOpener` into a fresh `FrameCacheManager`, and assert pixel-identical cel restoration.
5. **Layer compositing & blend modes:** Composite stacked layers with `opacity`, `Multiply`, `Screen`, `Alpha Lock`, and `Clipping Mask` in both `LayerCompositor` and `ProjectFrameCompositor` and verify exact expected RGB/alpha outcomes.
6. **Undo & redo integrity:** Perform multi-stroke, smudge, fill, and selection edits across layer/frame switches; undo and redo and verify exact pixel restoration.
7. **Onion skinning:** Verify `BufferedDrawingCanvas` / onion-skin frame resolver fetches exact `currentFrame - k` and `currentFrame + k` bitmaps (and respects `activeLayerOnly` and `0..4` depth bounds).
8. **Timeline & held exposures:** Verify frame insert/delete/duplicate/reorder and `CelExposureIndex` linked holds render the held drawing across the exact exposure span and detach cleanly on edit.
9. **Animation playback & mixed rigged + drawn scenes:** Composite sequential frames with `ProjectFrameCompositor` and verify changing artwork across frames plus simultaneous rendering of rigged actors (`ActorFrameRenderer`) and hand-drawn raster cels.
10. **Export timeline fidelity:** Verify `ExportTimeline` frame count, FPS, camera shots, and audio placement alignment match the saved `ProjectDocument`.
11. **AI-assisted editability & zero-AI baseline:** Verify any future assistive operation writes standard editable raster cels (never locked/baked proprietary blobs) and that the entire studio test suite passes with zero AI models installed.

---

## 14. Unresolved Technical Questions

1. **CMF Phone 1 touch/stylus digitizer characteristics (Unknown):** Does the user's CMF Phone 1 workflow use finger touch only, passive capacitive stylus, or an active USI/Bluetooth stylus? (Determines whether tilt/pressure UX needs optional velocity-based taper defaults for finger users without fabricating fake stylus pressure.)
2. **Skia / AGSL `RuntimeShader` performance on Mali-G615 MC2 (Unknown):** At 1920×1080 with 120 px textured/watercolor dab stamps at 120 Hz input polling, what is the actual per-frame bake time on CMF Phone 1 before deciding whether Stage B (C++/Vulkan tiled backend) is needed?
3. **Android 16 front-buffered low-latency rendering (`androidx.graphics:graphics-core` `CanvasFrontBufferedRenderer`) compatibility with Compose + KinetiFrame's `CanvasDrawingLayer` (Unknown):** Needs spike testing on Android 16 hardware to verify whether front-buffered preview eliminates visible pen lag without breaking zoom/pan/rotation matrix alignment.
4. **RIFE-lite `ncnn` Vulkan latency & visual quality on 2D anime line art (Unknown):** Optical-flow models can produce ghosting on large anime motion arcs (e.g., fast smears or 2s/3s spacing). Needs visual inspection on real hand-drawn animation frames before exposing as a user-facing tool.
5. **Upstream KinetiFrame submodule modification policy (Unknown / Decision Needed):** Upgrading `Layer` blend modes, `BrushRenderers`, and `CelExposureIndex` lives inside `KinetiFrame/modules/*`. Should those upgrades be maintained via Sflip's Gradle source overlay (like `sflip-audio-policy.gradle.kts`), a forked KinetiFrame branch pinned by Sflip, or upstream PRs to KinetiFrame?


---

## 15. Mandatory Product Requirement — Human-Style Automatic Raster Brush Drawing

**User-confirmed product requirement (2026-12-05; mandatory, not optional):**

Sflip's automatic animation system must draw artwork in the manner of a human 2D animator using brush tools. It must not merely construct vector paths, geometric primitives, skeletons, meshes, or move a static image. This requirement governs the architecture, implementation priorities, acceptance tests, and future feature decisions.

### 15.1 Required output contract

- The final artwork is genuine raster-painted pixel content stored in Sflip/KinetiFrame's normal editable raster layers and cels.
- Each frame whose pose, silhouette, visible anatomy, expression, clothing, hair, or other artwork changes must contain actual raster artwork for that frame. Empty timeline slots, a vector-only scene graph, or a transformed copy of one flattened still image do not satisfy the requirement.
- Automatic output must remain editable frame by frame: the user can open a cel, repaint, erase, recolor, undo/redo, save, close, reopen, and continue editing it.
- Static-image panning/zooming, vector-only animation, or rig transforms alone must never be presented as completed frame-by-frame drawing.

### 15.2 One shared manual/automatic brush engine

**Recommendation (mandatory architecture direction):** manual drawing and automatic drawing must call the same raster brush/rendering implementation and write through the same cel persistence/compositing path. Do not create a separate "AI preview" renderer whose result cannot be edited in the native canvas.

The automatic drawing agent/virtual brush controller must be able to select and configure the same brush presets available to the user, then submit stroke samples/dabs to the real raster renderer. Brush controls should include, as supported by the selected renderer:

- Brush preset and bitmap tip/alpha mask or texture.
- Color, size, opacity/flow, spacing, rotation, aspect ratio, hardness and scatter.
- Stroke path/sample positions, direction, speed and smoothing.
- Pressure, tilt and orientation only when the input source actually supplies them; automated drawing may deliberately specify drawing dynamics as authored parameters, but must not misrepresent them as physical stylus telemetry.
- Start/end taper, stabilization, texture/grain, blending and eraser behavior.

Target brush families: pencil/sketch, variable-width ink with taper, hard and soft paint, watercolor-like translucent textured brush, charcoal/dry media, airbrush/grain, texture/stamp, alpha-aware eraser, smudge and blur. These are desired capabilities; the existing audit's verified procedural renderers do not yet prove studio-grade painterly quality.

### 15.3 Separate drawing intelligence from brush rendering

A brush engine renders marks; it does not invent convincing anatomy or decide what a new pose should look like. Sflip therefore needs two cooperating subsystems:

1. **Animation/drawing intelligence:** interprets the user's action and supplied artwork/references; plans staging, anatomy, pose, perspective, arcs, spacing, occlusion, silhouette changes, key poses, breakdowns, in-betweens, cleanup and coloring.
2. **Virtual brush controller + raster renderer:** converts the drawing plan into brush selections and stroke/dab operations, renders them as actual pixels, and commits those pixels into editable cels.

The drawing-intelligence system must use artwork and references supplied, drawn, or imported by the user. If the requested view, hidden anatomy, new character design, or major pose cannot be reliably derived from supplied material, it must request an additional user drawing/reference or clearly mark the frame for manual completion. It must not invent standalone artwork through a prohibited image-generation model.

### 15.4 Frame-by-frame production stages

The intended production path is:

1. User supplies/draws/imports character artwork and references.
2. Motion planner converts the requested action into timing, staging, key poses and breakdowns.
3. Rough-drawing stage paints actual raster strokes for the required poses.
4. In-between stage creates additional drawings from the supplied key poses using deterministic drawing methods and/or permitted non-generative animation assistance where validated.
5. Cleanup/inking stage repaints/refines strokes using the shared brush engine.
6. Coloring/shading assistance operates on the user's existing artwork and editable layers.
7. Continuity QA checks silhouette, anatomy, proportions, line quality, palette, motion and frame-to-frame flicker.
8. Each accepted frame is committed as a normal editable raster cel and can be manually corrected.

When a limb becomes occluded, the character turns, perspective changes, or anatomy/silhouette changes substantially, the system must be capable of producing a new drawing rather than relying on optical flow or moving existing parts. Rigging, motion curves, vectors and meshes may be used as optional guides or deformation aids, but they are not the final artwork and cannot replace brush-based redraw when redraw is required.

### 15.5 Acceptance tests (must be added before declaring this feature complete)

1. **Shared engine contract:** prove that manual and automatic brush operations use the same brush renderer, brush presets, raster target and persistence route.
2. **Actual pixel output:** execute an automatic brush operation and assert that the destination cel's raster pixels/alpha change as expected; a command dispatch or vector path alone is insufficient.
3. **Brush variety:** verify textured/non-uniform raster output for representative pencil, ink, paint, dry-media, airbrush and stamp presets; verify eraser/smudge/blur modify raster pixels correctly.
4. **Dynamics:** verify size/opacity/flow/taper/texture parameters affect raster output. Physical pressure/tilt must only be read from real stylus input; programmatic brush dynamics are separate authored controls.
5. **Independent frame artwork:** choose an action with visibly different poses and verify changed poses have actual frame raster content, not only shared exposure references or transformed still artwork.
6. **Save/reopen/edit:** save the generated cels, reopen the project in a fresh session, repaint/erase one generated frame, undo/redo, and verify the result persists.
7. **Timeline/export fidelity:** playback and exported video must display the same painted frame sequence stored in the editable project.
8. **Failure honesty:** distinguish brush command dispatched, rasterization completed, pixels changed, intended drawing produced, and animation visually accepted. A lower-level success must not be reported as proof of a higher-level result.

### 15.6 Relationship to AI and other constraints

- This requirement does **not** authorize local or remote AI image generation, text-to-image, image-to-image, Stable Diffusion/equivalent generative image models, or AI-generated standalone characters, poses, backgrounds, props or artwork. The explicit exclusion in Section 9 remains authoritative.
- Permitted animation-assistance models may assist with interpolation, correspondence, cleanup, coloring, or analysis only when they operate on user-supplied/drawn/imported artwork and their output remains editable raster cels.
- OnnxStream, ONNX Runtime, RIFE, SAIN and other candidates are runtime/research options only; none is presumed capable of human-quality brush drawing or proven compatible/performant on CMF Phone 1.
- The core brush editor and manual frame-by-frame workflow must work offline without any AI model installed.
- Existing rigging is complementary; final output must satisfy the raster brush requirement.

### 15.7 Implementation priority and status

- **Priority:** This requirement is a core product acceptance criterion and must be included in Phase 2+ implementation planning, not deferred as cosmetic polish.
- **Current status:** **NOT IMPLEMENTED / NOT VERIFIED as an end-to-end automatic human-style raster drawing capability.** The audit above verifies a native raster pipeline and procedural brush renderers, but those facts do not prove that an automatic drawing agent can create convincing human-quality artwork through those brushes.
- **Next engineering work:** first strengthen and test the shared painterly raster brush engine; then define the virtual brush command contract; then implement pose/drawing intelligence that emits brush operations; finally validate frame-by-frame raster persistence, editability and visual quality.
