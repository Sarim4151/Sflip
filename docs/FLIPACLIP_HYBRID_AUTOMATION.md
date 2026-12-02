# FlipaClip hybrid workflow: tutorial-derived implementation contract

## Sources reviewed
- FlipaClip, Getting around the new version: https://support.flipaclip.com/article/113-newversion
- FlipaClip, What's new and where things moved: https://support.flipaclip.com/article/114-whatsnew
- FlipaClip, Layers: https://support.flipaclip.com/article/15-layers
- How to flip, How to Animate on FlipaClip for Beginners (2026-10-09): https://www.youtube.com/watch?v=YspzrdN2VoA
- How to flip, How to Animate on Your Phone Using FlipaClip (2026-07-23): https://www.youtube.com/watch?v=1V9CHpB740E
- How to flip, FlipaClip NEW UPDATE! Complete Beginner's Guide: https://www.youtube.com/watch?v=G4qOaEUtY1M

Video research note: indexed descriptions and available tutorial material were reviewed; a full frame-by-frame transcript was not available, so this document does not claim every action was independently observed in playback.

## Grounded workflow facts
- Classic has the mini timeline, can add frames, and opens layer management from the stage.
- Studio exposes the full per-layer timeline, playback, frame selection, groups, trimming, re-timing and exposure stretching.
- A drawing can be held by dragging its frame edge rather than pasting it into every frame.
- Long-pressing a time-ruler frame selects that moment across layers; long-pressing a cel and swiping selects a range.
- Current new-version help says free projects have 3 layers and Plus has no layer limit; older layer-help limits are stale. The Sflip user confirms an active FlipaClip Premium subscription, so automation must not impose the free-plan three-layer cap.
- The layout-switcher label names the destination layout, not the active layout.

## Current-version operational guidance (December 2026)
- Treat the layout switcher as a destination label: the visible "Studio" action means Classic is currently active; the visible "Classic" action means Studio is currently active. Always verify the resulting layout after switching.
- Use Classic for layer-management setup and Studio for the full multi-layer timeline workflow. Drawing tools/stage behavior are shared between layouts.
- Distinguish adding a layer, adding timeline frames, duplicating cels, and stretching a cel's exposure. They are not interchangeable operations.
- Prefer stretching a cel edge for a held drawing; use groups and group stretching for intentional repeated cycles. Verify resulting duration/frame range.
- Onion skin, grid and brush stabilizer are user-configurable visual aids; discover their current controls rather than assuming old menu positions.
- The current app's accessibility tree may not expose every visual/custom-drawn control. An OCR/icon match alone is not permission to tap; require an actionable, uniquely resolved live node or pause for user assistance.
- Every action matcher and layout-role resolver must use a non-truncated FlipaClip-only snapshot captured within the previous 2 seconds. Reject zero/future timestamps, stale snapshots, wrong-package child nodes and multiple matching rows/options/roles even when duplicate nodes share the same bounds; re-scan immediately before each action.
- Free-plan layer limit documented by the current help is 3; Plus/Premium has no layer limit. This user has Premium, so support requested layer counts rather than imposing a three-layer cap. Never bypass restrictions for accounts without the entitlement. Older help pages may state outdated limits or old merge/delete behavior.
- The in-app "Take a quick tour" is available from the project More menu and is a useful current-build reference. Video playback/transcript access in external research can be incomplete; never claim to have watched unavailable footage.

## Planner contract
The planner creates ordered operations: enter Classic for layer setup; ensure requested semantic layers; verify layer inventory and order; add only missing timeline frames; enter Studio; verify capacity; draw cels; extend and verify exposure holds; then complete. The live setup path now grows the numbered inventory to the requested count, verifying every contiguous layer after each addition and verifying panel closure. This account's Premium entitlement means there is no three-layer cap. Layer creation, timeline expansion, explicit cel duplication and exposure extension are different operation types. A cel is duplicated only when its spec names a valid earlier source cel on the same layer with the same drawing identity; matching drawing IDs alone never imply a duplicate. Frame count is rounded up from duration and FPS; it is not capped at 24. The duplicate operation is currently a planning contract only and still needs a live executor with post-action verification.

