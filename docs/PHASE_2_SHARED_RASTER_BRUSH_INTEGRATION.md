# Phase 2A — Shared Sflip Raster Brush Command Contract

**Repository:** `Sarim4151/Sflip`  
**Branch:** `main`  
**Latest verified baseline:** `f241a5f1103c75a076d5472472756d3155eab58a`  
**Scope:** Establish one deterministic command-execution contract for the existing Sflip bitmap-dab raster engine. This is a foundation for automatic virtual-brush operations, not proof that KinetiFrame's main editor has been integrated.

## Implemented

- `RasterBrushCommand` binds a non-empty stroke to a stable command ID, layer, frame, stage dimensions, brush input and alpha-lock setting.
- `RasterBrushCommandExecutor` routes the command through `RasterDabBrushEngine.renderStrokeToCel` and KinetiFrame's disk-backed `FrameCacheManager`.
- Renderer receipts distinguish render completion from measured pixel mutation. A no-op erase on transparent pixels reports successful completion but zero changed pixels.
- Pixel mutation is measured only inside the renderer's computed dirty rectangle, avoiding a full-stage comparison.
- When measurement is requested and no pixels changed, the engine does not publish a replacement frame-cache bitmap or record a no-op undo diff.
- `NativeRasterPadDialog` submits manual strokes through this executor and refreshes its canvas only when the receipt confirms pixel changes.
- `RasterBrushCommandBatch` validates batch identity, non-empty bounded command count, unique command IDs and common stage dimensions.
- `executeBatch` executes commands in list order and returns per-command receipts. It checks coroutine cancellation between strokes. **The batch is deliberately non-atomic:** completed strokes remain committed if cancellation occurs; the current implementation does not roll them back.

## CI verification — run #327

- Workflow run: [Build Sflip APK #327](https://github.com/Sarim4151/Sflip/actions/runs/47555426663)
- Run ID: `47555426663`; commit: `5340c5cf067ec022262fa907bc1d3c2d011595c3`.
- Conclusion: **success**. The single build job completed all 17 reported steps, including tests/build and both artifact uploads.
- Test reports: 332 XML files; 1,445 tests; 0 failures; 0 errors; 0 skipped. No malformed XML was found.
- Test-report ZIP: 725 entries; ZIP integrity check passed.
- Debug APK artifact: one `app-debug.apk`; outer ZIP integrity passed; inner APK ZIP contained 1,241 entries and passed integrity.
- Both artifacts were downloaded and independently inspected. Artifact digests reported by GitHub: test reports `sha256:e30bb825fc3f4c484c9f90b4989cbeb6ef500d2da393291b063337378060d7d9`; debug APK `sha256:c686244df60f3c8ce63bec5df3a416a570ddadf36526daae0d68614d10fddf13`.
- This is CI/build evidence only; no CMF Phone 1 runtime validation is claimed.

## Verified architecture boundary — pinned KinetiFrame main editor

The pinned KinetiFrame editor has no app-facing brush-renderer injection seam in the inspected revision:

- `EditorScreen` creates its host/workspace and does not accept a renderer override.
- `StudioViewModel` constructs `StudioSession` internally; the session constructs `DrawingManager` internally.
- `StudioCanvasIntents.handleDrawIntent(BakeStroke)` calls `session.drawingManager.bakeStroke(...)`.
- `DrawingManager` owns frame/layer access, in-session history, bake/frame mutexes, composition and rebuild behavior.
- The app can access public `FrameCacheManager` APIs, but direct external writes to that cache bypass `DrawingManager`'s in-session command history and layer/frame rebuild lifecycle. Such writes are not an acceptable substitute for a real renderer integration.

The KinetiFrame implementation is a Git submodule pinned at `397376bbcb2431b4493fd7748c3f4f9cf65103eb`. Its source files are not ordinary editable files in the Sflip repository tree. Under the current repository-only constraint, this work does not modify the external KinetiFrame repository or claim main-studio integration.

## Required main-studio integration

A proper integration needs one of these supported routes:

1. Introduce a renderer interface/adapter at KinetiFrame's `DrawingManager`/stroke-bake boundary, with the renderer writing through the same session-owned layer bitmap and preserving command history, undo/redo, linked-cel copy-on-write, frame switching, project save and export. The current constructor chain has no app-side injection parameter, so this route requires changing the dependency boundary or maintaining an Sflip-owned source fork.
2. Build an explicitly Sflip-owned editor implementation around supported project/document APIs, with a fully owned history and lifecycle. This is a substantially larger replacement and must not silently discard KinetiFrame editor capabilities.

Do not write directly to a live main-studio cache from a detached overlay, use reflection, patch dependency source during Gradle builds, or call a parallel canvas “integrated”.

## Next engineering steps

1. Keep the verified executor and ordered-batch foundation stable.
2. Decide the dependency boundary for a real main-editor renderer seam. The current app-only public API is insufficient; do not pretend otherwise.
3. Before implementation, map the full KinetiFrame session/history/save/linked-cel contracts and specify the minimal owned integration surface.
4. Only then connect manual main-studio input and automatic virtual-brush commands to the same renderer and history path.
5. Keep drawing intelligence separate: brush commands render supplied samples; they do not infer anatomy, pose or unseen character details.

## Status

- Sflip raster-pad manual path → command executor: **CI-verified**.
- Pixel-mutation receipts: **CI-verified**.
- Ordered raster command batches and per-command pixel-change receipts: **CI-verified**.
- Automatic virtual-brush controller: **not implemented**.
- KinetiFrame main-studio renderer unification: **not implemented; dependency boundary documented and reconfirmed**.
- Automatic human-style frame drawing: **not implemented / not verified**.


## Phase 2B — Human pose-guide foundation (2026-12-06)

- Commit: `f241a5f1103c75a076d5472472756d3155eab58a`.
- `HumanPoseLandmarkGenerator` creates normalized semantic pose landmarks for walk, run, kneel, examine/react, reach/touch, turn, jump/land and custom acting beats.
- `AnimationActionPlanner` attaches those guides to `PlannedPoseBeat` and persists them into `AnimationKeyPosePlan.jointTransforms`.
- Tests cover finite normalized coordinates, reach progression, walk/run distinction, and action-planner propagation across key poses.
- Explicit limitation: this is pose-planning data only. It does **not** rasterize character drawings, preserve a character's visual identity by itself, or prove human-style animation quality. Automatic brush operations, frame materialization, and main-editor renderer unification remain outstanding.

### CI verification — run #332

- Workflow run: [Build Sflip APK #332](https://github.com/Sarim4151/Sflip/actions/runs/47561487311)
- Run ID: `47561487311`; commit: `f241a5f1103c75a076d5472472756d3155eab58a`.
- Conclusion: **success**; all 17 reported job steps completed successfully, including test/build and both artifact uploads.
- Downloaded test-report ZIP: 665 entries; archive integrity passed; 302 XML reports parsed; 1,211 tests; 0 failures, 0 errors, 0 skipped; no malformed XML.
- Downloaded debug APK artifact ZIP: one `app-debug.apk`; outer ZIP integrity passed; inner APK archive contained 1,153 entries and passed integrity.
- CI evidence only; no CMF Phone 1 runtime validation is claimed.
