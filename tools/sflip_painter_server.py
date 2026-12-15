"""Sflip laptop painter: paints story artwork on a home PC GPU for the Sflip phone app over Wi-Fi.

Offline (no cloud). Only devices that know the pairing code can use it.

    pip install torch --index-url https://download.pytorch.org/whl/cu121
    pip install diffusers transformers accelerate safetensors
    python sflip_painter_server.py --weights v1-5-pruned-emaonly.safetensors

Try the Wi-Fi link first without a GPU or model:
    python sflip_painter_server.py --dry-run
"""
import argparse
import base64
import hmac
import io
import json
import math
from pathlib import Path
import re
import secrets
import socket
import threading
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_SIDE = 1024
MAX_STEPS = 60


def fast_steps(steps, strength=None):
    """Steps for an LCM-LoRA painter: 4-6 steps are enough; img2img only runs steps*strength of them,
    so keep at least about 4 real denoising steps (capped at 12). Guidance must be ~1 with LCM."""
    n = min(steps, 6)
    if strength:
        n = min(max(n, math.ceil(4 / strength)), 12)
    return n, 1.0


def parse_lora(spec):
    """'path/to/style.safetensors:0.8' -> (path, 0.8); no weight = 0.8."""
    path, _, w = spec.rpartition(":") if spec.rsplit(":", 1)[-1].replace(".", "", 1).isdigit() else (spec, "", "")
    return path, float(w) if w else 0.8


