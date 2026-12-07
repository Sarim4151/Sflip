# Sflip Canonical Animation Architecture

**Status:** Product architecture / implementation contract  
**Repository:** Sarim4151/Sflip  
**Target branch:** feature/in-app-diagnostics  
**Target device:** Nothing CMF Phone 1, Android 16, 6 GB RAM  
**Last architecture confirmation:** 2026-12-08

This document records the intended architecture for Sflip. It is the governing product and engineering contract for script understanding, semantic representation, production planning, animation generation, validation, and import. Existing implementation, tests, and diagnostic results must be assessed against this contract; they do not redefine it.

## 1. Product goal

Sflip turns a natural-language script into a semantically faithful, editable 2D frame-by-frame animation project. The system must preserve what the script means: which subjects exist, what they look like, how they relate, what they do, where and when actions happen, how the camera frames them, and what constraints must remain true.

The model is an assistant to semantic understanding. It must not be the authority for constructing the complete production plan. Kotlin owns canonical entity resolution, scene semantics, timing, motion resolution, deterministic drawing, validation, and native project construction.

## 2. Canonical pipeline

```text
Natural-language script
  |
  v
1. Script understanding
   Extract entities, attributes, relationships, actions, timing,
   camera instructions, and explicit constraints
  |
  v
2. Canonical semantic scene graph
   Stable entity IDs, coreference, appearance, spatial relations,
   scene intent, action intent, and continuity
  |
  v
3. Validated AnimationProductionPlan
   One authoritative typed representation shared by both routes
       |                                      |
       v                                      v
   Native studio route                  FlipaClip route
   Deterministic constructors,           Translate the validated plan
   drawing, and motion generators         into supported editable operations
       |                                      |
       +------------------+-------------------+
                          |
                          v
4. Semantic and visual verification
   Verify intended subjects, appearance, motion, continuity,
   frame content, and rendered output before import/use
```

Both production routes consume the same canonical semantic representation and validated AnimationProductionPlan. They must not independently reinterpret the original script or invent divergent scene semantics.

## 3. Script understanding

The script-understanding stage extracts a compact semantic proposal. It should identify, where present:

- Entities and entity mentions.
- Appearance attributes: color, shape, size, material, distinctive features, and other described properties.
- Coreference: which later mentions refer to an already introduced entity.
- Relationships: spatial, ownership, attachment, interaction, and relative positioning.
- Actions and interactions, including participants, direction, manner, and intended outcome.
- Temporal information: ordering, duration, overlap, holds, phases, and scene transitions.
- Camera intent: framing, shot size, pan, zoom, follow, and other stated camera behavior.
- Explicit positive and negative constraints, including what must happen and what must not happen.
- Ambiguity and missing information that should be preserved for clarification rather than silently guessed.

The model should propose a compact scene description / semantic scene card, not generate the entire AnimationProductionPlan. Keep the model output bounded and suitable for local inference on the target phone.

## 4. Canonical semantic scene graph

Kotlin resolves the model proposal and script evidence into the canonical semantic scene graph.

The graph must provide:

- Stable entity IDs assigned at entity creation and preserved through every stage.
- Reliable coreference so repeated names, pronouns, and descriptions resolve to the same entity when appropriate.
- Explicit appearance properties attached to the entity, not copied inconsistently into unrelated frame instructions.
- Typed spatial and semantic relationships.
- Explicit scene intent, action intent, constraints, and temporal ordering.
- Stable references between entities, actions, key poses, scene membership, and camera instructions.
- Explicit distinction between separate entities that look alike and repeated mentions of one entity.
- Traceability from resolved graph facts back to script/model evidence where feasible.
- Deterministic handling of ambiguity: do not silently merge entities, invent relationships, or discard constraints.

Stable entity identity is an invariant. An entity must not accidentally become a new subject when it is referenced again in another sentence, action, scene, or frame.

## 5. Validated AnimationProductionPlan

The AnimationProductionPlan is the single authoritative, typed production representation shared by both routes.

