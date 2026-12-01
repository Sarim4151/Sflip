# Studio integration into Sflip

Sflip embeds the standalone Studio application as an in-process Android library. Studio remains a separately versioned Git submodule and source of truth; the combined Sflip APK packages its editor, media pipeline, knowledge assets, tests and KinetiFrame engine.

- Source project: https://github.com/Sarim4151/Studio
- Pinned source revision: cec0bdf516915e2eba993170214d5abd12c96eb9
- Studio namespace: `com.sarim.studio`
- Host application: `com.sarim.frameoverlay`
- Entry activity: `com.sarim.studio.MainActivity`
- Sflip's existing FlipaClip workflow remains available.
- The Studio module compiles the source and tests from the pinned submodule; it does not duplicate or fork those files.
- KinetiFrame remains a separate Kotlin/JVM module.
- The host minimum Android API is 29, matching Studio's original minimum.

Build prerequisites:
- Initialize the Studio submodule: `git submodule update --init --recursive`.
- Use JDK 17, Gradle 8.13, AGP 8.13.2 and Kotlin 2.3.0.

CI checks imported Studio unit tests, KinetiFrame tests and the combined debug APK. Integration is accepted only when those checks and APK artifact upload pass.
