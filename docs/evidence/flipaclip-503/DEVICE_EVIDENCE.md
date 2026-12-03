# FlipaClip 5.0.3 — device UI evidence review

**Evidence archive:** `screen.zip`  
**Archive SHA-256:** `4e2547a200202e35dd6b37a8c36846205a7e5171d1a3a2e299caa4519c1860aa`  
**Archive size:** 159,581,374 bytes (152.2 MiB)  
**Archive integrity:** ZIP CRC check passed; 17 entries; 160,864,631 uncompressed bytes.  
**Reviewed:** 16 PNG screenshots and one MP4 recording.  
**Important version caveat:** FlipaClip 5.0.3 is the target version identified by the project/user context. The visible screenshots/video show the editor modes labelled **Studio** and **Classic**, but do not independently expose an app-version screen or package version. The top layout-switcher label names the destination layout: a visible **Classic** label means Studio is currently active, and a visible **Studio** label means Classic is currently active. Do not treat the media alone as proof of the installed version.

## 1. Media inventory

- 16 screenshots, each 1080 × 2400 RGB PNG.
- One screen recording, 175.258 s, 720 × 1600, H.264/AVC, 13,871 frames, approximately 79.15 fps; AAC-LC mono audio at 44.1 kHz.
- All 17 ZIP entries passed CRC validation.
- Per-file byte sizes and SHA-256 digests are recorded in `manifest.json`.
- The archive was extracted for review without modifying the original uploaded ZIP.

## 2. Evidence catalogue

Confidence refers to how clearly the control/state is visible in the supplied media, not whether an automation implementation is already reliable.

