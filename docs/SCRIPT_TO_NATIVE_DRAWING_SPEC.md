# Sflip Script-to-Native-Drawing Specification

**Status:** Authoritative product direction, approved 2026-12-06  
**Repository:** Sarim4151/Sflip  
**Production editor:** Native KinetiFrame studio

## Goal

Given a complete animation script and a blank Sflip project, Sflip should autonomously create a complete, original, editable 2D animation with minimal user intervention. Sflip must understand what happens and draw the artwork itself, frame by frame.

## Required pipeline

1. **Script understanding:** parse scenes, shots, characters, species, props, environments, actions, emotional beats, staging, camera intent and timing.
2. **Character/environment construction:** create original editable models, proportions, silhouettes, anatomy, facial features, clothing, materials, props and scene layouts from the script and approved design constraints.
3. **Animation planning:** solve action beats, key poses, breakdowns, in-betweens, holds, anticipation, follow-through, overlap, arcs, contact and recovery.
4. **Native drawing compilation:** convert each frame into ordered native drawing operations: brush strokes, paths, fills, shapes and editable raster/vector cel content. Use KinetiFrame's supported drawing/session APIs and preserve layers, cels, undo/redo, compositing and save/reopen.
5. **Temporal and semantic QA:** compare frames to the script, character bible, scene layout and adjacent frames. Detect anatomy/silhouette/identity drift, missing parts, occlusion errors, flicker, palette drift, timing discontinuity and missing artwork.
6. **Correction and recovery:** automatically repair deterministic/high-confidence errors; checkpoint each frame/command; resume safely after cancellation or process failure; surface uncertain artistic choices for review.
7. **Playback and delivery:** render, play, save and export the editable animation project.

## Non-negotiable distinctions

- Every frame must contain the artwork appropriate to its action and pose. A repeated still, slideshow, transform-only movement or placeholder is not a newly drawn frame.
- Reuse/holds are valid only for intentionally static regions or explicitly planned exposure holds.
- All generated artwork must remain editable native project content.
- A command being dispatched, accepted, executed, rasterized or producing changed pixels does not prove that the intended artwork was drawn or visually accepted.
- Report build/test, drawing execution, raster mutation, semantic QA, human visual review and physical-device validation as separate evidence states.

## Image-generation prohibition

AI image generation is not the production method. Keep Gemini, OpenAI, OpenRouter and other image-generation endpoints disabled for artwork. Never send prompts, reference images, user artwork or other user material to cloud image-generation services. Do not create one generated picture per frame and import it as the animation. Native drawing algorithms, geometry, procedural construction and stroke/path/fill synthesis must author the artwork. Optional text-only reasoning for script understanding is distinct and must not silently invoke image generation.

## Architecture constraints

- Native KinetiFrame editor is the sole production drawing/automation route.
- Use the visible editor's shared StudioViewModel/StudioSession/DrawingManager APIs; do not write directly into live frame caches or bypass history/lifecycle.
- Reuse existing scheduling, stroke dispatch, cel materialization and checkpoint components only where they support native drawing without invoking image-generation providers.
- Preserve character/model-sheet continuity and asset provenance. References teach general principles; they are not silently copied or traced into production artwork.
- Support arbitrary character types and styles; do not hardcode a single human skeleton or fixed cast.
- Keep core drawing local-first and usable without an AI model.

## Acceptance gates

- A script-only blank-project test creates a multi-scene or multi-action animation with original characters/environment and distinct pose drawings.
- Contact sheets and playback demonstrate coherent movement, not repeated stills.
- Frame/cel data is editable; brush/path/fill content survives save/reopen and supports undo/redo.
- Automated continuity and semantic checks produce inspectable findings and correction receipts.
- Cancellation, interruption and resume do not corrupt completed cels or silently skip frames.
- CI tests validate parser/planner/compiler/drawing/history/persistence/QA; visual acceptance requires actual rendered-frame review.
- Device-only claims require user-led CMF Phone 1 validation; hosted emulator smoke does not substitute.

## Implementation sequence

1. Connect script parsing and AnimationProductionPlan to AutomaticFrameScheduler.
2. Build character/environment construction and pose-solving data models.
3. Implement a deterministic native drawing compiler that emits actual KinetiFrame drawing commands.
4. Integrate sequential frame execution, checkpoints, cancellation and resume.
5. Add per-frame semantic/temporal QA and bounded corrections.
6. Integrate the full workflow into the native editor UI and production project save/reopen.
7. Validate with multi-frame visual tests, hosted CI and user-led phone testing.

This specification supersedes older wording that limits Sflip to arranging user-supplied artwork or implies image-generation providers are required to produce complete animation.