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