| Capability / UI | Evidence | What is visibly established | Confidence |
|---|---|---|---|
| Main editor toolbar | Video 00:00–00:03; screenshots 193704, 193820 | Top tool strip contains Brush, Eraser, Lasso, Fill/Bucket, Text, and overflow/more. Top header displays Studio or Classic depending on editor mode. | High |
| Brush presets | Video 00:03–00:15 and 00:36–00:39 | Brush preset/library panel presents a vertically scrollable collection of named/pictured brush styles. Individual preset labels are not all legible enough to transcribe safely. | High for gallery; medium for exact preset names |
| Brush properties | Video 00:18–00:27; screenshot 193720 | Side panel exposes Brush, Size, Color, and Ruler controls. | High |
| Eraser properties | Screenshot 193723; video 02:00 onward | Eraser is a separate top-toolbar tool; its side panel exposes Brush, Size, Fade, Alpha, and Ruler. | High |
| Drawing on canvas | Video 00:18–00:27, 00:42–01:00, 01:51–02:00 | Thin and thick dark strokes appear on the canvas; later a dark loop/figure-like mark is drawn. This establishes visible canvas mutation, not drawing accuracy or intended-artwork correctness. | High |
| Color palettes | Video 00:27–00:33; screenshot 193752 | Palette categories visible include Basic, Sketch, Retro Animation, Sketches, Old Japan sketches, Fun sketch, Pop Is Everything, and Neon. Bottom modes include Wheel, Classic, Harmony, Value, and Swatch. | High |
| Numeric color controls | Screenshot 193803 | Value view exposes H/S/V, R/G/B, and alpha-style controls; exact color values are visible in the screenshot but are not treated as required automation targets. | High |
| Lasso selection | Video 01:03–01:06 | Lasso tool draws a dashed selection boundary around canvas content. A subsequent selection box is shown. | High |
| Transform action buttons | Video 01:06–01:09 | With a selection active, bottom actions include Flip X, Flip Y, and Delete. | High |
| Transform handles | Video 01:04–01:10 | The pink selection rectangle shows eight resize handles, a center pivot, a top ellipsis control, and a circular-arrow rotation handle below the box. The recording shows the selection being moved across the canvas, but does not isolate a resize or rotate gesture. | High for overlay; medium for move; not evidenced for resize/rotate |
| Fill/Bucket | Video 01:18–01:21; screenshot 193727 | Fill tool is selected; side panel shows Threshold and Color. The canvas background subsequently appears filled with a dark magenta color. The temporal sequence is consistent with a fill operation, but the exact tap target and threshold value are not documented. | High for controls; medium for causal interpretation |
| Text tool | Video 01:21–01:30; screenshots 193731, 193743 | Text tool is selectable; side panel includes Add, Font, Size, and Color. A secondary text-related panel appears in screenshot 193743. No completed text insertion is demonstrated. | High for controls; low for text creation workflow |
| Blur tool | Video 01:33–01:36 | Blur tool is selected and a side panel displays Brush, Size, Blur, and Ruler. | High |
| Studio timeline | Video 01:33–02:54; screenshots 193820, 193844, 223606 | Expanded Studio timeline displays transport controls, time readout, numbered frame columns, multiple layer rows, and a separate Audio row/track. The timeline can be expanded to show more rows and columns. | High |
| Frame context menu | Video 02:05–02:08 | A Studio timeline frame context menu visibly includes Set duration, Add frame, and Set as thumbnail. | High |
| Multiple layers | Video 01:45–02:54; screenshots 193844, 193920, 223606 | Layer rows are visible, including labels such as Layer, Layer 2, Layer 3, and Audio. Layer visibility/selection controls appear beside rows. | High |
| Layer properties | Video 02:27–02:33; screenshot 223638 | Layer properties panel exposes Rename, Lock, Guide layer, Blend mode, Opacity, Alpha lock, and Clipping mask. The shown blend mode is Multiply and opacity is 100% in this capture. | High |
| Pixel/Glow effects | Video 02:27–02:33; screenshot 223650 | Effects panel shows Pixel effect (1 px in the capture), Glow effect toggle, Size, Hardness, and Alpha controls. | High |
| Import/media menu | Screenshot 193852 | Import sheet lists Photos/Images, Videos, Photo camera, Video camera, and File. | High |
| Audio affordance | Video 00:00 and timeline at 01:33 onward; screenshots 193704, 223606 | Add audio is available in the editor bottom toolbar and an Audio track/row is shown in the expanded timeline. No specific audio import/playback sequence is demonstrated. | High for affordance; low for workflow |
| Frame/cel strip | Video 02:12–02:24; screenshot 223606 | Numbered columns 1–4 and multiple layer rows are visible; cel thumbnails/blank checkerboard cells and a Loop label appear. | High |
| Group/range toolbar | Video 02:25–02:35; screenshot 223606 | A selected frame/group strip shows Copy, Paste, Image/Video, Split, Ungroup, and Select actions. The controls are visible, but the exact hold-to-select gesture is not fully demonstrated. | High for controls; not evidenced for gesture |
| Exposure extension | Not demonstrated | No clear timeline-edge drag that extends a cel's exposure span, followed by verification of the resulting span, is present. | Not evidenced |
| Hold-to-select / range selection | Not demonstrated clearly | No reliable demonstration of hold-to-select across layers or hold-and-swipe range selection is present. | Not evidenced |
| Duplicate cel / copy-paste cel | Not demonstrated as a verified workflow | Copy/Paste toolbar items are visible in some states, but no source/destination cel sequence with verified cel identity is established. | Not evidenced |
| Move/resize/rotate transform | Not demonstrated end-to-end | A selection box is visible, but there is no complete before/action/after demonstration proving calibrated move, resize, or rotate behavior. | Not evidenced |

## 3. Timeline observations

1. The editor can present a compact Classic mini timeline and an expanded Studio timeline. The top layout-switcher label is the destination layout, not the active layout.
2. Expanded Studio timeline evidence shows numbered frame columns and separate rows for multiple layers plus Audio.
3. The frame context menu exposes **Set duration**, **Add frame**, and **Set as thumbnail**.
4. The selected-frame toolbar exposes **Split**, **Ungroup**, and **Select**; a grouped strip is visible with a Loop label.
4. The layer properties sheet is a separate panel and contains stateful toggles/sliders; automation must re-read the visible state after opening it rather than assume a default.
5. The supplied media does **not** prove exposure-span extension, cel duplication into a selected destination, range selection, or correct cel identity after paste.
6. A Loop label is visible on a cel strip. The media does not explain its semantics or demonstrate a loop-setting workflow.

