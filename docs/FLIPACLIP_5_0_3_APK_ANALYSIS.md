# FlipaClip 5.0.3 APK — Static Automation Analysis

**Input:** user-uploaded `FlipaClip_5.0.3.apk`  
**Analysis:** static ZIP/DEX/resource inspection only; APK was not installed or executed.  
**SHA-256:** `c4810ae3e77f09df7256296f4da57b3d6f5ab701f642978034daddb01dbb87b7`  
**Inventory:** 4,315 ZIP entries; 15 DEX files (`classes.dex`–`classes15.dex`).  
**Version caveat:** 5.0.3 is taken from the uploaded filename; binary manifest versionName/versionCode were not decoded.

## Executive result

The APK reveals a substantial editor architecture: stage tools, drawing/stage, brush picker, timeline, frames, layers, property popups, colour selection, onion-skin/grid settings, audio tracks and import surfaces. This is a strong basis for a versioned candidate control catalogue, but it is not a complete verified button map. Exact positions, hit regions, enabled states, gesture thresholds, dynamic menu contents and state transitions still require live observation.

## Static findings

### Stage/editor
Application-owned class descriptors include:
- `com.vblast.ui.stage.presentation.StageActivity` and `StageActivityV2`
- `com.vblast.feature_stage.presentation.bottomnavigation.BottomNavigationBar`
- `com.vblast.feature_stage.presentation.view.tools.StageToolsMenuView`
- `OnionSettingsActivity`, `GridSettingsActivity`, `OnionPreviewView`
- `LayerSettingsFragment`, `LayerSettingsBlendModeFragment`, `LayerSettingsGlowColorFragment`, `LayersListFragment`
- `SliderButton`
- `FramesTimelineView`, `MinimalFramesTimelineView`, `AudioTimelineView` and layout managers
- Bindings: `TimelineFrameItemBinding`, `TimelineFrameItemV2Binding`, `TimelineEmptyFrameItemBinding`, `TimelineAddFrameItemBinding`, `LayerSettingsItemBinding`, `StageAudioEditorBinding`, `MergeBottomNavigationBinding`

### Studio/timeline
A separate `feature_studio` module contains `StudioActivity`, `EditorFragment`, `StageFragment`, `TracksFragment`, `TracksView`, `TimelineView`, `MiniTimelineView`, `LayerTrackView`, `AudioTrackView`, `CanvasTrackView`, `MiniTrackView`, `LayerTrackHeaderView`, `TrackHeaderStartButtonsView`, `TrackItemOptionsView`, and `MiniContextMenuView`.

Bindings expose frame options and mini-layer picker popups, audio waveforms, track items and reusable property-popup widgets (button, colour, header, label, list, radio, slider, toggle). Stage and Studio must be treated as potentially different layouts and state models.

### Brush/tools
A `BrushPickerFragment` class descriptor is present. DEX/resource identifiers include `BRUSH`, `BRUSHES`, `BRUSH_ACCESS`, `BRUSH_STROKE`, `BLUR`, and `BLUR_RADIUS`; `StageToolsMenuView` and a stage-tools icon tint resource are present.

This establishes a brush-picker subsystem and stage-tools menu, but not a verified complete tool list or option behavior. Brush presets, bucket, eraser, lasso, smudge, blur and transform still need live confirmation.

### Frames/layers/audio/colour
Identifiers include `ADD_EMPTY_FRAME`, `ADD_FRAME`, `ADD_KEY_FRAME`, `ADD_LAYER_TRACK`, `AUDIO_TRACK`, `AUDIO_EDITOR`, and `AUDIO_IMPORT`. Timeline bindings cover frame items, empty frames and add-frame items. Layer settings/list and track-header classes are present.

Colour-related classes include `PropertyPopupSelectColorFragment`, `ColorPreviewView`, `PopupColorView`, `FragmentPropertyPopupColorItemBinding`, and `MergePopupColorViewBinding`. Generic slider/toggle/radio/list property widgets are also present.

