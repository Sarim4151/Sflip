# Painting model setup (once, on a PC)

> Full step-by-step guide for beginners, with every link: `docs/SETUP_STEP_BY_STEP.md`. This file keeps the painter details.

Sflip paints story artwork on the phone with Stable Diffusion 1.5, run by Google's MediaPipe Image Generator.
The weights must be converted once on a PC. They are never committed to git or shipped in the APK.

1. Download `v1-5-pruned-emaonly.safetensors` (about 4 GB) from the Hugging Face repo
   `stable-diffusion-v1-5/stable-diffusion-v1-5`. Accept its licence (CreativeML OpenRAIL-M) first.
2. Install Python 3.10+ and run:
   ```
   pip install safetensors numpy requests torch
   python tools/convert_painter_model.py --weights v1-5-pruned-emaonly.safetensors --out sflip-painter-sd15.zip
   ```
   This writes a ~2 GB zip of about 1,100 float16 weight files plus the CLIP vocab.
3. Copy `sflip-painter-sd15.zip` to the phone (USB file transfer or cloud drive).
4. In Sflip: **On-device painting model → Choose painting model .zip**, then **Test painting model**.
   The test paints one small picture and reports the time. Free about 6 GB of phone storage first,
   because the zip and the unpacked folder both exist while it installs.

Status (2026-12-08):
- Google marked the Image Generator samples "no longer supported" (Feb 2026). Runtime 0.10.26.1 is the last release.
- Speed and memory on the CMF Phone 1 (Dimensity 7300, 6 GB RAM) are UNVERIFIED until the test runs on the phone.

# Laptop painter (optional, faster)

The laptop paints; the phone still builds, animates, edits and plays. Same home Wi-Fi, no cloud.
With no laptop paired, or the laptop off, Sflip paints on the phone and says so.

1. On the laptop (Windows, NVIDIA GPU), install Python 3.10+ and run:
   ```
   pip install torch --index-url https://download.pytorch.org/whl/cu121
   pip install diffusers transformers accelerate safetensors pillow
   python tools/sflip_painter_server.py --weights v1-5-pruned-emaonly.safetensors
   ```
   It prints the laptop address and a 6-digit pairing code. Allow Python through Windows Firewall
   on **private** networks when asked.
2. In Sflip: **Laptop painter → enter address and code → Save and test laptop**.
3. To check the Wi-Fi link before installing the model: `python tools/sflip_painter_server.py --dry-run`
   (needs only `pip install pillow`; paints a plain gradient).

With the laptop paired, Start paints **every drawn frame**: Sflip's engine draws each frame's pose as a
hidden guide sketch, the laptop repaints it (img2img, same seed and prompt every frame), and each painted
frame becomes one editable cel on the "Painted frames" layer. Repeated frames are painted once and held.
Phone-only paints the background once; the phone runtime cannot repaint sketches yet.

Each scene gets its own painted background. Painted frames are cached on the phone, so if the laptop
drops out mid-way, run Start again: finished frames are reused.

**Firm pose lock (optional):** download a scribble or lineart ControlNet for SD 1.5 into a folder on the
laptop (for example `control_v11p_sd15_scribble`, diffusers format) and add
`--controlnet <that folder>`. The sketch's lines then steer every painting step, so limbs stay where the
phone drew them. Without it, only the img2img strength (0.55) keeps the pose. "Save and test laptop"
shows which one is active and whether the story reader is ready.

Laptop speed on the RTX 3050 Ti (4 GB) is UNVERIFIED; expect seconds per picture, not minutes.
ControlNet adds about 1.4 GB of VRAM use: on 4 GB it may run out of memory (reported, not hidden).

## Story reader on the laptop (any subject)

The phone only knows a fixed list of bodies. To paint **any** subject, the laptop reads the story first
and tells the painter what the place and each character look like.

1. Install Ollama on the laptop and run `ollama pull gemma3:4b` (any local text model works).
2. Start the painter as before. Add `--ollama-model <name>` to use another model.
3. In Sflip, press Start. The phone asks the laptop to read the story, then paints with its answer.

If Ollama is off, Sflip says so in the Start message and paints from the raw story words (not silent).
UNVERIFIED on real hardware: only tested against a fake laptop and the dry-run server.

## Keep characters looking the same (optional)

Download the IP-Adapter folder `h94/IP-Adapter` (it has `models/ip-adapter_sd15.bin` and `models/image_encoder`) to the laptop once, then start:

    python sflip_painter_server.py --weights v1-5-pruned-emaonly.safetensors --ip-adapter C:\models\IP-Adapter

The first painted frame of a story becomes its character sheet; later frames follow it. "Save and test laptop" shows `look lock: ip-adapter ...` when it is on.

## Faster painting and the gouache look (optional, laptop)

Needs `pip install peft`. Download once to the laptop (Sflip never downloads or commits these):

- LCM-LoRA for SD 1.5: `latent-consistency/lcm-lora-sdv1-5` (the folder or its `pytorch_lora_weights.safetensors`). Paints in 4-8 steps instead of ~25, several times faster on the RTX 3050 Ti. Guidance is set to 1 automatically; img2img keeps at least about 4 real steps.
- A style LoRA made for **SD 1.5** (SDXL ones will not load). Check its license before use.

    python sflip_painter_server.py --weights v1-5-pruned-emaonly.safetensors --lcm-lora C:\models\lcm-lora-sdv1-5 --style-lora C:\models\gouache.safetensors:0.8

"Save and test laptop" shows `speed: lcm-lora ...` and `style: ...`. Both can be combined with `--ip-adapter` and `--controlnet`. UNVERIFIED on real hardware: built against the diffusers LoRA API, checked only with `--dry-run` and `python tools/test_sflip_painter_server.py`.
