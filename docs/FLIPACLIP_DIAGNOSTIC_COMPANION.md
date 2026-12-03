# FlipaClip Diagnostic Companion

## Purpose
A separate Android application in the Sflip repository for collecting a user-reviewed FlipaClip 5.0.3 accessibility catalogue. The companion is intended to run beside FlipaClip on the user's Android phone and export a ZIP report that can be attached to a ChatGPT conversation.

## Current implementation boundary
- Observes accessibility events from package `com.vblast.flipaclip` only.
- Records click, selection, long-click, scroll, focus and window-state event type/time plus source node label, class, resource/view ID, screen bounds, clickable/long-clickable/enabled/selected/checked/focusable/scrollable flags, and available accessibility actions. It does not store editable-field contents or high-volume window-content/text-change events.
- Captures a bounded visible-control tree when a supported event arrives. Long-click and scroll events are included to help catalogue hold/scroll controls; focus and window-state events help identify panel transitions.
- Classifies only labels that are explicitly exposed in text/content-description. A blank or unmatched label remains UNKNOWN and prompts the user for a name, purpose and observed behavior.
- Saves observations and user annotations locally in app-private preferences.
- Exports `report.json`, `events.csv` and a limitations/readme file in a ZIP selected by Android's document picker.
- No screenshots, network transfer, tap injection, gesture dispatch, screen overlay, audio recording or project edits.
- Observation can be paused; the report is capped at 300 events to bound storage.

## Important limitations
Android accessibility cannot guarantee visibility into every FlipaClip custom-drawn canvas control. If a control does not expose an accessibility node/event, it will not automatically appear in the event list. The user can still document it manually; screenshots can be attached separately when available. A recorded click event means Android delivered an accessibility event, not that the control completed its intended operation. Do not treat event capture as semantic success.

## Phone workflow
1. Install the separate `FlipaClip Diagnostic` APK.
2. Open it and enable **FlipaClip Diagnostic Observer** in Android Accessibility settings.
3. Leave observation ON and open FlipaClip.
4. Tap the controls and panels to catalogue. Return to the companion; unknown labels prompt for a name, purpose and what changed.
5. Review entries and add descriptions to any control.
6. Export the report ZIP using the document picker.
7. Attach the ZIP in the Sflip conversation. Inspect and classify the report before using its observations to authorize any automation.

## Privacy
Data remains in app-private storage until the user explicitly exports it. The ZIP contains accessibility labels and UI metadata that may include text visible in FlipaClip; review it before sharing. No screenshots or automatic uploads are included.
