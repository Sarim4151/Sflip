# Sflip Product Vision and Production Workflows

**Status:** Product requirements / design direction. This document records intended product behavior; it does not claim these capabilities are already implemented.

## Product objective

Sflip is a universal, natural-language-script-driven **2D frame-by-frame animation studio**. A user should be able to provide an arbitrary video/story script and obtain a coherent, visually appropriate, editable 2D animation project.

The product is not limited to educational videos, a fixed set of cartoon templates, a small list of predefined actions, or any single regression example. The red-ball bounce is one narrow regression test, not the product objective or architecture.

Support varied subjects, styles, settings and stories: people, animals, creatures, objects, vehicles, environments, science concepts, fantasy, comedy, dialogue, interactions, transformations, reactions, multi-scene stories and camera/framing changes.

## Two first-class production workflows

Both workflows must converge on the same universal semantic representation, animation/rendering engine, validation system and editable KinetiFrame project format. They are not separate animation engines.

### A. Prepared Production workflow

The user chooses a video topic and provides or develops a script. ChatGPT-assisted pre-production can prepare a complete, versioned **Animation Production Package (APP)** for import into Sflip.

The package should be able to contain:

- Original script, language, intended audience, style, target duration and production notes.
- Script analysis, story structure, scene breakdown and event sequence.
- Character bible: identity within the story, appearance, proportions, clothing, palette, expressions, pose references and continuity constraints.
- Environment bible: locations, backgrounds, layouts, lighting, atmosphere, palette and spatial relationships.
- Props and asset catalogue: descriptions, visual references, ownership/source/license, checksums and provenance metadata where applicable.
- Storyboards and shot plans: scene intent, composition, framing, camera movement where applicable, transitions and staging.
- Animation directions: actions, sub-actions/phases, poses, key events, timing, easing, anticipation, follow-through, squash/stretch when appropriate, interactions and constraints.
- Visual effects and environmental motion when required.
- Cross-scene continuity rules for characters, objects, environment, screen direction, state and visual style.
- Production manifest mapping assets, characters, scenes, events and animation instructions to stable IDs.
- Validation expectations and any known ambiguities or unsupported requirements.

The package is production guidance, not a rigid template. It must not prevent Sflip from interpreting script details or adapting the plan.

### B. Independent Direct Production workflow

The user can paste any arbitrary script directly into Sflip without a prepared package. Sflip's on-device AI should independently understand and decompose it into an extensible production plan.

It must infer, as appropriate:

1. Story intent and narrative structure.
2. Scenes and event ordering.
3. Subjects, characters, objects and environments.
4. Appearance and visual style.
5. Relationships and interactions.
6. Actions and their phases, constraints and outcomes.
7. Timing, sequencing and temporal relationships.
8. Camera/framing and transitions where relevant.
9. State changes and continuity across scenes.
10. Visual and semantic validation requirements.

Do not force arbitrary scripts into a small collection of predefined templates. Use AI for semantic understanding and extensible planning; use deterministic Kotlin systems for reliable low-level construction, motion primitives, interpolation, rendering, and validation. Add extensible capabilities rather than hardcoding isolated scripts as the solution. Unsupported or ambiguous instructions should be surfaced honestly with a clear fallback or clarification, not silently replaced by unrelated actions.

## Shared production architecture

Both input workflows should use a shared pipeline:

1. Script and optional package ingestion.
2. Semantic understanding and intent extraction.
3. Scene/event decomposition.
4. Extensible semantic scene graph / production representation.
5. Subject, environment, prop and relationship construction.
6. Action/motion planning with phases, timing and constraints.
7. Visual design and shot/framing planning.
8. Deterministic 2D frame generation and rendering.
9. Semantic, visual, timing and continuity verification.
10. Editable KinetiFrame project import.

The shared representation should be versioned and extensible. It should support stable IDs, projects/scenes, entities, appearance, environments, objects, relationships, events/triggers, actions/phases, timeline/durations, keyframes/constraints, camera/framing, transitions, state and continuity. Package ingestion should validate schema versions and asset references, report missing/incompatible data, and preserve provenance.

