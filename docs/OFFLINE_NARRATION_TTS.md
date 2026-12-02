# Sflip — Offline Model-Generated Narration

**Status:** Product requirement / architecture proposal. Not implemented or device-verified yet.  
**Scope:** Sflip Android 2D animation studio only.

## Product requirement

Sflip must be able to create narration entirely offline using locally stored neural models. It must also align the generated narration accurately to an imported FlipaClip animation and preserve the relationship when the animation is edited or re-imported.

Cloud TTS, paid speech APIs, account-gated synthesis and network-required generation are not acceptable. Internet may be used to obtain a model with the user's consent; after download and verification, synthesis must work offline.

## Proposed pipeline

1. **Import and inspect animation**
   - Import the supported FlipaClip project/export.
   - Preserve exact FPS, frame count, scene boundaries where available, and audio/video duration.
   - Do not infer timing from a rounded display duration when frame timing is available.

2. **Prepare narration text**
   - Prefer the user's script, shot notes, scene descriptions and storyboard metadata.
   - Optionally provide offline script drafting using a local language model, grounded only in available project information.
   - Never invent actions, visual details, scientific facts or dialogue that are not supported by supplied material.
   - Show the complete editable text for approval before synthesis.

3. **Synthesize locally**
   - Primary quality target: Amphion MaskGCT English zero-shot TTS, using one consistent narrator reference sample and exact transcript.
   - Evaluate Vevo-TTS later for timbre/style controls.
   - MaskGCT is a multi-component CUDA/Python research pipeline, not an Android-ready library. Export each component and validate numerical parity before selecting an Android runtime.
   - Do not claim phone support until the converted pipeline runs on the CMF Phone 1 (6 GB RAM).
   - Download/import model files separately from the APK; verify checksums and store them locally.
   - Record model identifier/revision, voice, language, licence, source and checksum.
   - No internet connection may be required after the selected model is installed.

4. **Create timing-aware audio segments**
   - Synthesize sentence/phrase chunks independently, retaining text-to-audio provenance.
   - Record actual sample rate, sample count, exact audio duration and chunk boundaries.
   - Where the TTS model exposes reliable phoneme/word duration data, retain it.
   - Otherwise run an offline forced aligner against the generated audio and approved text.
   - Sentence-level duration is not proof of word-level timing. Never fabricate word timestamps.
   - Keep alignment confidence and mark low-confidence chunks for review.

5. **Align to animation**
   - Map narration segments to actual scene/frame ranges and the imported FPS/timebase.
   - Place speech at the intended scene/action, not merely at the start of the video.
   - Use frame-accurate offsets and retain the source frame range for each segment.
   - If speech does not fit, present safe choices: edit/rewrite text, regenerate at a natural speaking rate, adjust pauses, or deliberately change scene timing. Do not silently speed up, truncate, overlap or shift animation.
   - Preserve natural pitch/formants; pitch-shifting must not be the default speed adjustment.
   - After animation edits, identify affected narration segments and realign/regenerate only those segments.

6. **Editing and mixing**
   - Provide non-destructive sentence/phrase editing, individual regeneration, trim, offset, gap and waveform review.
   - Narration, background music and sound effects are independent tracks with separate gain and timing.
   - Optional automatic music ducking under narration is allowed; it must not alter the source music destructively.
   - Keep the original generated audio and timing metadata so the user can revise later.

## Runtime/model evaluation

Evaluate at minimum:
- Voice naturalness and pronunciation in the target language(s), including Hindi and English where supported.
- Synthesis speed and memory pressure on CMF Phone 1 (6 GB RAM).
- Cold-start and model-switching cost.
- Long-form narration stability and chunked synthesis.
- Exact sample counts/durations and repeatability.
- Fully offline operation after model installation.
- Model/runtime licences and redistribution restrictions.

The runtime should load one model at a time where memory pressure requires it, release resources when idle, and synthesize in chunks so long scripts do not require keeping all intermediate tensors/audio buffers in memory.

## Acceptance criteria

- Synthesize approved narration without network access.
- Every audio segment has a traceable source text and model/voice provenance.
- Alignment uses actual imported animation FPS/frame timing.
- Word-level timestamps are shown only when backed by model timing or a tested offline aligner.
- Low-confidence timing is visibly flagged for review.
- Editing one narration segment does not require regenerating unrelated segments.
- Animation edits invalidate only the affected alignment ranges.
- Exported audio and animation remain synchronized and are checked against final frame count/duration.
- Music and SFX remain independently editable and mixable.

## Explicit boundaries

- This does not change Sflip's identity: it remains a 2D animation studio, not a motion-graphics editor.
- Narration is model-generated offline; no cloud TTS and no required voice recording.
- Narration generation must not hallucinate visual events or factual claims.
- FlipaClip live UI/gesture behavior remains deferred until the user's screen recording is reviewed.
