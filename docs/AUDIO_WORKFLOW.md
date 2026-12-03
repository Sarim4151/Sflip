# Sflip audio workflow

Sflip supports **background music and sound effects only**. It does not generate narration, speech, voiceovers or text-to-speech.

## Import and timeline placement

- Choose an audio file through Android's document picker.
- Background music is placed on native audio lane 1.
- Sound effects can be assigned to lanes 2–6. Put effects that overlap on different lanes.
- Each imported file is copied into the new KinetiFrame project's owned `project-assets/audio` directory and registered as an editable audio asset and clip.
- Clip placement preserves the requested start frame and source duration, rounded up to the next animation frame so the end is not shortened.
- Original audio bytes are copied without re-encoding. Waveform extraction is optional; an empty waveform is valid and does not prevent playback.
- The native KinetiFrame editor remains responsible for playback, mixing, mute/lock, volume, trimming and fades.

## Supported formats and validation

The picker accepts Android-recognized audio documents (`audio/*`). The Android media metadata reader must return a positive duration before a clip is created. Files that cannot be read or copied fail the import; Sflip does not create a silent placeholder.

Sflip does not generate or insert automatic narration or speech. The separate production-plan importer currently validates PCM16 mono WAV audio assets; the user-facing Audio tab uses Android's media metadata reader for the device-supported audio documents it can inspect.
