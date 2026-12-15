# Script-to-Native Drawing: Implementation Audit

**Audit date:** 2026-12-06  
**Repository:** `Sarim4151/Sflip`  
**Audited branch:** `feature/in-app-diagnostics`  
**Audited head before this audit commit:** `a02eb798ca875d8c2de701ee1a0f33d5a5e4249a`

## Executive finding

The app contains a real script-to-native-raster import path, but it is **not yet a verified end-to-end automatic animation feature**. The model-generated plan is the first broken boundary. The supplied CMF Phone 1 diagnostic proves that the local model loads and generates text, but its output does not conform to the app's production-plan schema. The parser rejects the scene before the drawing compiler runs.

Do not describe the current state as "automatic drawing works". The correct status is: **code path integrated; model-to-plan contract failing; device drawing not yet reached or verified**.

## Evidence-based path audit

| Stage | Code path | Finding |
|---|---|---|
| Script input | `MainActivity.kt` | Present. Script, FPS, stage size and default duration are passed into the local planner. The UI did not explain how to describe subjects, setting, timing and action beats; a guide is being added. |
| Local model | `LocalScriptBrain.loadModel/interpret` | Physical-device model initialization and inference succeeded in the supplied log. |
| JSON extraction | `LocalScriptBrain.extractJsonObject` | Succeeded on device. JSON syntax was valid. |
| Production schema decode/validation | `AnimationProductionPlanJsonParser`, `AnimationProductionPlanValidator` | **Failed on device.** Model used `sceneId/shotId/duration/nested shots`; parser requires scene `id/title/startFrame/endFrameExclusive/subjectIds` and top-level arrays. |
| Subject construction | `AnimationProductionPlan.subjects` + `drawingBlueprint` | Required by `validateModelPlan`. Model response had no top-level subjects array. Its nested root/parts shape is not the app's blueprint model. |
| Motion planning | `AnimationActionPlan` + `AnimationKeyPosePlan` | Requires top-level actions and at least two frame-indexed key poses with `jointTransforms.root`. Model instead nested actions and used `rootTransform/keyPos`. |
| Drawing compiler | `NativeScriptDrawingCompiler.compile` | Exists and is wired after plan validation. Converts each blueprint part into smoothed stroke paths and optional fill seeds for each frame, applying interpolated joint transforms. It does not understand free-form script text, invent missing anatomy, or repair an absent/incomplete blueprint. |
| Raster project import | `KinetiFrameProjectImporter.importProject` | Exists and is called after compilation. Rasterizes the per-frame strokes/fills into separate transparent raster layers, persists frame-cache data and saves a KinetiFrame project. |
| Native editor launch | `NativeEditorActivity` | MainActivity opens the imported project after the importer returns successfully. |
| QA / continuity | `AnimationProjectQualityGate`, continuity pipeline | Technical/structural checks exist. They do not prove the subject looks like the described object or that the action reads correctly to a human. |
| Physical device artwork | User-led CMF Phone 1 test | **Not reached by the supplied attempt.** The failure occurs before compilation. |

## Important implementation limitations

1. **The compiler is a blueprint renderer, not a semantic illustrator.** It renders contours and transforms supplied in a valid plan. It cannot turn "red ball" into a circle or infer anatomy from the script unless the planner supplies valid geometry.
2. **Model output and app schema are materially different.** The diagnostic's scene and shot nesting, scene keys, blueprint structure and key-pose fields do not match the Kotlin data model. Merely renaming three scene keys would not fix the missing top-level subjects/actions or invalid geometry.
3. **The observed model output is semantically wrong as well.** It labelled the red ball as `human_001`, did not describe the floor as a background subject, used a one-point part, and supplied no valid frame-indexed action keys.
4. **The current compiler rasterizes each frame from the same base blueprint plus interpolated joint transforms.** This can create genuinely distinct raster cels when poses change, but it does not independently redraw new contour geometry per frame. The quality depends on meaningful multi-joint poses, shape construction and deformation data.
5. **Native import is a raster-layer project import.** `KinetiFrameProjectImporter` creates a project, renders Sflip strokes/fills to bitmaps, writes them through `FrameCacheManager`, and saves the document. It does not dispatch each model stroke through the editor's interactive brush gesture/history pipeline. Confirm editor undo/redo and post-import pixel edit behavior separately on device.
6. **Existing semantic rendering tests use hand-authored valid plans.** They prove the compiler can render a constructed plan and that coordinates can change. They do not test a real `LocalScriptBrain` response, the exact failed model response, or a complete script-only phone run.
7. **The local model self-test is not a planning test.** The 5-character self-test response proves inference callback completion, not the ability to emit a large valid animation plan.

## Required next engineering gates

1. Establish a compact, explicit model-output contract appropriate for the selected small text model; do not assume it can emit a very large production plan with dozens of detailed contours reliably.
2. Add a deterministic subject-construction layer for supported shape families (starting with simple props such as a ball, then more complex organic subjects). The layer must create validated joints/contours/fill seeds and fail clearly for unsupported subjects rather than substitute a human or generic placeholder.
3. Convert compact scene/action output into the exact `AnimationProductionPlan` schema with absolute frame indices and consistent references.
4. Add fixtures from actual on-device model responses and regression tests for schema, semantic subject type, geometry, motion beats and frame coverage.
5. Verify a script-only run produces per-frame raster differences where intended, distinct editable subject layers, a valid native project, save/reopen and user editing.
6. Inspect contact sheets and playback; automated nonblank-frame checks are insufficient for semantic drawing quality.
7. Validate undo/redo, cancellation/recovery and real CMF Phone 1 behavior separately. Do not use emulator success as a substitute.

## Acceptance test: red ball

A valid plan must include a `ball` subject, a separate `ground`/environment subject, an explicit downward fall, ground contact, squash, one rebound, and a final rest. The ball needs a round closed contour, outline and red fill seed. Key poses must use frame indices and root/joint transforms; the ground should remain visually stable. The result must show the ball at distinct positions and a squash/rebound deformation, not a repeated still or a human-shaped placeholder.

## User script guidance

See [SCRIPT_WRITING_GUIDE.md](SCRIPT_WRITING_GUIDE.md). The user should write natural-language descriptions, not JSON. Sflip is responsible for converting them into the internal schema and must report when it cannot do so.