Kotlin assembles it from the canonical scene graph, resolving:

- Entity identity and coreference.
- Constructors and appearance parameters.
- Relationships, attachments, and interactions.
- Spatial staging and camera framing.
- Action semantics, motion kind, direction, phases, and constraints.
- Timing, frame ranges, key poses, breakdowns, in-betweens, and held exposures.
- Scene ordering and transitions.
- Continuity requirements and verification expectations.

The plan must be structurally valid and semantically consistent before production. A valid JSON document is not sufficient evidence of a valid plan. Plan validation must reject or flag unresolved IDs, broken references, impossible ranges, contradictory constraints, missing required semantics, and unsupported operations.

Both routes must consume this same validated plan. Route-specific adapters may translate supported operations, but may not silently change the meaning of the plan.

### 5.1 Native studio route

The native route uses deterministic Kotlin constructors, drawing systems, and motion generators to create genuine editable 2D artwork and animation in the native studio.

The implementation must preserve distinct subjects, their appearances, spatial relationships, action intent, frame timing, and continuity. It must not substitute generic geometric placeholders for requested subjects or treat transform-only movement as a complete animation when the script requires articulated or changing artwork.

### 5.2 FlipaClip route

The FlipaClip route translates the same validated AnimationProductionPlan into supported, editable operations in FlipaClip. The adapter must explicitly represent unsupported features and must not claim an operation succeeded merely because a gesture was dispatched.

Track the distinction between:
- Operation requested.
- Gesture/action dispatched.
- Gesture completed.
- Visible canvas or timeline state changed.
- Intended editable artwork/animation actually produced.

If the target editor cannot represent a required operation faithfully, report the limitation. Do not silently omit or replace it.

## 6. No silent route substitution

The route and model selection belong to the user.

- If the user selects a model, Sflip must report whether that exact selected model actually ran.
- If loading, self-test, inference, parsing, validation, or generation fails, report the actual failed stage and reason.
- Do not silently replace model output with deterministic output.
- Do not label deterministic fallback output as model-generated.
- Ask for permission, or obtain clearly expressed prior user permission, before switching to a fallback route.
- Record the selected route, selected model, actual execution route, and any fallback decision in diagnostics.
- If the user has explicitly enabled a deterministic route for the current request, report that route honestly.

A successful deterministic route is useful, but it is not evidence that a selected model ran.

## 7. Semantic validation: validate intent, not just JSON

Verification must compare the requested intent with the resolved scene graph, production plan, compiled animation, and rendered result.

Examples of required semantic checks:

- A requested slide must produce displacement in the intended direction and over the intended interval.
- A blue subject must remain blue unless a stated action changes its appearance.
- Repeated references to one entity must remain one stable entity.
- Two distinct entities must not be merged merely because they share a type or appearance.
- Sky and ground must have independently appropriate properties; they must not accidentally receive identical fills when the scene requires separation.
- A bounce must exhibit the requested vertical oscillation and must not acquire unintended horizontal travel.
- A requested rotation, scale change, attachment, pickup, placement, or interaction must be visible in the resulting animation.
- Camera instructions must affect framing as requested, not merely appear in metadata.
- Negative constraints must be enforced; for example, “do not slide horizontally” must not cause horizontal motion.

Checks should be typed and intent-aware. Distinguish import-blocking failures from warnings, and explain which semantic requirement failed. Reconciliation or repair must never silently change the user's requested meaning.

## 8. Model and runtime status handling

Keep these states distinct and observable:

1. File selection / acquisition.
2. File integrity and file-format validation.
3. Declared model profile and metadata inspection.
4. Runtime compatibility with the actual LiteRT-LM/runtime version and model format.
5. Model loading.
6. Self-test.
7. Inference execution.
8. Inference timeout or cancellation.
9. Output extraction and parsing.
10. Schema validation.
11. Semantic resolution and plan validation.

A model file that passes file validation is not thereby runtime-compatible. A model that loads is not thereby proven to infer successfully. A model that times out is not automatically incompatible. A slow model must be reported as a timeout/performance failure, not mislabeled as an incompatible model.

