# CLAUDE.md — Sflip

Read this file, `HOW_SFLIP_WORKS.md` (how everything works, script format, step by step) and `docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md` before editing code. **Every change or fix must update `HOW_SFLIP_WORKS.md` and the progress list below in the same commit.**

## Start here (documentation map)

| I want to... | Read |
|---|---|
| Set it up and make my first animation, step by step, with every link | `docs/SETUP_STEP_BY_STEP.md` |
| Understand how Sflip works, the script format, every word it can draw | `HOW_SFLIP_WORKS.md` |
| Set up the laptop or phone painter in detail | `docs/painting-model-setup.md` |
| See which outside projects and models were checked (and their licences) | `docs/REFERENCE_SOURCES.md`, and Part 10 of `docs/SETUP_STEP_BY_STEP.md` |
| See the engine design | `docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md` |
| Work on the code (rules, tests, commit steps) | this file, then `HOW_SFLIP_WORKS.md` section 7 |

Files that must change together: any behaviour change updates `HOW_SFLIP_WORKS.md` and the progress list below; any new setup step, flag or link updates `docs/SETUP_STEP_BY_STEP.md` too.

## Owner notes (take precedence where they clarify the master prompt)

- **First milestone:** Enter a story → generate a painted character and rich background → animate the character → see real editable frames on Sflip's canvas → play the result.
- **Model inventory (§4) is an audit task, not an instruction to download models.** Inspect what exists; never download or add model files.
- Native Sflip only. No FlipaClip of any kind.
- Never modify `gradle/sflip-audio-policy.gradle.kts` or `scripts/apply_sflip_audio_policy.py`. Keep background-music and SFX imports. No narration, TTS, voice-over, RECORD_AUDIO or audio editing.
- No cloud image-generation for production artwork.
- **Owner decision (2026-12-08): painted art comes from a local on-device painting model.** Shapes and lines alone cannot reach the reference boards. The model paints backgrounds and character sheets once per story (offline, no cloud); the native engine cuts them into layers and cels and animates them (no slideshow, no per-frame video). The model file is installed on the phone by the owner, never committed to git. This overrides "never add model files" for this one model and "native engine draws all artwork". If the model is missing or fails, report it (zero silent fallback).
- Zero silent fallback: if a selected local model fails, report it; never substitute the deterministic parser without explicit user approval.
- Label every verification claim VERIFIED / UNVERIFIED / DISCREPANT / NOT ASSESSABLE. CI and Robolectric tests are not phone validation.
- Small reviewable commits. Run `./gradlew verify` after each source commit, push, wait for GitHub Actions, report exact test counts.
- Owner (2026-12-09): always run builds, tests and CI waits **in the background** and keep working on the next task meanwhile.
- Reference boards (`docs/art/`) define **how things look**, never **what appears**: the script decides content. See "UNIVERSAL VISUAL STYLE RULE" at the end.
- Reply style the owner asked for: caveman mode (short, small words, max 3 bullets) and ponytail (smallest complete change). Code and tool calls stay normal.

## Progress so far (update after each milestone step)

Branch `feature/in-app-diagnostics`. Last CI-verified state: see `git log`; every commit below passed local `verify` and CI unless marked.