## Execution safety boundary
This planner has no UI side effects. A runner must resolve controls from a fresh FlipaClip-only accessibility snapshot, reject ambiguous/stale targets, perform one operation, inspect resulting state, and advance only after verification. OCR/icon recognition can nominate a control but cannot authorize a tap. If a custom-drawn control cannot be identified and verified, pause safely.

Brush/Bucket options remain distinct: double-tap the same parent tool, select the live verified option, tap that same parent again to close, then verify the panel closed. This is not the separate More Tools popover. The parent and option must be unique fresh enabled accessibility controls invoked with ACTION_CLICK. More Tools toggle and item selection also use ACTION_CLICK and verify closure; no toolbar coordinates. All three actions must use unique, fresh, enabled accessibility controls with ACTION_CLICK; do not tap their bounds using gesture coordinates.


## Palette and color automation boundary
- Color roles are semantic targets (outline, sky/background, ground/props, character, accent), not fixed screen positions.
- A palette swatch is eligible for selection only when its exact semantic label uniquely resolves to a fresh (≤2 s), non-truncated FlipaClip accessibility node that is enabled and advertises ACTION_CLICK.
- Ambiguous aliases, duplicate swatches, stale snapshots, foreign nodes, and focus-only evidence are rejected. A selected color is confirmed only by accessibility selected/checked state; focus alone is not proof.
- Screenshot color similarity and OCR can suggest candidates for diagnostics or user calibration, but cannot authorize tapping a custom-drawn swatch. Until the current app exposes a verifiable open/select/close sequence, automatic color switching remains fail-closed rather than using the old calibrated swatch coordinates.


## Documented color picker flow
- Official FlipaClip help describes the picker as a color wheel with an eyedropper and preset colors; custom presets are added from the picker and can be cloned/edited.
- Brush color is opened from the color-box control. Brush settings also expose the color box; do not confuse this with the separate Brush/Bucket options panel.
- The current automation only recognizes a picker as open when a fresh, non-truncated FlipaClip accessibility snapshot contains two distinct controls: one primary marker (Color Picker, Color Wheel or Eye Dropper) and a second supporting marker (Presets, Color Wheel or Eye Dropper).
- This is positive-only evidence. Missing labels do not prove the picker is closed. No assumption is made that a hex input exists in every app version. OCR/icon recognition may nominate candidates for inspection but cannot authorize actions.
- Source: https://flipaclip.userecho.com/knowledge-bases/3/articles/341-color-picker and https://support.flipaclip.com/article/81-flipaclip-brush-settings


## Verified color-selection executor
- `SelectColor` now attempts a semantic sequence instead of unconditionally cancelling: capture a fresh Studio baseline with unique Color and Brush controls; activate the Color control; require positive open-picker evidence; select one unique enabled semantic swatch; verify its selected/checked state; then verify the editor controls return to their baseline identities.
- If the picker remains positively identified after swatch selection, the executor may close it only through the live semantic Color control and must verify baseline restoration. If the picker state, swatch, selection state, or restoration cannot be proven, the drawing queue is cancelled. There are no color-picker coordinates, OCR-authorized taps, or assumptions about hexadecimal input.
- This path is unit-tested but not live-device validated. Accessibility labels and selection semantics may differ by FlipaClip version; failure remains safe and visible rather than drawing with an unknown color.