class DryRunPainter:
    """Paints a plain gradient so the phone link can be tested without a model."""
    name = "dry-run gradient (no model)"

    pose_lock = "dry run"
    speed = "dry run"
    style = "none"
    identity_lock = "dry run (keeps the first frame as the look, does not use it)"

    def paint(self, prompt, negative, seed, steps, width, height, guide=None, strength=0.0, reference=None):
        from PIL import Image
        if guide is not None:  # repaint the sketch: tint it so the link test shows the frame went through
            return Image.blend(guide.convert("RGB").resize((width, height)), Image.new("RGB", (width, height), (200, 150, 90)), 0.3)
        img = Image.new("RGB", (width, height))
        img.putdata([((x * 255) // width, (y * 255) // height, (seed * 37) % 256) for y in range(height) for x in range(width)])
        return img


class DiffusersPainter:
    def __init__(self, weights, controlnet=None, ip_adapter=None, lcm_lora=None, style_lora=None):
        import torch
        from diffusers import StableDiffusionPipeline
        cuda = torch.cuda.is_available()
        self.torch = torch
        self.device = "cuda" if cuda else "cpu"
        self.pipe = StableDiffusionPipeline.from_single_file(
            weights, torch_dtype=torch.float16 if cuda else torch.float32, safety_checker=None
        ).to(self.device)
        # 4 GB laptop GPUs (RTX 3050 Ti) need slicing to fit 512x512 and larger.
        self.pipe.enable_attention_slicing()
        self.pipe.enable_vae_slicing()
        # Optional IP-Adapter (a local folder with models/ip-adapter_sd15.bin): the story's first painted frame becomes
        # the character look, and every later frame is steered toward it, so faces and clothes stay the same.
        # Loaded before the other pipelines are built so they share it.
        self.identity_lock = "off (start with --ip-adapter to keep each character's painted look)"
        self.ip = bool(ip_adapter)
        if ip_adapter:
            self.pipe.load_ip_adapter(ip_adapter, subfolder="models", weight_name="ip-adapter_sd15.bin")
            self.identity_lock = f"ip-adapter {Path(ip_adapter).name}"
        # Optional LoRAs (need `pip install peft`). LCM-LoRA (latent-consistency/lcm-lora-sdv1-5) paints in 4-8 steps
        # instead of ~25, several times faster on a 4 GB GPU. A style LoRA (e.g. a gouache storybook one) sets the look.
        # Loaded into the shared UNet before the other pipelines are built, so every pipeline uses them.
        names, scales = [], []
        self.fast = bool(lcm_lora)
        self.speed = "normal ~25 steps (start with --lcm-lora for 4-8 step painting)"
        self.style = "none (start with --style-lora file.safetensors:0.8 to set the painted look)"
        if lcm_lora:
            from diffusers import LCMScheduler
            self.pipe.load_lora_weights(lcm_lora, adapter_name="lcm")
            self.pipe.scheduler = LCMScheduler.from_config(self.pipe.scheduler.config)
            names.append("lcm"); scales.append(1.0)
            self.speed = f"lcm-lora {Path(lcm_lora).name} (4-8 steps)"
        if style_lora:
            path, w = parse_lora(style_lora)
            self.pipe.load_lora_weights(path, adapter_name="style")
            names.append("style"); scales.append(w)
            self.style = f"{Path(path).name} x{w}"
        if names:
            self.pipe.set_adapters(names, adapter_weights=scales)
        # Same weights, second pipeline that repaints a guide sketch (frame-by-frame animation).
        from diffusers import StableDiffusionImg2ImgPipeline
        self.redraw = StableDiffusionImg2ImgPipeline(**self.pipe.components)
        # Optional ControlNet (scribble/lineart, a local folder): the pose sketch's lines steer every step,
        # so limbs stay where the phone drew them. Without it, only the img2img strength keeps the pose.
        self.pose = None
        self.pose_lock = "img2img only (start with --controlnet for a firm pose lock)"
        if controlnet:
            from diffusers import ControlNetModel, StableDiffusionControlNetImg2ImgPipeline
            net = ControlNetModel.from_pretrained(controlnet, torch_dtype=self.pipe.unet.dtype).to(self.device)
            self.pose = StableDiffusionControlNetImg2ImgPipeline(**self.pipe.components, controlnet=net)
            self.pose_lock = f"controlnet {Path(controlnet).name}"
        self.name = f"stable-diffusion-1.5 on {torch.cuda.get_device_name(0) if cuda else 'CPU'}"

    def paint(self, prompt, negative, seed, steps, width, height, guide=None, strength=0.0, reference=None):
        gen = self.torch.Generator(device=self.device).manual_seed(seed)
        extra = {}
        if self.fast:
            steps, extra["guidance_scale"] = fast_steps(steps, strength if guide is not None else None)
        if self.ip:  # with the adapter loaded every call needs an image; no reference yet = weight 0
            from PIL import Image
            self.pipe.set_ip_adapter_scale(0.6 if reference is not None else 0.0)
            extra["ip_adapter_image"] = reference if reference is not None else Image.new("RGB", (224, 224), (128, 128, 128))
        if guide is not None and self.pose is not None:
            sketch = guide.convert("RGB").resize((width, height))
            return self.pose(prompt, image=sketch, control_image=sketch, strength=strength,
                             negative_prompt=negative or None, num_inference_steps=steps, generator=gen, **extra).images[0]
        if guide is not None:
            return self.redraw(prompt, image=guide.convert("RGB").resize((width, height)), strength=strength,
                               negative_prompt=negative or None, num_inference_steps=steps, generator=gen, **extra).images[0]
        return self.pipe(prompt, negative_prompt=negative or None, num_inference_steps=steps,
                         width=width, height=height, generator=gen, **extra).images[0]


# The reader's instructions live in a text file next to this script so the owner can edit them.
BRIEF_PROMPT = (Path(__file__).with_name("sflip_story_reader_prompt.txt").read_text(encoding="utf-8").rstrip() + "\n")


# Bodies the phone can draw, when an older phone app does not send its own list.
DEFAULT_BODIES = ["person", "dog", "cat", "horse", "bird", "fish", "snake", "dragon", "tree", "flower", "house", "car", "boat", "ball"]


def reader_prompt(script, bodies=None):
    """The reader's instructions with the phone's drawable bodies filled in, then the story."""
    names = [b for b in (bodies or []) if isinstance(b, str) and 0 < len(b) <= 30][:200] or DEFAULT_BODIES
    return BRIEF_PROMPT.replace("{bodies}", ", ".join(names)) + script[:3000]


def read_reply(reply):
    """Keeps only well-formed fields of the reader's JSON: a scene, and per character name, look, like, height_m."""
    scene = str(reply["scene"]).strip()[:200]
    people = []
    for c in reply.get("characters", [])[:6]:
        person = {"name": str(c["name"]).strip()[:40], "look": str(c.get("look", "")).strip()[:120]}
        like = str(c.get("like", "")).strip().lower()
        if re.fullmatch(r"[a-z][a-z -]{0,29}", like):
            person["like"] = like
        try:
            metres = float(c.get("height_m"))
            if 0.005 <= metres <= 500:
                person["height_m"] = round(metres, 3)
        except (TypeError, ValueError):
            pass
        people.append(person)
    return {"scene": scene, "characters": people}


def describe_story(script, dry_run, model, ollama_url, bodies=None):
    """Reads the story with a local Ollama model and returns {scene, characters}. Raises with a reason if it can't."""
    if dry_run:
        return {"scene": script[:120], "characters": [], "reader": "dry-run (no model)"}
    # temperature 0 + fixed seed: the same story reads the same way, so a re-run reuses the phone's painted-frame cache.
    body = json.dumps({"model": model, "prompt": reader_prompt(script, bodies), "stream": False, "format": "json",
                       "options": {"temperature": 0, "seed": 7}}).encode()
    req = urllib.request.Request(ollama_url.rstrip("/") + "/api/generate", body, {"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            reply = read_reply(json.loads(json.loads(resp.read())["response"]))
    except OSError as e:
        raise RuntimeError(f"Ollama is not answering at {ollama_url} (is it running, with model {model} pulled?): {e}")
    if not reply["scene"]:
        raise RuntimeError(f"Ollama model {model} returned an empty scene.")
    return {**reply, "reader": f"ollama {model}"}


def reader_status(dry_run, model, ollama_url):
    """One line for /health: is the story reader ready? Never raises."""
    if dry_run:
        return "dry run"
    try:
        with urllib.request.urlopen(ollama_url.rstrip("/") + "/api/tags", timeout=2) as resp:
            names = [m.get("name", "") for m in json.loads(resp.read()).get("models", [])]
    except (OSError, ValueError) as e:
        return f"Ollama not answering at {ollama_url}: {e}"
    if not any(n == model or n.split(":")[0] == model for n in names):
        return f"Ollama is on but model {model} is not pulled (run: ollama pull {model})"
    return f"ollama {model} ready"


def make_handler(painter, code, reader, reader_health=lambda: "not checked"):
    lock = threading.Lock()
    looks = {}  # story look key -> first painted frame (the character sheet); kept while the server runs

    class Handler(BaseHTTPRequestHandler):
        def _authorized(self):
            given = self.headers.get("X-Sflip-Code", "")
            if hmac.compare_digest(given.encode(), code.encode()):
                return True
            self._send(403, "application/json", json.dumps({"error": "wrong pairing code"}).encode())
            return False

        def _send(self, status, ctype, body):
            self.send_response(status)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            if self.path != "/health":
                return self._send(404, "text/plain", b"not found")
            if self._authorized():
                self._send(200, "application/json", json.dumps({
                    "painter": painter.name, "pose_lock": painter.pose_lock,
                    "identity_lock": painter.identity_lock, "speed": painter.speed, "style": painter.style,
                    "reader": reader_health(),
                    "busy": lock.locked()}).encode())

        def do_POST(self):
            if self.path not in ("/paint", "/describe"):
                return self._send(404, "text/plain", b"not found")
            if not self._authorized():
                return
            if self.path == "/describe":
                try:
                    length = int(self.headers.get("Content-Length", "0"))
                    if length > 100_000:
                        raise ValueError("request too large")
                    job = json.loads(self.rfile.read(length))
                    bodies = job.get("bodies") if isinstance(job.get("bodies"), list) else None
                    return self._send(200, "application/json", json.dumps(reader(str(job["script"]), bodies)).encode())
                except (KeyError, ValueError, TypeError, json.JSONDecodeError) as e:
                    return self._send(400, "application/json", json.dumps({"error": str(e)}).encode())
                except Exception as e:  # Ollama down, bad reply: say so, keep serving
                    return self._send(503, "application/json", json.dumps({"error": str(e)}).encode())
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if length > 8_000_000:
                    raise ValueError("request too large")
                job = json.loads(self.rfile.read(length))
                prompt = str(job["prompt"])[:2000]
                width = int(job.get("width", 512)) // 8 * 8
                height = int(job.get("height", 512)) // 8 * 8
                steps = int(job.get("steps", 25))
                if not (64 <= width <= MAX_SIDE and 64 <= height <= MAX_SIDE and 1 <= steps <= MAX_STEPS):
                    raise ValueError("size or steps out of range")
                guide = None
                strength = float(job.get("strength", 0.55))
                if job.get("guide_png"):
                    from PIL import Image
                    guide = Image.open(io.BytesIO(base64.b64decode(job["guide_png"])))
                    guide.load()
                    if not 0.05 <= strength <= 0.95:
                        raise ValueError("strength out of range")
                identity = str(job.get("identity", ""))[:100]
                with lock:  # one GPU job at a time
                    img = painter.paint(prompt, str(job.get("negative", ""))[:2000], int(job.get("seed", 0)), steps, width, height,
                                        guide, strength, looks.get(identity) if identity else None)
                    if identity and guide is not None and identity not in looks:
                        if len(looks) >= 32:
                            looks.pop(next(iter(looks)))
                        looks[identity] = img.copy()
                buf = io.BytesIO()
                img.save(buf, format="PNG")
                self._send(200, "image/png", buf.getvalue())
            except (KeyError, ValueError, TypeError, json.JSONDecodeError, OSError) as e:
                self._send(400, "application/json", json.dumps({"error": str(e)}).encode())
            except Exception as e:  # GPU out of memory and similar: report, keep serving
                self._send(500, "application/json", json.dumps({"error": f"{type(e).__name__}: {e}"}).encode())

        def log_message(self, fmt, *args):
            print("[painter]", self.address_string(), fmt % args)

    return Handler


def lan_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))  # no packet is sent; picks the Wi-Fi interface
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--weights", help="v1-5-pruned-emaonly.safetensors")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--code", help="pairing code (default: random)")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--ollama-model", default="gemma3:4b", help="local Ollama model that reads the story")
    ap.add_argument("--ollama-url", default="http://127.0.0.1:11434")
    ap.add_argument("--ip-adapter", help="optional local IP-Adapter folder (h94/IP-Adapter) so characters keep one painted look")
    ap.add_argument("--controlnet", help="optional local ControlNet folder (e.g. control_v11p_sd15_scribble) for a firm pose lock")
    ap.add_argument("--lcm-lora", help="optional local LCM-LoRA for SD 1.5 (file or folder) for 4-8 step painting")
    ap.add_argument("--style-lora", help="optional local SD 1.5 style LoRA file, with weight: style.safetensors:0.8")
    args = ap.parse_args()
    if not args.dry_run and not args.weights:
        ap.error("--weights is required (or use --dry-run)")
    painter = DryRunPainter() if args.dry_run else DiffusersPainter(args.weights, args.controlnet, args.ip_adapter, args.lcm_lora, args.style_lora)
    code = args.code or f"{secrets.randbelow(10**6):06d}"
    server = ThreadingHTTPServer(("0.0.0.0", args.port), make_handler(
        painter, code, lambda script, bodies=None: describe_story(script, args.dry_run, args.ollama_model, args.ollama_url, bodies),
        lambda: reader_status(args.dry_run, args.ollama_model, args.ollama_url)))
    print(f"Sflip painter ready: {painter.name}; pose lock: {painter.pose_lock}; look lock: {painter.identity_lock}; "
          f"speed: {painter.speed}; style: {painter.style}", flush=True)
    print(f"Story reader: {reader_status(args.dry_run, args.ollama_model, args.ollama_url)}", flush=True)
    print(f"In Sflip enter laptop address {lan_ip()}:{args.port} and pairing code {code}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
