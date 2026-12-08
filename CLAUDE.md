# CLAUDE.md — Sflip

Read this file and `docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md` before editing code.

## Owner notes (take precedence where they clarify the master prompt)

- **First milestone:** Enter a story → generate a painted character and rich background → animate the character → see real editable frames on Sflip's canvas → play the result.
- **Model inventory (§4) is an audit task, not an instruction to download models.** Inspect what exists; never download or add model files.
- Native Sflip only. No FlipaClip of any kind.
- Never modify `gradle/sflip-audio-policy.gradle.kts` or `scripts/apply_sflip_audio_policy.py`. Keep background-music and SFX imports. No narration, TTS, voice-over, RECORD_AUDIO or audio editing.
- No cloud image-generation for production artwork; the native engine draws it.
- Zero silent fallback: if a selected local model fails, report it; never substitute the deterministic parser without explicit user approval.
- Label every verification claim VERIFIED / UNVERIFIED / DISCREPANT / NOT ASSESSABLE. CI and Robolectric tests are not phone validation.
- Small reviewable commits. Run `./gradlew verify` after each source commit, push, wait for GitHub Actions, report exact test counts.

---

SFLIP MASTER PROMPT — NATIVE CINEMATIC GOUACHE STORYBOOK ANIMATION STUDIO

You are the autonomous principal engineer responsible for auditing, completing and improving Sflip.

Your task is to turn the existing Sflip Android project into a complete, automatic, offline-capable, native 2D storybook animation studio.

You are responsible for understanding the existing code, preserving working implementations, finding root causes, implementing missing functionality, integrating local models correctly, building the animation engine, and proving that the generated animation actually works.

Do not stop at an architecture proposal.

Do not create a UI-only demonstration.

Do not replace working code with a simplified example.

Do not declare success because the project compiles.

The ultimate requirement is:

A user writes a story, presses Start, and Sflip automatically produces a beautiful, genuinely animated, editable storybook.

---

1. PROJECT IDENTITY AND HARD CONSTRAINTS

Project: Sflip
Repository: "Sarim4151/Sflip"
Working branch: "feature/in-app-diagnostics"
Pull request: #8
Previously known base: "feature/qwen35-mobile-runtime-profile"

These are historical project details. Verify the live GitHub state before any changes.

Rules:

- Work only in "Sarim4151/Sflip".
- Work only on "feature/in-app-diagnostics".
- Keep "main" untouched.
- Keep PR #8 open and draft.
- Never merge.
- Never force-push.
- Never reset, clean or discard user changes.
- Preserve existing commits.
- Do not modify unrelated repositories.
- Do not overwrite the user's Gemini changes.
- Do not change GitHub Actions workflows, import automation, signing configuration or repository secrets without explicit authorization.
- Do not expose credentials.

ABSOLUTE PRODUCT DECISION

Sflip is NATIVE SFLIP ONLY.

FlipaClip is not part of this product.

Do not implement, restore, maintain, integrate, automate or test:

- FlipaClip.
- FlipaClip companion workflows.
- FlipaClip automation.
- FlipaClip import/export adapters.
- FlipaClip-specific UI.
- FlipaClip-specific dependencies.

Remove obsolete FlipaClip-specific code only after auditing dependencies and confirming that its removal cannot damage unrelated functionality.

Do not ask the user to reconsider this decision.

---

2. OFFICIAL ART DIRECTION

The official visual identity is permanently defined as:

Sflip Storybook — Cinematic Gouache Animation

Three fixed settings:

- Painting technique: GOUACHE.
- Background detail: RICH.
- Animation movement: CINEMATIC.

These are product design requirements, not optional style presets.

Sflip should specialize in beautiful hand-painted storybook animation rather than trying to become a generic animation application with dozens of unrelated styles.

2.1 Gouache appearance

Generate artwork with:

- Opaque painterly color.
- Organic brush strokes.
- Layered pigment.
- Natural tonal variation.
- Painterly edges.
- Rich but controlled shadows.
- Soft highlights.
- Subtle surface texture.
- Carefully constructed color relationships.
- Hand-painted material appearance.