## Quality gates

Do not equate successful parsing or compilation with a correct animation. Distinguish at least:

- Input/package parsed.
- Semantic plan produced.
- Plan validated.
- Animation compiled.
- Rendered frames verified against script intent.
- Continuity verified.
- Editable project imported successfully.

Critical semantic or visual verification failures must block an animation from being marked valid/successful. Validation should detect missing/wrong subjects, wrong actions or direction, incorrect appearance/colours, timing errors, missing scenes, background/environment mistakes, broken interactions and continuity errors.

Build a diverse regression suite rather than optimizing for one example. Include people walking/running/stopping, animals, object manipulation, dialogue/gestures, vehicles, flight/landing, environmental motion, entering/exiting spaces, multiple interacting subjects, transformations, event reactions, camera/framing changes and multi-scene continuity. The red-ball bounce remains one useful narrow test.

## Performance and device constraints

Target practical phone-first operation, including the user's CMF Phone 1 (Android 16, 6 GB RAM). Instrument model initialization, semantic inference, decomposition, validation, compilation, rendering, verification and import separately. Reuse model/interpreter instances safely, avoid redundant loads and unnecessary inference/tokens, and optimize rendering/import without sacrificing correctness. Do not claim performance improvements without measurements. Preserve offline operation when the required model/assets are available. Keep expensive work off the UI thread.

Model changes, including evaluation of smaller Qwen3.5-0.8B mixed 4/8-bit LiteRT-LM candidates, require verified artifact/runtime compatibility and measured comparison on the target phone. Keep the current working model as fallback until the candidate proves quality, compatibility, speed, memory, heat and battery behavior. A smaller model is not automatically faster or more capable.

## Later phase: narration synchronization (after animation quality is established)

Narration is explicitly a later milestone. First make script-to-animation production reliable and visually coherent.

The future narration workflow should allow the user to import an already-generated narration audio file. Sflip should:

- Run speech recognition and produce a transcript with word-level timestamps (and confidence where available).
- Align the recognized transcript to the original script, handling differences, omissions, additions, pauses and uncertain matches.
- Group words into meaningful phrases and semantic segments.
- Match phrases/segments to the relevant scenes, characters, objects, explanations and animation events.
- Use semantic meaning and word/phrase timing together; do not mechanically change visuals on every word.
- Place and synchronize the narration track with the animation timeline.
- Provide manual timeline correction, re-alignment and editable synchronization markers.
- Preserve the user's creative control and avoid silently changing the animation in ways that contradict narration.

Example: for “The water evaporates because of the Sun's heat,” align the visual of the Sun heating water and the evaporation process with the relevant phrase, rather than simply displaying a new object for each spoken word.

**Audio scope boundary:** this phase is for importing existing narration, recognizing/aliging speech, and synchronizing visuals. Do not add narration generation, TTS, voice-over recording, or audio clip editing/mixing functionality. The user handles audio clip editing separately. Background music and sound effects may remain supported under the existing project policy.

## Intended development order

1. Universal script-to-animation understanding and production engine.
2. Prepared Animation Production Package format and import workflow.
3. Independent direct-script workflow.
4. Character, environment, motion, interaction, style and continuity quality.
5. Semantic/visual verification and editable project reliability.
6. Phone performance and offline robustness.
7. Only after animation quality is established: narration import, word/phrase timestamping, semantic alignment and editable scene/action synchronization.

## Non-negotiable product principles

- Universal arbitrary-script support is the objective.
- Prepared and direct workflows are both first-class.
- One shared engine and one editable project format.
- AI handles semantic understanding; deterministic Kotlin handles reliable execution and rendering.
- Do not overfit architecture to the red-ball test or a few hand-authored templates.
- Never silently claim success when verification fails.
- Narration synchronization comes after animation quality; no TTS, voice recording or audio editing.
- Keep the user's phone-first workflow and repository safety constraints.
