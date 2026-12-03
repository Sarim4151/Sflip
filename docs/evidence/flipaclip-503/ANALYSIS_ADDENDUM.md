# Additional FlipaClip 5.0.3 evidence analysis

## Source material
- Original upload: `screen.zip`
- Archive SHA-256: `4e2547a200202e35dd6b37a8c36846205a7e5171d1a3a2e299caa4519c1860aa`
- 16 PNG screenshots (1080×2400) and one MP4 screen recording (720×1600).
- MP4 stream duration: approximately 175.258 s; container duration: approximately 175.286 s.
- This analysis supplements `DEVICE_EVIDENCE.md`; it does not replace the original attachment or independently prove the installed app version.

## Correct interpretation of the layout label
The label in the top mode-switcher is the *destination* layout. Therefore:
- Visible `Classic` means Studio is currently active.
- Visible `Studio` means Classic is currently active.

This corrects earlier wording that described the expanded timeline as a Classic timeline. The full numbered timeline with multiple layer rows and Audio is the Studio layout.

## Additional direct observations

### Lasso transform overlay — video around 01:04–01:10
- The selection is surrounded by a pink rectangular boundary.
- Eight resize handles are visible: four corners and four side midpoints.
- A center pivot marker is visible.
- A circular ellipsis control is above the selection.
- A circular-arrow rotation control is below the selection.
- The recording shows the selected object being moved to different positions on the canvas. It does not isolate a resize operation or a rotation operation.
- Sflip now detects the axis-aligned pink rectangle and both floating controls from a fresh screenshot. Flip X/Flip Y/Delete require this visual precondition; Flip X/Flip Y additionally require the overlay to remain visible after the action. This is source-level verification only, not a phone test of Sflip.

### Studio timeline — video around 01:33–02:54 and screenshot 223606
- Numbered frame columns appear across the top of the expanded timeline.
- Separate layer rows are visible, including an Audio row.
- The frame context menu at approximately 02:05 visibly contains **Set duration**, **Add frame**, and **Set as thumbnail**.
- A selected/grouped strip later exposes **Copy**, **Paste**, **Image/Video**, **Split**, **Ungroup**, and **Select**.
- A Loop label is visible on a grouped strip. The media does not establish how that label is configured or the exact hold-to-select gesture that produced the selection.

### Layer settings — screenshots 193920, 223638, and 223650
- Screenshot 193920 shows the layer panel in Classic, including layer rows, visibility icons, Add Layer, and Add audio on the bottom toolbar.
- Screenshot 223638 shows the layer settings panel in Studio: Rename, Lock, Guide layer, Blend mode (Multiply in this capture), Opacity (100%), Alpha lock, and Clipping mask.
- Screenshot 223650 shows Pixel effect and Glow effect controls, including Size, Hardness, and Alpha.
- These observations establish the controls are present. They do not prove the Android accessibility tree exposes each control with a unique actionable node or that Sflip has a safe executor for each.

### Audio
- Add audio is visible in the Classic bottom action bar.
- An Audio row is visible in the Studio timeline.
- The supplied media does not show opening the Add audio chooser, selecting a file, placing an audio clip, trimming/moving it, changing volume, or duplicating/slicing a clip.


## Official FlipaClip workflow reference (supplementary; not device evidence)

The FlipaClip Knowledge Base's new-timeline guide describes these interaction patterns:
- To select a run of frames, press and hold a frame, keep holding, then swipe sideways across the run.
- To hold a drawing longer, drag the edge of a frame; alternatively group frames and stretch the group to repeat/loop.
- Studio is the full timeline view with separate layer and audio rows, and its context bar changes with the selected frame, layer, audio clip, or track.
- Audio can be added from either layout. The timeline opens in Studio to show the clip placement.

The official audio guide describes the broader audio workflow:
- Choose a device file, record audio, or use the FlipaClip audio library.
- Trim imported audio with its left/right handles; the clip initially floats above audio tracks and can be dragged to a track/time.
- A single tap exposes in/out handles for length adjustment; a second tap exposes additional actions including rename, duplicate, delete, and slice. Per-clip volume is also supported in the new timeline guide.

Sources:
- https://support.flipaclip.com/article/114-whatsnew
- https://support.flipaclip.com/article/113-newversion
- https://support.flipaclip.com/article/58-adding-audio-to-your-animation

These guides confirm the product's intended workflow, but they are not proof that the installed 5.0.3 accessibility tree exposes the required nodes. The ZIP shows the Audio row and Add audio entry point only; it does not show the file chooser, clip trimming, track placement, volume, duplication, rename, or slicing. Gesture dispatch and audio editing remain blocked until each step can be resolved from fresh live UI evidence and verified after dispatch.

## Source changes grounded in this evidence
- Duplicate and held-cel planner entries now compile to repeated frame-by-frame stroke/fill replay as a visual fallback. This is not native cel duplication or exposure stretching.
- The lasso transform overlay recognizer uses screenshot pixel evidence and is integrated as a precondition for Flip X/Flip Y/Delete.
- Timeline role scoping is corrected so layer settings are resolvable in both layouts; Studio-only timeline labels include Set duration, Set as thumbnail, Group, Ungroup, Split, Select, and Audio track. Add audio is recognized in both layouts.
- A contiguous selected-frame range matcher verifies explicit selected/checked state and stable frame inventory. It does not dispatch the long-press/range gesture.
- Audio row and Add audio matchers are read-only; they do not import or edit audio.

## Remaining gaps — not claimed complete
1. Native cel duplication into a destination cel with identity/postcondition verification.
2. Native exposure-edge stretching and independent span verification.
3. Range-selection gesture dispatch and Group/Ungroup/Split execution.
4. Move, resize, and rotate transform executors; the current recording only gives one move example and does not isolate resize/rotate.
5. Add audio chooser, file selection, clip placement, trim, volume, duplicate, slice, and rename workflow.
6. Layer rename, visibility, lock, blend mode, opacity, Pixel/Glow effect mutation and postcondition executors.
7. Text creation and editing.
8. Physical CMF Phone 1 validation of the Sflip build.

No tap coordinates, drag paths, or gesture durations are inferred from generic layouts. Gesture dispatch remains fail-closed wherever the supplied evidence does not establish a safe target and verifiable result.