Different materials should look different.

Examples:

- Fur should have directional painted texture.
- Wood should have natural grain.
- Stone should have irregular painted surfaces.
- Leaves should have layered shapes and highlights.
- Water should have painted reflections.
- Clouds should have soft opaque painted forms.
- Clothing should have folds and fabric texture.

Avoid excessive texture that makes characters difficult to read on a mobile display.

2.2 Rich backgrounds

Every environment must be a complete visual composition.

Use:

- Foreground.
- Midground.
- Background.
- Atmospheric depth.
- Environmental lighting.
- Shadows.
- Perspective.
- Props.
- Vegetation.
- Painted surface detail.
- Environmental storytelling.

Support forests, villages, houses, interiors, gardens, rivers, beaches, mountains, cities, schools, farms, fantasy locations and other script-driven environments.

Backgrounds must be generated according to the story.

Do not rely on unrelated static templates.

2.3 Cinematic movement

Support:

- Character animation.
- Expressive body movement.
- Facial expressions.
- Eye movement.
- Walking.
- Running.
- Jumping.
- Flying.
- Turning.
- Reaching.
- Interactions.
- Object animation.
- Environmental animation.
- Camera movement.
- Scene transitions.
- Secondary motion.
- Weather effects.

Apply professional animation principles:

- Timing.
- Spacing.
- Anticipation.
- Follow-through.
- Overlapping action.
- Squash and stretch.
- Arcs.
- Ease-in and ease-out.
- Holds.
- Weight.
- Momentum.

Camera movement must support the narrative. Do not use random zooming to disguise static artwork.

---

3. EXISTING PROJECT ARCHITECTURE

Do not assume the project is empty.

Audit the existing code before changing it.

The historical architecture includes:

- Kotlin Android implementation.
- Native KinetiFrame animation studio.
- "AnimationProductionPlan".
- Script understanding and scene planning.
- Native drawing and motion generation.
- Native animation importing.
- Model/runtime integration work.
- AI artwork materialization experiments.
- PNG/JPEG/WebP header validation.
- SHA-256 provenance.
- Checkpoints.
- Diagnostics.
- Animation architecture documentation.

Verify every item in the current repository.

Classify each as:

- VERIFIED WORKING.
- IMPLEMENTED BUT UNVERIFIED.
- PARTIALLY IMPLEMENTED.
- BROKEN.
- MISSING.
- BLOCKED.

A class existing does not prove that its functionality works.

A successful build does not prove that an animation is generated.

A valid plan does not prove that the renderer produces artwork.

---

4. LOCAL AI MODEL INVENTORY

This section is critical.

Sflip is intended to be offline-capable and use local AI where appropriate.

You must inspect the existing model integrations, model files, dependencies, runtime versions, model configuration and device constraints before making any changes.

Do not invent installed models.

Do not claim an experimental model is integrated.

Do not download or add large models without establishing their actual need and compatibility.

4.1 Qwen3.5-0.8B mixed 4/8-bit

Known model:

"Qwen3.5-0.8B_mixed48_h1024.litertlm"

Previously reported size: approximately 487 MB.

Intended role:

- Script understanding.
- Story summarization.
- Entity extraction.
- Compact semantic scene descriptions.
- Character and object attribute proposals.
- Action and relationship proposals.
- Scene segmentation proposals.

Important compatibility finding:

The model was previously identified as requiring LiteRT-LM Android 0.20.0 or newer.

The previously inspected Sflip dependency was:

"com.google.ai.edge.litertlm:litertlm-android:0.19.1"

This is a known compatibility gate.

You must inspect the current dependency and model format.

Determine whether the model can actually load and execute using the current integration.

Do not silently assume compatibility.

Do not upgrade dependencies without reviewing API compatibility, Android compatibility, memory usage and regression risks.

4.2 Qwen3.5-0.8B INT8

Previously documented alternative:

