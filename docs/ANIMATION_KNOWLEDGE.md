# Sflip Reference Library + Animation Knowledge

**Status:** architecture and acceptance specification; implementation is staged, not yet complete.  
**Scope:** original 2D character, object and environment animation only.

## Core rule: learn from references, create original work

Reference material is an input to analysis and skill formation, not a default source of finished characters or scenes. Sflip must not simply paste a premade character, trace a sprite sheet, or reuse a reference composition whenever a user asks it to create an animation.

The intended transformation is:

1. **Observe:** inspect selected reference images, model sheets, drawings or animation sequences.
2. **Analyze:** extract useful visual and motion properties, with confidence and source provenance.
3. **Generalize:** convert those observations into reusable construction, style and animation knowledge rather than copying source-specific artwork.
4. **Apply:** use that knowledge with the user's script, approved character bible, scene design and selected art direction.
5. **Create:** produce new original drawings, cels, poses, rigs, props and scene artwork for the user's project.
6. **Review:** compare the result with the user's approved design and animation intent; inspect actual frames and playback; revise where needed.

A reference can be intentionally imported as an asset only when the user or project explicitly chooses that action and its license/use status is clear. Reference-only content must never silently become production artwork.

## System boundaries

### 1. Reference Library

A searchable, pageable catalogue for:
- Character and creature construction, species anatomy, proportions and silhouettes.
- Turnarounds, model sheets, facial expressions, mouth/eye studies and body-part separation.
- Poses, gesture drawings, acting beats and action sequences.
- Walk/run/jump/fall/attack/reaction cycles and other motion examples.
- Linework, rendering, palette, texture and brush examples.
- Props, objects, materials and environments that support animated scenes.

The library owns source records, thumbnails, optional downloaded originals, pack manifests, offline pins and per-file provenance. It must support metadata/thumbnail browsing without downloading full-resolution media, selective pack/file downloads, bounded memory, resumable transfers, checksums, safe extraction, storage limits and user-controlled removal.

### 2. Animation Knowledge

An analysis layer that converts references into structured, editable observations. It should not be a black-box promise that a few examples guarantee good artwork.

**Visual construction knowledge**
- Proportion relationships and landmark positions.
- Anatomy and species-specific structure.
- Silhouette readability, mass distribution and shape language.
- Head/face construction, expression controls and feature placement.
- Hair/clothing/accessory construction and recognizable identity cues.
- Line weight, contour rhythm, edge treatment, texture and palette relationships.
- Perspective, scale, material cues, lighting and scene composition.

**Motion knowledge**
- Key poses, breakdowns and in-betweens.
- Timing, spacing, holds, acceleration and deceleration.
- Anticipation, action, follow-through, overlap and recovery.
- Arcs, balance, weight shifts, contact and foot placement.
- Squash/stretch and deformation appropriate to the subject and style.
- Walk/run cycles, jumps, turns, gestures, reactions and acting beats.
- Loop boundaries, frame durations, pivots/origins and canvas bounds when supplied.

Store observations as structured guidance with source links, confidence, measurement method and whether a value is exact, measured or estimated. Never invent missing frame durations, pivots, anatomy landmarks or loop metadata. Human correction and annotations must be supported.

### 3. Original Artwork and Animation Creation — native drawing only

The creation pipeline consumes:
- The user's script and scene/shot/action plan.
- The user's approved character bible/model sheets.
- Chosen style and visual direction.
- Generalized construction and motion knowledge.
- Explicitly selected project assets, if any.

It outputs new project-owned artwork by native drawing: editable brush strokes, paths, fills, raster/vector cel content, poses, props and scene elements. The engine itself must construct and draw the characters and environments across every frame. It should preserve identity, proportions, silhouette, palette, outfit, accessories and style across shots and frames. Both genuine frame-by-frame drawing and skeletal/mesh animation remain first-class; hybrid scenes are allowed.

The native drawing compiler must translate script and character-bible intent into original character/environment construction, pose solving and actual drawing commands for each frame. It must not default to a premade reference character, copy a source pose sheet frame-for-frame, or substitute crude polygons/procedural placeholders for finished art. AI image-generation providers/endpoints are prohibited for production artwork; do not upload prompts, references or user material to them. Any tracing, direct reuse, template application or source-asset insertion must be an explicit, visible choice with provenance and rights status.

## Character bible and project identity

Each original character should have an editable, approved bible containing:
- Stable identity description and distinguishing features.
- Species anatomy, body proportions and landmark relationships.
- Front/side/back or other approved views where available.
- Silhouette and shape-language notes.
- Face, eye, mouth and expression ranges.
- Hair, clothing, accessories and signature details.
- Palette/material assignments and line/rendering style.
- Permitted variations (poses, expressions, costume states) and forbidden drift.
- Links to approved reference/turnaround images and user corrections.

