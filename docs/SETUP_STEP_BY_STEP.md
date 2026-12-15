# Sflip: step-by-step setup and use (for anyone)

This guide takes you from nothing to a finished animation. Do the parts in order. Every part says what you need,
what to do, and how to know it worked. If a step fails, go to **Part 9: Troubleshooting**.

**Rules that never change**
- Sflip is native only. No FlipaClip. No narration, voice-over or recording.
- Model files (the AI "brains") are **never** in git and **never** in the APK. You download them yourself, once.
- If a model is missing or fails, Sflip says so. It never quietly swaps in something else.
- Everything labelled **UNVERIFIED** has not been run on a real phone or GPU yet. Tests on a build machine are not phone proof.

---

## Part 0: What you need (pick your setup)

| Setup | What you need | What you get |
|---|---|---|
| **A. Phone only (shapes)** | An Android phone, the Sflip APK | The whole pipeline with Sflip's own hand-drawn shape look. Works with no downloads. |
| **B. Phone + laptop painter (best look)** | A + a Windows/Linux PC with an NVIDIA GPU (4 GB or more) on the same Wi-Fi | Every drawn frame repainted in a painted style. Recommended. |
| **C. Phone + on-device painter** | A + a PC to convert one model once | Painted backdrop with no laptop. Slower. UNVERIFIED on the CMF Phone 1. |
| **D. Script model on the phone (optional)** | A + a `.litertlm` model file | The phone reads your story with a small AI instead of the built-in word list. |

Setup A needs nothing else. You can add B, C, D later.

Target phone: Nothing CMF Phone 1 (MediaTek Dimensity 7300, about 6 GB RAM). Other Android phones should work, but only this one is the design target.

---

## Part 1: Get the app on your phone

**Option 1: download the ready-made APK (easiest)**
1. Open the repository: <https://github.com/Sarim4151/Sflip/actions>
2. Click the newest green run of **Build Sflip APK** on branch `feature/in-app-diagnostics`.
3. Scroll to **Artifacts** and download **Sflip-debug-apk** (a zip). Unzip it. Inside is `app-debug.apk`.
4. Copy `app-debug.apk` to the phone (USB, cloud drive, or share).
5. On the phone, open the file. Android asks to allow "install unknown apps" for your file manager: allow it, then install.
6. All builds are signed with the same key, so a new build installs over the old one and keeps your projects.

**Option 2: build it yourself**
1. Install JDK 17 and Android Studio: <https://developer.android.com/studio> (it installs the Android SDK; this project builds against SDK 37).
2. Clone with the submodule: `git clone --recurse-submodules https://github.com/Sarim4151/Sflip.git`, then `git checkout feature/in-app-diagnostics`.
3. Run `gradle verify` (Gradle 9.9.1, the version CI uses). It runs all tests. Then `gradle assembleDebug`. The APK is `app/build/outputs/apk/debug/app-debug.apk`.

**You know it worked when:** the Sflip start screen opens with "Create an animation".

---

## Part 2: Make your first animation (Setup A, no downloads)

1. Open Sflip. Tap **Create**.
2. In **Write the complete animation script**, type a story. Start with:
   `A girl walks to a tree. She is happy.`
3. Pick **Animation style** (see Part 8): Cinematic Gouache or Whimsical Storybook Cartoon.
4. Tap **Draw Script Locally & Open Native Studio**. (Tap **Preview Storyboard First (Fast)** to look before you commit.)
5. Wait. The status line names the real step: understanding, compiling frames, verifying, importing.
6. The editor opens. Press play. Every frame is a real, editable raster cel on its own layer. You can draw, erase, fill, change timing and save.

**You know it worked when:** the girl walks, blinks, and the tree stays still, and you can select a layer and edit a frame.