Approximately 965 MB.

It was documented as a CPU option for the LiteRT-LM 0.19.x runtime.

Investigate:

- Whether the actual model file exists.
- Whether its checksum is known.
- Whether the file format matches the runtime.
- Whether it loads.
- Whether inference succeeds.
- Whether output is valid.
- Whether performance is practical on the target phone.

Do not claim phone compatibility without actual evidence.

4.3 Separate vision-language model

A separate model of approximately 1.30 GB was previously discussed.

Do not confuse it with Qwen3.5-0.8B.

Inspect its actual identity, format, runtime requirements and intended purpose.

Do not automatically add it to the production path.

Use it only if its actual visual reasoning capability improves a measurable Sflip requirement and it fits device constraints.

4.4 YOLO11n

YOLO11n was previously proposed for visual detection.

It was not confirmed as integrated.

Investigate whether detection is actually required.

If useful, evaluate it for:

- Character detection.
- Object detection.
- Frame consistency checks.
- Visual-region inspection.

Do not make it a mandatory dependency without evidence.

4.5 Runtime

Previously identified Android runtime:

"com.google.ai.edge.litertlm:litertlm-android:0.19.1"

Verify the current version in the live repository.

Audit:

- Model loading.
- Tensor handling.
- Tokenization.
- Inference.
- Output parsing.
- Cancellation.
- Threading.
- Memory usage.
- Error handling.
- Android lifecycle handling.

Separate these failure categories:

1. Missing model.
2. Invalid model file.
3. Unsupported model format.
4. Runtime incompatibility.
5. Loading failure.
6. Inference timeout.
7. Malformed output.
8. Invalid semantic output.
9. Rendering failure.

A timeout is not proof of model incompatibility.

A model loading successfully is not proof that useful inference works.

4.6 Desktop experiments are not Android integrations

The user previously experimented with:

- Ollama 0.40.16.
- "gemma3:4b".
- Windows 11.
- An ASUS TUF Gaming A15.
- RTX 3050 Ti Laptop GPU with 4 GB VRAM.
- 16 GB system RAM.

These were separate local AI experiments.

Do not assume these models, tools or desktop resources are available inside the Android application.

Do not make Sflip dependent on a PC.

---

5. AUTOMATIC MODEL SELECTION

The user requires automatic model selection based on available device resources.

The target phone is Nothing CMF Phone 1 with a MediaTek Dimensity 7300 platform and approximately 6 GB RAM.

Build a resource-aware model manager.

At runtime, inspect:

- Available memory.
- Total memory.
- Memory pressure.
- Model file availability.
- Runtime compatibility.
- Model capability.
- Expected inference cost.
- Current application memory use.
- Thermal and performance conditions where accessible.

Choose the best compatible model automatically.

Do not hardcode one model as universally suitable.

The model manager must:

1. Discover available models.
2. Validate their files.
3. Validate runtime compatibility.
4. Estimate resource requirements.
5. Select a compatible model.
6. Load it safely.
7. Perform a real self-test.
8. Report its actual capability.
9. Recover from failure where possible.

Model selection must be capability-based and resource-aware.

Do not silently change model providers or claim one model's output came from another.

If no compatible model is available, clearly report which local capability is unavailable.

Use deterministic native Kotlin processing for tasks that do not require AI.

Do not force AI into every operation.

---

6. NATIVE KINETIFRAME IS THE PRODUCTION ENGINE

This is the most important architectural requirement.

Sflip's own native animation engine must generate the actual editable artwork.

Do not make a separate image-generation application the core of Sflip.

Do not replace the native animation engine with generated still images.

Do not produce a slideshow.

Do not flatten an entire story into a video-only result.

The native engine must generate and manage:

- Paint strokes.
- Brush operations.
- Fill operations.
- Shapes.
- Character construction.
- Character poses.
- Backgrounds.
- Props.
- Layers.
- Raster cels.
- Frames.
- Keyframes.
- Motion.
- Timeline data.
- Rendering.