Done:
- Step 0: Gemini ZIP imported via `tools/import_gemini_zip.py` + test fix (`e1de224`, `9171e5f`).
- Task 1: legacy FlipaClip gate files and stale docs removed (`79b114f`). CI 1302/0.
- Forward-kinematics fix: child limbs stayed detached on moving bodies (`54f518a`).
- Two-joint rigs: human knees/elbows, quadruped 4 two-joint legs, bird wingtips, tree canopy_top; gait, wave, jump, crouch, pick-up poses in `ArticulatedPoseLibrary` (`30c0f39`). CI 1311/0.
- Parser: "X picks up Y" / "picks it up" → walk, crouch, lift to chest (`30c0f39`).
- Milestone 1, painted look: every raster fill painted as gouache (`GouachePaint`, wired in `KinetiFrameProjectImporter.scanlineFillPolygon`); texture anchored per shape, so held cels stay identical. Backdrops gain depth (`AnimationSceneCardPlanAssembler.environmentDepthParts`): outdoor far hills, hedge, clouds, grass; indoor wall panel, window, picture, floorboards. New roles `DISTANT_HILL`, `CLOUD` (`d823a5d`). CI 1314/0.
- Milestone 1, faces: human eyes, pupils, brows, blush, back hair (long for girl/woman words) (`fe3ecc5`). Local verify 1315/0; CI pending at time of writing.
- Pixel tests use `isPaintedShade` (same hue, brightness 0.7–1.3) instead of exact RGB.
- Bodies and clothes from story words: capsule limbs, organic torso, cape, beard, wizard hat, skirt; colour words bind only to their own noun (`3c201f1`). CI 1316/0.
- Hand-inked outline: anti-aliased, tapered, width swell (`ce461fc`); line colour is a deep shade of the shape's own fill (`a199c49`). CI 1317/0.
- Painting model (owner decision): MediaPipe Image Generator + SD 1.5 converted on PC (`tools/convert_painter_model.py`), .zip importer, self-test (`df01f39`). Optional laptop painter over Wi-Fi with pairing code (`tools/sflip_painter_server.py`), phone-only kept (`ee33ef1`). CI 1322/0. Google marked the MediaPipe image generator unsupported (Feb 2026).
- Start paints one story backdrop (laptop or phone painter) and puts it on the editable background layer; no painter = shapes, with a status message; painter failure stops Start and reports it (`StoryBackdropPainter`).
- Frame-by-frame painting on the laptop: each drawn frame's pose sketch is repainted (img2img), held frames reuse it; no cut-out limbs (`04e84be`). CI 1325/0.
- Steady background: backdrop painted once; per frame only pixels near the characters take the new paint, feathered edge (`keepPaintNearCharacters`) (`671ec75`). CI 1326/0.
- Painter prompts use the cast from layer names: backdrop prompt drops cast names (they go to the negative prompt); frame prompt names the cast (`ed40150`). CI 1326/0.
- Start no longer fails late on long stories: over 1000 frames skips painted backdrop / frame-by-frame with a message; laptop-off errors say how to fix (`b12e6ed`). CI 1326/0.
- Screen kept awake while painting and importing (sleep can drop Wi-Fi to the laptop) (`46e0dd8`). CI 1326/0.
- Word database: ~150 more story words drawn with the closest body (bears/lions/wolves, farm and wild hoofed animals, rodents, fowl, sea life, insects, people roles, more trees/flowers/houses/water/vehicles), named by the story's word; new robot (metal human rig + antenna) and dragon (quadruped + wings) bodies. CI 1327/0 (`c9b0d83`).
- Animal legs, snouts and ears drawn as rounded capsules, not rectangles (no straight-edged code look). Emoji/icon libraries tried and rejected by the owner: flat symbols, not animated characters. CI 1327/0 (`292c5cf`).
- Laptop story reader (`/describe`, Ollama): the laptop reads the story into a place + character looks; backdrop and frame prompts use it, so any subject can be painted. Ollama off = reported, raw words used. Local verify 1329/0.
- Second generator "Whimsical Storybook Cartoon" beside Cinematic Gouache (`SflipStyle`, `StyleProfiles`, `StyleChooser` on the start screen). Same pipeline; style changes painter prompt, pastel palette, warm-brown line, smoother surface, big shiny eyes. CI 1329/0 for `726e3fc`; local verify 1331/0 for this change. Cartoon blinking, talking mouth, squash-and-stretch, identity sheets: not done.
- Talking: "says/asks/shouts…" makes a person stand and talk; jaw wedge (`jaw` joint, `mouth_gape` part) flaps ~5 syllables/s and hands gesture; quoted speech sets scene length (2.5 words/s + 0.5 s) unless the script gives seconds. Deterministic path, humans only. Not real phoneme lip-sync; animals/multi-scene/model path not done.
- Only the speaker talks (nearest person before the speech verb, matched by word, so the second of two same-body people can talk; "…, she says" / "it tells its mother" = the pronoun's person talks, fixed 2026-12-15); the listener stands still. Learning (`WordLessons`): story words the parser cannot draw are noted as misses (never change drawings); an approved lesson `approve(word, like)` draws the word with the body of a known word, named by the story word. No UI to approve yet; no automatic learning from verified results yet.
- Science, comic and documentary words: superhero/villain/scientist/alien (person rig, heroes caped), monster/creature/dinosaur (beast body), spaceship/UFO/satellite (rocket body), castle/city/lab/tower (building); atom (nucleus + 3 orbits + electrons), particle, molecule, cell (nucleus), virus (spikes), planet, Saturn/Uranus (ring), black hole (accretion disc), bubble. Laptop story reader prompt moved to `tools/sflip_story_reader_prompt.txt` (science accuracy, superhero costumes, "What if" stories). Guide: `HOW_SFLIP_WORKS.md`.
- System 1 first slice: `WordLessons` is versioned (history, source, rollback); lessons start EXPERIMENTAL and become VERIFIED only after a story using them passes both quality checks; "Teach Sflip new words" card on the start screen (misses list, teach, undo). Reference source licenses audited in `docs/REFERENCE_SOURCES.md` (nothing imported; OpenGameArt unchecked; OpenToonz samples non-commercial).
- Blinking: human eyes and pupils ride an `eyes` joint; every ~74 frames (≈3 s at 24 fps) the eyes squeeze shut for 3 frames (`MotionGeneratorRegistry.isBlinkFrame`), offset per character. Both styles. Animals do not blink yet.
- Every being, not just people: all animals/creatures get round eyes with a catch-light on an `eyes` joint (`SubjectConstructorRegistry.roundEyes`) and blink; animals can be the speaker (converse + head nod, no mouth yet); beings are always named by the story word ("Fox", not "Cat"). Multi-scene stories on the built-in parser (`MultiSceneStoryPlanner`): split at "Scene N", "Cut to", "Meanwhile", "Later", "Next scene", "Fade to" or blank lines; leading he/she/it/they = first being of the previous scene; returning characters keep their first colours; back-to-back scene ranges. Painter still paints one backdrop per story (per-scene painting is next).
- Phone-directed, laptop-painted: one painted backdrop per scene (per background layer); each painted frame uses its scene's words; painted frames cached by sketch+prompt+seed+style, so a cut-off Start resumes; Ollama reader deterministic (temperature 0, seed); laptop `/health` reports pose lock (img2img or optional `--controlnet`) and story-reader readiness, shown on "Save and test laptop". Tests: per-scene backdrops, resume without repaint, laptop-off error. ControlNet and all laptop/phone runs: UNVERIFIED.
- 24 fps: moving characters drawn anew every frame (checked: walk/jump/talk = 24 different frames per second); still characters and backgrounds drawn once and held. Painted frames: only moving characters take new paint, still ones keep their first painting (`repaintMovingOnly`).
- Animals talk with a moving mouth (every eyed being gets a `jaw` + mouth wedge); capes trail when moving (follow-through) and hang still otherwise; atoms spin; new words fire/flame/torch (flickers), flask/beaker/test tube/potion, DNA/gene/chromosome (turns). Fix: "X stands/sleeps/lies in Y" no longer walks X. "X sits" = real sitting pose (people and four-legged animals). Camera words on the built-in parser become the shot's camera move. New words: explosion/blast/supernova/fireworks, lightning/thunderbolt (flicker), microscope/telescope. Reaching (up/forward) and falling snow/leaves (effect layer) added. Vehicles/objects now drawn (boat, ship, train, bicycle, motorcycle, airplane, helicopter, sword, book, guitar, phone, computer). Model memory gate: script model loads only with enough free RAM (NOT_ENOUGH_MEMORY reported); painter and script model never both in RAM.
- Feelings on faces (sad/angry/scared/happy change brows, eyes, mouth of the right being), parser-only; UNVERIFIED on phone. Groups ("three birds", "a herd of cows") draw several copies; forest words draw a tree; default outdoor ground is green. Checked by rendering frames on the build machine (shapes look right, flat; painter look UNVERIFIED). Camera shake and drifting clouds added. Model picker by free memory added (UNVERIFIED on phone). Hand-drawn wobble on character/prop outlines (checked by rendering). Scene fades ("Fade to") drawn as an editable top layer, shape path only. Laptop character look lock (`--ip-adapter`, first painted frame = character sheet), dry-run tested only. Same-body beings split into separate characters; ~150 more words (stand-in bodies). Quality checks: colour continuity, background flicker, parts kept (verifier); auto-repair fixes colour drift and backdrop flicker before the checks and reports each repair; auto camera pushes in on feelings. Tail follow-through (spring settle). Own bodies for elephant, snake, octopus. Fix: "moves across" with no side now travels (was frozen). Time of day: night (moon, stars), sunset/dawn (orange sky, low sun). Beach/desert (sand, sea strip) and snow (white) grounds. Happy animals wag their tails. Eye contact (pupils look at the other character). Fix: each person's hair/clothes read only their own words (boy no longer got the girl's hair); split people get different clothes colours. Mouth shapes follow quoted words (letters, no audio). Laptop painter: optional LCM-LoRA (4-8 steps) and SD 1.5 style LoRA, dry-run tested only. Painter told per frame what each face does (talking/mouth shut/blink/feeling); fades baked into painted frames.

