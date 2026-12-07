# Sflip v2 Verification & Test Report (`TEST_REPORT_GEMINI.md`)

All claims below use strict evidence labels: `VERIFIED`, `UNVERIFIED`, `DISCREPANT`, or `NOT ASSESSABLE`.

## Environment & Capability Limits
- **GitHub push / PR #8 live status / GitHub Actions CI logs:** `NOT ASSESSABLE` (no GitHub access or outbound internet in sandbox).
- **Uploaded archive commit discrepancy:** `DISCREPANT` — Prompt referenced `6b5bdf3c2aec058e4c9c945019d528090cba708b`; uploaded `Sflip-feature-in-app-diagnostics (1).zip` comment is `1687cb1ba656c0c4879540ece5a366b2487c2d40` (`512,887` bytes, `180` entries, `testzip() == None`).
- **KinetiFrame submodule internals (`KinetiFrame/`):** `NOT ASSESSABLE` (empty directory in GitHub source archive; `frameCache.holdDrawing`, `frameCache.exposures()`, and `ProjectSaveDocument(..., linkedCels = ...)` signatures were cross-checked against existing `KinetiFrameProductionPlanImporter.kt` and `NativeContinuityQualityAnalyzer.kt`).
- **Gradle compilation, Robolectric JVM unit tests (`./gradlew testDebugUnitTest`), APK build & signing:** `UNVERIFIED` (no Android SDK, `kotlinc`, `gradle` binary, or Maven cache in sandbox; must be verified by GitHub Actions after applying this delivery to `feature/in-app-diagnostics`).
- **Physical device execution on Nothing CMF Phone 1 (Android 16, 6 GB RAM):** `UNVERIFIED` (only historical diagnostic log `sflip-diagnostics-1796590741791.txt` was analyzed; no new APK was executed on hardware).

## Regressions Discovered in `1687cb1b` During Audit (`VERIFIED` via source inspection)
1. **Negation trap in `AnimationSceneCard.kt`:** `"do not move left to right"` matched `leftToRightPattern`, setting `scriptDirection = 1` despite explicit prohibition. **Fixed** via `ActionSemanticsRegistry.stripNegatedMotionClauses`.
2. **Test A bounce horizontal stability regression in `GeneratedAnimationVerifier.kt`:** `bounce_horizontal_stability_*` enforced `horizontalSpan <= 0.02f` unconditionally on all actions mentioning bounce, rejecting `"A red ball falls from a table, bounces three times on a grey floor, and stops."`. **Fixed** via `ActionSemanticsRegistry.allowsHorizontalTravelForBounce`.
3. **Background separation test regression in `AnimationSceneCard.kt`:** Changing `ColorRole.STONE -> ColorRole.METAL` unconditionally broke `ScriptToAnimationRegressionTest.sameColorSkyAndGroundAreAutomaticallySeparated` (which expects `SKY_BG` when no grey sky is written in the script). **Fixed** by choosing `METAL` when `scriptSkyColor == ColorRole.STONE` and `SKY_BG` when `scriptSkyColor == null`.
4. **Edge-to-edge status bar overlap & LIFO `BackHandler` in `NativeEditorActivity.kt`:** `Back to Sflip` lacked `statusBarsPadding()`, and `BackHandler` was registered *before* `EditorScreen(...)`. **Fixed**.
5. **Premature engine release in `MainActivity.kt`:** `LocalScriptBrain.release()` ran after self-test and after every generation (3 call sites), causing repeated ~15.7–16.4 s cold loads, and script/settings state used `remember` instead of `rememberSaveable`. **Fixed**.
6. **3-keyframe trailing-hold linear degradation in `MotionGeneratorRegistry.kt`:** Subjects with `(0.0, start), (0.8, end), (1.0, end)` skipped dedicated physics/gait generators. **Fixed**.

