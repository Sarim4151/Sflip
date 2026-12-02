# Sflip — Offline Model-Generated Narration

**Status:** Kokoro Android runtime integration in progress; not yet device-verified.  
**Scope:** Sflip Android 2D animation studio only.  
**Target language:** English.

## Product requirement

Sflip generates natural, expressive English narration offline from approved project text. Narration must be editable, traceable to the source script and animation scenes, and accurately synchronized to the imported animation.

Cloud TTS, paid speech APIs, account-gated synthesis and network-required generation are not acceptable. Internet may be used to download a model with the user's consent; after installation, synthesis must work with network access disabled.

## Model decision after lightweight-model research

**Primary model: Kokoro-82M LiteRT-LM, kokoro_int8_gpu_fp16.litertlm (~295 MB).**

Why:
- It is dramatically smaller than Amphion MaskGCT's multi-component checkpoint stack (roughly 8.9 GB of weights including W2V-BERT 2.0).
- Google provides an official MediaPipe Tasks Audio Kotlin/Android TTS API and a runnable Android sample for Kokoro.
- The GPU bundle uses an INT8 acoustic model and FP16 GPU vocoder; the upstream model card reports roughly 0.35–0.5 GB peak memory on tested phones. These are not CMF Phone 1 measurements.
- It returns 24 kHz mono PCM, supports clause streaming, 54 built-in voice embeddings and word-timing estimates. Keep one selected English voice stable for each project.
- English voices include US and UK options. Default candidate: af_heart; final narrator choice should be selected by listening tests.

**Secondary low-resource candidate: KittenTTS Nano INT8 (~25 MB).** It has a community Android/ONNX implementation and is useful as an emergency low-storage/low-memory fallback. Its much smaller footprint does not prove equivalent naturalness; do not replace Kokoro as the default unless listening tests show acceptable expressive quality.

**Other candidate: Pocket TTS English LiteRT (~163 MB).** It supports reference-audio voice cloning and CPU synthesis, but the official Android API/sample path is less established than Kokoro. Keep it as a later challenger if voice cloning becomes more important than the simplest native integration.

**Amphion MaskGCT is no longer the default implementation target.** Retain it as a future quality benchmark only if Kokoro fails the listening-quality requirement and a phone-feasible port becomes realistic. Do not build its large CUDA/Python research stack into the Android app.

## Runtime and model delivery

- Runtime: com.google.mediapipe:tasks-audio, pinned to the version verified against the official Android sample.
- Inference: MediaPipe TextToSpeech with LiteRT-LM and GPU delegate for the GPU bundle.
- Model files are downloaded separately on explicit user action and stored in app-private files. Never bundle a ~295 MB model into the APK or make GitHub Actions download it during every build.
- Preserve the upstream model filename exactly; the runtime uses the filename/model family to identify the bundle.
- Model snapshot: `litert-community/Kokoro-82M` revision `81e43a025bccabcbbd487f08bc3ebd65b5fc7295`; download URLs use this immutable revision, not the mutable `main` branch.
- GPU model: `kokoro_int8_gpu_fp16.litertlm`, 294,750,530 bytes, SHA-256 `1ef178b127ec48c737daf17eabb4cea5f6b3ffbc510aced270fe5c267bbeac52`.
- CPU fallback model: `kokoro_int8_fp16.litertlm`, 294,783,298 bytes, SHA-256 `e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1`.
- Use the GPU variant only with a working LiteRT GPU delegate. If GPU initialization fails, obtain the CPU-compatible bundle and use CPU; do not run the GPU-only bundle on CPU and assume the output quality is equivalent.
- Download with redirect support, progress, coroutine cancellation checks, temporary `.part` file, exact-length validation, SHA-256 verification for both variants and atomic finalization. Reject a file if either its byte count or checksum differs from the pinned upstream metadata.
- Record model repository, revision, variant, byte count, checksum where known, runtime version, selected voice, locale and synthesis settings.
- Model download is the only network-dependent step. All inference, editing and export must work offline.

## Synthesis and voice

- English only for the current target.
- Prioritize human-like prosody, natural pauses, clear consonants, stable narrator identity and restrained expressive delivery.
- Use a single consistent Kokoro voice ID for a project unless the user explicitly chooses another.
- The model includes preset voices; Kokoro does not provide arbitrary reference-audio voice cloning. Do not promise cloning.
- Synthesize independently editable sentence/phrase segments. Keep the approved text associated with every generated segment.
- Do not pitch-shift or speed up generated audio by default to force it into a scene.

## Word timing and animation synchronization

- Kokoro's AudioResult exposes sample rate, PCM sample array and optional word-timing estimates. Preserve the exact sample count and sample rate.
- Treat supplied word timings as model estimates, not proven ground truth. Retain their source/provenance and allow review. Do not fabricate missing timestamps.
- Use exact PCM sample offsets and the imported animation FPS/timebase when converting validated timing to frame ranges.
- If model timing is missing or insufficiently accurate, use a tested offline forced aligner against the generated audio and approved text. Do not use character-proportional timing as final synchronization.
- The generic computeWordTimestamps energy/character heuristic is diagnostic only until validated; it must not be presented as exact word alignment.
- Keep low-confidence or unverified timing visibly flagged. Final export must be checked for sync drift.
- If speech does not fit a scene, offer text revision, natural re-synthesis, pause adjustment or deliberate scene-duration change. Never silently truncate, overlap, time-stretch or shift animation.

