# Sflip — consolidated requirements and decisions

Last consolidated: 2 December 2026. Repository: [Sarim4151/Sflip](https://github.com/Sarim4151/Sflip), `main`. Target: CMF Phone 1, Android, 6 GB RAM; phone-only workflow. See [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md) for live status and [REFERENCES.md](REFERENCES.md) for sources.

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
- **Sflip AI/script workspace** parses scripts, routes providers and creates animation-ready scene/shot/action/timing plans that become editable project data.
- **Asset Bank** stores characters, stamps, props, images, audio and references with provenance/license metadata.
- **FlipaClip companion** is optional automation; Sflip remains usable without it.
- Avoid multiple full editors without a measured feature gap. Lottie and GSAP are reference technologies, not replacements for native frame-by-frame drawing.
- Director workflow: understand genre/topic/script; identify characters/objects/environments/props; create model sheets/character bibles/style guides; break work into scenes/shots/actions/poses/timing; plan layers/cels/background reuse/camera; obtain references/assets with provenance; create actual artwork; validate continuity/audio/export.
- Long-form 10–15 minute work must be resumable in scene/shot checkpoints (roughly five-minute segments where useful), then assembled without losing script, character, voice or timing continuity.

## FlipaClip automation
User has FlipaClip Premium; do not impose the free three-layer limit.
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

## Offline narration and audio
- English offline neural TTS; natural human-like prosody outranks smallest model.
- Kokoro-82M LiteRT-LM is current primary path; KittenTTS Nano low-resource fallback candidate; Pocket TTS later challenger. CMF Phone 1 performance/listening quality not yet certified.
- Download models only with consent; preserve pinned revision, original filename, byte count and checksum; verify and atomically install.
- After installation, synthesis/edit/export work offline. Keep narrator identity stable; do not promise arbitrary voice cloning.
- Keep sentence/phrase segments editable and linked to approved script.
- Word timings are estimates until validated. Do not fabricate timestamps or claim automatic lip-sync/visemes. Use exact PCM offsets and a tested aligner for final sync.
- Narration, music and SFX remain separate tracks. Do not silently bundle copyrighted sounds.

## Reliability and performance
Target CMF Phone 1/6GB: bounded caches, memory-aware export, cancellable background jobs, thermal awareness and local-first storage. Avoid unnecessary on-device image generation; allow approved online asset retrieval with provenance. Save atomically, checkpoint/recover, never overwrite/delete user work without approval. Core editing offline; optional AI/asset retrieval may use internet. No fake progress/export success, silent fallback or untested feature claims.

## Operating constraints
- Only `Sarim4151/Sflip`, branch `main`; phone-only on CMF Phone 1.
- No Codex, laptop/PC setup or Mobilerun.
- Never touch `Sarim4151/Studio`, `AnimeScienceStudio_Next` or unrelated repositories.
- Preserve user commits and verify live GitHub state before every change.
- After each source commit, wait for Actions completion; inspect all steps, full XML, logs, APK/test artifacts and emulator smoke; fix failures before another commit.
- Never inspect, report or enforce APK size.
- Emulator smoke is not physical-device validation; FlipaClip is not live-certified until exercised with calibrated UI state.
- Keep [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md) current.

## Decision: procedural preview removed
The former startup generated a three-scene geometric sample and showed it as a preview. It was not useful animation-quality evidence and violated the no-placeholder principle. New projects now start empty; the procedural-preview action and its canvas preview player are removed. Genuine KinetiFrame drawing/playback, imported projects and AI vector drafts (explicitly labelled drafts) remain. Do not restore the procedural sample as default or call vector drafts finished anime art.