## Offline Checks Actually Executed in Sandbox (`VERIFIED`)
- **Static Kotlin syntax, delimiter balance, & single-quoted string escape checker** across 16 target Kotlin files (`3,079` indexed main symbols, `28` `MotionKind` entries):
  - Delimiter balance (`()`, `[]`, `{}`, raw/regular strings, comments): **0 errors**
  - Invalid Kotlin backslash escapes inside `"..."` strings (guards against v1's `\s` regression): **0 errors**
  - Local `com.sarim.frameoverlay.*` import resolution: **0 errors**
  - Enum coverage (`MotionKind` registered in `MotionGeneratorRegistry` == contracted in `ActionSemanticsRegistry` == `28/28`): **0 errors**
  - Invalid `ColorRole` / `AnimationSceneCardShape` / `MotionKind` literals: **0 errors**
  - Illegal local `data class` inside function body: **0 errors**
  - Unused imports in new/rewritten files: **0 warnings**
  - Audio policy token scan (`RECORD_AUDIO`, `TextToSpeech`, `MediaRecorder`, `AudioRecord`): **0 violations**
  - Secret/API-key scan across entire archive: **0 matches**
- **Python point-in-polygon interior `fillSeed` verification:** 16/16 new closed contours (`butterfly`, `sofa`, `water`, `branch`, `human` mouth expressions) verified strictly inside `[0, 1]` with strictly interior `fillSeed` in both normal and `facingLeft`-mirrored orientations.
- **Python regex mirror of `ActionSemanticsRegistry`:** 7/7 test cases matched expected `(forbidHorizontalMovement, explicitHorizontalDirection, hasExplicitHorizontalBounceCue)`.
- **Prompt compactness & copy-bait check:** Exact `trimIndent()` length verified at **2,790 chars** for a 40-char sample script (~3,078 chars for Run 3's 328-char script vs. 5,318 chars previously = **42.1% shorter**), with **0** occurrences of `0.20`, `0.80`, `0.24`, or `0.15`.
- **Patch & archive integrity:** `sflip-fixes.patch` verified with `git apply --check` and full byte-for-byte apply verification against untouched `1687cb1b` baseline; final ZIP verified with Python `zipfile.testzip() == None` and exact empty `KinetiFrame/` directory preservation.

## New Automated Test Suite Pending CI Execution (`UNVERIFIED` until GitHub Actions runs)
`app/src/test/java/com/sarim/frameoverlay/parser/UniversalAnimationRegressionTest.kt` adds **21 JUnit/Robolectric tests**:
1. `category01_negatedHorizontalBounceStaysStrictlyVertical`
2. `category02_characterWalksLeftToRightWithLimbArticulation`
3. `category03_animalRunsAndStopsWithTrailingHold`
4. `category04_catChasesButterflyInGarden`
5. `category05_characterPicksUpCarriesAndPlacesObjectUsingAttachment`
6. `category06_twoCharactersConverseFacingEachOther`
7. `category07_carDrivesDownRoadWithSpinningWheels`
8. `category08_birdFliesAndLandsOnBranch`
9. `category09_rainFallsWhileCloudsDrift`
10. `category10_characterEntersOneRoomAndExitsIntoAnother`
11. `category11_multiShotCameraFramingAppliesParallaxAndZoom`
12. `category12_shapeMorphInterpolatesClosedContourSmoothly`
13. `category13_characterReactsWithSurprisedExpressionAndHop`
14. `category14_pondSceneWithFishAndWaterRendersOpaquePixels`
15. `category15_verifierSeparatesCriticalBlockingFailuresFromWarnings`
16. `threeKeyframeTrailingHoldStillGeneratesArticulatedWalkGait`
17. `sceneCardPromptIsCompactAndFreeOfNumericCopyBait`
18. `modelProfileClassifiesInt8CompatibleAndMixed48RequiresNewerRuntime`
19. `computeIdenticalRunsCollapsesStaticBackgroundAndTrailingHold`
20. `staticWideShotParsesAsFixedAndWideShotDoesNotBypassBounceAxisCheck`
21. `nonBounceInPlaceActionClampsHallucinatedHorizontalDrift`

## Recommended Physical-Device Verification Checklist (CMF Phone 1)
1. Run `./gradlew testDebugUnitTest` via GitHub Actions on `feature/in-app-diagnostics` and confirm all unit tests pass (including `AnimationSceneCardTest`, `RedBallBouncePlanFactoryTest`, `ScriptToAnimationRegressionTest`, and `UniversalAnimationRegressionTest`).
2. Install the CI-signed APK on CMF Phone 1.
3. Verify the in-place red-ball bounce script with **"Do not move left to right"**, both with **"Fast local parser"** ON and OFF (testing live `Qwen3.5-0.8B_int8.litertlm` inference).
4. Verify a second consecutive script run with the local model shows `"Reusing warm local model in RAM..."` (`warm_cache_hit` in exported diagnostic log) and skips cold reload.
5. Verify **Back to Sflip** header sits cleanly below the Android 16 status bar/camera cutout, system predictive-back returns to `MainActivity`, and your script text & settings remain intact.
6. Verify **Unload Model from RAM** frees the warm engine and `importer/frame_cache_persisted` logs `nativeExposureHolds: true` with high `heldExposureFrames` and reduced `importMs`.