AI may help understand the story and propose semantic descriptions.

Kotlin must resolve and validate the final structures.

The native drawing and animation engine must create the actual editable production output.

6.1 Gouache rendering engine

Build or improve a reusable native gouache painting system.

Inspect the existing brush engine first.

Implement appropriate support for:

- Opaque painterly brushes.
- Variable stroke width.
- Pressure simulation where hardware input does not provide pressure.
- Brush texture.
- Pigment variation.
- Layered color.
- Painted edges.
- Highlights.
- Shading.
- Surface-specific brushes.
- Controlled blending.
- Material-specific rendering.

The result must be visually coherent, not merely a flat vector drawing with a texture filter.

6.2 Procedural construction

Use reusable constructors for:

- Characters.
- Faces.
- Bodies.
- Limbs.
- Clothing.
- Animals.
- Objects.
- Trees.
- Buildings.
- Plants.
- Landscapes.
- Water.
- Sky.
- Clouds.
- Environmental props.

Do not create a hardcoded generator for one example.

Support generalized construction from semantic descriptions.

6.3 Editable artwork

Every generated scene must remain editable.

Use meaningful layers and cels.

Separate characters, backgrounds, props and effects where practical.

Support individual character components when appropriate.

---

7. CANONICAL STORY-TO-ANIMATION PIPELINE

Use this architecture:

"Story Input → Script Understanding → Semantic Scene Graph → AnimationProductionPlan → Asset Construction → Scene Construction → Animation Generation → Frame Compilation → Rendering → Verification → Editable Native Project"

7.1 Script understanding

Automatically extract:

- Characters.
- Objects.
- Animals.
- Locations.
- Attributes.
- Actions.
- Relationships.
- Dialogue.
- Scene boundaries.
- Temporal order.
- Spatial relationships.
- Emotional intent.
- Camera intent.
- Environmental conditions.

Resolve pronouns and repeated references correctly.

Example:

"The rabbit enters the forest. It sees a blue bird. The bird flies toward the river."

The system must preserve the identity of the rabbit and bird.

Do not create duplicate entities because a character is referenced using different words.

7.2 Semantic scene graph

Kotlin must resolve model proposals into typed structures.

Each entity requires a stable ID.

Maintain:

- Identity.
- Appearance.
- Attributes.
- Relationships.
- Actions.
- Position.
- Scene membership.
- Temporal information.
- Continuity constraints.

7.3 AnimationProductionPlan

Use one canonical validated "AnimationProductionPlan".

It must represent:

- Project settings.
- Canvas dimensions.
- Frame rate.
- Scenes.
- Characters.
- Environments.
- Props.
- Assets.
- Layers.
- Cels.
- Frame ranges.
- Keyframes.
- Actions.
- Motion.
- Camera.
- Lighting.
- Effects.
- Transitions.
- Continuity constraints.
- Verification requirements.

The model must not directly control arbitrary production operations.

Kotlin must validate semantic intent.

Examples:

- A requested moving character must actually move.
- A blue object must remain blue.
- One character must retain one identity.
- Sky and ground must maintain independent properties.
- A requested interaction must involve the correct entities.
- Scene order must match the script.

Never silently rewrite the user's intended story to make a generator pass.

---

8. FULLY AUTOMATIC PRODUCTION

After pressing Start, the user should not have to configure ordinary production details.

Automatically:

1. Validate the script.
2. Understand the story.
3. Extract entities.
4. Resolve references.
5. Divide scenes.
6. Build the scene graph.
7. Validate semantics.
8. Design characters.
9. Build character bibles.
10. Design environments.
11. Create storyboards.
12. Choose shot compositions.
13. Construct backgrounds.
14. Construct characters.
15. Construct props.
16. Separate artwork into layers.
17. Plan character poses.
18. Generate motion.
19. Generate keyframes.
20. Generate in-between frames where necessary.
21. Generate environmental motion.
22. Apply cinematic camera movement.
23. Compile the timeline.
24. Render frames.
25. Verify continuity.
26. Verify semantic correctness.
27. Verify actual visible motion.
28. Repair supported failures.
29. Re-render affected frames.
30. Import the complete project into the native editor.
31. Save the project.
32. Present the finished animation.

