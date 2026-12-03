# FlipaClip 5.0.3 automation readiness

This document separates source-level automation paths from device-verified behavior. A green build or passing unit tests do not prove that FlipaClip 5.0.3 behaves correctly on a physical CMF Phone 1.

## Current source-level capabilities

The Android accessibility runner contains guarded paths for:

- Fresh FlipaClip Studio snapshot checks and editor-mode detection.
- Screenshot-derived lasso overlay recognition: Flip X/Flip Y/Delete require the pink selection rectangle and both floating selection controls before dispatch; Flip X/Flip Y also require the overlay to remain visible after the action.
- Layer-count setup through Classic mode, Studio layer selection, and selected-layer verification.
- Frame navigation and cel selection when unique, fresh timeline controls are exposed.
- Brush, eraser, smudge, blur, lasso, and bucket tool selection checks.
- Named palette selection and supported numeric brush/bucket properties through accessibility progress actions.
- Stroke/fill dispatch with frame/layer/tool contracts and post-action visual-change checks.
- Add-frame transitions, copy/paste paths, pause/cancel gates, and explicit failure reasons.
- Drawing execution reports distinguish pending work, Android-accepted dispatch, gesture completion, and visible-canvas verification; dispatch acceptance is not completion or proof of intended artwork.

These are implemented source paths, not physical-device validation. A dispatched gesture or visible pixel change does not by itself prove the intended artwork or cel content.

## Timeline operations that remain incomplete

The workflow planner can describe `DuplicateCel`, `ExtendExposure`, and `VerifyCelExposure`, but these operations are not yet wired into the live runner.

The current frame compiler now provides a visual-equivalent fallback: duplicate and held cels replay the same stroke/fill artwork into each target frame. This keeps the visible animation moving through the frame-by-frame runner, but it does **not** create a native linked cel or stretched exposure in FlipaClip. The current runner must not treat the native planner operations as completed:

- **Duplicate a cel into a selected destination:** requires a proven source/destination and active-layer sequence, plus a verified paste result.
- **Extend exposure:** requires a timeline-edge drag using a uniquely identified cel boundary, followed by independent verification of the resulting exposure span.
- **Verify exposure:** requires evidence that the same cel spans the intended frames, not merely that the timeline inventory changed.

FlipaClip's current Knowledge Base describes the Studio timeline as supporting hold-to-select across layers, hold-and-swipe range selection, dragging a frame edge to extend its exposure, and grouping/stretching frames. These are gesture operations; no coordinates or hold durations are assumed by this project.

## Transform operations

The current transform matcher recognizes exact accessible actions for horizontal flip, vertical flip, and delete-selection, and now also requires screenshot evidence of the lasso transform overlay. The supplied recording shows one selection-movement sequence, but there is no calibrated move executor yet; resize and rotate gestures are not demonstrated separately and remain unimplemented.

The Lasso/Transform workflow in FlipaClip uses a selection box with drag handles for moving, resizing, and rotating. These need a live screen recording or screenshots from the target device before safe automation can be calibrated.

## Additional controls visible in the supplied device evidence

The expanded Studio timeline recording shows **Set duration**, **Add frame**, **Set as thumbnail**, and selected-frame actions **Group**, **Ungroup**, **Split**, and **Select**. The screenshots show a separate **Audio** row and the **Add audio** toolbar entry point. Layer settings are visible in both layouts and include Rename, Lock, Guide layer, Blend mode, Opacity, Alpha lock, Clipping mask, Pixel effect, and Glow effect. These are evidence-backed control labels, not proof that every setting has a live executor. The Add audio/file-picker and audio-clip editing workflow remain unimplemented.

## Required device evidence before closing the remaining work

1. A short screen recording showing the Studio timeline with one selected cel and the visible frame/cel boundaries.
2. A recording of the exact hold-to-select and hold-and-swipe selection interactions.
3. A recording showing an exposure edge being dragged and the resulting timeline state.
4. A recording of the Lasso selection box, including its resize handles and rotation handle.
5. If any other FlipaClip interaction behaves unexpectedly, a screenshot or short recording of that exact screen and the action immediately before it.

The separate diagnostic companion is currently removed from the project and is not required for this evidence collection; ordinary screenshots or screen recordings can be uploaded directly.

Once evidence is available, map the observed controls and bounds, add deterministic matchers, add unit tests for preconditions/postconditions, and only then add gesture dispatch. Never infer tap points or drag timing from a generic phone layout.

## Official FlipaClip references

- New Classic/Studio layout and timeline overview: https://support.flipaclip.com/article/113-newversion
- New timeline selection, frame stretching, and grouping: https://support.flipaclip.com/article/114-whatsnew
- Copying and pasting frames and individual layers: https://support.flipaclip.com/article/70-copying-and-pasting-frames
- Lasso selection, move, resize, and rotate: https://support.flipaclip.com/article/82-lasso-tool
