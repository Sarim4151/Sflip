"""Run: python tools/test_sflip_painter_server.py (no GPU or model needed)."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from sflip_painter_server import fast_steps, parse_lora  # noqa: E402

assert fast_steps(25) == (6, 1.0)
assert fast_steps(25, 0.55) == (8, 1.0)          # 8 * 0.55 = 4.4 real steps
assert fast_steps(25, 0.2) == (12, 1.0)          # capped
assert fast_steps(4) == (4, 1.0)
assert parse_lora("gouache.safetensors") == ("gouache.safetensors", 0.8)
assert parse_lora("C:/loras/gouache.safetensors:0.65") == ("C:/loras/gouache.safetensors", 0.65)
assert parse_lora("C:/loras/gouache.safetensors") == ("C:/loras/gouache.safetensors", 0.8)
print("ok")