Session log 2026-12-09 (all on `feature/in-app-diagnostics`; app tests 292 run, 0 failed locally at `947393d`; CI success on `5259ee3`, `5459654`, `61d796e`, `947393d`; `19bbfa7` and `71a79b3` were cancelled by later pushes; `6889753` and `dc0791c` not individually confirmed):
- `27ce324` quality checks (colour steady, background steady, parts kept). `5259ee3` auto-repair (`GeneratedAnimationVerifier.repair`, shown in Start status) and auto camera (feeling = push-in).
- `19bbfa7` tail follow-through (spring settle); own bodies for elephant, snake, octopus.
- `71a79b3` fix: "moves across" with no side stood still, now travels left to right.
- `6889753` night (moon, stars) and sunset/dawn (low sun) skies. `5459654` beach, desert and snow grounds, sea strip.
- `dc0791c` happy animals wag tails. `61d796e` eye contact (`gaze` joint); each person's hair and clothes read only their own words (`lookText`); split people get different clothes colours.
- `947393d` mouth shapes follow quoted words (`mouthShapes`, no audio); laptop painter `--lcm-lora` (4-8 steps) and `--style-lora file:weight`; `tools/test_sflip_painter_server.py`.
- Last pass (UNVERIFIED on phone): hair/ear follow-through (`hair`, `flop_ear`, `ears` joints), opening-shot camera (`OPENING`), backdrops with mountains+snow caps, meadow flowers and kitchen/bedroom/classroom/library furniture, brush streak direction per shape, painted-frame flicker check (logged). Squash/stretch/anticipation already existed for jumps.
- Dragon wings beat together on a `wings` joint while it travels (UNVERIFIED on phone). Pond/lake/river ripples drift and shimmer (`ripples` joint). Running four-legged animals gallop (`GALLOP_SWING`). Rainy/stormy skies: grey sky, dark cloud banks. Fix: kitchen/bedroom/library stories got a blue sky wall and a grass floor (planner missed room words); one shared list now. Render-checked on the build machine: mountains, meadow, storm, kitchen, dragon. Fix: every being read the whole story, so the rabbit flew because the bird flies and the dog copied "picks up"; now each being reads its own sentences with pronouns resolved (`ownSentences`). Steps in separate sentences now happen in order (run, then jump; "then it stops" = hold).
- Story sweep 2026-12-15 (50 varied stories through plan → compile → repair → verify → render on the build machine; no crashes, no verify failures, 4 gave no plan). Fixed: "Cut to:"/"Meanwhile," right after a sentence end now split scenes ("The next day", "That night" too); a story that is only a camera sentence ("Zoom in on the sleeping baby…", "The camera pans across a forest as a deer walks.") keeps its content (only camera words removed); the camera move is read from the camera words only (a box sliding "left to right as the camera pans right" gave a left pan). CI 5235733 success. Fixed next: a single character with a travel verb and no side ("walks to the park", "walks home") walked on the spot, now goes left to right; unknown verbs (dance, cook, write, look at) slid beings across the scene, now they stay; held things (apple, book, wand) flew off on their own, now only a sentence's subject moves; "gallops/trots/jogs" = run; a wave with no walking words waves on the spot; the sun rises and sets. Fixed: multi-scene backdrops (renamed `s1_scene_bg_…`) rode the camera, so every scene got a "background held steady" repair that froze the backdrop zoomed while the characters zoomed out. New: dance motion (`MotionKind.DANCE`: beat bounce, hip swing, arm pumps, knee lifts), UNVERIFIED on phone.
- Mythology pack 1 (owner asked for more mythology and stories): pegasus, unicorn, centaur, griffin, sphinx, Cerberus, phoenix, hydra, kraken, ghost (own bodies or marks on the closest body); minotaur, cyclops, Medusa, genie, mermaid, fairy, elf, goblin, dwarf, gnome, zombie, ogre, troll, golem, vampire, witch, mummy, giant, titan on the person rig (horns, one eye, snake hair, smoke or fish tail, wings, pointed ears, beards, skin colour, bandages); royals get a crown. "a giant tree", "fairy tale" and a bare "Mummy" (mother) are not myth beings. Respect rule: no living-religion deities or prophets as drawable characters. Gods and heroes of Greek, Norse and Egyptian myth (Zeus, Poseidon, Athena, Thor, Odin, Anubis, Ra, pharaoh...) drawn on the person rig with helmets, animal heads, headdress, eye patch, robes in their colour and their emblems in hand (lightning, trident, hammer, spear and shield, lyre, bow, torch...). Story things in a person's hands ("swings his sword", "with a torch") are drawn on the forearm, not as loose props (sweep issue fixed). Fix: eagles, owls, phoenixes, fairies and other non-"bird" fliers glided with still wings ("flies" was a plain move); now a `fly` action beats their wings. Story worlds: rainbow/Bifrost, Olympus (temple on the hills), Asgard hall, Egypt (far pyramids, sand), kingdom (far castle), village, labyrinth/maze walls, ruins, underworld (dark sky, rock spires, embers); landmark props (castle, palace, temple, pyramid, tower, city skyline, bridge) have their own shapes instead of a house. Loose axe, hammer, spear, wand and shield drawn as themselves (were all a sword); park bench has its own shape and "walks to the bench" ends at it. True sizes (owner asked: scaling must be right): each shot draws beings and things from real heights in metres (elephant ≈ 2× a man, giant ≫ boy, fairy tiny, castle/house/tree big, size words like huge/tiny/baby), tallest being stays readable; beings start without hiding inside each other and "walks to the elephant" stops beside it. Render-checked on the build machine (shapes only). Laptop painter: myth beings carry their classic look in the frame prompt when the story reader is off (`MythLexicon`), myth places lead the backdrop prompt, anti-comic negative prompt for myth casts; reader prompt file teaches the same looks (fake-laptop test only). Shapes checked by unit test only; look UNVERIFIED on phone.
- Local AI word teacher (owner asked: "draw anything in the script using local AI"): with the laptop paired, Start first asks the laptop story reader for each character's closest drawable body (from `bodyWords`, sent with `/describe`) and usual real height; a plain story noun the parser cannot draw ("a manticore") becomes an EXPERIMENTAL lesson (lion body, 2.1 m, named "Manticore"), written to the lessons file only after a story with it passes both checks (then VERIFIED, works offline). Names ("Bob") and known words are never taught. Lessons now carry a height and borrow the body word as label (mammoth like elephant gets the trunk). Fake-laptop test only; real Ollama answers UNVERIFIED. Phone model (Qwen) as teacher: not done.
- CI fix: pull_request runs failed in KinetiFrame `:actors` tests (Robolectric's Android jar download from Maven Central, IOException, while the push run of the same commit passed). The Google Maven mirror setting moved from `app/build.gradle.kts` to the root `build.gradle.kts` (`subprojects`), so every module's tests use it.
- Research (web search, 2026-12-09) of outside projects: results and licence status in `docs/SETUP_STEP_BY_STEP.md` Part 10. Nothing imported.
- `docs/SETUP_STEP_BY_STEP.md` written: full setup and use guide with links.
- All rendered checks (elephant, snake, octopus, night, sunset, beach, snow, boy and girl) are of Sflip's own shape drawing on the build machine; the painted look is UNVERIFIED.

Existing Start path (MainActivity): plan (deterministic or local model) → `NativeScriptDrawingCompiler.compile` → `GeneratedAnimationVerifier` → `KinetiFrameProjectImporter.importProject` (raster cels per layer) → `NativeEditorActivity`.

Not verified / open gaps toward milestone 1 and the boards:
- Phone: import time with painted fills, Start → canvas → playback on CMF Phone 1 are UNVERIFIED (no device evidence).
- Painted characters not done: the painter paints backdrops only; characters are still native shapes. One painting per scene (multi-scene) not done.
- Painting on the CMF Phone 1 and on the laptop RTX 3050 Ti: UNVERIFIED (needs the owner's model file and hardware).
- Backdrops: mountains, meadow flowers, beach sea strip and four room types exist; rivers are props only; lighting limited (night and sunset skies only).
- Not done: painted look with no laptop (character-sheet parts), run and fly cycles beyond the current ones, flicker repair (the check only logs), phone-side painter swap (stable-diffusion.cpp / LiteRT NeuroPilot), character cut-out (U²-Net / ormbg), "move across" with no side is left to right only.
- Task 3 (two-pass cast planning), Task 5 (AssetBank reuse + beat tweaks), System 1 knowledge base beyond word lessons, model inventory audit: not started. Task 4 (camera/parallax): camera moves, shake, push-in on feelings done; no shot planner.
- Every laptop feature (LCM-LoRA, style LoRA, IP-Adapter, ControlNet, Ollama reader) is checked only with `--dry-run`, helper unit tests and a fake laptop. Real GPU runs: UNVERIFIED.

Local build notes (session-only, never commit): Maven Central 429s were worked around with an `--init-script` mirroring Central to Google's mirror; each build patches the KinetiFrame submodule (clean with `git -C KinetiFrame checkout -- . && git -C KinetiFrame clean -fdq`) and leaves `app/build`.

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

Visual reference boards: `docs/art/sflip-visual-reference-board.png` and `docs/art/sflip-universal-style-reference.png` (user-supplied target images; style references only, never pasted into generated stories as production artwork).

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

---

UNIVERSAL VISUAL STYLE RULE — SFLIP

IMPORTANT: The reference image defines the ART STYLE, not the characters, story, objects, or environments to reproduce.

Sflip must be capable of animating ANY story and creating ANY characters while maintaining one consistent visual identity.

1. Universal character generation

Generate characters according to the user's actual story:

- Children, adults, elderly people and crowds.
- Humans of different appearances, proportions and clothing.
- Animals, birds, insects and aquatic creatures.
- Fantasy creatures, monsters, dragons and imaginary beings.
- Robots, machines, vehicles and anthropomorphic objects.
- Background characters and extras.

Never default to the girl, fox, or any character shown in the reference board.

2. Universal environment generation

Support any setting required by the script:

- Cities, villages, homes and interiors.
- Forests, jungles, deserts and mountains.
- Oceans, rivers, lakes and underwater worlds.
- Historical, modern and futuristic environments.
- Fantasy kingdoms and imaginary worlds.
- Space, planets and otherworldly locations.

3. One consistent art direction

Regardless of the subject, maintain:

- Cinematic gouache painting.
- Rich, detailed environments.
- Layered opaque painterly colors.
- Organic brush textures and painted edges.
- Beautiful lighting and atmospheric depth.
- Expressive, readable character designs.
- Cinematic composition and natural movement.

4. Adapt the style to the subject

Do not force every character to have the same body shape, face, anatomy or proportions.

A dragon must look like a dragon. A realistic adult must look like an adult. A robot must look like a robot.

The painting technique, visual finish, lighting philosophy and cinematic quality remain consistent, while the actual design adapts to the story.

5. Preserve identity and continuity

Create a character design record for every recurring entity. Maintain its appearance, proportions, colors, clothing, materials and distinguishing features across scenes and frames.

6. Universal generation rule

The reference board is a style guide, not a content template.

The user's script determines WHAT appears.
Sflip's universal art direction determines HOW it looks.
Sflip's animation engine determines HOW IT MOVES.

Never reuse reference-board characters or scenery unless the user's story explicitly requests them.

The key principle: Any story, any character, any world — one recognizable Sflip cinematic gouache animation identity.
