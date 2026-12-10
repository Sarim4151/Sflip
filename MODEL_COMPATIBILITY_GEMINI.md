# Local Model Compatibility & Runtime Evaluation

**Current Android runtime:** com.google.ai.edge.litertlm:litertlm-android:0.20.1
**App backend:** CPU (kept intentionally; do not switch to GPU without separate numeric-accuracy and device validation).
**Target device:** Nothing CMF Phone 1 (Android 16, 6 GB RAM).

## Runtime upgrade — 2026-12-07

- Upgraded the Android dependency from 0.19.1 to 0.20.1, the latest stable LiteRT-LM release available on 2026-12-07.
- The official LiteRT-LM Kotlin API documentation specifies the Android Maven artifact com.google.ai.edge.litertlm:litertlm-android.
- Compared upstream Kotlin source declarations at v0.19.1 and v0.20.1: Sflip-used EngineConfig, Engine.initialize(), Engine.createConversation(), Conversation.isAlive, Conversation.cancelProcess(), and callback Conversation.sendMessageAsync(..., maxOutputToken = ...) remain available with compatible signatures. 0.20.1 adds optional tool-choice parameters; Sflip does not need to change its existing call.
- This project uses Kotlin 2.4.21, so the Kotlin metadata compatibility warning for older compilers does not apply.
- Google Maven resolution and full app compilation must still pass in GitHub Actions before the upgrade is considered build-verified.

## Candidate Qwen3.5-0.8B bundles

| Bundle | Size | Required runtime | Sflip profile after upgrade |
|---|---:|---|---|
| Qwen3.5-0.8B_mixed48_h1024.litertlm | 486,539,264 bytes (464 MiB / ~486.5 MB) | LiteRT-LM >= 0.20.0 | Compatible with pinned 0.20.1; CPU path selected by Sflip |
| Qwen3.5-0.8B_int8.litertlm | ~965 MB | LiteRT-LM 0.19.x CPU and newer compatible runtimes | Compatible CPU fallback |
| Qwen3.5-0.8B_int8_gpu_composite_v0190.litertlm | ~888 MB | GPU-specific 0.19.x build | Not selected; do not use as CPU model |
| Qwen3.5-0.8B-VL_int8.litertlm | ~1.30 GB | Text + image model, with separate backend caveats | Not the 487 MB candidate |

The 487 MB mixed48 model is text-only. It does not include the vision tower and must not be treated as an image-understanding model. Sflip visual detection/analysis remains a separate capability.

## Device baseline (historical, measured before the upgrade)

The previous 0.19.1 CPU build ran the ~965 MB INT8 bundle on the user's CMF Phone 1:

| Measurement | Previous device result |
|---|---:|
| Model load | ~15.7–19.2 s |
| Full-plan inference | ~141.7 s |
| Scene-card inference | ~66.6–78.2 s |
| Native drawing compile | ~0.2–0.3 s |
| Studio import | ~19.0 s |

Observed issues included schema decode failure on full plans and a scene-card result that copied numeric prompt examples rather than following the requested action. These results are a baseline, not a claim about the new model.

## Runtime and execution policy

- Keep Backend.CPU() as Sflip's default. Historical 0.19.1 device evidence reported numeric corruption on a GPU path; upgrading the runtime does not prove the CMF Phone 1 GPU path is numerically safe.
- Keep the native Engine warm between inferences and create a fresh Conversation for each request; do not use Conversation.clone().
- Run inference off the UI thread and keep existing cancellation, timeout, response-size and diagnostics behavior.
- Do not bundle model weights into the APK. Users select a local .litertlm file; model data stays on-device.
- The model interprets script semantics only. Sflip's deterministic local drawing engine remains responsible for all production artwork; no cloud image generation is introduced.

## Verification gates

1. Static source check: app dependency and LocalScriptBrain.PINNED_LITERTLM_RUNTIME both say 0.20.1; mixed48 profile is no longer blocked as requiring a newer runtime.
2. Unit tests: mixed48 is classified as compatible and requires 0.20.0+; INT8 fallback remains compatible.
3. GitHub Actions: Google Maven resolves litertlm-android:0.20.1; all project verification tasks, JVM tests, APK build, signature verification and artifact checks pass.
4. Phone verification: after CI passes, install the generated APK on CMF Phone 1, load the mixed48 model, run the built-in model self-test, then run the same animation acceptance script used for the INT8 baseline. Export diagnostics to compare model load, inference latency, memory pressure and output quality.
5. Do not declare the model proven on-device until step 4 passes. Keep INT8 as the fallback until then.

## Upstream references

- LiteRT-LM releases: https://github.com/google-ai-edge/LiteRT-LM/releases
- Kotlin API / Android Gradle setup: https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/kotlin/getting_started.md
- Qwen3.5-0.8B LiteRT model files and runtime matrix: https://huggingface.co/litert-community/Qwen3.5-0.8B
- Upstream Kotlin API comparison: https://github.com/google-ai-edge/LiteRT-LM/compare/v0.19.1...v0.20.1