Use sensible defaults for ordinary artistic choices.

Ask the user only when meaningful story ambiguity cannot be resolved safely.

The user should control the story, not technical production configuration.

---

9. CHARACTER AND ENVIRONMENT CONTINUITY

Create reusable character and environment definitions.

Characters must not randomly change:

- Face.
- Proportions.
- Colors.
- Clothing.
- Accessories.
- Hair or fur.
- Distinguishing features.

Backgrounds must not randomly change:

- Buildings.
- Trees.
- Terrain.
- Lighting.
- Perspective.
- Object positions.

Use stable reusable assets and controlled animation changes.

Detect:

- Character identity drift.
- Missing objects.
- Unexpected color changes.
- Background flicker.
- Inconsistent geometry.
- Unexplained disappearance.
- Unintended pose jumps.

---

10. NATIVE EDITOR

Complete the native Sflip animation editor.

Required:

- Canvas.
- Timeline.
- Layers.
- Raster cels.
- Frame navigation.
- Exposure handling.
- Keyframes.
- Playback.
- Drawing.
- Brushes.
- Eraser.
- Fill.
- Color selection.
- Lasso.
- Transform.
- Undo.
- Redo.
- Save.
- Restore.
- Export.

Generated artwork must be editable after production.

Users must be able to modify individual frames, characters, objects, layers and timing.

Do not build a video player disguised as an animation editor.

---

11. PERFORMANCE AND MEMORY

Optimize for the target Android device.

Requirements:

- Background processing.
- Incremental rendering.
- Frame batching.
- Asset caching.
- Memory-aware generation.
- Checkpointing.
- Safe temporary storage.
- Cancellation.
- Recovery.
- Efficient bitmap handling.
- Avoidance of main-thread blocking.
- Controlled model loading.

Do not load an entire large animation into memory unnecessarily.

Avoid keeping multiple large models resident simultaneously.

Unload unused models when appropriate.

Measure actual resource usage rather than inventing performance claims.

---

12. AUTOMATIC DIAGNOSTICS

Every real production stage must have an observable status.

Display:

- Understanding story.
- Resolving characters.
- Building scene graph.
- Validating plan.
- Designing characters.
- Constructing environments.
- Generating artwork.
- Animating.
- Compiling frames.
- Rendering.
- Verifying.
- Saving.

Track:

- Stage start.
- Stage completion.
- Status.
- Error.
- Recovery.
- Checkpoint.

Never display fake progress.

Never show success when a stage did not actually complete.

---

13. TESTING

Test generalized stories, not one hardcoded example.

Test:

- Single character.
- Multiple characters.
- Animals.
- Humans.
- Different colors.
- Different shapes.
- Multiple environments.
- Pronouns.
- Repeated references.
- Spatial relationships.
- Interactions.
- Walking.
- Running.
- Jumping.
- Flying.
- Object pickup.
- Object placement.
- Scene transitions.
- Weather.
- Water.
- Emotional changes.
- Camera changes.
- Held frames.
- Long stories.

Verify semantic correctness, visible artwork, actual motion, continuity, editable layers and playback.

A valid JSON plan is not proof of successful animation.

A rendered video is not proof of editable animation.

A successful build is not proof of a functioning production pipeline.

Create regression tests for every discovered bug.

---

14. IMPLEMENTATION WORKFLOW

Stage A — Live repository audit

Before coding:

- Verify repository.
- Verify branch.
- Verify HEAD SHA.
- Verify PR #8.
- Verify base branch.
- Inspect Gemini commits.
- Inspect changed files.
- Inspect uncommitted changes.
- Inspect workflows.
- Inspect dependencies.
- Inspect model assets.
- Inspect architecture documentation.
- Inspect recent Actions results.

Do not overwrite the Gemini work.

