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
- Current new-version help says free projects have 3 layers and Plus has no layer limit; older layer-help limits are stale.
- The layout-switcher label names the destination layout, not the active layout.

## Planner contract
The planner creates ordered operations: enter Classic for layer setup; ensure requested semantic layers; verify layer inventory and order; add only missing timeline frames; enter Studio; verify capacity; draw cels; extend and verify exposure holds; then complete. Layer creation, timeline expansion and exposure extension are different operation types. Frame count is rounded up from duration and FPS; it is not capped at 24.

## Execution safety boundary
This planner has no UI side effects. A runner must resolve controls from a fresh FlipaClip-only accessibility snapshot, reject ambiguous/stale targets, perform one operation, inspect resulting state, and advance only after verification. OCR/icon recognition can nominate a control but cannot authorize a tap. If a custom-drawn control cannot be identified and verified, pause safely.

Brush/Bucket options remain distinct: double-tap the same parent tool, select the live verified option, tap that same parent again to close, then verify the panel closed. This is not the separate More Tools popover.