### Explicit layer-index drawing format
- AI/JSON stroke and fill objects may include `layerIndex` (1-based). Stable recommended roles: 1 Background, 2 Midground/props, 3 Character, 4 Foreground overlap, 5 Effects.
- Values 1..128 are accepted; absent indices preserve legacy background/foreground mapping to layers 1/2. Explicit routing creates the required contiguous layer stack and switches before drawing each layer's assigned content.
- For explicit routing, timeline advancement uses the distinct Add Frame action to create the next frame/cel; Next Frame is reserved for navigation to an existing frame when exposed as a separate control. Automatic background copy/paste is intentionally disabled because it could duplicate or flatten content across layer roles. Explicit cel duplication and exposure extension remain separate planned operations.


## Strict active-layer selection verification
- Selecting a numbered Studio layer now requires the requested row to be the **only** selected numbered layer in the fresh accessibility snapshot.
- The matcher rejects multiple selected rows, duplicate numbered row descriptors, missing target rows, stale/truncated snapshots and foreign-package controls.
- The executor checks this condition both before accepting an already-selected row and after clicking a new row. It will not draw if the selected-layer state is ambiguous.
- This is automated unit-test coverage; FlipaClip's live accessibility representation and the resulting canvas layer placement still require real-device validation.


## Add Frame versus Next Frame — semantic safety rule
- The accessibility role `ADD_FRAME` matches only exact normalized labels `Add Frame` and `New Frame`. The role `NEXT_FRAME` matches only `Next Frame`.
- The drawing queue uses `ADD_FRAME` when it must create a new timeline frame/cel before drawing the next artwork. This includes the copy → add frame → paste workflow.
- `NEXT_FRAME` remains a separate navigation role for moving to an existing frame when FlipaClip exposes a distinct, uniquely actionable control. It is not used as a substitute for frame creation.
- Both actions require a fresh Studio snapshot, a unique enabled accessibility action, and a changed timeline signature after the action. If the Add Frame control is absent or ambiguous, automation stops rather than guessing or using coordinates.
- This distinction is unit-tested; actual labels and frame creation behavior still require validation against the user's live FlipaClip build.


## Operation-specific timeline postconditions
- Generic timeline-signature change is not enough to claim that Add Frame succeeded.
- Add Frame now requires the fresh before/after accessibility snapshots to expose exactly one additional numbered frame, preserve the existing frame inventory, and mark the new sequential frame as selected.
- Next Frame navigation requires a changed selected-frame identity while the numbered frame inventory remains unchanged. Focus-only state is rejected.
- Paste continues to require a timeline signature change; it does not yet prove that the expected artwork pixels were pasted.
- If FlipaClip does not expose numbered frame/cel labels and selected/checked state in its accessibility tree, these operations intentionally fail closed. The matcher is unit-tested but still needs a live-device check against the installed FlipaClip version.


## Numeric Brush property discovery (2026-12-02)
- The accessibility catalog now preserves Android slider range metadata (type, minimum, maximum and current value) when FlipaClip exposes it.
- Added a read-only matcher for exact Stabilizer, Thickness/Brush Size and Brush Opacity labels. It requires a fresh FlipaClip snapshot, a unique enabled brush-property control, the Android `ACTION_SET_PROGRESS` action and a valid numeric range.
- Requested values are rejected if non-finite or outside the live slider range. The matcher does not tap, drag or change values.
- This is groundwork only. The automation does not yet open the Brush panel, set a slider or verify a changed value. Do not treat slider discovery as completed brush configuration; executor wiring and a live FlipaClip test remain required.


## Brush slider discovery compile correction (2026-12-02)
- Run #81 for commit `667b7cf` failed during Kotlin compilation because Android exposes the set-progress action as `AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id`, not `AccessibilityNodeInfo.ACTION_SET_PROGRESS`.
- Corrected the production matcher and its test fixture to use the public AccessibilityAction ID. No runtime slider action has been added; discovery remains read-only until a separately guarded executor verifies before/after values.
- The failed run did not execute the test suite. The correction requires a fresh full CI build and test pass before further implementation.


