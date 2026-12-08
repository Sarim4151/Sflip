# Painting model setup (once, on a PC)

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