## 4. Automation implications for Sflip

### Safe next implementation targets (evidence-backed)

- Extend the UI catalog with the visible top-toolbar tool family and side-panel labels: Brush, Eraser, Lasso, Fill/Bucket, Text, Blur, Size, Color, Fade, Alpha, Ruler, Threshold, Font, and Add.
- Model Studio/Classic as distinct editor modes. Require a fresh mode/layout snapshot before resolving controls.
- Add state matchers for the Classic timeline, numbered frame headers, layer rows, Audio row, frame context menu, and layer-properties panel.
- Add read-only recognition for the visible Studio timeline labels: Set duration, Add frame, Set as thumbnail, Group, Ungroup, Split, and Select.
- Add matchers for the lasso action row: Flip X, Flip Y, Delete.
- Add layer-property recognition for Rename, Lock, Guide layer, Blend mode, Opacity, Alpha lock, and Clipping mask.
- Add effect-panel recognition for Pixel effect and Glow effect with Size, Hardness, and Alpha.
- Treat screenshots/video timestamps as evidence IDs in tests and diagnostic reports.

### Do not automate yet from this archive alone

- Do not infer tap coordinates, drag coordinates, long-press duration, or gesture paths from these screenshots.
- Do not infer the actual semantics or resulting duration of Set duration without a before/after recording.
- Do not implement cel duplication or exposure extension as successful until source/destination identity and post-action timeline state can be independently verified.
- Do not claim general move/resize/rotate support from one recorded selection movement; resize and rotate gestures are not demonstrated separately.
- Do not treat a visible pixel change as proof that the correct layer/cel was modified.
- Do not treat a selected toolbar icon as proof that the tool action succeeded.

## 5. Evidence gaps / next recording needed

1. **Exposure extension:** show one cel, its frame span, dragging its edge, and the resulting span after release.
2. **Cel duplication:** show selected source cel, copy action, destination layer/frame selection, paste, and resulting thumbnail/cel identity.
3. **Range selection:** show the exact hold and swipe gesture and the selected range across layers.
4. **Transform:** show repeatable move operations in more than one direction, plus resize and rotate separately, with the selection box and resulting artwork after each.
5. **Set duration:** show opening the menu, choosing a duration, and the resulting timing/readout.
6. **Audio:** show importing an audio file and the resulting audio track.
7. **Text:** show Add, text entry, confirmation, and the resulting editable text object.
8. **Version proof:** if possible, capture the app's About/App info/version screen so the 5.0.3 target is independently tied to the recording.

## 6. Evidence-handling rules

- Original archive SHA-256 is the archive identity. Per-file SHA-256 values are in `manifest.json`.
- Video observations are indexed by elapsed timestamps from the supplied MP4.
- Screenshot names preserve their original filenames and embedded date/time strings.
- "Observed" means directly visible in supplied media. "Inference" is explicitly qualified. "Not evidenced" means the archive does not show the required sequence.
- No screen coordinates, tap points, swipe paths, or gesture durations have been invented.
- This review is media inspection only. It is not a physical-device test of Sflip automation and does not prove that any current matcher succeeds on the user's phone.

## 7. Original ZIP storage limitation

The uploaded archive is 159,581,374 bytes (over GitHub's 100 MiB single-file hard limit). The current GitHub connector exposes text-based Git blob/file creation but no binary asset upload or Git LFS upload action; the repository tree also has no `.gitattributes`/LFS configuration. Therefore the original ZIP is **not** committed as a binary file in this revision. It remains the exact uploaded conversation attachment, identified by the SHA-256 above. The attempt to copy it to ChatGPT Library was rejected because the Library storage quota is full. The evidence analysis and per-file manifest are committed in this repository; adding the original binary requires an upload route with support for a 152 MiB file (for example, configured Git LFS or a release-asset upload path).

## 8. Repository integration status

This is an evidence-only documentation update. It does not change the Android source code or claim that automation is complete. Existing source-level readiness limits remain in force. Physical-device validation is still required.
