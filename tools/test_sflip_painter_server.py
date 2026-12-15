"""Run: python tools/test_sflip_painter_server.py (no GPU or model needed)."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from sflip_painter_server import fast_steps, parse_lora, reader_prompt, read_reply  # noqa: E402

assert fast_steps(25) == (6, 1.0)
assert fast_steps(25, 0.55) == (8, 1.0)          # 8 * 0.55 = 4.4 real steps
assert fast_steps(25, 0.2) == (12, 1.0)          # capped
assert fast_steps(4) == (4, 1.0)
assert parse_lora("gouache.safetensors") == ("gouache.safetensors", 0.8)
assert parse_lora("C:/loras/gouache.safetensors:0.65") == ("C:/loras/gouache.safetensors", 0.65)
assert parse_lora("C:/loras/gouache.safetensors") == ("C:/loras/gouache.safetensors", 0.8)
# The story reader gets the phone's drawable bodies and keeps only well-formed answers.
prompt = reader_prompt("A manticore chases a knight.", ["person", "lion", "dragon"])
assert "person, lion, dragon" in prompt and "{bodies}" not in prompt and prompt.endswith("A manticore chases a knight.")
assert "dog, cat" in reader_prompt("A dog.")  # older phone: default bodies
reply = read_reply({"scene": " castle ", "characters": [
    {"name": "Manticore", "look": "lion with bat wings", "like": "Lion", "height_m": "2.1"},
    {"name": "Knight", "look": "armour", "like": "a person!", "height_m": 9999},
    {"name": "Ghost"}]})
assert reply["scene"] == "castle"
assert reply["characters"][0] == {"name": "Manticore", "look": "lion with bat wings", "like": "lion", "height_m": 2.1}
assert "like" not in reply["characters"][1] and "height_m" not in reply["characters"][1]
assert reply["characters"][2] == {"name": "Ghost", "look": ""}
print("ok")