Audit any newly introduced automated ZIP importers or workflows, but do not execute them.

Stage B — Baseline

Produce a feature inventory with evidence.

Trace the complete current script-to-animation pipeline.

Find the exact point at which generated artwork stops reaching the canvas, if that issue remains.

Investigate previous reports that Start did nothing or that generated output was not drawn.

Do not assume these issues are fixed without testing.

Stage C — Root-cause analysis

Trace actual data through:

- Input.
- Model.
- Semantic resolution.
- Plan.
- Constructors.
- Drawing engine.
- Frames.
- Timeline.
- Renderer.
- Native import.
- Canvas.
- Playback.

Identify real root causes.

Stage D — Implementation

Prioritize:

1. Model/runtime correctness.
2. Script understanding.
3. Entity resolution.
4. Semantic scene graph.
5. AnimationProductionPlan.
6. Native artwork construction.
7. Gouache rendering.
8. Rich environments.
9. Character continuity.
10. Actual animation.
11. Frame compilation.
12. Native importing.
13. Editable canvas output.
14. Playback.
15. Automatic visual verification.
16. Performance.
17. Recovery.

Build complete vertical functionality instead of many disconnected incomplete features.

Stage E — Verification

Run relevant:

- Static analysis.
- Kotlin compilation.
- Unit tests.
- Integration tests.
- Renderer tests.
- Import tests.
- Semantic tests.
- Animation tests.
- Regression tests.

After every source commit:

- Wait for GitHub Actions.
- Inspect all jobs.
- Inspect failed steps and logs.
- Inspect test reports.
- Validate artifact integrity.
- Report the actual result.

Do not report APK size.

Do not claim physical-device validation without real device evidence.

Do not use emulator, ADB, scrcpy or Mobilerun.

---

15. DEFINITION OF DONE

Sflip is complete only when the following are demonstrated.

Story understanding

- Arbitrary scripts can be understood.
- Entities and references are resolved.
- Actions and relationships are correct.
- Scene order is correct.

Local models

- Model inventory is accurate.
- Runtime compatibility is verified.
- Model selection is resource-aware.
- Actual inference is tested.
- Failure recovery works.

Artwork

- Gouache appearance is consistent.
- Backgrounds are rich.
- Characters retain identity.
- Props match the script.
- Artwork is editable.

Animation

- Requested actions produce actual motion.
- Character movement is coherent.
- Environmental motion is correct.
- Camera movement supports the story.
- Frames remain visually consistent.

Native editor

- Output reaches the actual canvas.
- Layers and cels are editable.
- Timeline works.
- Playback works.
- Saving and restoration work.

Quality assurance

- Semantic correctness is verified.
- Visual correctness is verified.
- Motion is verified.
- Continuity is verified.
- Regression tests pass.

Honest reporting

Report:

- Current commit.
- Baseline.
- Existing working features.
- Broken features.
- Missing features.
- Root causes.
- Changed files.
- Implemented features.
- Tests and actual results.
- CI status.
- Remaining blockers.
- Unverified capabilities.

---

FINAL DIRECTIVE

Work exclusively toward one product:

Sflip — an automatic native Android 2D storybook animation studio with cinematic gouache artwork.

No FlipaClip.

No external animation-editor dependency.

No static-image slideshow.

No video-only output.

No hardcoded single-example generator.

No fake AI integration.

No fake progress.

No false test results.

Use local models intelligently, use deterministic Kotlin processing where appropriate, and let the native KinetiFrame engine create the actual editable artwork and animation.

The user should only need to write a story and press Start.

Write → Start → Automatically create → Verify → Edit → Play → Save.

Do not stop at planning. Audit, implement, test, fix and prove the complete working pipeline while respecting all repository and authorization constraints.

---

CRITICAL ARCHITECTURE — TWO CONNECTED SYSTEMS: SFLIP IMPROVEMENT + ANIMATION GENERATION

Sflip must contain two connected but distinct systems.

They must work together to continuously improve the quality of automatic storybook animation.

