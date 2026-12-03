# Sflip audio workflow

Sflip supports **background music and sound effects only**. It does not generate narration, speech, voiceovers or text-to-speech, and it does not record microphone audio. The embedded editor’s manual voice-over recorder, recorder dialogs and microphone permission are disabled. Audio-file import, playback, mixing, trimming, fades and timeline editing remain available.

## Import and timeline placement

- Choose an audio file through Android's document picker.
- Background music is placed on native audio lane 1.
- Sound effects can be assigned to lanes 2–6. Put effects that overlap on different lanes.
- Each imported file is copied into the new KinetiFrame project's owned `project-assets/audio` directory and registered as an editable audio asset and clip.
- Clip placement preserves the requested start frame and source duration, rounded up to the next animation frame so the end is not shortened.
- Original audio bytes are copied without re-encoding. KinetiFrame `WaveformExtractor` attempts to generate timeline peaks using the same `AudioMixer` decoder as export, capped at 120 seconds. Unsupported or undecodable audio safely receives an empty waveform while remaining an audio clip.
- Each project receives an `audio-import-manifest.json` sidecar with asset hash, kind, lane, start frame, duration, source/creator, licence/rights and optional attribution. The original content URI is deliberately not retained.
- Source and licence fields default to `User-provided` and `Unverified`. The app does not fetch copyrighted tracks or claim that an unverified file is royalty-free; users should use audio they own or are licensed to use.
- The native KinetiFrame editor remains responsible for playback, mixing, mute/lock, volume, trimming and fades. The extracted waveform is visual guidance for editing, not a substitute for playback verification.

## Supported formats and validation

The picker accepts Android-recognized audio documents (`audio/*`). The Android media metadata reader must return a positive duration before a clip is created. Files that cannot be read or copied fail the import; Sflip does not create a silent placeholder. The source/rights sidecar records provenance but does not independently verify copyright ownership or licence claims.

Sflip does not generate or insert automatic narration or speech. The separate production-plan importer currently validates PCM16 mono WAV audio assets; the user-facing Audio tab uses Android's media metadata reader for the device-supported audio documents it can inspect.


## Build integration

The pinned KinetiFrame source overlay is applied before Kotlin compilation. Its Gradle task is explicitly marked incompatible with the configuration cache because it mutates the checked-out submodule sources; Gradle therefore discards the configuration-cache entry for builds that run this task. This does not disable ordinary task/build caching.