Dedicated onion/grid settings, onion preview, audio import screens, audio timeline and waveform views are present. These names establish modules and UI surfaces, not exact control gestures or state transitions.

### Native implementation
The APK contains arm64 native libraries including `libfc.so` and `libffmpeg.so`. Some editor/rendering behavior may therefore be implemented in native code and cannot be reconstructed from Kotlin/Java names alone. Native reverse engineering was not performed.


## Deeper DEX API inspection (second pass)

A second pass parsed DEX string/type/method/class tables and associated method identifiers with application-owned class definitions. This is stronger than a plain string grep: the methods below are declared on the named classes. It still does not reconstruct method bodies or prove how a particular visible control invokes them.

### Tool API surfaces recovered

| Subsystem/class | Declared API evidence | Automation insight (inference, not verified UI behavior) |
|---|---|---|
| `fclib.canvas.tools.DrawTool` | Native getters/setters for brush ID/name/author/mode/state; stamp size, alpha, color, spacing, angle, blend mode; stroke blend mode; taper lengths; texture transforms; stabilizer type/threshold/connect-path distance; smudge intensity/pull; blur amount; ruler/grid/cursor state | Brush settings are a structured, broad property surface. Build separate settings contracts for brush, stabilizer, smudge, blur, texture and ruler; do not model Brush as only a preset button. |
| `fclib.canvas.tools.FloodFillTool` | `getColor`, `setColor`, `getAlpha`, `setAlpha`, `getThreshold`, `setThreshold`, `getFillMode`, `setFillMode`, `isSmoothFillEnabled`, `setSmoothFillEnabled` | Fill has independently addressable colour/alpha, threshold, mode and smooth-fill state. UI labels/ranges and panel sequence still require live observation. |
| `fclib.canvas.tools.EyeDropperTool` | Active-colour setter and callbacks `onColorChange` / `onColorPickComplete` | Eyedropper has an explicit colour-pick lifecycle; verify when it commits and exits. |
| `fclib.canvas.tools.TransformInterface` | `getTransformMode`, `setTransformMode`, `isSelectorActive`, `moveBy`, `flipHorizontal`, `flipVertical`, `removeSelection` | Selection/transform is a distinct tool interface. Do not conflate image insertion, lasso selection and canvas transform. |
| `fclib.canvas.tools.ImageTool` | Transform mode, selector-active state, move, flip, remove-selection, insert-image; callbacks for edit start/end, offset, rotation, size, anchor and transform-mode changes | Image/object transform has a callback-driven lifecycle; automation should verify edit-start and edit-end/commit/cancel states. |
| `fclib.canvas.tools.LassoTool` | `selectAll` and native selection call | Lasso/select-all support is present; freehand selection gesture and exit behavior remain unknown. |
| `fclib.canvas.tools.TextTool` | Add/update/remove text, font URI, size, colour, alpha and transform methods/callbacks | Text has a separate editor subsystem; text editing is not the same as drawing on the canvas. |
| `feature_stage.presentation.view.tools.StageToolsMenuView` | `setSelectedTool`, `setSelectedBrush`, listener registration, flood-fill/text menu presentation accessors, touch interception | The stage tools menu has distinct selected-tool/selected-brush state and submenu presentation surfaces. |
| Stage tool bindings | Explicit horizontal and vertical variants: `IncludeStageToolsMenuMainH/V`, `BrushesH/V`, `FloodFillH/V`, `TextH/V` | Menu layout changes with orientation. Any control index must be orientation-aware; do not assume a single coordinate layout. |

### Colour picker API surfaces recovered

The colour-picker module contains distinct Classic, Harmony, Swatch, Value and Wheel fragments and corresponding binding classes. Custom views expose touch handling and colour-change callbacks:

