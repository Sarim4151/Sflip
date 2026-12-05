# Phase 2A — Shared Sflip Raster Brush Command Contract

**Repository:** `Sarim4151/Sflip`  
**Branch:** `main`  
**Baseline:** `b28f09446d45cbfdc5e0026ce604fc5ba395cbcc`  
**Scope:** Establish one deterministic command-execution contract for the existing Sflip bitmap-dab raster engine. This is a foundation for automatic virtual-brush operations, not proof that KinetiFrame's main editor has been integrated.

## Implemented in this phase

- `RasterBrushCommand` binds a non-empty stroke to a stable command ID, layer, frame, stage dimensions, brush input and alpha-lock setting.
- `RasterBrushCommandExecutor` routes the command through `RasterDabBrushEngine.renderStrokeToCel` and KinetiFrame's disk-backed `FrameCacheManager`.
- Renderer receipts distinguish render completion from measured pixel mutation. A no-op erase on transparent pixels reports successful completion but zero changed pixels.
- Pixel mutation is measured only inside the renderer's computed dirty rectangle, avoiding a full-stage comparison.
- When measurement is requested and no pixels changed, the engine does not publish a replacement frame-cache bitmap or record a no-op undo diff.
- `NativeRasterPadDialog` now submits manual strokes through this executor and refreshes its canvas only when the receipt confirms pixel changes.

## Verified architecture boundary — main KinetiFrame editor

The pinned KinetiFrame editor currently has no app-facing brush-renderer injection seam:

- `EditorScreen` creates an `EditorWorkspace` internally and does not accept a renderer override.
- `EditorWorkspace` owns the `StudioViewModel` and its canvas composition.
- `StudioViewModel` routes `StudioIntent.Draw.BakeStroke` to `StudioCanvasIntents`.
- `StudioCanvasIntents` calls `StudioSession.drawingManager.bakeStroke`.
- `DrawingManager` rebuilds committed strokes through the internal `DrawCommandRenderer` and `BrushRenderers`.
- The Sflip app can access public `FrameCacheManager` APIs, but direct external writes to that cache bypass `DrawingManager`'s in-session command history and layer/frame rebuild lifecycle. Such writes are not an acceptable substitute for a real renderer integration.

The KinetiFrame implementation is a Git submodule pinned at `397376bbcb2431b4493fd7748c3f4f9cf65103eb`. The submodule's source files are not ordinary editable files in the Sflip repository tree. Under the current repository-only constraint, this phase does not modify the external KinetiFrame repository or claim main-studio integration.

## Required main-studio integration seam

A proper integration needs one of these supported routes:

1. Add a renderer interface/adapter at KinetiFrame's `DrawingManager`/stroke-bake boundary, with the renderer writing to the same mutable layer bitmap and preserving command history, undo/redo, linked-cel copy-on-write, frame switching, project save and export.
2. Build an explicitly Sflip-owned editor implementation around KinetiFrame's public project/document/cache APIs, with a fully owned history and lifecycle. This is a much larger replacement and must not silently discard KinetiFrame's editor capabilities.

Do not write directly to a live main-studio cache from a detached overlay, use reflection, patch dependency source during Gradle builds, or call a parallel canvas “integrated”.

## Next engineering steps

1. Validate the command executor with CI and pixel-mutation tests.
2. Add deterministic brush-operation batches and transaction/cancellation semantics for future virtual-brush controllers.
3. Design a renderer seam that can be owned inside Sflip without editing the external submodule, or request explicit authorization before changing the dependency boundary.
4. Only then connect manual main-studio input and automatic virtual-brush commands to the same renderer and history path.
5. Keep drawing intelligence separate: brush commands render supplied samples; they do not infer anatomy, pose or unseen character details.

## Status

- Sflip raster-pad manual path → command executor: **implemented in source; CI pending**.
- Pixel-mutation receipts: **implemented in source; CI pending**.
- Automatic virtual-brush controller: **not implemented**.
- KinetiFrame main-studio renderer unification: **not implemented; integration boundary documented**.
- Automatic human-style frame drawing: **not implemented / not verified**.