**How to write stories that draw well:** read `HOW_SFLIP_WORKS.md` section 2 (script format) and section 3 (every word Sflip can draw). The short version:
- Name who and what: "A boy talks to a girl in a park."
- Add feelings and Sflip changes faces and the camera: sad, angry, scared, happy, surprised.
- Add time and place: night, sunset, beach, desert, snow, forest, city.
- Quote speech and the mouth follows the letters: `The girl says "Hello moon" to the boy.`
- Add seconds if you want: `for 5 seconds`. Default is 24 frames per second.
- Use `Scene 2`, `Cut to`, `Meanwhile`, `Later` or `Fade to` to make several scenes.

---

## Part 3: Laptop painter (Setup B, best look)

You do this once on the PC. The phone still draws, animates, edits and plays. The laptop only paints.

### 3.1 Install the basics
1. Python 3.10 or newer: <https://www.python.org/downloads/>
2. NVIDIA driver up to date: <https://www.nvidia.com/Download/index.aspx>
3. PyTorch with CUDA: <https://pytorch.org/get-started/locally/> (for CUDA 12.1 the command is `pip install torch --index-url https://download.pytorch.org/whl/cu121`)
4. The painter libraries: `pip install diffusers transformers accelerate safetensors pillow`
5. Get the repo on the PC: `git clone https://github.com/Sarim4151/Sflip.git` (you only need the `tools/` folder).

