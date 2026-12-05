# Sflip — Native Raster Brush Engine

**Status:** Commit B implemented (Foundation); Commit C planned (World-space grain, tilt/orientation deformation, blend modes, alpha lock, cross-layer undo).  
**Package:** `com.sarim.frameoverlay.brush`  
**Pinned KinetiFrame Submodule:** `397376bbcb2431b4493fd7748c3f4f9cf65103eb` (unmodified)

---

## Implemented in Commit B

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

## Not Yet Implemented (Planned for Commit C)
- World-space tileable paper grain modulation across strokes.
- Stylus `tilt` and `orientation` brush-footprint flattening/rotation dynamics.
- Layer blend modes (`Multiply`, `Screen`, `Overlay`, `Add`), Alpha Lock, and Clipping Masks.
- Bounded dirty-rect undo/redo surviving layer and frame switches.
- Physical CMF Phone 1 touch/stylus latency and frame-rate profiling.
