# Sflip — Native Raster Brush Engine

**Status:** Commits B & C implemented (Foundation + Brush & Layer Quality); physical CMF Phone 1 profiling pending.  
**Package:** `com.sarim.frameoverlay.brush`  
**Pinned KinetiFrame Submodule:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb` (unmodified)

---

## Implemented in Commit B (Verified: `f59c1b42`, CI `#303`)

1. **Cached Bitmap Alpha-Mask Tips (`RasterBrushTipCache`):**
   - Bounded LRU cache (default 24 entries × 64×64 `ARGB_8888` ≈ 384 KB peak RAM) designed for CMF Phone 1's 6 GB RAM ceiling.
   - Seven distinct raster tip archetypes (`HARD_ROUND`, `SOFT_GAUSSIAN`, `GRAPHITE_PENCIL`, `CHARCOAL_DRY`, `INK_NIB`, `WATERCOLOR_WET`, `AIRBRUSH_GRAIN`) generating textured alpha masks instead of flat geometric circle scatter.
2. **Deterministic Arc-Length Dab Renderer (`RasterDabBrushEngine`):**
   - Interpolates strokes via KinetiFrame's `StrokeGeometry.forEachSegment` (Catmull-Rom cubic sampling) and places dabs at deterministic arc-length intervals (`max(0.75f, diameter * spacingFraction)`).
   - Supports pressure-to-size, pressure-to-opacity, velocity tapering, start/end distance tapering, deterministic scatter, and size jitter.
   - Tracks tight pixel `dirtyBounds` (`Rect`) per stroke.
3. **Honest Input Handling:**
   - Uses `PressureResponse.contactPressure(pressure, isStylus)` — stylus contacts use real hardware pressure; non-stylus (finger) contacts always normalize to neutral `1f` and never fabricate pressure.
   - Preserves real `velocity` or derives it from real positive timestamp deltas.
4. **Alpha-Aware Soft Erasing:**
   - Eraser presets (`SOFT_ERASER`, `HARD_ERASER`) composite cached alpha-mask tips via `PorterDuff.Mode.DST_OUT` with dab opacity, allowing partial feathered alpha reduction without corrupting untouched pixels.
5. **Native Cel Persistence:**
   - `renderStrokeToCel(...)` paints directly into `FrameCacheManager` cel bitmaps so strokes persist across `ProjectSaver` / `ProjectOpener` round-trips.

## Implemented in Commit C (CI pending)

6. **Stylus Tilt & Orientation Response:**
   - Real hardware `TouchPoint.tilt` and `TouchPoint.orientation` elongate and orient brush dabs (`tiltToScaleX`) for stylus shading (Graphite Pencil, Dry Charcoal, Ink Pen). Finger strokes always normalize `tilt = 0f, orientation = 0f` and never fabricate stylus tilt.
7. **World-Space Paper Grain:**
   - Textured presets (`GRAPHITE_PENCIL`, `CHARCOAL_DRY`, `WATERCOLOR_WET`) modulate stroke alpha inside a tight dirty-rect scratch buffer using deterministic canvas-locked world-space tooth (`grainStrength`, `grainScale`).
8. **Alpha Lock, Layer Blend Modes & Clipping Masks (`RasterLayerCompositor`):**
   - `renderStroke(..., alphaLock = true)` composites via `PorterDuff.Mode.SRC_ATOP` so paint strictly colors existing opaque pixels.
   - `RasterLayerCompositor.compose(...)` implements deterministic W3C `NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, and `ADD` blend modes plus `clipToBelow` clipping masks.
9. **Cross-Layer / Cross-Frame Dirty-Rect Undo & Redo (`RasterUndoHistory`):**
   - Records compact `beforePixels`/`afterPixels` diffs for only the mutated `dirtyBounds` rectangle (bounded by 24 MiB / 64 entries) and restores pixels across arbitrary layer and frame switches inside `FrameCacheManager`.

## Remaining Work
- Wiring `RasterDabBrushEngine`, `RasterLayerCompositor`, and `RasterUndoHistory` into the live interactive Compose canvas UI.
- Physical CMF Phone 1 touch/stylus latency, 6 GB RAM headroom, and frame-rate profiling.