Reference-derived knowledge may inform the bible, but the user's approved design is authoritative. Intentional changes require approval or an explicit scene-specific variation.

## Motion study workflow

For sprite sheets and image sequences:
- Parse supplied metadata first; preserve source frame order, durations, FPS, loop markers, pivots, canvas bounds and action labels.
- Provide contact sheets, playback, scrubber and frame stepping.
- If metadata is absent, calculate estimates only when technically justified and label them as estimates.
- Let the user mark key poses, contact frames, anticipation, breakdowns, holds and loop seams.
- Summarize movement principles separately from source artwork so those principles can guide a different original character.

A motion reference is not automatically a reusable character, rig, animation clip or license to reproduce the source. Direct reuse is a separate user-authorized operation.

## Style and brush knowledge

Connect visual observations to available drawing tools, including the FlipaClip brush catalogue where relevant. Record preset name, texture, edge, pressure response, stabilizer, thickness and opacity only when observed. Map brush choices to sketch, clean line, flats, shadows, highlights and details. A visual match does not prove a named brush exists or has been selected; live UI state must verify automation actions.

## Continuity and visual quality gates

Review generated frames against:
1. The approved character bible and model sheets.
2. Adjacent frames and held regions.
3. Intended pose/action and motion study.
4. Scene layout, props, environment and camera.
5. Selected art direction, linework and palette.

Flag unexpected face, hair, clothing, anatomy, silhouette, accessory, proportion or color drift; missing/extra parts; line breaks; flicker; scale/pivot errors; background/prop drift; and timing/spacing discontinuities.

Use aligned crops, landmarks, masks and temporal comparisons when available, but keep a human-visible review path, confidence reporting, false-positive correction and approved-change handling. Inspect actual rendered frames/contact sheets and playback. Unit tests, build success, metadata parsing and pixel-change checks are not artwork-quality certification.

Track separately:
- Build/test status.
- Rendering/playback status.
- Automated continuity findings and confidence.
- Human visual-review status and reviewer decision.
- Physical-device/FlipaClip validation status.

If semantic visual review is not implemented, report `NOT_IMPLEMENTED` or manual review required. Never claim an image is verified merely because a render completed.

## Provenance and usage policy

For each pack and file, retain source/repository/page, creator, exact download URL, retrieval date, license and license URL, restrictions/attribution, original filename/archive member, checksum, transformations and derived-file relationships, reference-only versus incorporated status, AI-generated/AI-assisted disclosure, and review decision/reason. Unknown disclosures remain unknown. A pack-level license claim does not replace checking the exact pack/file terms.

## Staged implementation

1. **Catalogue foundation:** metadata schema, source index, search, categories, thumbnails, paging and per-file provenance. No automatic full-pack downloads.
2. **Selective cache:** one-file/one-pack download, resumable transfer, checksum, safe extraction, offline pinning, storage limits and restart persistence.
3. **Motion analysis:** sprite-sheet metadata parser, contact sheet, scrubber, frame stepping, key-pose/timing annotations and explicit estimates.
4. **Character construction knowledge:** model-sheet/turnaround/expression analysis and editable character bible.
5. **Knowledge-to-creation bridge:** convert approved observations into original character construction constraints, pose plans, native stroke/path/fill commands and rig/mesh guidance. The native drawing engine creates the final editable artwork; never auto-insert reference art as output and never call image-generation services.
6. **Continuity QA:** approved-sheet comparison, adjacent-frame checks, scene drift detection, human review and revision tracking.
7. **Tool/style bridge:** verified native KinetiFrame brush knowledge and native editor drawing execution, with session/history/pixel evidence.

Each stage must be independently useful and tested. Keep the phone's memory/storage bounded. Do not require or enable diffusion/image-generation models for production artwork. Reference collections can improve consistency and provide examples, but cannot guarantee perfect original artwork automatically.


## Script-to-native-drawing contract
The system must accept a script even when the project starts blank. It must identify scenes, shots, characters, objects, environments, actions, emotional beats, staging and timing; construct original editable character/environment models; solve key poses, breakdowns and in-betweens; compile actual native drawing operations for every frame; and run temporal, anatomical, silhouette, occlusion and semantic checks. It must create genuine editable cel content through KinetiFrame drawing/session APIs, not direct cache writes or imported generated pictures. It may use local algorithms, geometry, procedural drawing and optional text-only reasoning, but image-generation models/services are not an artwork backend. A successful pipeline run is not visual acceptance: inspect rendered frames/contact sheets and playback, and report uncertainty honestly.
