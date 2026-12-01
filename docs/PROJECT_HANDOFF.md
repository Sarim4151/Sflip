# Sflip project handoff

**Last updated:** 2026-12-02  
**Repository:** https://github.com/Sarim4151/Sflip  
**Working branch:** `main`  
**Phone-only target:** CMF Phone 1, 6 GB RAM  
**Latest fully verified baseline commit:** `6a8930b449ba97311956bcf607730a1b18a737f2`  
**Latest attempted source commit:** `bfd9e69504658fbffea68aa9a52635f053cbf114` (run #60 failed compilation; do not treat as verified). The test-report artifact contains 1,080 tests with 0 failures/errors, but `:app:compileDebugKotlin` failed before the full suite and APK build completed. Root cause identified: the new `FlipaClipUiSnapshotGuard` was declared twice, once in `FlipaClipUiCatalog.kt` and again in a standalone file; the standalone duplicate is being removed.

## Read this first in a new chat

1. Read this file completely.
2. Read `README.md`, `docs/HYBRID_INTEGRATION_PLAN.md`, and `docs/FLIPACLIP_HYBRID_AUTOMATION.md`.
3. Check the live GitHub `main` HEAD and latest Actions run before editing. This handoff can become stale.
4. Work only in `Sarim4151/Sflip`, branch `main`. Do not touch `Sarim4151/Studio`, `AnimeScienceStudio_Next`, or unrelated repositories.
5. The user works phone-only on a CMF Phone 1 (6 GB RAM). Do not require a laptop, PC workflow, Codex, or Mobilerun.
6. After every source commit, wait for its GitHub Actions run to finish, inspect every step and logs, test reports, APK artifact and APK size. Fix failures before another source commit. Never commit while CI is active.
7. Do not say a feature is done because it compiles. Device-level workflows require actual Android verification. State clearly what is tested in CI versus what remains unverified on-device.

## Product intent

Sflip is an Android-first, local-first 2D drawing, animation and motion-graphics studio. Its native editor is the primary creation environment; AI/script tools, asset discovery and FlipaClip automation are optional enhancements. FlipaClip must not be required to edit or export a Sflip project.

The user values genuinely appealing anime-quality artwork, expressive faces/hair/clothing, organic linework and natural motion. Do not present polygon/straight-line placeholders as finished art. Support real frame-by-frame drawing and animation plus rig/mesh workflows where available. Preserve temporal character/style consistency. Do not use copyrighted sounds.

## Hard workflow and safety constraints

- Free/open-source reuse preferred; inspect license and record attribution before integrating.
- No paid dependency required for core workflows; optional providers may be used when the user supplies access.
- Internet downloads are permitted for references/assets, with source/provenance/license metadata and clear substitution reporting.
- Do not bypass paywalls or subscription limits in FlipaClip.
- Never blind-tap fixed coordinates for FlipaClip controls. Discover controls live, require unique actionable semantics, re-scan after changes and verify resulting state. If a custom-drawn control cannot be resolved safely, pause.
- Destructive actions need confirmation; preserve project identity and active layer identity. Use checkpoints, atomic saves, recovery and resumable work.
- Design for 6 GB phone RAM: bounded caches, memory-aware export, avoid unnecessary on-device image generation, background work and proxy assets where needed.
- Do not check or report APK size. Keep runtime RAM, storage and usability optimized without adding APK-size gates.
- No Mobilerun. No Codex. Phone-only workflow.
- Keep all plans, decisions, test state and next tasks in repository docs so future chats can resume.

## Current architecture

- Native animation editor: upstream KinetiFrame Android editor integrated as a submodule/build modules. It provides the core drawing/timeline/editor surface.
- Sflip app: AI/script provider routing, scene/asset workflows, app navigation and companion functions.
- FlipaClip companion: optional accessibility-based UI inventory and automation. It is not the native editor.
- CI: `.github/workflows/build-apk.yml`; JDK 17, Android SDK 37, Gradle 9.9.1; `gradle verify :app:assembleDebug --stacktrace --no-daemon`; uploads debug APK and test reports.

## Current implementation state

### FlipaClip UI discovery and planner
- `FlipaClipEditorModeDetector`: read-only layout detection from accessibility/OCR evidence; conflicts/uncertainty should produce Unknown.
- `FlipaClipEditorLayoutProfile`: mode-specific semantic roles; resolve only unique enabled actionable accessibility controls.
- `FlipaClipUiCatalog`: live FlipaClip UI inventory with labels, bounds, action IDs and hierarchy paths.
- `AutoDrawAccessibilityService`: checks package and fresh Studio mode before drawing, rechecks before strokes/fills, cancels on rejected/cancelled gestures, supports safe pause boundaries, More Tools and Brush/Bucket option-panel behavior.
- Brush/Bucket settings behavior: double-tap the same parent tool to open options, choose a verified option, tap that same parent again to close, verify closure, then draw. This is not the More Tools menu.
- `FlipaClipHybridWorkflowPlanner`: planning-only workflow separates Classic layer setup, layer inventory, adding timeline frames, Studio transition, timeline capacity, drawing cels and extending/verifying exposure. Duration × FPS is rounded up and overflow-safe. The planner itself does not perform UI side effects.
- `FlipaClipUiSnapshotGuard`: shared two-second freshness/origin check for FlipaClip-only, non-truncated snapshots; rejects zero/future timestamps and invalid age parameters.
- `FlipaClipLayerRowMatcher`, `FlipaClipEditorLayoutProfile`, `FlipaClipMoreToolsMatcher` and `FlipaClipToolOptionMatcher`: the current change applies the shared guard, requires enabled click actions and rejects ambiguous duplicate matches even when bounds coincide. The matcher-wide hardening is covered by new unit tests and awaits CI.
- Commit `587ac75` replaces fixed-coordinate two-layer setup/selection with a Classic → ensure layer → Studio sequence and live action/state checks. Failed or uncertain steps cancel the drawing queue. This path is a first integration, not yet verified against a real FlipaClip device session; actual current UI may expose custom-drawn controls without accessibility labels. If so, improve perception and user-assisted calibration rather than reverting to blind coordinates.
- Legacy drawing model remains limited to BACKGROUND/FOREGROUND semantic roles and two-layer generation. It is not yet an arbitrary user-defined layer/cel model. Do not claim arbitrary-layer native generation exists.

### Official FlipaClip workflow facts to honor

See `docs/FLIPACLIP_HYBRID_AUTOMATION.md` for sources and fuller detail.

- Classic: stage, mini timeline, layer management.
- Studio: full per-layer timeline, audio tracks, groups, frame-range selection, trimming/splitting/retiming and exposure stretching.
- Drawing stage/tools work in both layouts.
- The layout-switcher label names the destination layout, not current layout.
- Distinguish layer creation, timeline frame creation, cel duplication, and exposure stretching/holding.
- Stretch a cel edge to hold a drawing; groups can be stretched for repeated loops.
- Current help says free plan has 3 layers and Plus has no layer limit. Respect subscription restrictions. Older help is stale on some limits and merge/delete behavior.
- Onion skin, grid, stabilizer and brush configuration must be discovered from current UI; do not assume old coordinates/menu positions.
- In-app "Take a quick tour" is available from the project More menu.
- External YouTube playback/transcripts were not consistently accessible. Some descriptions/transcript/chapters and official support docs were reviewed, but do not claim full video playback where it was blocked.

## Latest CI history

- Run #54 (`46718962763`) failed one planner test because a fixture's cel exposures exceeded the 25-frame test scene. This was a test fixture issue, not a production algorithm defect.
- Commit `471cd44` fixed the fixture and added overflow-safe/saturating frame count logic. Run #55 (`46722778707`) succeeded; 1,134 tests, no failures/errors; APK uploaded.
- Commit `587ac75` replaced fixed-coordinate FlipaClip layer taps with live verified controls. Run #56 (`46723903851`) succeeded: checkout, JDK, SDK, Gradle, `verify`, APK assembly and both artifact uploads all passed. CI log confirms `BUILD SUCCESSFUL`. Artifact archive size 57,955,388 bytes; do not mistake archive size for raw APK size.
- Run #57 (`46724781990`) for commit `1308b29075997be5bbd5fb729aa674493b909c85` succeeded. All job steps passed, including the 800 MiB gate and both artifact uploads. The report ZIP contains 1,139 tests across the included test suites: 0 failures, 0 errors, 0 skipped. The raw APK in the artifact ZIP is 149,807,202 bytes (142.87 MiB).
- Run #58 (`46725764870`) for commit `6705904501b8686d72fa6f4222f6f6072ee74b2b` succeeded. All steps passed, including tests/build, the 800 MiB gate and both artifact uploads. The report ZIP contains 1,142 tests: 0 failures, 0 errors, 0 skipped. The raw APK in the artifact ZIP is 149,807,202 bytes (142.87 MiB). The layer matcher now enforces a 2-second snapshot age and fails closed on duplicate matches.
- Run #59 (`46726341817`) for commit `6a8930b449ba97311956bcf607730a1b18a737f2` succeeded; 1,142 tests passed with no failures/errors and the combined APK build completed.
- Run #60 (`46727157436`) for commit `bfd9e69504658fbffea68aa9a52635f053cbf114` failed at `:app:compileDebugKotlin`. The log reports unresolved `FlipaClipUiSnapshot` in the standalone `FlipaClipUiSnapshotGuard.kt`. The uploaded partial reports contain 1,080 executed tests with zero failures/errors, but they are incomplete because app compilation stopped the workflow. Fix the duplicate guard declaration before proceeding.

## Build and test verification policy

- The required CI check is `gradle verify :app:assembleDebug --stacktrace --no-daemon`.
- Accept a checkpoint only when the combined build succeeds and the complete test suite passes with zero failures/errors.
- Do not inspect, report, or enforce APK size. Artifact upload can remain for installation/testing, but size is not a success criterion.

## Roadmap and next actions

1. **First verify the current main HEAD and CI** before any edits; this handoff may be stale.
2. Fix run #60's duplicate guard declaration and verify the full build plus all tests before any further feature work.
3. Continue improving FlipaClip live control inventory: the layer-row matcher now rejects stale (>2 seconds), future-dated and ambiguous snapshots. Next, inspect actual current FlipaClip accessibility snapshots if available; improve semantic matching for custom-drawn controls using screenshot/OCR/icon evidence only as a candidate, followed by explicit state confirmation or user calibration. Add wrong-project, timeout and tap-failure tests. Do not treat the matcher unit tests as a substitute for a live FlipaClip session.
4. Connect `FlipaClipHybridWorkflowPlanner` to a real executor. Support arbitrary requested layers (within FlipaClip's free/Plus limits), layer order/visibility/lock/name where exposed, dynamic timeline capacity, frame additions, cel holds, duplication/groups and state verification. No fixed coordinates.
5. Preserve active layer and project identity through Classic/Studio transitions; transition only at safe pause boundaries.
6. Expand FlipaClip drawing quality pipeline: detailed character design, brush/stabilizer/fill/color configuration, layers, frame navigation, onion skin, screenshot-based post-draw verification and retry/repair. Do not claim visual quality without inspecting output.
7. Evolve native Sflip model from two semantic layers to arbitrary layer metadata/tracks/cels/keyframes/exposure holds, with migrations and persistence tests. Keep old projects compatible.
8. Strengthen native drawing and animation quality, temporal consistency, rigging and genuine frame-by-frame workflows. Validate playback/export on device.
9. Later implement encrypted API-key vault (Android Keystore; no plaintext preferences/logs; exclude secrets from cloud backup) and stable release signing key strategy. Do not commit keys or private signing material.
10. Implement resumable long-form production, asset provenance, export integrity and device memory/thermal profiling.

## Commit/verification protocol

After each cohesive source commit:
1. Wait for GitHub Actions to complete.
2. Inspect all workflow steps and logs, not only the green badge.
3. Inspect test reports for totals/failures.
4. Do not inspect APK size; success means the combined build passes and all tests pass.
5. Fix failures before the next source commit.
6. Update this handoff with the new commit, CI run, test totals, artifact/size and remaining limitations.
7. Never claim on-device verification without an actual device test.

## Source documentation

- `docs/FLIPACLIP_HYBRID_AUTOMATION.md`: current FlipaClip workflows, tutorial research notes and automation safety contract.
- `docs/HYBRID_INTEGRATION_PLAN.md`: product architecture and phase roadmap.
- `docs/ENGINE_SELECTION.md`: editor engine decision.
- `docs/THIRD_PARTY_NOTICES.md`: licensing and attribution.
