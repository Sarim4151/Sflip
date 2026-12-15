# Sflip — Phase 1 Native Raster Brush & Animation Architecture Audit

**Repository:** `Sarim4151/Sflip`  
**Branch:** `main`  
**Audited source baseline:** `64f005004f0f95edd9cbf256c5ad2a37cc360e6d`  
**KinetiFrame submodule path:** `KinetiFrame`  
**Pinned KinetiFrame revision:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb`  
**Upstream version lineage:** KinetiFrame 0.1.1 release line; the Sflip pin is the later merge commit for PR #103, not the exact `v0.1.1` tag object. The immutable submodule SHA above is authoritative.  
**Target:** Nothing CMF Phone 1, Android 16, MediaTek Dimensity 7300, Mali-G615 MC2, MediaTek NPU 655, 6 GB RAM.  
**Product:** Native Android 2D animation studio; FlipaClip automation permanently removed.

## Evidence labels

- **VERIFIED:** Directly inspected in the pinned source, Sflip source, CI XML reports/logs, or official upstream documentation.
- **RECOMMENDATION:** Proposed engineering direction, not an implemented capability.
- **HYPOTHESIS:** Plausible but not yet measured on the CMF Phone 1.
- **UNKNOWN / NOT ASSESSABLE:** Requires additional source, device, visual, or licensing evidence.

This audit supersedes older statements in this document and older project documents whenever they conflict with the current source baseline or the user's latest product requirements.

---

## 1. Executive findings

### What is genuinely present

1. **KinetiFrame's main studio does create real raster artwork.** Its normal drawing path samples Android pointer/stylus events, builds drawing commands, then `DrawingManager` renders committed strokes onto mutable `ARGB_8888` layer/frame bitmaps through `DrawCommandRenderer` and stores them in `FrameCacheManager`. The final committed mark is not a permanently stored vector path.
2. **KinetiFrame's main studio and Sflip's newer raster pad use different brush renderers.** KinetiFrame uses its own `BrushRenderers` family; Sflip's `RasterDabBrushEngine` uses cached bitmap alpha-mask dabs, paper grain, pressure/velocity dynamics and raster manipulation. The Sflip engine is used by a dedicated cel-painting dialog, not yet unified with KinetiFrame's main studio renderer.
3. **The Sflip cel-painting dialog is a real raster drawing surface.** It reads Android `MotionEvent` samples, calls `renderStrokeToCel`, updates a frame-cache bitmap, and saves a PNG raster cel into the production plan. Robolectric Compose tests exercise input, pixel changes, undo/redo, save output and stylus/finger pressure policy.
4. **The animation planner schedules drawings; it does not draw missing drawings.** `AutomaticFrameScheduler` creates frame roles and cel/exposure plans for key poses, breakdowns, in-betweens, secondary motion and holds. Missing artwork is explicitly returned as `missingArtworkRequirements`; the native pipeline blocks until those cels have user-supplied/imported or manually painted artwork.
5. **The automatic frame-by-frame drawing agent does not exist yet.** There is no verified virtual-brush controller that turns pose/anatomy plans into brush commands and commits new raster pixels for every changed pose.
6. **A prohibited image-generation path remains wired into the current app UI.** `MainActivity` includes `NativeAiStudioCard`; that card constructs cloud Gemini, OpenAI Images and OpenRouter image-generation providers and exposes `FrameByFrameCelMaterializer`. This conflicts with the user's latest explicit no-image-generation rule and must be removed or disabled in a separately scoped implementation change. It is not silently changed by this audit.
7. **CI passed for the source baseline.** GitHub Actions run `47548752247` completed successfully. The downloaded report archive contains 331 XML result files: 1,443 tests, 0 failures, 0 errors, 0 skipped (KinetiFrame 1,080; Sflip app 363). The report ZIP and APK artifact ZIP passed archive integrity checks. This is CI evidence only, not physical-device or human visual validation.

### Highest-priority architectural conclusion

**RECOMMENDATION:** Keep KinetiFrame's project, cel, timeline, compositing, persistence and export architecture. Unify the Sflip bitmap-dab raster engine with the main KinetiFrame drawing path, then expose that same renderer to both manual input and an automatic virtual-brush controller. Build drawing intelligence separately from brush rendering. The automatic system must create actual editable raster frames; vector paths, meshes, skeletons and transforms may only be guides or secondary aids.

---

## 2. Verified repository and dependency architecture

### Sflip application

**VERIFIED —** `settings.gradle.kts` includes `:app`, `:kinetiframe-app`, and KinetiFrame's `:core`, `:engine`, `:data`, `:media`, `:actors`, `:studio`, `:presentation`, and `:designsystem` modules from the pinned `KinetiFrame/modules/*` submodule directories.

**VERIFIED —** `app/build.gradle.kts` identifies package namespace `com.sarim.frameoverlay`, min SDK 29, target SDK 36, compile SDK 37, Java 17 and Compose. It depends on the KinetiFrame app wrapper and native core/data/studio modules.

**VERIFIED —** `.gitmodules` points to `https://github.com/DonnC/kinetiframe.git`; Sflip's gitlink is pinned to `397376bbcb2431b4493fd7748c3f4f9cf65103eb`. The pinned commit is a merge of KinetiFrame PR #103, whose message is “Fix the device-test build that fails CI on main”. The upstream release page identifies the 0.1.1 release line. Do not substitute the latest upstream branch for the pinned source during an audit or build.

**VERIFIED —** KinetiFrame's `LICENSE` at the pinned revision is Apache License 2.0. Preserve its license and notices if code is reused or modified.

### Main data flow

1. `AiScriptClient` can use text-model providers to turn a user's written brief into a structured `AnimationProductionPlan`. Text planning is not image generation and can remain if kept within the user's requirements.
2. `AnimationProductionPlanJsonParser` and `AnimationProductionPlanValidator` validate the plan.
3. `AnimationActionPlanner` expands action briefs into motion beats/key-pose descriptions and a plan.
4. `AutomaticFrameScheduler` maps the plan to timeline slots, cels and exposure holds.
5. User-created/imported raster artwork is bound to cels, or manually painted in `NativeRasterPadDialog`.
6. `KinetiFrameProductionPlanImporter` creates a native project, imports raster cel bitmaps into `FrameCacheManager`, restores held exposures, and imports supported rigged actors/audio.
7. KinetiFrame's `ProjectSaver`, `ProjectOpener`, `ProjectFrameCompositor` and `ProjectExporter` provide project persistence, composition, playback/export.

**VERIFIED —** `KinetiFrameProductionPlanImporter` accepts PNG, JPEG and WebP raster cel assets, decodes them to the project stage, inserts them into the native frame cache, applies held exposures and persists frames to disk. It does not synthesize missing artwork.

---

## 3. KinetiFrame main-studio raster drawing path

### Input and preview

**VERIFIED —** Pinned files include:

- `modules/presentation/.../studio/canvas/FreehandStrokeInput.kt`
- `CanvasInputLayer.kt`, `BufferedDrawingCanvas.kt`, `CanvasDrawingLayer.kt`, `RasterWorkspaceCanvas.kt`
- `modules/core/.../document/TouchPoint.kt`
- `modules/studio/.../drawing/Brushes.kt`, `PenStrokeRenderer.kt`, `PressureStrokeRenderer.kt`, `TexturedBrushRenderers.kt`, `PatternBrushRenderers.kt`, `DrawCommandRenderer.kt`
- `modules/studio/.../domain/DrawingManager.kt`
- `modules/studio/.../render/FrameCacheManager.kt`

The main canvas captures raw Android `MotionEvent` samples, including historical positions, timestamps, pressure, tilt and orientation. It distinguishes stylus and eraser tools. Input conditioning/stabilization is handled before the stroke is committed. Finger pressure is normalized rather than falsely treated as physical stylus pressure.

The active stroke is displayed as a live preview on the Compose canvas. This preview can use a path/mesh-like representation while the pointer is down; it is not the saved final artwork.

### Commit to real pixels

**VERIFIED —** `BufferedDrawingCanvas` emits completed `TouchPoint` samples as a `StudioIntent.Draw.BakeStroke`. `StudioCanvasIntents` forwards that to `DrawingManager.bakeStroke`. The drawing manager stores a `DrawCommand` in its edit history and rebuilds the target layer bitmap through `DrawCommandRenderer` / `BrushRenderers`. `FrameCacheManager.putFrame` stores the mutable raster bitmap and writes PNG frame data to disk. `ProjectSaver` persists the document and frame pixels. Therefore the normal KinetiFrame main-studio brush path is not vector-only.

### Main-studio brush rendering quality

**VERIFIED —** The pinned `BrushRenderers` map includes 18 brush IDs: Pen, Pencil, Paint, Airbrush, Highlighter, Crayon, Ink, Hair, Fur, Sketch, Calligraphy, Spray, Stipple, Rough Pen, Grain Pen, Dash, Gear and Saw.

The renderer family mixes path strokes, pressure-width ribbons, particle/scatter stamps, strand paths and pattern renderers. Pressure and velocity affect some brush dynamics. KinetiFrame captures tilt/orientation, but the main renderer family does not yet provide a unified painterly bitmap-tip engine with broad tilt/orientation response. The calligraphy renderer uses a fixed nib angle rather than fully honoring actual stylus barrel rotation.

**Assessment:** genuine raster output is verified, but a large brush catalogue does not prove studio-grade painterly texture. Many current brushes are procedural Canvas paths/circles/particles. The current main editor is not yet the human-like brush painting system required by the user.

### Main-studio editing and timeline foundations

**VERIFIED —**
- Frame cache stores per-layer/per-frame raster bitmaps and supports disk persistence.
- `CelExposureIndex` stores stable cel identity and frame exposure links; the pinned implementation validates native projects at 1–1,000 frames.
- Frame insert/delete and held exposures are implemented in KinetiFrame.
- Onion-skin rendering resolves previous/future frame bitmaps with configurable depth and opacity.
- Playback and export use native project frame composition.
- Project export renders MP4 using Android media APIs.
- KinetiFrame has rigged actor/performances, raster layers and mixed rigged-plus-drawn composition.

**Known limitation:** `DrawingManager` keeps a bounded in-session history (20 items) and clears history when switching layer/frame sessions. This differs from Sflip's separate raster-pad dirty-rectangle undo stack. A unified persistent/longer-lived undo model remains a roadmap item.

---

## 4. Sflip's separate native raster dab engine

### Implemented code

**VERIFIED —** Sflip contains:

- `app/src/main/java/com/sarim/frameoverlay/brush/RasterBrushModels.kt`
- `RasterBrushTipCache.kt`
- `RasterDabBrushEngine.kt`
- `RasterLayerCompositor.kt`
- `RasterUndoHistory.kt`
- `NativeRasterPadDialog.kt`

The custom engine paints into mutable `ARGB_8888` cel bitmaps using cached bitmap alpha-mask tips and dab placement along a stroke. It supports pressure-to-size, pressure-to-opacity, velocity taper, distance taper, deterministic scatter/jitter, optional stabilizing, texture/grain, stylus tilt/orientation for selected presets, alpha-lock compositing, alpha-aware `DST_OUT` erasing, smudge and blur. The layer compositor implements Normal, Multiply, Screen, Overlay and Add plus clipping-to-below. The separate undo history stores bounded dirty-rectangle before/after pixel diffs.

Available presets include ink, graphite pencil, soft paint, charcoal, watercolor-like wet texture, grain airbrush, soft/hard erasers, smudge and blur. These are static preset definitions, not a complete user-facing Brush Studio with arbitrary custom brush packs, editable tip/texture sources, pressure curves and all advanced brush controls.

### Where it is used today

**VERIFIED —** `NativeRasterPadDialog` is called from `MainActivity` when a production-plan cel is missing artwork. It has a dedicated canvas with a `pointerInteropFilter`, captures Android MotionEvent position/pressure/tilt/orientation/time, and submits completed strokes to `RasterDabBrushEngine.renderStrokeToCel`. It updates the frame cache and saves the bitmap as a user-owned PNG asset bound to the cel.

The pad's provisional live preview is a simplified path preview; the committed stroke is rendered by the raster dab engine. The pad paints a selected cel, not the entire normal KinetiFrame editor canvas.

### Test evidence

**VERIFIED —** `NativeRasterPadComposeInputTest` exercises real Compose pointer input, confirms the cel stays unchanged until stroke release, confirms completed strokes change non-transparent raster pixels, cancellation does not commit, rapid strokes are retained, large sample streams complete within the test bound, coordinate mapping works at multiple stage sizes, pressure changes stylus width while finger pressure stays neutral, undo/redo restores bitmap hashes, and saved PNG pixels match the painted bitmap.

**VERIFIED —** `RasterDabBrushEngineTest`, `RasterBrushQualityAndLayerTest` and `RasterStabilizerSmudgeBlurTest` exercise pixel output, brush dynamics, grain, tilt, compositing, erasing, smudge/blur and undo operations.

### Critical integration gap

**VERIFIED —** The custom `RasterDabBrushEngine` is not the renderer used by KinetiFrame's normal `DrawingManager` / `DrawCommandRenderer` / `BrushRenderers` pipeline. It is used by the separate Sflip cel pad. This means manual drawing in the main studio and cel-pad drawing currently have different brush implementations.

**RECOMMENDATION —** Consolidate the two render paths behind one shared raster brush contract and cel target. Keep live preview low-latency, but make both manual and automated committed marks use the same actual raster dab renderer and the same frame/layer persistence path.

---

## 5. Automatic animation pipeline — what it does and does not do

### Planning and scheduling

**VERIFIED —** `AnimationActionPlanner` parses written action briefs into action beats, pose descriptions and key-pose plans. `AutomaticFrameScheduler` creates `ScheduledFrameSlot` entries with roles such as KEY_POSE, BREAKDOWN, IN_BETWEEN, SECONDARY_MOTION and HOLD. It supports ONES/TWOS/THREES/EASE_IN_OUT timing cadences, held exposure coalescing and native timeline segmentation at the 1,000-frame limit.

**VERIFIED —** Commit `f241a5f1103c75a076d5472472756d3155eab58a` adds `HumanPoseLandmarkGenerator` for the current human-action archetypes and attaches normalized semantic landmarks to each planned key pose. These landmarks are construction guides only: they do not render brush strokes, create artwork, infer character identity from model sheets, or replace a new drawing when anatomy/silhouette changes.

### Missing-artwork contract

**VERIFIED —** When a scheduled drawing has no bound `artworkAssetId`, the scheduler reports a `MissingArtworkRequirement` with cel/layer/frame/subject/role/brief. It does not silently create artwork or replace missing drawings with geometric placeholders. The native importer rejects cels without artwork assets.

### Native import and segmentation

**VERIFIED —** `KinetiFrameProductionPlanImporter` imports already-bound raster assets into actual KinetiFrame raster cels and can also create rigged actors/performances from supported supplied rig assets. It does not draw a new pose from a text brief.

**VERIFIED —** The current `NativeAnimationPipelineRunner` loops over `schedule.timelineSegments`, slices each segment, imports it, runs continuity analysis and writes per-scene checkpoint records. An older audit statement that it hardcoded `segmentIndex = 0` and imported the entire plan only once is stale and no longer accurate.

### What is still missing

**VERIFIED —** There is no implemented automatic drawing agent that:
- Interprets a pose/anatomy plan into ordered brush operations.
- Selects the user's brush preset and emits brush dab/stroke samples.
- Creates new raster artwork for every pose that needs a redraw.
- Performs human-style rough sketching, cleanup/inking, coloring and shading as separate editable raster passes.
- Detects that an unseen/occluded body part requires a new reference or a manual key drawing before attempting to draw it.

The current automatic scheduler creates a timeline plan; it does not populate empty cels with human-style drawings. The current cel pad lets the user manually paint one pending cel. This is a major gap between the present application and the desired automatic animator.

---

## 6. Mandatory human-style automatic raster drawing architecture

This is a user-confirmed, non-negotiable product requirement.

1. **Drawing intelligence:** derives staging, anatomy, pose, perspective, silhouette, occlusion, motion arcs, timing, key poses, breakdowns and continuity from user-supplied/drawn/imported character artwork and references.
2. **Virtual brush controller:** chooses brush preset, tip, size, color, opacity/flow, dab spacing, rotation, scatter, taper, texture and blending parameters. Programmatic dynamics are authored drawing controls, not fake stylus telemetry.
3. **Shared raster renderer:** uses the same brush implementation as manual drawing and writes actual pixels into the native editable raster cel.
4. **Frame production stages:** rough drawing → in-between drawing → cleanup/inking → coloring/shading assistance → continuity review. Each pass remains editable on normal raster layers/cels.
5. **Per-frame independence:** when the pose, silhouette, anatomy, expression, clothing or visible details change, create actual new raster artwork for that frame. Held exposures may share a cel only when the drawing is intentionally unchanged.
6. **Guides are not artwork:** vectors, curves, skeletons, meshes, motion paths and rigging can assist planning/deformation but cannot be the final frame art or replace brush-based redraw when the view/anatomy changes.
7. **Uncertainty behavior:** if supplied drawings do not contain enough information for a reliable new view or hidden anatomy, ask for a key drawing/reference or mark the frame for manual completion. Do not hallucinate unseen character design.

### Acceptance tests required before calling automatic drawing complete

- Prove manual and automatic operations use the same renderer, presets, raster target and persistence path.
- Execute an automatic brush operation and assert actual destination cel pixel/alpha changes.
- Verify varied textured output for pencil, ink, paint, dry media, airbrush and stamp presets; verify eraser/smudge/blur mutate real pixels.
- Verify brush dynamics parameters affect the raster result; do not fake physical stylus telemetry.
- Generate a motion with visibly different poses and prove each changed pose has actual raster pixels rather than a transformed still image or empty cel.
- Save, close, reopen, repaint, erase, undo/redo and verify generated frame content persists.
- Verify playback and exported video match the actual editable frame sequence.
- Distinguish command dispatched, render completed, pixels changed, intended drawing produced and visual acceptance.

**Current status: NOT IMPLEMENTED / NOT VERIFIED end-to-end.**

---

## 7. Brush engine options

| Candidate | Verified strengths | Main integration risks | Phase 1 recommendation |
|---|---|---|---|
| **libmypaint** — https://github.com/mypaint/libmypaint | ISC-licensed C brush library used by MyPaint; mature brush dynamics and mappings for pressure, speed, direction, tilt and other inputs. | C/NDK/JNI integration, json-c and build dependencies, adapting dab callbacks to KinetiFrame's cel/cache lifecycle; brush engine alone is not a full Android canvas. | Study its dynamics and brush setting model. Prototype only if the unified Kotlin dab engine cannot reach required brush quality. |
| **Nanquim** — https://github.com/mobyleOfficial/Nanquim | MIT-licensed Android raster painting app; C++17 engine, GLES 3.1/Vulkan and tiled canvas; brush studio, stamps, pressure/tilt, smudge, masks, blend modes and animation. | A full app/engine, not a drop-in library; JNI/render-thread/document architecture and native build complexity. | High-value architectural reference and possible targeted code study; do not wholesale replace KinetiFrame. |
| **ProCraft** — https://github.com/artcraft-android/procraft | MIT OR Apache-2.0; Rust painting engine and GPU renderer, Kotlin/Compose Android app, pressure-sensitive brushes, layers, adjustments and animation. | Full independent engine with Rust/cargo-ndk/UniFFI/wgpu; not a plug-in brush library; Android tablet focus and large architectural migration. | Study brush studio and GPU/tile architecture; do not integrate wholesale in Phase 1. |
| **AndroidX Ink** — https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/ink-api-modules | Apache-2.0; input batches include pressure/tilt/orientation; in-progress strokes and rendering support for Compose/Canvas with low-latency authoring. | Finalized strokes are mesh geometry; not a full wet-media/smudge raster paint engine. Must still rasterize output into Sflip cels. | Optional low-latency input/preview experiment only; never substitute for raster-painted final art. |
| **Enhanced native Sflip/KinetiFrame renderer** | Sflip already has a bitmap-tip dab engine and KinetiFrame already has raster cels, persistence, timeline, compositing and export. | Two renderer implementations must be unified; current pad presets and controls are limited; no CMF profiling. | **Recommended primary path.** Integrate and improve existing Sflip raster dabs into the main KinetiFrame drawing pipeline first. |

Do not select a new dependency based only on feature lists. Benchmark visual output, touch latency, memory, battery and thermal behavior on the actual CMF Phone 1 before approving a native backend.

---

## 8. Animation architecture assessment

### Verified existing foundations

- Raster frame/layer/cel project model and disk-backed frame cache.
- Frame insert/delete/duplicate/reorder and linked held exposures.
- Onion skinning and playback.
- FPS configuration and MP4 export.
- Rigged actors, skeletons, IK/FABRIK, mesh skin deformation, pose keys, artwork variants and root motion.
- Mixed rigged-actor and hand-drawn raster composition.
- Sflip action planner, production plan schema, frame scheduler, 1,000-frame segmentation, import bridge, checkpoints and technical/visual continuity checks.

### Gaps and priorities

1. **Shared brush engine:** merge Sflip's bitmap-dab renderer with KinetiFrame main studio.
2. **Human-style brush quality:** richer bitmap tips, brush texture sources, wet/dry media, grain, blending, editable dynamics, pressure/tilt curves, brush studio and reliable erasing.
3. **Automatic drawing agent:** virtual brush controller plus drawing intelligence that emits actual raster marks.
4. **Key drawing and breakdown editor:** visible key/breakdown/in-between/hold roles, editable exposure sheet and clear drawing ownership.
5. **Automatic in-between assistance:** correspondence-aware assistance between user-provided key drawings, with review/accept/reject and editable raster output.
6. **Cleanup and coloring:** line cleanup, gap detection, color propagation/consistency assistance from supplied artwork.
7. **Continuity QA:** semantic character identity/anatomy and motion-quality checks; current automated technical/pixel checks are not equivalent to human visual acceptance.
8. **Undo/history:** unify the pad's dirty-rect undo with the main editor's history; preserve edits safely across frame/layer switches.
9. **Long-form productions:** runner segments plans to respect KinetiFrame's 1,000-frame project ceiling; verify stitching/export workflow for multi-segment final output.
10. **Physical-device validation:** stylus/finger input, touch latency, large brush performance, memory pressure, heat, battery and MP4 export on CMF Phone 1.

---

## 9. Permitted AI animation-assistance research

**Strict scope:** AI may assist only with user-supplied, drawn or imported artwork. It may help with interpolation, line-art analysis/cleanup, coloring assistance, correspondence, consistency checks and motion analysis. Core drawing and animation must work with no AI models installed.

| Technology | What it actually does | Sflip decision |
|---|---|---|
| **SAIN** — https://github.com/none-master/SAIN | Sketch-aware animation in-betweening with stroke/region correspondence. Upstream repository provides research code/checkpoints; Android/ONNX deployment is not established. | **Research candidate.** Investigate model/checkpoint terms, ONNX operator support, static input shape, quantization and line-art quality. No mobile feasibility claim yet. |
| **RIFE** — https://github.com/Soooda/RIFE | Optical-flow intermediate frame interpolation; can interpolate between supplied frames at arbitrary time steps. | **Research candidate.** It is not a full animator or brush-drawing intelligence. Evaluate line-art ghosting, occlusion, anime smear behavior, mobile ports and exact model-weight licence. |
| **AniDoc** — https://github.com/robbyant-research/AniDoc | Reference-guided sketch sequence colorization using Stable Video Diffusion and related components; upstream reports about 14 GB GPU memory and a 14-frame workflow. | **Excluded.** It relies on generative video diffusion, which violates the user's no-image-generation/no-generative-art policy. |
| **ToonCrafter** — https://github.com/Doubiiu/ToonCrafter | Generative cartoon interpolation using diffusion; upstream reports around 24 GB GPU memory for its documented 512×320 configuration (community reductions do not change the model category). | **Excluded.** Generative image/video diffusion is prohibited, independent of hardware feasibility. |

Do not call RIFE or SAIN “approved for CMF Phone 1” until the exact model is exported, operator coverage is verified, a runtime is integrated, and physical performance/visual quality is measured. In-between output must be reviewed and saved as editable raster cels.

---

## 10. OnnxStream runtime assessment

**VERIFIED —** OnnxStream (https://github.com/vitoplantamura/OnnxStream) is a C++ ONNX inference runtime/library, not an AI model. Upstream documents ARM and x86 support, XNNPACK acceleration for selected CPU operators, selectable weight providers (DiskNoCache, DiskPrefetch, RAM/custom), attention slicing, dynamic/static quantization, FP16 support, and 41 implemented ONNX operators. It does not support dynamic input shapes; exported models need static shapes. Its documented initial GPU support uses cuBLAS for the LLM app, not Mali or MediaTek NPU acceleration.

**VERIFIED —** Upstream's performance table reports substantially lower memory use but 50–200% higher latency for a particular FP16 UNET comparison against ONNX Runtime. The benchmark was run on a Windows Server 2019 virtual machine with an Intel 8750H CPU, not on the CMF Phone 1. It must not be represented as a phone benchmark.

**VERIFIED —** Upstream documents Linux/Termux build instructions and CMake recognizes Android in build configuration. This is not proof of a successful Sflip Android NDK/ARM64 integration.

**RECOMMENDATION —** Evaluate OnnxStream only as a candidate runtime for permitted non-generative animation-assistance models (e.g., SAIN/RIFE if model graph/operator/shape requirements match). Compare it against ONNX Runtime and LiteRT/MediaTek pathways using the same model and input/output contract.

**Unknown / required proof:** NDK build, ARM64 ABI, XNNPACK compatibility, ONNX-to-model conversion, model operator coverage, fixed input dimensions, thread count, peak RSS, inference latency, thermal behavior, battery use and any accelerator support on Dimensity 7300. Do not claim Mali or NPU execution.

**Policy boundary:** Do not download, bundle, run or benchmark OnnxStream's Stable Diffusion/SDXL examples or weights in Sflip. Their presence upstream does not authorize image generation in this product.

---

## 11. CMF Phone 1 compatibility

**VERIFIED target information from the user's device/project requirements:** MediaTek Dimensity 7300, Mali-G615 MC2, MediaTek NPU 655, 6 GB RAM, Android 16.

**VERIFIED from source:** The app targets Android API 36 and has min SDK 29; KinetiFrame is an Android/Compose app. Sflip's bitmap engine uses Android bitmap/canvas APIs and bounded in-memory caches.

**UNKNOWN / NOT TESTED ON DEVICE:**
- Actual stylus type and availability of physical pressure/tilt/orientation on the user's current input device.
- Main-canvas and bitmap-dab latency at common stage sizes and large textured brushes.
- Mali-G615 performance for bitmap stamps, blur/smudge and layer compositing.
- MediaTek NPU 655 runtime/delegate availability and compatibility for any candidate model.
- Peak memory, sustained thermal throttling, battery drain and long export reliability.
- Android 16 front-buffered low-latency drawing integration.

**RECOMMENDATION:** Keep all ML optional and on-demand. The core editor must remain usable offline without any AI model or accelerator. Use CPU fallback. Never assume Qualcomm QNN/Hexagon support on this MediaTek device.

---

## 12. AI image-generation prohibition and current code discrepancy

**USER POLICY — MANDATORY AND AUTHORITATIVE:**

Sflip must not implement, integrate, download, bundle, call or depend on local or remote AI image generation, text-to-image, image-to-image, Stable Diffusion/equivalent image diffusion, Stable Video Diffusion, or AI-generated standalone characters, model sheets, poses, backgrounds, props or finished artwork.

This prohibition supersedes older repository documentation and code comments that describe image generation as authorized.

### Current discrepancy verified in source

- `MainActivity.kt` calls `NativeAiStudioCard`.
- `NativeAiStudioCard.kt` builds a router containing `CloudGeminiImageProvider`, `CloudOpenAiImageProvider`, `CloudOpenRouterImageProvider`, `LocalOnDeviceGenerationProvider` and `ProceduralAtmosphereProvider`.
- `ArtworkGenerationProviders.kt` contains actual Gemini image-response, OpenAI Images API and OpenRouter image-modality implementations.
- `FrameByFrameCelMaterializer.kt` calls the provider router and binds returned image bytes as `AI_GENERATED` raster cel assets.
- The current `ProductionPlanArtworkMaterializer.kt` is instead a user-image binding/import helper; older audit text incorrectly attributed the active remote generator to that file.

**Required follow-up implementation (not performed in this audit):** remove/disable the image-generation UI, cloud image provider invocation paths, generative cel materializer and related generation-only pathways. Preserve text-only animation planning, user-created/imported artwork, provenance, native raster painting, and permitted non-generative animation assistance. Keep the core editor functional with zero AI models and no network.

---

## 13. Licensing and dependency notes

| Component | Observed licence / terms | Risk / note |
|---|---|---|
| KinetiFrame pinned source | Apache-2.0 | Preserve LICENSE, SPDX headers and notices. |
| libmypaint | ISC | Permissive; NDK/JNI and json-c dependencies still require build/licence review. |
| Nanquim | MIT | Permissive; app-level engine is not a drop-in dependency. Preserve notices if adapting code. |
| ProCraft | MIT OR Apache-2.0 | Review third-party crates, assets and NOTICE separately before copying any implementation. |
| AndroidX Ink | Apache-2.0 | Suitable to evaluate for input/preview; not a substitute for painterly raster output. |
| SAIN | MIT code repository | Pretrained checkpoint and dataset redistribution/use terms must be independently verified. |
| RIFE | Upstream code repository includes a licence; verify exact code and pretrained weight licence for the selected variant before distribution. |
| AniDoc | Apache-2.0 code repository; underlying SVD weights have separate terms | Excluded because it relies on generative video diffusion. |
| ToonCrafter | Apache-2.0 code repository; model/checkpoint terms require separate review | Excluded because it is generative diffusion. |
| OnnxStream | MIT | Preserve copyright and licence notices; review XNNPACK and all transitive dependency notices. |

Do not bundle third-party brush packs, pretrained weights or code until the exact asset/model licence and redistribution terms are verified.

---

## 14. CI and test evidence for audited baseline

**VERIFIED —** GitHub Actions run `47548752247` for commit `64f005004f0f95edd9cbf256c5ad2a37cc360e6d` completed with conclusion `success`.

- Workflow: [Sflip Actions run 47548752247](https://github.com/Sarim4151/Sflip/actions/runs/47548752247)
- One build job; checkout, JDK setup, Android SDK setup, Gradle setup, test/build, APK artifact upload, test-report upload and cleanup all completed successfully.
- Downloaded test-report artifact ZIP passed integrity validation and contained 331 XML result files.
- Parsed XML totals: 1,443 tests; 0 failures; 0 errors; 0 skipped.
  - KinetiFrame: 1,080 tests.
  - Sflip app: 363 tests.
- Downloaded APK artifact ZIP and embedded APK archive both passed ZIP integrity checks.

**Limit:** CI/Robolectric proves automated behavior in the build environment. It does not prove actual CMF Phone 1 touch latency, stylus telemetry, painterly visual quality, AI runtime performance, thermal behavior or human acceptance of generated animation.

---

## 15. Prioritized implementation roadmap

### Phase 1 — Audit (this document)
- Verify exact source baseline and KinetiFrame pin.
- Distinguish main-studio raster renderer from Sflip's dedicated raster cel pad.
- Identify active prohibited image-generation pathways.
- Establish missing automatic brush drawing as a verified gap.

### Phase 2 — Unify and upgrade the raster brush engine
- Make the Sflip bitmap-dab renderer the shared manual/automatic raster renderer.
- Integrate it into the main KinetiFrame studio drawing pipeline and frame/layer/cel persistence.
- Preserve real pressure/tilt/orientation only when supplied by hardware; separate programmatic brush dynamics from physical input.
- Add customizable bitmap tips, grain, spacing, flow, rotation, aspect, taper, wet/dry textures, brush presets and eraser/smudge/blur behavior.
- Add pixel-level and visual golden tests for each brush family.

### Phase 3 — Virtual brush command interface
- Define a deterministic brush-operation contract (layer, frame/cel, preset, color, brush parameters, ordered stroke samples, seed, expected bounds).
- Route operations through the exact same renderer and cel persistence as manual brush strokes.
- Add dispatch/completion/pixel-mutation/intended-artwork receipts.
- Provide preview and cancellation without committing unverified artwork.

### Phase 4 — Drawing intelligence and frame production
- Use user-supplied/drawn/imported character sheets and key drawings.
- Plan anatomy, pose, perspective, silhouette, arcs, occlusion, timing and key drawings.
- Paint actual rough raster drawings through virtual brush operations.
- Ask for a new user reference when a view or hidden body part cannot be reliably derived.
- Create editable breakdowns and in-betweens; never treat empty slots as completed artwork.

### Phase 5 — Non-generative animation assistance
- Evaluate SAIN and RIFE on user-drawn line art.
- Evaluate OnnxStream vs ONNX Runtime/LiteRT only if exact graph/operator/shape and Android compatibility checks pass.
- Add optional line-art cleanup, coloring assistance and continuity analysis from supplied artwork.
- Keep AniDoc and ToonCrafter excluded.

### Phase 6 — Cleanup, coloring and quality control
- Separate rough, clean-up, color and shading layers.
- Detect broken lines, flicker, anatomy/proportion drift, foot sliding, missing/overlapping parts and timing issues.
- Let users review, repaint, erase, recolor and reject any frame.
- Verify save/reopen, playback and export parity.

### Phase 7 — CMF Phone 1 validation
- Measure touch-to-preview and touch-to-raster-commit latency.
- Profile brush quality/performance at representative resolutions.
- Measure RAM, GPU/CPU load, NPU use only if verified, thermal and battery.
- Test project recovery and MP4 export on the physical phone.

---

## 16. Unresolved technical questions

1. Which physical input device is used with CMF Phone 1 (finger, passive stylus or active stylus), and which pressure/tilt/orientation axes does Android actually report?
2. Can the custom bitmap-dab engine be integrated into KinetiFrame's main drawing manager without breaking stroke history, frame/layer switching, fill, selection, onion skin and export?
3. What brush preset file/serialization contract is needed for user-editable brush studio controls and user-owned brush packs?
4. Which exact RIFE variant has a redistributable weight licence and a compatible ONNX/NCNN export?
5. Does SAIN's checkpoint export cleanly to static-shape ONNX with all operators supported by any viable Android runtime?
6. Can OnnxStream compile as an Android NDK ARM64 library and run one permitted model efficiently on Dimensity 7300 CPU? This is unproven.
7. Is there a viable public MediaTek NPU 655 delegate/runtime path for the target device and supported model graph?
8. How will multiple native <=1,000-frame segments be stitched into one editable final production and exported as one continuous video?
9. What visual acceptance corpus will be used to judge human-like pencil, ink, watercolor, charcoal, airbrush, cleanup and in-between quality?

**Final status:** Native raster drawing, timeline, cel persistence and export foundations are present. Sflip's dedicated raster pad has a more advanced bitmap-dab engine than KinetiFrame's main-studio brush renderer, but the two are not unified. Automatic frame scheduling exists; automatic human-style brush drawing does not. The next implementation priority is to unify and upgrade the shared raster brush engine, then build a virtual brush controller and drawing intelligence.