## Editing and mixing

- Non-destructive sentence/phrase editing, individual regeneration, trim, offset, gap and waveform review.
- Narration, background music and sound effects are independent tracks with separate gain and timing.
- Optional non-destructive music ducking under narration.
- Preserve generated PCM and all timing/provenance metadata for later editing.

## Implementation stages

1. **Completed foundation:** PCM-sample-to-frame mapper with validation and unit tests.
2. **Current:** integrate MediaPipe Android TTS runtime and verified Kokoro model download/store.
3. Add model selection/download UI, progress, cancellation, disk-space handling and voice audition.
4. Add sentence/phrase generation, PCM persistence and per-segment regeneration.
5. Capture Kokoro-provided word estimates with explicit estimate provenance; evaluate an offline forced aligner for final synchronization.
6. Device benchmark on CMF Phone 1: initialization, peak memory, thermal behavior, synthesis real-time factor, output quality and offline operation.
7. Integrate with animation timeline and separate narration/music/SFX tracks.

## Acceptance criteria

- Natural, intelligible English narration from a selected stable voice.
- Runs fully offline after model installation.
- Does not require a cloud service, account, paid API or laptop/desktop inference.
- Model is downloaded on demand and not bundled into the APK.
- Exact PCM sample metadata and source text are retained for every segment.
- Word-level timings are labelled as estimates unless independently validated; final sync uses model duration data or a tested forced aligner.
- Individual chunks can be regenerated without touching unrelated narration.
- Music and SFX remain independently editable.
- Actual CMF Phone 1 tests pass before claiming performance or quality targets met.

## Explicit boundaries

- Sflip remains a 2D animation studio, not a motion-graphics editor.
- Narration generation must not invent visual events or unsupported facts.
- FlipaClip live UI/gesture work remains deferred until the user's screen recording is reviewed.


## Current implementation update: timeline handoff
Generated narration is now eligible for direct handoff with the animation to Full Studio. The importer copies the WAV into the new project's owned audio-assets directory, registers it as an audio asset, and places an editable Narration clip on audio track 0 at frame 0. The project timeline is extended when the narration outlasts the visual frame sequence. The clip includes precomputed waveform peaks for the timeline. This is whole-clip placement only: it does not claim word-level mouth synchronization, and the current timing list remains provisional until independently validated.


## Word-timing frame preview
The Narration tab now maps the word timestamps returned by MediaPipe into PCM sample offsets and then animation frame intervals using the active project's FPS. The mapped range expands to the narration's full duration, so speech is not silently clipped when it runs past the visual sequence. Invalid timestamp sequences show a warning. This remains a timing preview only; no mouth shapes or lip-sync poses are generated automatically.


## Voice audition
Before generating the full project script, the user can synthesize and play a fixed sample sentence with the selected English voice. Audition WAVs are stored separately from the project narration preview and are never passed to the animation importer. Changing the selected voice invalidates the audition sample. This is intended to support listening-based voice choice; no claim of objectively best voice is made without device listening tests.


## Additional lightweight English candidate found
KittenTTS 2 Nano is a significantly smaller candidate than Kokoro: its English ONNX graph is 17.36 MB int8 or 8.83 MB int4. The complete English asset set also needs the 5.22 MB voice pack, 3.42 MB CMU lexicon, roughly 3.01 MB BART G2P model, and small configuration/vocabulary files (approximately 29 MB int8 or 20.5 MB int4 overall). It is CPU/ONNX-first. The upstream Python implementation uses a BART-based G2P fallback via PyTorch/Transformers, so a phone-native Android integration needs a port or ONNX conversion of the frontend in addition to ONNX Runtime. Its reported quantization metrics compare to its own FP32 baseline and do not establish subjective naturalness against Kokoro. Keep it as a low-storage challenger, not a replacement, until audio can be compared on-device. Kokoro remains the primary choice because its MediaPipe Android integration is already implemented and natural voice quality is the main requirement.


## Continuation update — 2026-12-02
The Kokoro screen now invalidates previously generated narration whenever the selected narrator changes, preventing a preview generated with one voice from being mistaken for the currently selected voice. Reloading the engine stops playback and clears prior audition/narration timing state; engine reload, model switching, voice selection, audition and synthesis controls are guarded against conflicting concurrent work. Run #96 verified the combined build and all 1,209 tests (295 suites, zero failures/errors/skips). Device listening and performance remain unverified.

KittenTTS 2 Nano supersedes the earlier Nano-size note as the newer small challenger: the English ONNX model is about 17.36 MB INT8 or 8.83 MB INT4, with a complete estimated English asset set around 29 MB INT8 or 20.5 MB INT4. It remains CPU/ONNX-first and requires native Android frontend integration work. Do not switch from Kokoro until naturalness and phone viability are compared on-device.


## Independent narration chunks — implementation update, 2026-12-02

The Narration workspace now offers sentence-by-sentence synthesis into independent PCM16 WAV files. Each segment can be previewed and regenerated without replacing the other segment files. Changing the script or voice invalidates the generated set; a failed segment blocks the complete import handoff. Full Studio imports each WAV as its own project-owned audio asset and separate narration clip. Each clip retains its full source duration rounded up to the next animation frame; clips are placed contiguously so fractional-frame speech is not shortened. This frame-grid quantization can add less than one frame per segment. This is separate-clip timeline placement, not verified word-level lip-sync. CMF Phone 1 listening, memory, thermal and timing checks remain pending.
