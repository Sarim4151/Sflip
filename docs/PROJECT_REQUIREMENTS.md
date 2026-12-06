# Sflip — consolidated requirements and decisions

Last consolidated: 2 December 2026. Repository: [Sarim4151/Sflip](https://github.com/Sarim4151/Sflip), `main`. Target: CMF Phone 1, Android, 6 GB RAM; phone-only workflow. See [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md) for live status and [REFERENCES.md](REFERENCES.md) for sources.

> **Authoritative direction (2026-12-06):** Sflip must autonomously understand an animation script and create original 2D artwork by native drawing, frame by frame. It constructs characters/environments, plans staging and timing, authors editable strokes/paths/fills and cel content for every frame, checks continuity and corrects errors, then produces playable animation. AI image-generation services are prohibited for production artwork: keep Gemini/OpenAI/OpenRouter image-generation endpoints disabled; never send prompts, references or user material to them. The native drawing engine must author the artwork through algorithms, geometry, character construction, procedural drawing and KinetiFrame drawing/session APIs. This overrides older requirements that imply user-supplied artwork is mandatory or that Sflip cannot create a complete animation from a script and blank project. FlipaClip automation is not a production route; native KinetiFrame studio is the only animation automation route.

## Product identity
Sflip is an Android-first, local-first **2D animation studio**, not a motion-graphics studio, video-template maker or generic explainer graphics tool.

In scope: character, creature, animal, robot, object and environment animation; hand-drawn frame-by-frame animation; skeletal/mesh rigs; expressive acting; organic drawing; layers, cels, timeline, exposure holds, onion skin; character/prop assets; scene backgrounds, props and effects; editable projects, playback, audio and video export.

Not primary scope: kinetic typography, title cards, infographic animation, generic animated layouts, presentation slides, motion-graphics templates, 3D/Blender workflows, polygon-only or straight-line-only characters, primitive-shape stand-ins, or crude procedural art presented as finished animation.

## Artwork quality
- Aim for detailed appealing anime-quality artwork when selected: organic contours, expressive eyes/faces, layered hair, clear hands/feet, clothing folds, deliberate line weight and intentional composition.
- Preserve identity across frames: face, eyes, hair, outfit, palette, proportions, accessories and signature details.
- Keep static scene elements stable unless movement is scripted. Use readable poses, anticipation, action, follow-through and recovery; avoid jitter, teleportation and random limb changes.
- Support arbitrary subjects/species; no hardcoded single human skeleton or fixed cast.
- Genuine new frame-by-frame drawings and skeletal/mesh animation are both first-class; hybrid scenes can combine them.
- Compile success, JSON validity or pixel changes do not prove artwork quality. Inspect rendered frames/playback for anatomy, composition, semantic correctness, line quality, identity and motion.
- Label drafts honestly. Never silently substitute procedural fallbacks for requested finished artwork.

## Architecture and director
- **KinetiFrame** is the embedded native Android editor and primary drawing/playback/export workspace.
- **Sflip Script-to-Drawing workspace** parses scripts and creates animation-ready scene/shot/action/timing plans, original character/environment construction and native drawing commands that become editable project data. Text-only AI assistance may be used for script understanding, but image-generation endpoints are prohibited.
- **Asset Bank** stores characters, stamps, props, images, audio and references with provenance/license metadata.
- **FlipaClip automation** is not part of the production architecture; all automated drawing occurs in Sflip's native KinetiFrame editor.
- Avoid multiple full editors without a measured feature gap. Lottie and GSAP are reference technologies, not replacements for native frame-by-frame drawing.
- Director workflow: understand genre/topic/script; identify characters/objects/environments/props; create model sheets/character bibles/style guides; break work into scenes/shots/actions/poses/timing; plan layers/cels/background reuse/camera; obtain references/assets with provenance; create actual artwork; validate continuity/audio/export.
- Long-form 10–15 minute work must be resumable in scene/shot checkpoints (roughly five-minute segments where useful), then assembled without losing script, character, background-music and sound-effect timing continuity.

## Native editor automation only
All animation automation must operate inside Sflip's native KinetiFrame editor and share its renderer, drawing/session APIs, cel persistence, compositing and undo/redo history. Do not revive FlipaClip companion automation as a production route.
- Discover live UI state after transitions. Use fresh (≤2 seconds), non-truncated FlipaClip-only snapshots and unique enabled ACTION_CLICK targets. Reject stale, ambiguous, foreign-package or duplicate controls.
- OCR/icon detection may nominate controls but cannot authorize taps by itself.
- Discover Studio/Classic dynamically. Layout button text is destination layout; verify after switching.
- Distinguish layers, frames, cels, holds, groups, copy/paste and exposure stretching.
- Brush, eraser, bucket, fill, color picker, brush presets, thickness, opacity, stabilizer, smudge/blur, lasso/transform, layers, timeline, multi-frame selection and audio need separate verified action contracts.
- Parent panel rule: double-tap Brush/Bucket to open options; choose option; tap same parent again to close; verify closure. This is not More Tools.
- Color picker: open semantically, select one unique verified swatch, verify selected state, close and verify baseline. No hard-coded coordinates or assumptions about hex entry.
- Brush-painted interior coloring is preferred; bucket fill is opt-in fallback. Preserve linework.
- Pixel-change checks prove only pixels changed, not semantic drawing accuracy. Add geometry/artwork quality gates.
- Pause/resume/cancel safely and log outcomes. Fail closed when a custom control or gesture is not calibrated.
- User screen recording (2m55s, 720×1600, ~79fps, 2 Dec 2026) showed brush presets, color wheel/presets/modes, eraser, lasso/transform, More Tools (Smudge/Blur), Studio/Classic, Classic timeline/layers/frame selection/context actions, Bucket threshold/color. It does not calibrate tap/drag/hold coordinates or timing.

## Drawing and color
Legacy roles: `OUTLINE`, `SKY_BG`, `GROUND_PROP`, `CHARACTER`, `ACCENT`. Evolve toward per-material base/shadow/highlight intent (skin, hair, eyes, fabric, metal, wood, foliage, sky, water, glass, light, shadow, highlight). Keep parsing backward compatible and only automate colors when picker selection is verified. Choose brush texture/width/opacity/stabilizer intentionally for sketch, line, flats, shadows, highlights and detail. Test closed/concave contours, containment, stroke clipping, line preservation and temporal color consistency.

## References and assets
Search/download public references/assets when useful or requested; not limited to preinstalled local assets. Prefer public-domain, permissively licensed or user-authorized content; track restrictions. Record source URL, creator, license/license URL, retrieval date, checksum, transformations, cache path, and reference-only versus incorporated status. Never silently replace a missing asset with a placeholder. Tell the user when a fallback is used. Reference images are distinct from final artwork; uploading does not authorize persistent saving.

## Reference Library + Animation Knowledge architecture\n\nSee [ANIMATION_KNOWLEDGE.md](ANIMATION_KNOWLEDGE.md) for the dedicated architecture and staged implementation plan. The governing rule is: references are analyzed to learn general visual and motion principles; Sflip then creates original artwork for the user's approved characters and scenes. Reference assets are not automatically pasted, traced or reused as production art.\n\n## Reference library and visual quality assurance

Reference collections are guides for original artwork, not guarantees of automatically generated quality. A successful download, parsed sprite sheet, unit test or build does not certify an image or animation. Actual rendered frames and playback require visual inspection and frame-to-frame quality checks.

### Reference browser
Provide searchable/browsable categories for:
- Characters, animals, creatures and robots.
- Expressions, facial features, poses and acting references.
- Animation cycles and action sequences.
- Character turnarounds, anatomy studies and separated body parts.
- Props, objects, environments, effects and materials.
- Style references and brush/linework examples.

Each result should expose a thumbnail, concise metadata, source/license status and whether it is reference-only or approved for incorporation. Browsing metadata and thumbnails must not require downloading full-resolution packs.

### On-demand reference downloader and offline cache
- Download individual assets, packs or selected categories on demand; never bulk-download the entire catalogue by default.
- Keep thumbnails, searchable metadata and full-resolution assets in separate storage/cache tiers.
- Cache small thumbnails and metadata first. Fetch full assets only when selected; support explicit offline pinning and user-controlled removal.
- Use bounded in-memory image decoding, thumbnail paging, lazy loading, cache limits and cancellation. Do not decode thousands of images or load entire packs into RAM.
- Download and unpack incrementally with progress, integrity checks, safe filenames/path validation and atomic completion. Interrupted downloads must be resumable or safely restartable.
- Record pack manifests and per-file provenance. Preserve original archives when appropriate, but do not extract every file automatically.
- Show storage estimates and allow the user to choose which packs/categories remain offline.

### Animation breakdown and motion study
For supported sprite sheets or frame sequences, parse available metadata and expose:
- Frame order, frame duration, FPS, loop markers, pivots/origins, canvas bounds and action names.
- Contact sheets and playback scrubber with per-frame stepping.
- Timing, spacing, anticipation, follow-through, squash and stretch, arcs, weight shifts, walk/run cycles, jumps, attacks, reactions and acting beats.
- Comparison of alternate cycles and pose-to-pose spacing.

Never invent missing timing, pivot or loop metadata. If metadata is absent, label measured/estimated values as estimates and allow manual correction. Motion studies are reference/analysis tools; they do not automatically grant permission to copy a source character or reproduce its artwork.

### Character construction references
Use turnarounds, model sheets, expression sheets, anatomy and separated body parts to guide new original character creation. Build an editable character bible with identity-defining features, proportions, silhouette, palette, outfit, accessories, species-specific anatomy and permitted variations. Treat source artwork as guidance, not an automatically reusable character design. Preserve the user's approved original design across scenes and frames.

### Style and brush knowledge
Connect approved visual references to the FlipaClip brush catalogue and the brush-selection rules being developed. Store brush observations such as preset name, texture, edge character, pressure response, stabilizer, thickness and opacity where observable. Map these observations to drawing stages (rough sketch, clean line, flats, shadows, highlights and details). Do not claim a brush was selected or calibrated unless the live UI state confirms it. A reference's visual style is not proof that a similarly named brush exists or behaves the same in the installed FlipaClip version.

### Frame-to-frame continuity and visual inspection
Every generated or edited animation should be reviewable against:
1. The approved character/model sheet and character bible.
2. The previous and next frames, including held/static regions.
3. The intended pose/action, scene layout, props and environment.
4. The selected style and line/color treatment.

Checks should flag unexpected changes in face, eyes, hair, clothing, proportions, silhouette, accessories and colors; missing/extra anatomy or parts; linework breaks; flicker; unintended background/prop drift; inconsistent scale; malformed pivots; and timing/spacing discontinuities. Compare aligned crops/landmarks or masks where available, but retain a human-visible review path and allow false-positive correction. Do not auto-correct a design change that the user explicitly approved. Distinguish detection confidence from acceptance.

Visual quality gates must include actual rendered frame/contact-sheet/playback inspection. Unit tests can verify parsing, geometry, timing and deterministic behavior; they cannot establish that artwork looks correct, attractive, coherent or faithful to the character. Until semantic visual QA is implemented and validated, report it as not implemented or manual review required—never mark artwork verified solely because pixels changed or a test passed.

### Provenance, licensing and AI disclosure
Store provenance at both pack and individual-file level where available:
- Original source/repository/page and author/creator.
- Exact source/download URL and retrieval date.
- License name, license URL and any attribution/redistribution restrictions.
- Original filename, archive/member path, file size and cryptographic checksum.
- Transformations, edits, conversions and derived-file relationships.
- Reference-only versus incorporated status and the project(s) using the asset.
- AI-generated/AI-assisted disclosure supplied by the creator or source; preserve unknown as unknown rather than guessing.
- Any review decision, reviewer and reason for accepting/rejecting an asset.

A pack-level CC0 claim does not replace checking the individual pack's SOURCE.md or license evidence. Keep restrictions visible; do not infer permission from free access or from an asset being used as a reference. For AI-assisted assets, retain the creator's warning and treat inconsistent details or imperfect loops as expected review risks, not quality guarantees.

### Candidate collections to index
These are candidate sources for the catalogue, not blanket approvals. Verify current availability, individual pack contents, SOURCE.md/license terms, attribution requirements and file metadata before downloading or incorporating assets:
- [1,101 CC0 2D asset packs — Tiddybub/2d-assets](https://github.com/Tiddybub/2d-assets): candidate broad catalogue spanning characters, creatures, sci-fi, fantasy, nature, effects and environments; inspect each pack's SOURCE.md.
- [CC0 animated 2D character packs — SpriteCanvas](https://spritecanvas.com/free-sprite-sheets/): candidate sprite-sheet/action-cycle references; verify frame timing, pivots, previews and each pack's license metadata.
- [Modular animated vector characters — OpenGameArt](https://opengameart.org/content/free-cc0-modular-animated-vector-characters-2d): candidate separated character parts and animation actions for construction/rigging study; verify asset-specific terms.
- [Character Prototype Animated — OpenGameArt](https://opengameart.org/content/character-prototype-animated): candidate idle, walk, run, jump, attack, damage, death and roll cycle reference; verify the exact license and included metadata.
- [Free Animated Character Sprites — kndlt](https://kndlt.itch.io/spritedx-character-sprites): creator-described collection of 77 sprite sheets and 231 short clips with JSON timing/provenance; creator warns of AI-assisted output and possible inconsistencies/imperfect loops. Treat as inspect-before-use reference material, not guaranteed production art.

### Reference-library acceptance criteria
- Browse and search metadata without fetching full-resolution assets.
- Download one selected pack/file without bulk-fetching unrelated content.
- Generate thumbnails lazily and cache separately from originals.
- Preserve offline-pinned assets after app restart; enforce cache/storage limits.
- Parse supported sprite-sheet metadata without fabricating absent fields.
- Show frame sequence, durations and pivot information when supplied.
- Surface provenance/license/AI disclosure at the point of use and in exports/project manifests.
- Provide character-sheet and adjacent-frame comparison for visual review.
- Record visual review outcomes separately from unit-test/build results.
- Test memory behavior with large catalogues using paging/lazy decode; never load the full catalogue into memory.

## Background music and sound effects
- Automatic narration, text-to-speech, voice audition, speech synthesis and narration tracks are explicitly out of scope.
- Support user-imported background music and sound effects as independent, editable audio clips in the native animation timeline.
- Background music uses its own audio lane; sound effects can be assigned to separate lanes so overlapping effects mix predictably.
- Preserve source files in the project audio-assets directory, source duration, timeline start frame and editable clip placement. Do not re-encode imported audio during handoff.
- Accept audio formats supported by Android's media metadata/playback stack and KinetiFrame; reject files whose duration or content cannot be read instead of creating silent placeholder clips.
- Keep audio timing, clip volume, trim and fade controls in the native editor. Do not automatically generate or insert speech.
## Reliability and performance
Target CMF Phone 1/6GB: bounded caches, memory-aware export, cancellable background jobs, thermal awareness and local-first storage. Avoid unnecessary on-device image generation; allow approved online asset retrieval with provenance. Save atomically, checkpoint/recover, never overwrite/delete user work without approval. Core editing offline; optional AI/asset retrieval may use internet. No fake progress/export success, silent fallback or untested feature claims.

## Operating constraints
- Only `Sarim4151/Sflip`, branch `main`; phone-only on CMF Phone 1.
- No Codex, laptop/PC setup or Mobilerun.
- Never touch `Sarim4151/Studio`, `AnimeScienceStudio_Next` or unrelated repositories.
- Preserve user commits and verify live GitHub state before every change.
- After each source commit, wait for Actions completion; inspect all steps, full XML, logs, APK/test artifacts and emulator smoke; fix failures before another commit.
- Never inspect, report or enforce APK size.
- Emulator smoke is not physical-device validation. Native script-to-drawing and visual quality must be proven with rendered frames/contact sheets/playback, not UI smoke tests.
- Keep [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md) current.

## Decision: procedural preview removed
The former startup generated a three-scene geometric sample and showed it as a preview. It was not useful animation-quality evidence and violated the no-placeholder principle. New projects now start empty; the procedural-preview action and its canvas preview player are removed. Genuine KinetiFrame drawing/playback, imported projects and AI vector drafts (explicitly labelled drafts) remain. Do not restore the procedural sample as default or call vector drafts finished anime art.


## Script-to-native-drawing acceptance
- A blank project plus a complete script can produce a complete editable 2D animation with original characters, environments, props and scene artwork.
- Every frame contains appropriately authored native drawing content; repeated stills, image slideshows, transforms-only motion and geometric placeholders do not qualify.
- Character identity, anatomy, silhouette, pose, timing, occlusion, props and backgrounds are checked across frames; safe errors are corrected and uncertain decisions are surfaced.
- All output remains editable native project content and survives save/reopen.
- No cloud image-generation provider is invoked and no reference/user artwork is sent to such a provider.
- Text-only script analysis is distinct from image generation and cannot silently activate an image endpoint.
