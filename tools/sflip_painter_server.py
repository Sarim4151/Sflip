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
import secrets
import socket
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_SIDE = 1024
MAX_STEPS = 60


class DryRunPainter:
    """Paints a plain gradient so the phone link can be tested without a model."""
    name = "dry-run gradient (no model)"

    def paint(self, prompt, negative, seed, steps, width, height, guide=None, strength=0.0):
        from PIL import Image
        if guide is not None:  # repaint the sketch: tint it so the link test shows the frame went through
            return Image.blend(guide.convert("RGB").resize((width, height)), Image.new("RGB", (width, height), (200, 150, 90)), 0.3)
        img = Image.new("RGB", (width, height))
        img.putdata([((x * 255) // width, (y * 255) // height, (seed * 37) % 256) for y in range(height) for x in range(width)])
        return img


class DiffusersPainter:
    def __init__(self, weights):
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
        # Same weights, second pipeline that repaints a guide sketch (frame-by-frame animation).
        from diffusers import StableDiffusionImg2ImgPipeline
        self.redraw = StableDiffusionImg2ImgPipeline(**self.pipe.components)
        self.name = f"stable-diffusion-1.5 on {torch.cuda.get_device_name(0) if cuda else 'CPU'}"

    def paint(self, prompt, negative, seed, steps, width, height, guide=None, strength=0.0):
        gen = self.torch.Generator(device=self.device).manual_seed(seed)
        if guide is not None:
            return self.redraw(prompt, image=guide.convert("RGB").resize((width, height)), strength=strength,
                               negative_prompt=negative or None, num_inference_steps=steps, generator=gen).images[0]
        return self.pipe(prompt, negative_prompt=negative or None, num_inference_steps=steps,
                         width=width, height=height, generator=gen).images[0]


def make_handler(painter, code):
    lock = threading.Lock()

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
                self._send(200, "application/json", json.dumps({"painter": painter.name}).encode())

        def do_POST(self):
            if self.path != "/paint":
                return self._send(404, "text/plain", b"not found")
            if not self._authorized():
                return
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
                with lock:  # one GPU job at a time
                    img = painter.paint(prompt, str(job.get("negative", ""))[:2000], int(job.get("seed", 0)), steps, width, height, guide, strength)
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
    args = ap.parse_args()
    if not args.dry_run and not args.weights:
        ap.error("--weights is required (or use --dry-run)")
    painter = DryRunPainter() if args.dry_run else DiffusersPainter(args.weights)
    code = args.code or f"{secrets.randbelow(10**6):06d}"
    server = ThreadingHTTPServer(("0.0.0.0", args.port), make_handler(painter, code))
    print(f"Sflip painter ready: {painter.name}", flush=True)
    print(f"In Sflip enter laptop address {lan_ip()}:{args.port} and pairing code {code}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