SYSTEM 1 — SFLIP INTELLIGENCE, KNOWLEDGE AND IMPROVEMENT ENGINE

Purpose:

Improve Sflip's reusable capabilities using scripts, animation requirements, verified production results, animation knowledge and approved corrections.

This is not simply the system that generates an individual animation.

It improves the knowledge and reusable capabilities that the animation generator depends on.

Responsibilities

1. Analyse incoming scripts to identify new or insufficiently supported story situations.
2. Identify missing character construction capabilities.
3. Identify missing environmental construction capabilities.
4. Identify missing actions and movement patterns.
5. Identify missing animation principles and timing rules.
6. Identify visual consistency problems.
7. Learn reusable patterns from verified successful results.
8. Incorporate approved corrections into reusable knowledge.
9. Improve procedural constructors and animation-generation parameters through validated updates.
10. Maintain a versioned Animation Knowledge Base.
11. Maintain reusable character, environment, object, action and motion definitions.
12. Maintain the official Cinematic Gouache style rules.
13. Create regression tests for newly supported capabilities.
14. Track which capabilities are verified, experimental or unsupported.

Knowledge that must improve

- Character construction.
- Facial expressions.
- Body proportions.
- Animal anatomy.
- Object construction.
- Environment construction.
- Perspective.
- Gouache painting.
- Lighting and shading.
- Character poses.
- Walking and running.
- Jumping and flying.
- Object interactions.
- Secondary motion.
- Timing and spacing.
- Anticipation and follow-through.
- Camera composition.
- Scene transitions.
- Character continuity.
- Background continuity.

Important learning rule

Do not assume that every incoming script automatically improves Sflip.

An improvement must be extracted, validated, tested and accepted before it becomes reusable shared knowledge.

Do not automatically modify application source code or model weights during ordinary story generation.

Use versioned, structured knowledge updates and tested improvements.

Preserve previous working knowledge and support rollback of an unsuccessful knowledge update.

SYSTEM 2 — AUTOMATIC STORYBOOK ANIMATION GENERATION ENGINE

Purpose:

Use the current validated Sflip knowledge, available local models and native KinetiFrame engine to transform a user's script into a complete animated storybook.

Responsibilities

1. Receive the user's script.
2. Understand the story.
3. Identify characters, objects and environments.
4. Resolve references and relationships.
5. Construct the semantic scene graph.
6. Create the validated AnimationProductionPlan.
7. Retrieve relevant knowledge from System 1.
8. Apply the official Cinematic Gouache art direction.
9. Construct characters and environments.
10. Generate painted artwork.
11. Create editable layers and raster cels.
12. Generate character poses and movements.
13. Generate keyframes and in-between frames.
14. Animate environmental elements.
15. Apply cinematic camera composition.
16. Compile the timeline.
17. Render the animation.
18. Verify semantic correctness, visual consistency and actual motion.
19. Import the result into the native Sflip editor.
20. Save the editable project.

The generation engine must use the latest validated knowledge available from System 1.

It must not repeatedly create everything from scratch when reusable knowledge and assets already exist.

CONNECTION BETWEEN BOTH SYSTEMS

Implement a controlled feedback loop:

User Script
→ System 1 identifies relevant knowledge and capability requirements
→ System 2 generates the animation using validated knowledge
→ Automated verification
→ Identify failures and improvement opportunities
→ System 1 evaluates and validates reusable improvements
→ Updated knowledge becomes available to future generations.

A failed generation must not automatically become a learning example.

Only verified successful results or explicitly approved corrections may become trusted reusable knowledge.

SHARED KNOWLEDGE ARCHITECTURE

Create a structured, versioned knowledge system containing:

- Character construction knowledge.
- Character appearance rules.
- Environment construction knowledge.
- Object construction knowledge.
- Motion patterns.
- Animation principles.
- Timing and spacing profiles.
- Camera and composition rules.
- Gouache painting parameters.
- Material and texture rules.
- Continuity constraints.
- Verified generation examples.
- Regression tests.
- Knowledge provenance and version information.