## Brush slider test-fixture correction (2026-12-02)
- Run #82 compiled the corrected Android action reference but all four slider matcher tests failed before assertions: local JVM `android.jar` exposes `AccessibilityAction.ACTION_SET_PROGRESS` as a null framework singleton, so reading `.id` throws.
- The production matcher and test fixture now use the documented stable public action ID `0x01020001` directly. The live accessibility catalog still reads action IDs from actual nodes; the matcher compares against that public ID. This avoids depending on Android framework singleton initialization in local JVM tests.
- No slider mutation is implemented. Re-run the complete build and test workflow before further source changes.


## Guarded numeric Brush settings executor (2026-12-02)
- Added optional `FlipaClipDrawConfig.brushProperties` values for exact keys `stabilizer`, `thickness` and `opacity`. Empty is the default; unknown keys or non-finite values reject queue construction. This is an execution/configuration API field; an in-app settings UI is not yet wired.
- Added a once-per-job `SetBrushProperty` queue operation after Brush selection (and any configured Brush option choice).
- Executor follows the Brush double-tap options gesture, then resolves exactly one fresh FlipaClip-owned `BRUSH_PROPERTY` control with the exact property label, finite numeric range and `ACTION_SET_PROGRESS`. It never accepts a generic slider or a layer control.
- Before mutation it re-resolves the same hierarchy path and screen bounds, validates the requested value against the live range, then sends the progress action argument. It requires the same slider identity/range after mutation and verifies the current value within 0.5% of range (minimum tolerance 0.01).
- It closes through the same Brush parent button, then requires the slider to disappear and the original actionable Brush control to return with matching identity, bounds and actions. Any ambiguity, stale state, out-of-range value, failed action or unverified closure stops the drawing queue.
- Added tests for strict config keys, same-slider before/after verification, replacement controls, wrong values and stale snapshots. CI-testable code only; no live FlipaClip phone run has been performed, and some app versions may not expose usable labels/ranges.


## Paint Bucket fill-threshold discovery (2026-12-02)
- Official FlipaClip guidance places the threshold at the percentage indicator beneath the Bucket color picker and says to press-and-hold it, then move vertically to increase or decrease fill spread. Reference: https://support.flipaclip.com/article/87-using-the-threshold-setting
- Added a dedicated `BUCKET_PROPERTY` catalog kind and read-only `FlipaClipBucketThresholdMatcher`. It requires a fresh, non-truncated FlipaClip snapshot, exactly one selected Bucket tool, one exact threshold/percentage control, and either an explicit long-press action or a valid numeric range with `ACTION_SET_PROGRESS`.
- It explicitly rejects layer opacity, brush opacity, unrelated sliders, ambiguous controls, stale/foreign snapshots and controls without the documented interaction affordance.
- This is discovery only. No threshold value is configured or changed yet: the official gesture describes a press-and-hold vertical drag, but its distance-to-percentage mapping and current-build accessibility representation are not established. Do not guess a drag distance or treat a generic percentage control as the threshold. Live phone inspection is required before an executor can be safely enabled.


## Bucket threshold gesture — continuous hold requirement
- The threshold percentage control must remain pressed throughout vertical movement. Model the interaction as one continuous pointer gesture: touch down, move vertically while still down, observe percentage feedback during the same hold, then release. A long-click followed by a separate drag is incorrect because releasing ends the interaction.
- The user will supply a screen recording demonstrating the installed FlipaClip build. Until reviewed, defer live control identification, touch target bounds, path/duration calibration, percentage feedback extraction, and final-value verification. Do not guess the mapping between drag distance and percentage.
- Source-level planner work may continue independently; do not represent the threshold executor as implemented.

## Planner exposure-overlap invariant
- Scene planning rejects two cel exposure intervals on the same layer when the earlier cel's `holdThroughFrame` reaches or passes the next cel's `frameIndex`.
- Adjacent intervals are valid when the earlier exposure ends at frame N and the next cel starts at N+1. Different layers may overlap in time.
- This is deterministic input validation only; actual FlipaClip exposure-stretch execution and visual/timeline verification remain deferred until a live screen recording/device session.


