# Local Model Compatibility & Runtime Evaluation (`MODEL_COMPATIBILITY_GEMINI.md`)

**Pinned runtime in `app/build.gradle.kts`:** `com.google.ai.edge.litertlm:litertlm-android:0.19.1` (`VERIFIED` in uploaded archive `1687cb1ba656c0c4879540ece5a366b2487c2d40`).
**Target device:** Nothing CMF Phone 1 (Android 16, 6 GB RAM, CPU backend).

## Measured Device Baseline (`sflip-diagnostics-1796590741791.txt`) — `VERIFIED`

On-device file inspected in log: `script-brain.litertlm`, **`964,657,152` bytes** (~964.7 MB), CPU backend:

| Run | Prompt Type | Prompt Chars | Model Load | Inference | Teardown | Compile | Studio Import | Total Pipeline | Outcome |
|---|---|---:|---:|---:|---:|---:|---:|---:|---|
| Run 1 (self-test) | Self-test `READY` | — | 19.22 s | 3.35 s | — | — | — | — | Returned `READY` (released immediately) |
| Run 1 (full plan) | Full production plan | 4,694 | 16.44 s | 141.69 s | — | — | — | — | Failed schema decode (`human_001`) |
| Run 2 (blue box) | Old v0 scene card | 3,907 | 16.10 s | 66.58 s | 1.10 s | 0.26 s | 19.04 s | ~103.1 s | Wrong color (`RED`), `0.18x0.18`, `x=0.5->0.5` |
| Run 3 (red ball) | v1 scene card | 5,318 | 15.69 s | 78.17 s | 1.75 s | 0.20 s | 19.06 s | 115.32 s | Copied prompt bait (`0.20->0.80`, `0.24x0.15`, `LEFT_TO_RIGHT`); `background_floor_separation` failed |

**Key diagnostic findings (`VERIFIED`):**
- Releasing the `Engine` after self-test and after every run imposed an avoidable **15.69–16.44 s** cold load penalty on every subsequent generation.
- Expanding the v1 prompt from 3,907 to 5,318 chars added **+11.59 s** of CPU inference latency (`66.58 s -> 78.17 s`) on nearly identical output length (`1,125` vs `1,111` chars).
- Embedding concrete example numbers (`0.20`, `0.80`, `0.24`, `0.15`, `LEFT_TO_RIGHT`) caused the 0.8B model to copy them literally into an in-place vertical bounce script.
- Studio import spent **19.06 s** persisting 48 full-HD white `Paper` frames, 48 background frames (47 copied), and unnecessary `.copy()` clones of moving frames (`renderedCels: 40, copiedHoldCels: 56`).

## Candidate Qwen3.5-0.8B Bundles Evaluated

| Bundle | Source / Repo | Weight Size | License | Required LiteRT-LM Runtime | Status in This Build |
|---|---|---:|---|---|---|
| `Qwen3.5-0.8B_int8.litertlm` | [litert-community/Qwen3.5-0.8B](https://huggingface.co/litert-community/Qwen3.5-0.8B) | 964,861,904 B (~920.2 MiB; device log had 964,657,152 B prior build) | Apache 2.0 ([Qwen3.5-0.8B LICENSE](https://huggingface.co/Qwen/Qwen3.5-0.8B/blob/main/LICENSE)) | `0.19.1` | **Supported default (`COMPATIBLE`)** — `VERIFIED` on CPU in user log |
| `Qwen3.5-0.8B_mixed48_h1024.litertlm` (released 2026-11-20, sha256 `61c65dbc…`) | [litert-community/Qwen3.5-0.8B](https://huggingface.co/litert-community/Qwen3.5-0.8B) | 486,539,264 B (464.00 MiB) | Apache 2.0 | **`>= 0.20.0`** | **Detected & guarded (`REQUIRES_NEWER_RUNTIME`)** — `UNVERIFIED` on CMF Phone 1 |

## Why `litertlm-android:0.19.1` Remains Pinned in This Delivery

- `litertlm-android:0.20.0` is cited in [LiteRT-LM issue #2211](https://github.com/google-ai-edge/LiteRT-LM/issues/2211) and [LiteRT-LM releases](https://github.com/google-ai-edge/LiteRT-LM/releases), whereas [mvnrepository](https://mvnrepository.com/artifact/com.google.ai.edge.litertlm/litertlm-android) indexed `0.19.1` (`VERIFIED` from search snippets).
- Because this sandbox cannot run Gradle against Google Maven, bumping `app/build.gradle.kts` to `0.20.0` without verifying dependency resolution, JNI executor metadata changes, and API signatures could break your GitHub Actions build (`UNVERIFIED`).
- Instead, `LocalScriptBrain.inspectModelFile(...)` automatically identifies `int8` (~965 MB) vs. `mixed48_h1024` (~486.5 MB / 464 MiB), blocks loading `mixed48_h1024` on `0.19.1` with a clear actionable error message before a cryptic native crash, and preserves `int8` as the working fallback.

## Opt-In Upgrade Steps to Test `mixed48_h1024` on `feature/in-app-diagnostics`

1. In `app/build.gradle.kts`, update line 100 from `0.19.1` to `0.20.0` (or the latest release listed at [LiteRT-LM releases](https://github.com/google-ai-edge/LiteRT-LM/releases)):
   ```kotlin
   implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.0")
   ```
2. In `LocalScriptBrain.kt`, update `PINNED_LITERTLM_RUNTIME = "0.20.0"` and switch `mixed48_h1024` `compatibility` from `REQUIRES_NEWER_RUNTIME` to `COMPATIBLE`.
3. Push to `feature/in-app-diagnostics`, verify GitHub Actions compilation & unit tests pass, then benchmark both `int8` and `mixed48_h1024` on CMF Phone 1 with **"Fast local parser for supported scenes"** toggled OFF and export the diagnostic log to compare real `modelLoadMs` and `inferenceMs`.

## Runtime Safety Notes (Grounded)

- **Keep CPU backend default:** [LiteRT-LM issue #4749](https://github.com/google-ai-edge/LiteRT-LM/issues/4749) reports numeric mangling on the GPU backend in `0.19.1` while CPU produces exact digits — critical for normalized JSON coordinates.
- **Never call `Conversation.clone()`:** [LiteRT-LM issue #4641](https://github.com/google-ai-edge/LiteRT-LM/issues/4641) documents that creating a fresh `Conversation` per request keeps Android CPU native heap flat (`872 -> 836 MB`), whereas `clone()` with MTP leaks ~30 MB per request. Sflip v2 creates and closes a fresh `Conversation` on every call while keeping `Engine` warm.
- **Thinking tags:** Qwen3.5 LiteRT bundles pre-close `<think> </think>` in the embedded template ([llamadart #1827](https://github.com/leehack/llamadart/issues/1827)), matching the clean non-thinking JSON observed in `sflip-diagnostics-1796590741791.txt`.
