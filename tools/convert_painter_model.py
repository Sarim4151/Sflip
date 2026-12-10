"""Convert Stable Diffusion 1.5 weights into the folder Sflip's on-device painter loads, then zip it.

Run once on a PC:
    pip install safetensors numpy requests torch
    python convert_painter_model.py --weights v1-5-pruned-emaonly.safetensors --out sflip-painter-sd15.zip

Same file layout as Google's MediaPipe image_generator_converter/convert.py (Apache-2.0):
one float16 .bin per tensor plus the CLIP BPE vocab; the VAE encoder is skipped.
Reads .safetensors (no pickle code execution); a .ckpt is only read with --allow-ckpt.
"""
import argparse
import os
import shutil
import tempfile
import zipfile

import numpy as np
import requests

VOCAB_URL = "https://openaipublic.blob.core.windows.net/clip/bpe_simple_vocab_16e6.txt"
REQUIRED = [
    "bpe_simple_vocab_16e6.txt",
    "cond_stage_model.transformer.text_model.final_layer_norm.weight.bin",
    "model.diffusion_model.out.2.weight.bin",
    "first_stage_model.decoder.conv_out.weight.bin",
]


def tensors(path, allow_ckpt):
    if path.endswith(".safetensors"):
        from safetensors.numpy import load_file
        return load_file(path).items()
    if not allow_ckpt:
        raise SystemExit("Use the .safetensors file, or pass --allow-ckpt for a trusted .ckpt.")
    import torch
    ckpt = torch.load(path, map_location="cpu", weights_only=False)
    return ((k, v.float().numpy()) for k, v in ckpt.get("state_dict", ckpt).items() if hasattr(v, "numpy"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--weights", required=True)
    ap.add_argument("--out", default="sflip-painter-sd15.zip")
    ap.add_argument("--allow-ckpt", action="store_true")
    args = ap.parse_args()
    work = tempfile.mkdtemp(prefix="sflip-painter-")
    try:
        with requests.get(VOCAB_URL, stream=True, timeout=60) as r:
            r.raise_for_status()
            with open(os.path.join(work, os.path.basename(VOCAB_URL)), "wb") as f:
                shutil.copyfileobj(r.raw, f)
        count = 0
        for key, value in tensors(args.weights, args.allow_ckpt):
            if "first_stage_model.encoder" in key:
                continue
            np.asarray(value).astype("float16").tofile(os.path.join(work, f"{key}.bin"))
            count += 1
        missing = [f for f in REQUIRED if not os.path.isfile(os.path.join(work, f))]
        if missing:
            raise SystemExit(f"Not a Stable Diffusion 1.5 checkpoint; missing {missing}")
        with zipfile.ZipFile(args.out, "w", zipfile.ZIP_STORED, allowZip64=True) as z:
            for name in sorted(os.listdir(work)):
                z.write(os.path.join(work, name), name)
        print(f"Wrote {args.out}: {count} weight files. Copy it to the phone and pick it in Sflip.")
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