- `ColorClassicView`: active colour, hue, saturation, value, touch handling.
- `ColorHarmonyView`: selected colour/HSV and colour-change listener.
- `ColorSliderView` and `ColorSliderValueView`: selected HSV/value and change listeners.
- `ColorWheelView`: active colour, alpha-enabled state, touch handling, change-started/changed/ended/canceled callbacks.
- `ColorPickerTopBarView`: previous/selected colour and view type.
- `ColorPickerBottomNavBarView`: selected item and item-selection listener.

**Automation consequence:** the picker is not a single static swatch grid. It has multiple modes/views and touch-driven custom controls. UI automation must identify the selected picker mode and verify the selected colour and commit/cancel lifecycle. Do not tap approximate wheel coordinates without a live calibrated screen and state evidence.

### Timeline, audio, layer and onion details

- `FramesTimelineView` exposes active position, frame spacing, seconds-per-pixel, FPS, fling listener and snap-to-frame configuration. The class has a separate layout manager with scroll and scroll-to-position methods. This confirms frame timeline mechanics exist, but not the gesture mapping for frame selection, drag/reorder or exposure holds.
- `SliderButton` has min/max/position, touch-anchor, popup formatting, slider-disabled state, touch interception and a slider listener. Treat slider controls as custom interactive views, not necessarily standard Android sliders.
- Audio clip views expose clip data, trim-handle width, waveform offsets/padding, preview start/end offsets, samples-per-pixel, lock and mute state. Audio tracks have a custom multi-track view with touch/scroll handling and audio position. This is useful for building trim/mute/lock candidate actions, but does not reveal exact hit zones or commit gestures.
- `LayersManager` exposes active layer ID/number, layer lookup/order, add/create/remove/merge/move, visibility, lock, opacity, blend mode, alpha lock, clipping mask and glow properties. These are concrete model APIs, not a guarantee that every property is available in every UI layout/account state.
- `OnionPreviewView` exposes before/after frame counts, before/after opacity ranges and traditional colour enablement. These can guide a settings checklist; exact controls and values still need live capture.

### Updated priority order for live discovery

1. **Stage tool menu:** verify horizontal/vertical variants, tool selection and Brush/FloodFill/Text submenu entry/exit.
2. **Brush panel:** identify actual property controls for preset, size/alpha/colour, spacing, blend, taper, texture, stabilizer, smudge/blur and ruler; verify parent-tool dismissal.
3. **Flood fill:** verify fill mode, threshold, smooth-fill and colour/alpha controls, then test on a disposable project with a bounded test region.
4. **Colour picker:** verify Classic/Harmony/Swatch/Value/Wheel navigation, selected-colour preview, commit/cancel and return to drawing.
5. **Selection/transform:** distinguish Lasso from ImageTool; verify selection, transform mode, move/flip, commit and remove-selection.
6. **Frames/layers:** verify frame selection/scrub/snap, layer add/order/visibility/lock/opacity/blend and safe undo.
7. **Audio/onion:** verify trim/mute/lock/offset and onion before/after count/opacity controls.

Every action remains a candidate until observed on the user's actual FlipaClip build and verified through before/after UI state. Static method names do not provide screen coordinates, gesture timing or exact menu labels.

## Automation implications for Sflip

### Static findings are candidates, not tap authorization
Use this analysis to seed a versioned catalogue. A control may be acted on only after fresh runtime discovery confirms it is unique, enabled, belongs to the FlipaClip foreground package and has a verifiable post-action state. OCR/icon recognition can nominate targets but cannot authorize taps by itself.

### Control catalogue schema
For each control record:
- stable `control_id`, semantic role, visible label (if any), feature/module
- layout variant (Studio/Classic), parent panel and sibling context
- runtime locator evidence: accessibility node/resource ID/text/content description/class/bounds; screenshot crop as supporting evidence
- allowed gesture and calibrated duration/path (only after live testing)
- preconditions, expected postconditions and state-restoration behavior
- options-panel behavior, dismissal behavior, failure signal and safe recovery
- app version/build fingerprint, observation date, confidence and verification status