## Offline model-generated narration requirement (2026-12-02)
- Narration is allowed and must be generated locally by neural TTS models. The earlier no-narration rule is superseded. No online/cloud TTS dependency.
- Evaluate an Android-capable runtime such as Sherpa-ONNX with pluggable model adapters. Initial candidates: multilingual Kokoro for quality and Piper/VITS for lighter fallback. Model/voice choice is provisional pending real CMF Phone 1 performance and voice-quality tests.
- Generate narration from the supplied script and project scene/storyboard metadata. Any optional automatic script drafting must be offline, grounded in available project information, editable and reviewable before synthesis.
- Store sentence/phrase chunks with source text, model/voice/language identity, generated duration and associated scene/frame range. Align to the imported animation's real FPS/frame timeline. Word-level alignment requires phoneme timing from the model or offline forced alignment; never infer precise word timestamps from sentence duration alone.
- Keep chunks non-destructive and independently editable/regenerable. Include alignment confidence and review flags where timing is uncertain. Do not use pitch-shift as the default timing fix.
- Narration, music and SFX are independent audio tracks with separate gain and timing. Optional music ducking under narration is permitted.
- This is a requirement/specification only; no narration runtime has been integrated yet. Keep the FlipaClip live UI work deferred until the user supplies the screen recording.


## Amphion English narration implementation direction (2026-12-02)
- User confirmed English-only narration and explicitly authorized non-commercial model checkpoints, including Amphion checkpoints. Do not keep Hindi as a target-language acceptance requirement.
- Primary quality target: Amphion MaskGCT English zero-shot TTS, conditioned on a stable narrator reference recording and its exact transcript. Evaluate Vevo-TTS as a secondary style/timbre-control research candidate, not as a replacement until measured.
- MaskGCT's upstream inference builds a semantic speech model, semantic codec, acoustic codec encoder/decoder, text-to-semantic model and semantic-to-acoustic models; upstream example uses CUDA. It is not directly Android-ready. Do not claim native-phone generation until a verified Android-compatible conversion/runtime exists.
- Implementation must proceed in evidence-based stages: (1) native frame/sample timing and narration segment contracts, (2) inspect/export each MaskGCT component and validate operators/shapes, (3) run converted models in a supported Android runtime, (4) benchmark on CMF Phone 1, (5) integrate UI/model manager and offline chunked synthesis. If MaskGCT cannot meet phone memory/latency, investigate quantization, chunked/streamed inference and a smaller Amphion-derived fallback; do not silently substitute cloud TTS.
- Run #87 for commit 015a359b7e6d8d8558221760c29f8cb822361683 passed: 1,194 tests, 292 suites, 0 failures, 0 errors, 0 skipped. Build and test-report artifacts uploaded.


## Per-stroke canvas write verification (2026-12-02)

- Before each FlipaClip brush gesture, the accessibility service requests a temporary downscaled screenshot. After Android reports the gesture completed, it captures another screenshot after a short render settle.
- A pure Kotlin verifier compares sampled RGB pixels only inside the detected canvas bounds. It ignores toolbar/timeline changes and tiny antialiasing noise.
- A detected pixel change records `postDrawVisualVerificationState=VERIFIED`, with wording that explicitly limits the claim to a visible canvas write. It does **not** certify that the stroke matched the intended path, that the art is attractive, or that the frame is complete.
- Unsupported screenshot APIs, capture failures, or inconclusive pixel deltas record `UNAVAILABLE`; they do not falsely claim verification or automatically discard the user's drawing.
- Screenshot copies are temporary, downscaled, never persisted or uploaded, and recycled after comparison.
- Unit tests cover in-canvas changes, out-of-canvas changes, tiny noise and invalid buffer dimensions.
- This remains source/unit-test validation until a physical FlipaClip run confirms screenshots are available and the canvas coordinate mapping is accurate on the user's device.

