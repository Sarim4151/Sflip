# Sflip — research references and source index

Last checked: 2 December 2026. Links are research sources, not blanket endorsements. See [PROJECT_REQUIREMENTS.md](PROJECT_REQUIREMENTS.md) and [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md).

## Sflip reference and animation knowledge architecture\n- [ANIMATION_KNOWLEDGE.md](ANIMATION_KNOWLEDGE.md) — Reference Library + Animation Knowledge design: analyze references, generalize construction/motion principles, create original project artwork, and validate continuity.\n\n## Project and editor
- [Sflip](https://github.com/Sarim4151/Sflip) — this repository; `main` only.
- [KinetiFrame](https://github.com/DonnC/kinetiframe) — selected embedded Android 2D editor; Apache-2.0. Frame drawing, layers/onion skin, rigged actors, recorded performances, audio/video and MP4 export. See [ENGINE_SELECTION.md](ENGINE_SELECTION.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- [KinetiFrame releases](https://github.com/DonnC/kinetiframe/releases) — upstream release notes; don't change pinned revision without compatibility review.
- Evaluated alternatives: [WishyClip](https://github.com/wishissue/WishyClip), [OpenCut](https://github.com/zaitxcode/opencut), [LibreCuts](https://github.com/tharunbirla/LibreCuts), [Trazo](https://github.com/hazielcampos/trazo), [PxerStudio](https://github.com/BennyKok/PxerStudio). Their trade-offs and license concerns are in [ENGINE_SELECTION.md](ENGINE_SELECTION.md).

## FlipaClip official help and tutorials
- [Getting around Classic and Studio](https://support.flipaclip.com/article/113-newversion) — current layouts, stage, mini/full timeline, holds, audio, switching.
- [What's new and where things moved](https://support.flipaclip.com/article/114-whatsnew) — multi-layer selection, timeline, exposure, audio.
- [Brush settings](https://support.flipaclip.com/article/81-flipaclip-brush-settings) — stabilizer, thickness, opacity, color.
- [Brushes](https://support.flipaclip.com/article/78-flipaclip-brushes) — brush types/presets.
- [Layers](https://support.flipaclip.com/article/15-layers) — compare with current UI; older help may be stale.
- [Color picker](https://flipaclip.userecho.com/knowledge-bases/3/articles/341-color-picker) — wheel, eyedropper, presets; verify live.
- [Beginner tutorial (2026-10-09)](https://www.youtube.com/watch?v=YspzrdN2VoA); [animate on your phone (2026-07-23)](https://www.youtube.com/watch?v=1V9CHpB740E); [new update beginner guide](https://www.youtube.com/watch?v=G4qOaEUtY1M).
- In-app project menu “Take a quick tour” is a current-build reference.
- User screen recording (2m55s, 720×1600, ~79fps, 2 Dec 2026) showed brush presets, color wheel/presets/modes, eraser, lasso/transform, More Tools (Smudge/Blur), Studio/Classic, Classic timeline/layers/frame selection/context actions and Bucket threshold/color. It does **not** calibrate coordinates or gesture timing.
- Automation contract: [FLIPACLIP_HYBRID_AUTOMATION.md](FLIPACLIP_HYBRID_AUTOMATION.md).

## Animation technology evaluations
- [Lottie Android](https://github.com/airbnb/lottie-android) — native rendering of After Effects/Bodymovin JSON; useful for authored vector playback and small UI animation, not a frame-by-frame editor or rigging replacement.
- [GSAP documentation](https://gsap.com/docs/v3/) — JavaScript animation platform for web/DOM/SVG/canvas; useful for tween/timeline concepts, not a native Android drawing engine. Don't add a web runtime just to use GSAP.
- Neither justifies a second editor or motion-graphics scope.

## Offline narration / speech
- [MediaPipe Text-to-Speech](https://developers.google.com/edge/mediapipe/solutions/audio/text_to_speech/index).
- [Kokoro-82M LiteRT-LM guide](https://github.com/google-ai-edge/LiteRT-LM/blob/main/omni/docs/Kokoro-82M.README.md) and [model repository](https://huggingface.co/litert-community/Kokoro-82M); pinned variant/checksums in [OFFLINE_NARRATION_TTS.md](OFFLINE_NARRATION_TTS.md).
- [KittenTTS](https://github.com/KittenML/KittenTTS) low-resource candidate; [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) later challenger.
- Details: [OFFLINE_NARRATION_TTS.md](OFFLINE_NARRATION_TTS.md).

## Android and automation
- [Android AccessibilityService](https://developer.android.com/guide/topics/ui/accessibility/service); [Android UI Automator](https://developer.android.com/training/testing/other-components/ui-automator); [Jetpack Compose](https://developer.android.com/jetpack/compose); [MediaCodec](https://developer.android.com/reference/android/media/MediaCodec).

## Asset licensing and provenance
- [Creative Commons licenses](https://creativecommons.org/share-your-work/cclicenses/); [Wikimedia Commons reuse guide](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia); [Openverse](https://openverse.org/); [Internet Archive](https://archive.org/); [Google Fonts FAQ](https://developers.google.com/fonts/faq).
- Verify each asset's own license. Record source URL, creator, license, retrieval date, checksum, transformations and reference-only versus incorporated status.

## Internal documents
[PROJECT_REQUIREMENTS.md](PROJECT_REQUIREMENTS.md) · [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md) · [HYBRID_INTEGRATION_PLAN.md](HYBRID_INTEGRATION_PLAN.md) · [ENGINE_SELECTION.md](ENGINE_SELECTION.md) · [FLIPACLIP_HYBRID_AUTOMATION.md](FLIPACLIP_HYBRID_AUTOMATION.md) · [OFFLINE_NARRATION_TTS.md](OFFLINE_NARRATION_TTS.md) · [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Research limitations
Tutorial indexing/transcripts may be incomplete; don't claim full video transcripts were reviewed if unavailable. Official help can lag app UI; prefer live discovery and user recordings, failing closed on uncertain controls. Repo README claims do not replace source/license inspection, tests or device validation. Online availability does not prove redistribution rights.
