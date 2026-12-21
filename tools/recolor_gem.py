"""Make the 3 stage textures of a new gem from gem.png (orange, 3 frames left to right: alive, cracked, dead).

Usage: python3 tools/recolor_gem.py <gem_name> <hue in degrees> [saturation scale] [brightness scale]
Example: python3 tools/recolor_gem.py strength 0          (red)
         python3 tools/recolor_gem.py speed 52            (yellow)
         python3 tools/recolor_gem.py buff 0 0 1.45       (white)
         python3 tools/recolor_gem.py gravity 0 0 0.85    (gray)
Saturation 0 makes a gray-scale gem from the original's lightness, times the brightness scale.
Writes <gem_name>_gem_alive.png, _cracked.png, _dead.png next to gem.png.
Only coloured pixels change; grey/black pixels stay as they are.
"""
import colorsys
import sys
from pathlib import Path

from PIL import Image

TEXTURES = Path(__file__).resolve().parent.parent / "src/main/resources/assets/blizz_smp/textures/item"
STAGES = ["alive", "cracked", "dead"]


def main():
    name, hue = sys.argv[1], float(sys.argv[2]) / 360.0
    sat_scale = float(sys.argv[3]) if len(sys.argv) > 3 else 1.0
    val_scale = float(sys.argv[4]) if len(sys.argv) > 4 else 1.0
    sheet = Image.open(TEXTURES / "gem.png").convert("RGBA")
    for i, stage in enumerate(STAGES):
        frame = sheet.crop((i * 16, 0, i * 16 + 16, 16))
        pixels = frame.load()
        for y in range(16):
            for x in range(16):
                r, g, b, a = pixels[x, y]
                h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
                if a and sat_scale == 0 and s > 0.15:
                    grey = min(255, round((0.299 * r + 0.587 * g + 0.114 * b) * val_scale))
                    pixels[x, y] = (grey, grey, grey, a)
                elif a and s > 0.3:
                    # orange runs from ~24 to ~36 degrees; keep that spread around the new hue
                    nr, ng, nb = colorsys.hsv_to_rgb((hue + (h - 30 / 360)) % 1.0, s * sat_scale, min(1.0, v * val_scale))
                    pixels[x, y] = (round(nr * 255), round(ng * 255), round(nb * 255), a)
        frame.save(TEXTURES / f"{name}_gem_{stage}.png")


if __name__ == "__main__":
    main()