Diagnostics should preserve the selected model identity, profile, runtime/backend, stage start/end times, timeout, cancellation, and the actual exception/failure category. Never promise acceptable performance for the 487 MB Qwen3.5 mixed48_h1024 model until it has been tested on the physical CMF Phone 1 under realistic memory and thermal conditions.

## 9. Verify the actual animation

Verification must inspect more than plan metadata or import success.

Before import/use, inspect:
- Compiled frame sequence and frame timing.
- Per-entity presence, identity, appearance, and continuity.
- Actual displacement, articulation, rotation, scale, and interaction where required.
- Layer and exposure behavior, including held frames.
- Rasterized/rendered frames and visual differences across time.
- Scene transitions and camera behavior.
- The final editable project representation.

A successful compiler run is not proof of correct rendered artwork. A successful import is not proof of a correct animation. A passing metadata-only verifier is not proof of visual correctness.

Keep separate evidence statuses for:
- Plan/semantic validation.
- Compiler execution.
- Raster/render execution.
- Actual pixel/frame mutation.
- Visual QA.
- Editable project import.
- Human review.
- Physical-device validation.

Do not claim physical-device validation without evidence from the target device.

## 10. Generalization and regression testing

The test suite must not optimize only for a red-ball example. Build a representative matrix covering:

- Different subject categories and recognizable constructed artwork.
- Different colors, shapes, sizes, and appearance attributes.
- Multiple entities in one scene.
- Repeated names, pronouns, and cross-sentence coreference.
- Distinct entities with similar descriptions.
- Relative positions and spatial relationships.
- Directional movement and different motion types.
- In-place motion versus translation.
- Interactions, attachment, pickup, carrying, and placement.
- Camera framing, pan, zoom, and follow behavior.
- Scene transitions and multiple scenes.
- Key poses, breakdowns, in-betweens, and held frames.
- Positive and negative constraints.
- Unsupported operations and explicit route failure.
- Malformed model output, contradictory output, timeout, cancellation, and runtime incompatibility.

Each test should assert semantic expectations and inspect compiled/rendered outcomes where applicable. Include regression cases for previously observed failures such as incorrect color, static movement, unintended horizontal travel, duplicated entities, identical sky/ground fills, malformed scene identifiers, and invalid frame ranges.

## 11. Device, privacy, and product constraints

- Primary validation device: Nothing CMF Phone 1, Android 16, 6 GB RAM.
- The workflow is phone-first. Do not require a laptop/PC setup, emulator, ADB/scrcpy, or Mobilerun for the user's validation.
- Core editor, drawing, timeline, and rendering must work offline.
- Do not send user scripts, references, or production artwork to cloud image-generation endpoints.
- Keep local model/runtime limits, memory pressure, thermal behavior, and inference latency visible in diagnostics.
- Audio scope: background music and sound effects may be supported. Do not add automatic narration, TTS, voice-over generation, voice recording, or audio editing/mixing.

## 12. Engineering and evidence discipline

- Audit the live repository and branch before editing.
- Preserve user commits and concurrent work. Never force-push, destructively reset/clean, or overwrite unrelated changes.
- Work only in the authorized Sflip repository/branch; keep protected integration branches untouched unless explicitly authorized.
- Make small, reviewable changes with tests tied to the architecture above.
- After each source commit, wait for GitHub Actions to complete and inspect all jobs, steps, logs, test reports, and artifact integrity.
- Label findings **VERIFIED**, **UNVERIFIED**, **DISCREPANT**, or **NOT ASSESSABLE**. Explain the evidence boundary.
- Do not conflate CI success, model inference, rendering, semantic/visual correctness, editable import, human review, and physical-device validation.

## 13. Acceptance principle

Sflip is successful only when the animation faithfully expresses the user's script as recognizable, coherent, editable 2D animation. A fast model, valid JSON, a passing unit test, a compiled project, or a successful import is only one piece of evidence. The end-to-end semantic and visual result is the product.