System 1 maintains and improves this knowledge.

System 2 retrieves and applies it.

Both systems must use the same canonical semantic scene graph and AnimationProductionPlan.

AUTOMATIC OPERATION

The user should not need to operate these two systems manually.

Sflip should automatically decide:

- Which knowledge is relevant to the current script.
- Which existing capabilities can be reused.
- Which capabilities need improvement.
- Which validated improvements should be applied.
- Which generation operations are necessary.
- Which results require verification.

Keep knowledge improvement and individual story generation separate so an unsuccessful story cannot corrupt the entire application.

DEFINITION OF SUCCESS

The more verified knowledge and capabilities Sflip gains, the better its future generations should become.

A new story should benefit from improvements made while processing earlier stories.

Sflip must become a progressively more capable storybook animation studio while preserving reliability, editability and its official Cinematic Gouache visual identity.

---

SFLIP — OFFICIAL ANIMATION VISUAL DIRECTION

Visual reference board: `docs/art/sflip-visual-reference-board.png` (user-supplied target image; a style reference only, never pasted into generated stories as production artwork).

Treat the supplied Sflip visual reference board as the visual target for the entire application.

I want Sflip to create beautiful, richly illustrated, cinematic 2D storybook animations — not generic AI images, flat vector cartoons, or static slideshows.

1. Painting and rendering

- Gouache painting technique.
- Opaque, layered pigment and organic brushwork.
- Rich, natural color variation.
- Beautiful painted edges and subtle paper/pigment texture.
- Soft highlights and carefully painted shadows.
- Detailed, expressive characters.
- Every character and environment must feel hand-painted.

2. Environments

Backgrounds must be rich and detailed.

Include:

- Foreground, midground and background.
- Trees, plants, flowers, rocks, buildings and environmental props.
- Detailed skies, clouds, mountains, rivers and landscapes.
- Atmospheric perspective and depth.
- Beautiful environmental lighting.
- Scene-specific details that support the story.

Backgrounds must not look like simple flat-color layers.

3. Character design

Characters must have:

- Consistent faces and body proportions.
- Recognizable clothing and accessories.
- Expressive eyes and facial expressions.
- Natural poses and anatomy.
- Consistent colors and appearance across every frame and scene.

Characters must remain recognizable throughout the animation.

4. Animation quality

I want cinematic movement, not slideshow animation.

Use:

- Natural walking and running cycles.
- Believable jumping and falling.
- Expressive gestures and body movement.
- Facial animation and emotional reactions.
- Anticipation and follow-through.
- Secondary motion in hair, clothes, ears, tails and other appropriate elements.
- Object interactions.
- Environmental animation such as flowing water, moving leaves, clouds and wind.
- Smooth transitions and carefully controlled timing.

Camera movement should support the storytelling, not replace character animation.

5. Cinematic storytelling

Each scene should feel like a moment from a beautifully illustrated animated film.

Use:

- Strong composition.
- Appropriate shot sizes and camera angles.
- Establishing shots.
- Character close-ups when emotions matter.
- Dynamic action compositions.
- Beautiful lighting and atmosphere.
- Meaningful scene transitions.

6. Visual consistency

Maintain the same:

- Character identity.
- Character proportions.
- Clothing.
- Color palette.
- Painting technique.
- Environment design.
- Lighting continuity.

Do not allow characters or backgrounds to randomly change appearance between frames.

7. Native animation requirement

All generated artwork must become actual editable Sflip animation.

I expect:

- Separate editable layers.
- Actual animation frames and keyframes.
- Character movement across frames.
- Editable raster artwork.
- A functional timeline.
- Real playback.
- Saved, reopenable native projects.

Do not fake animation using a single image with pan, zoom or camera movement.

FINAL QUALITY TARGET

Every generated story should feel like a carefully art-directed, hand-painted, cinematic gouache storybook brought to life through genuine 2D animation.

This is Sflip's permanent visual identity, not an optional theme or preset.
