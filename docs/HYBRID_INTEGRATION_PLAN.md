# Sflip Hybrid Studio Integration

## Product decision

Sflip will become one Android application with two cooperating workspaces:

- **Studio workspace:** the independent local-first 2D animation and motion-graphics editor from `Sarim4151/Studio`.
- **FlipaClip companion:** Sflip's existing overlay, drawing queue, calibration and accessibility automation. FlipaClip remains optional; Studio must remain useful without it.

The original `Sarim4151/Studio` repository remains intact as the source of truth during migration. `AnimeScienceStudio_Next` is unrelated and must never be modified.

## Integration principles

1. Preserve the current Sflip drawing workflow and its existing project formats.
2. Bring Studio in as an isolated Android library/workspace first; avoid merging the two project models prematurely.
3. Use explicit import/export adapters between Studio projects and Sflip frame projects. Never silently discard layers, timing, audio, assets, provenance or unsupported features.
4. Keep FlipaClip automation optional and behind explicit user permission. Never tap destructive or ambiguous controls automatically.
5. Inventory every visible accessibility node, including unlabeled controls and nested menus. Unknown controls remain visible in the inventory instead of being guessed.
6. Every advertised action must have a verified handler and a test. Unsupported controls must be labelled as discovered but not yet automated.
7. Animate the app's own navigation and feedback consistently; animation must not delay or obscure editing.
8. Preserve source licensing and notices for all imported third-party components.

## Planned integration sequence

### H0 — Baseline and inventory
- Record Sflip and Studio source revisions and existing CI state.
- Expand FlipaClip accessibility discovery into a complete, bounded, read-only UI inventory.
- Record package, labels, resource IDs, hierarchy, bounds, enabled state and supported accessibility actions.
- Retain unknown controls and report scan truncation.

### H1 — Studio workspace import
- Import Studio's project, asset, timeline, renderer, AI director, audio and export code into an isolated module.
- Import the KinetiFrame engine with its Apache-2.0 license and notice.
- Preserve Studio's tests and knowledge assets.
- Add a single Sflip home surface that opens either Studio or FlipaClip companion.

### H2 — Shared project interchange
- Add explicit, versioned adapters for Studio project ↔ Sflip animation-frame data.
- Preserve FPS, frame timing, scene boundaries, backgrounds, foregrounds, vector strokes and reusable assets.
- Produce a compatibility report for features that cannot yet round-trip.

### H3 — Full UI discovery and verified automation
- Build an inspectable control catalog for all FlipaClip screens, menus, dialogs, panels and settings.
- Use accessibility semantics first, then visual/icon recognition only where accessibility metadata is absent.
- Add per-control action contracts, confidence and safety classification.
- Require confirmation for destructive, irreversible or ambiguous actions.
- Re-scan after navigation and state changes; never reuse stale coordinates blindly.

### H4 — Automatic animation and production
- Make Studio's procedural motion, character rigs/IK, frame-by-frame drawing, camera motion, timeline, audio and segmented export accessible from the hybrid home.
- Connect Sflip's existing vector/stroke and FlipaClip draw queue through explicit adapters.
- Add end-to-end sample projects and frame/export validation.

### H5 — Quality gates
- Build and run unit tests after each integration increment.
- Verify Studio project save/reopen, timeline playback, asset provenance, animation rendering and MP4 export.
- Verify FlipaClip scan coverage, calibration, action execution and cancellation on-device.
- Check CMF Phone 1 memory, thermal behaviour and accessibility reliability before enabling heavy workflows by default.

## Current baseline

- Sflip default branch: `main`; latest inspected commit: `2d57fbb4dc23f559402c6225b2641f1702c368d2`.
- Sflip Actions run #3 passed on that commit.
- Studio default branch: `main`; latest inspected commit: `cec0bdf516915e2eba993170214d5abd12c96eb9`.
- Studio is a separate Kotlin/Compose application with a project/scene/layer/timeline model, animation renderers, AI director, asset pipeline, audio/video pipeline and KinetiFrame engine.
- The first integration step must preserve these boundaries rather than claiming the two projects are already merged.

## Definition of done

The hybrid integration is complete only when both workspaces are reachable in the same installed Sflip APK, project interchange is tested, every discovered control is either mapped to a tested safe action or explicitly marked unsupported, animation/export paths are verified, and the GitHub Actions build/tests/artifacts pass.