### 3.2 Get the painting model (one file, about 4 GB)
1. Open <https://huggingface.co/stable-diffusion-v1-5/stable-diffusion-v1-5> and accept its licence (CreativeML OpenRAIL-M). You may need a free Hugging Face account.
2. Download `v1-5-pruned-emaonly.safetensors`. Keep it in a folder such as `C:\models\`.

### 3.3 Check the Wi-Fi link before using the model (no GPU needed)
1. `pip install pillow` then `python tools/sflip_painter_server.py --dry-run`
2. It prints a line like `In Sflip enter laptop address 192.168.1.20:8765 and pairing code 123456`.
3. Allow Python through Windows Firewall on **private** networks if Windows asks.
4. In Sflip, find **Laptop painter (optional, faster)**, enter the address and code, tap **Save and test laptop**.
5. You should see "dry run" and the painter name. Stop the dry-run server with Ctrl+C.

### 3.4 Start the real painter
`python tools/sflip_painter_server.py --weights C:\models\v1-5-pruned-emaonly.safetensors`

Again enter the address and code in Sflip and tap **Save and test laptop**. It shows what is on:
`painter`, `pose lock`, `look lock`, `speed`, `style`, and whether the story reader is ready.

Keep the laptop on, plugged in, awake, and on the same Wi-Fi for the whole Start.

### 3.5 Story reader on the laptop (lets Sflip paint any subject)
1. Install Ollama: <https://ollama.com/download>
2. Run `ollama pull gemma3:4b` (model page: <https://ollama.com/library/gemma3>).
3. Restart the painter. "Save and test laptop" should say the reader is ready.
4. The reader's instructions are in `tools/sflip_story_reader_prompt.txt`. Edit that text file to teach it new rules. No code change needed.
5. The reader also teaches Sflip new words: a story thing the phone cannot draw yet ("a manticore") is drawn with the closest body the reader picks ("lion") at its real height. Start shows "Laptop AI taught new words: ...". The lesson is kept (and then works without the laptop) only after a story with it passes Sflip's checks. See or undo lessons on the "Teach Sflip new words" card.

If Ollama is off, Sflip says so in the Start message and paints from your raw story words.

### 3.6 Optional upgrades (each is one extra flag; combine as you like)

| Upgrade | Why | Where to get it | Flag |
|---|---|---|---|
| **LCM-LoRA** (faster) | Paints in 4 to 8 steps, not about 25. Several times faster on a 4 GB GPU. | <https://huggingface.co/latent-consistency/lcm-lora-sdv1-5> | `--lcm-lora C:\models\lcm-lora-sdv1-5` |
| **Style LoRA** (the painted look) | Sets a gouache or storybook finish. Must be made for **SD 1.5**. SDXL ones will not load. | Search Civitai or Hugging Face for "gouache SD 1.5". Example, built on an anime model: <https://civitai.com/models/38827>. The SDXL gouache ones (<https://civitai.com/models/2662165>, <https://huggingface.co/strkyyy/gouache-storybook>) will **not** work. | `--style-lora C:\models\gouache.safetensors:0.8` |
| **IP-Adapter** (same face every frame) | The first painted frame becomes the character sheet. | <https://huggingface.co/h94/IP-Adapter> (folder with `models/ip-adapter_sd15.bin` and `models/image_encoder`) | `--ip-adapter C:\models\IP-Adapter` |
| **ControlNet** (firm pose lock) | Lines of the phone's sketch steer every step, so limbs stay put. Adds about 1.4 GB VRAM. On 4 GB it may run out of memory (it says so). | <https://huggingface.co/lllyasviel/control_v11p_sd15_scribble> (diffusers format) | `--controlnet C:\models\control_v11p_sd15_scribble` |

LCM-LoRA and style LoRA need `pip install peft`. **Check each file's licence before you use it.** Sflip never downloads or stores these.

A full command example:
`python tools/sflip_painter_server.py --weights C:\models\v1-5-pruned-emaonly.safetensors --lcm-lora C:\models\lcm-lora-sdv1-5 --style-lora C:\models\gouache.safetensors:0.8 --ip-adapter C:\models\IP-Adapter`

Run `python tools/test_sflip_painter_server.py` to self-check the helper code (prints `ok`; needs no GPU).

### 3.7 Use it
Press Start as in Part 2. With the laptop paired, Sflip:
1. asks the laptop to read the story,
2. paints one backdrop per scene,
3. draws each frame's pose as a hidden sketch and has the laptop repaint it (face notes such as "talking", "blinking", "sad" are sent per frame),
4. puts every painted frame on an editable "Painted frames" layer.

Painted pictures are cached on the phone. If the laptop drops out, run Start again and only the missing frames are painted.

---

## Part 4: On-device painter (Setup C, no laptop)

Google marked the MediaPipe image generator as no longer supported (Feb 2026). It still works for one painted backdrop but is slow and **UNVERIFIED on the CMF Phone 1**.

1. Download `v1-5-pruned-emaonly.safetensors` as in 3.2.
2. `pip install safetensors numpy requests torch`
3. `python tools/convert_painter_model.py --weights v1-5-pruned-emaonly.safetensors --out sflip-painter-sd15.zip` (writes about 2 GB).
4. Copy the zip to the phone. Free about 6 GB of storage first (the zip and the unpacked copy both exist during install).
5. In Sflip: **On-device painting model → Choose painting model .zip**, then **Test painting model**. It paints one small picture and reports the time.

With no painter at all, Sflip uses its own shapes and says so. With a painter that fails, Start stops and reports it.
Stories over 1000 frames skip painting (with a message) so Start never fails late.

---

## Part 5: Script model on the phone (Setup D, optional)

The built-in word list already handles most stories. A small AI can read freer wording.

1. Runtime: LiteRT-LM 0.20.1 (already inside the app). Docs: <https://developers.google.com/edge/litert-lm/overview>
2. Get a `.litertlm` model. Community models: <https://huggingface.co/litert-community>. The one Sflip was built for is Qwen3.5-0.8B mixed 4/8-bit (`Qwen3.5-0.8B_mixed48_h1024.litertlm`, about 487 MB). An INT8 version (about 965 MB) also exists.
3. Copy the file to the phone.
4. In Sflip, under **On-device script understanding**, tap **Choose local .litertlm model**, then **Test Local Model**.
5. Sflip checks free memory first. It needs the model size times 1.5 plus 400 MiB free. If not, it says "Not enough free memory" and suggests the smaller model. With several models installed it picks the biggest that fits.
6. If the model fails, Sflip asks before using the built-in parser (**Use Deterministic Parser** or **Keep Model Route**). It never switches silently.

The phone model is text-only (it cannot look at images). Real speed on the CMF Phone 1: **UNVERIFIED**.

---

## Part 6: Edit, save and share

1. In the editor, tap a frame, pick a layer, draw or erase. Undo and redo work.
2. Layers: background, each character, props, effects, the painted layer, and **Fade to black** (top layer, only if you wrote "Fade to").
3. Timeline: change how long a frame is held. Playback shows real motion.
4. Save: the project is saved on the phone and reopens later.
5. Music and sound effects: **Audio** tab. You can import background music (lane 1) and sound effects. Sflip has **no** narration, voice-over, recording or audio editing.
6. If something fails, **Export Diagnostic Log** (start screen). Share the `.txt`. Review it first: model output can echo parts of your story. Credentials are removed.

---

## Part 7: What Sflip checks and repairs by itself

Before Start imports anything, Sflip checks and shows the result:
- frame count and frame rate, no blank frames, a layer per character,
- moving characters really move, held frames really hold,
- **colours stay steady** (a part never changes colour between frames),
- **backgrounds do not flicker** inside a scene,
- no character loses a body part mid-shot.

**Auto-repair** fixes colour drift and background flicker first, and tells you exactly what it changed. Anything it cannot fix stops Start with the reason. No fake success.

---

## Part 8: Styles and what each does

- **Cinematic Gouache** (default): opaque painted pigment, deep-shade outlines.
- **Whimsical Storybook Cartoon**: pastel colours, warm brown line, smoother surface, big shiny eyes.

Same story and motion in both. Only the look changes. Pick it on the start screen.

**Teach Sflip new words:** the card **Teach Sflip new words** on the start screen lists words it could not draw. Type the **New word** (for example `helicopter`) and **Draw it like** a word it knows (for example `rocket`), then tap **Teach**. **Undo last** removes it. A lesson stays "experimental" until a story that uses it passes both quality checks, then it becomes "verified".

---

## Part 9: Troubleshooting

| What you see | Why | Fix |
|---|---|---|
| "Laptop painter not reachable" | Laptop off, asleep, different Wi-Fi, firewall | Same Wi-Fi, keep laptop awake, allow Python on private networks, re-enter address and code |
| "wrong pairing code" | The code changes each time the server starts | Read the new code from the laptop console, or start with `--code 123456` |
| "Painting a frame failed ... keep the laptop painter on" | Laptop went away mid-Start | Turn it back on and press Start again. Finished frames are reused. |
| Out of memory on the laptop | 4 GB GPU too small for the options chosen | Drop `--controlnet` first, then `--ip-adapter`. Keep `--lcm-lora`. |
| LoRA does not load | `peft` missing, or an SDXL LoRA | `pip install peft`. Use an SD 1.5 LoRA. |
| "Not enough free memory" on the phone | Script model too big for free RAM | Close apps, use the smaller model, or skip Part 5 |
| Start stops with "Animation quality check failed" | A check Sflip could not repair | The message names the check and the frame. Change the story, or export the log. |
| Story word drawn as a plain shape | Not in the word list | Try a close word, or teach it (Part 8). Full list: `HOW_SFLIP_WORKS.md` section 3. |
| Painted look missing | No painter paired | Part 3 or 4. Without one Sflip draws its own shapes and tells you. |
| Over 1000 frames | Too long to paint | Split into shorter scenes, or accept shapes only for that story |

---

## Part 10: Links to everything

**Sflip**
- Repo: <https://github.com/Sarim4151/Sflip>
- Builds: <https://github.com/Sarim4151/Sflip/actions>
- Files in this repo: `CLAUDE.md` (project rules and progress), `HOW_SFLIP_WORKS.md` (how it works), `docs/painting-model-setup.md` (painter detail), `docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md`, `docs/REFERENCE_SOURCES.md` (source and licence audit), `docs/THIRD_PARTY_NOTICES.md`.

**Needed for the laptop painter**
- Python: <https://www.python.org/downloads/>
- PyTorch: <https://pytorch.org/get-started/locally/>
- Diffusers: <https://huggingface.co/docs/diffusers>
- Stable Diffusion 1.5: <https://huggingface.co/stable-diffusion-v1-5/stable-diffusion-v1-5>
- LCM-LoRA SD 1.5: <https://huggingface.co/latent-consistency/lcm-lora-sdv1-5> (guide: <https://huggingface.co/docs/diffusers/main/using-diffusers/inference_with_lcm_lora>)
- IP-Adapter: <https://huggingface.co/h94/IP-Adapter>
- ControlNet scribble: <https://huggingface.co/lllyasviel/control_v11p_sd15_scribble>
- Ollama: <https://ollama.com>

**Needed for the phone**
- Android Studio (to build): <https://developer.android.com/studio>
- LiteRT-LM: <https://developers.google.com/edge/litert-lm/overview>
- LiteRT community models: <https://huggingface.co/litert-community>
- MediaPipe image generation (the on-device painter, no longer supported): <https://developers.googleblog.com/es/mediapipe-on-device-text-to-image-generation-solution-now-available-for-android-developers>

**Researched but not added (ideas and why)**

| Project | What it could add | Why not yet | Licence (check before use) |
|---|---|---|---|
| [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) | Faster, smaller phone painter than MediaPipe; Android build with OpenCL | No way to time it on the CMF Phone 1 here | Not checked |
| [LiteRT with MediaTek NeuroPilot](https://developers.google.com/edge/litert/next/mediatek) | Run models on the Dimensity 7300 AI chip (named as supported) | No ready Stable Diffusion model for it found | Not checked |
| [T2I-Adapter sketch](https://huggingface.co/TencentARC/t2iadapter_sketch_sd15v2) / [openpose](https://huggingface.co/TencentARC/t2iadapter_openpose_sd14v1) | A lighter pose lock than ControlNet (about 77M parameters) | Needs diffusers wiring and a real GPU test | Not checked |
| [Rhubarb Lip Sync](https://github.com/DanielSWolf/rhubarb-lip-sync) | The standard 2D mouth-shape set (A to F, G, H, X) | Its tool reads audio, which Sflip forbids. Only the shape idea is used, driven by script letters. | Not checked |
| [Meta Animated Drawings](https://github.com/facebookresearch/AnimatedDrawings) | Bend one painted character with a skeleton, no laptop needed | Large Python project; needs a port | MIT (per third-party listings; read its LICENSE) |
| [U²-Net LiteRT](https://huggingface.co/mlboydaisuke/U-2-Net-LiteRT), [ormbg LiteRT](https://huggingface.co/litert-community/ormbg-LiteRT) | Cut a painted character out of its background on the phone | No way to test on a phone here | Not checked |
| [StoryDiffusion](https://github.com/hvision-nku/storydiffusion) | Same face and clothes across many pictures, no training | Licence not confirmed | Not confirmed |
| [ToonCrafter](https://github.com/ToonCrafter/ToonCrafter) | Draws in-between frames between two cartoon pictures | Needs about 12 GB of GPU memory | Apache-2.0 (per its listing) |
| [AnimateDiff](https://github.com/guoyww/animatediff) | Less flicker between painted frames | Needs 8 to 12 GB of GPU memory | Not checked |

Nothing in this table is imported. A source becomes usable only after its exact licence is read and recorded in `docs/REFERENCE_SOURCES.md`.

---

## Part 11: For developers (short)

1. Read `CLAUDE.md`, `HOW_SFLIP_WORKS.md` section 7, and `docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md`.
2. Work only on branch `feature/in-app-diagnostics`. Never touch `main`, never merge PR #8, never force-push.
3. Do not change workflows, signing, secrets, `gradle/sflip-audio-policy.gradle.kts` or `scripts/apply_sflip_audio_policy.py`.
4. Make the smallest change, add a test beside similar ones, run `gradle verify`, record the exact test count.
5. In the **same commit** update `HOW_SFLIP_WORKS.md` and the progress list in `CLAUDE.md`.
6. Push, wait for GitHub Actions, and report exact counts. Label every claim VERIFIED, UNVERIFIED, DISCREPANT or NOT ASSESSABLE. A passing build or Robolectric test is not phone proof.
7. Never commit `app/build/`, `.kotlin/`, KinetiFrame submodule changes, or any model file.