Suggested statuses: `STATIC_CANDIDATE`, `LIVE_SEEN`, `ACTION_VERIFIED`, `STATE_VERIFIED`, `UNSUPPORTED`, `STALE_VERSION`. Never promote static candidates directly to verified.

### Safe execution contract
1. Capture a fresh, non-truncated FlipaClip-only hierarchy and screenshot (target age <=2 seconds).
2. Discover current layout/mode dynamically; do not reuse remembered coordinates.
3. Resolve a unique enabled semantic target; reject stale, ambiguous, duplicated, foreign-package or missing targets.
4. Record pre-action state, perform one calibrated gesture, then capture fresh evidence.
5. Verify the intended state transition—not merely that a tap occurred or pixels changed.
6. On failure, stop and use only a known safe recovery; otherwise request a fresh observation.
7. Log evidence and update the control's verification status.

### Parent settings panel behavior to preserve
User-observed behavior from prior live use: double-tapping Brush or Bucket opens that parent tool's options panel; after choosing an option, tap the **same parent tool button again** to close it, then verify closure before drawing. This is not the separate More Tools menu. This rule comes from the user's prior observation, not independent APK proof.

## Live verification matrix

| Area | APK evidence | Still needs runtime verification |
|---|---|---|
| Stage tools | `StageToolsMenuView` | Enumerate visible tools, locators, open/close and selection state |
| Brush | `BrushPickerFragment`, brush resources | Presets, size/opacity/stabilizer, parent panel dismissal |
| Bucket/fill | No complete contract recovered | Threshold/options, fill boundary behavior, line preservation |
| Eraser | Not fully enumerated | Selection, size/options, return to previous tool |
| Lasso/transform | Generic selection/transform symbols only | Modes, handles, drag/rotate/scale, confirm/cancel |
| Smudge/blur | Blur identifiers/resources | More Tools membership, settings and effect behavior |
| Colour | Dedicated colour popup classes | Wheel, swatches, modes, selected state and dismissal |
| Frames/timeline | Frame timeline and bindings | Add/duplicate/delete/reorder/hold, scrub, context actions |
| Layers | Layer settings/list and track headers | Add/reorder/hide/lock/opacity/blend/picker |
| Onion/grid | Dedicated settings and preview | Toggles, ranges, neighboring-frame display, persistence |
| Audio | Import/editor/timeline/waveform classes | Import, trim, move, volume, sync and remove |
| Export | Not deeply inspected | Entry point, settings, progress, completion and file verification |

## Limitations and boundaries

- APK was not installed, executed, instrumented or connected to a live session.
- Binary manifest was not decoded; version label comes from filename.
- No complete JADX/apktool decompilation was available. This report uses class descriptors, binding names, resource names and DEX strings; it does not claim method-by-method handler reconstruction.
- Exact coordinates, hit regions, gesture timing, accessibility labels, dynamic menus, settings values, persistence and transitions are not established.
- Obfuscation/native code, remote config, feature flags, account state, device size and editor layout may change runtime behavior.
- No attempt was made to bypass licensing, premium checks, authentication, DRM or service restrictions. Automation should use the user's legitimately installed app through normal UI.

## Next step

Build a versioned FlipaClip 5.0.3 candidate-control index from these findings, then verify one control/action/state transition at a time using the user's existing screen recording and fresh phone observations. No Mobilerun or PC/laptop workflow; Sflip remains phone-only and FlipaClip remains an optional companion.

## Evidence inventory
- Archive entries: 4,315
- DEX files: 15
- Application namespaces observed: `com.vblast.feature_stage`, `com.vblast.feature_studio`, `com.vblast.ui.stage`, `com.vblast.fclib`, `com.vblast.flipaclip`
- APK/native code was not executed.
