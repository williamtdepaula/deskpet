"""Renders the README's animated GIFs from the sprite sheets. Needs only Python and ffmpeg.

    python3 tools/make_gifs.py
"""
import json
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "assets"
OUT = ROOT / "docs" / "gifs"
FPS = 20
SECONDS = 3.0
SCALE = 4
TILE = (48, 60)  # sprite pixels: room for the 32x32 pet plus the effect above it
BACKGROUND = (232, 240, 246, 255)
GROUND = (196, 214, 190, 255)


def load(path):
    meta = json.loads(path.with_suffix(".json").read_text()) if path.with_suffix(".json").exists() else None
    header = path.read_bytes()[16:24]
    width, height = int.from_bytes(header[:4], "big"), int.from_bytes(header[4:], "big")
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", str(path), "-f", "rawvideo", "-pix_fmt", "rgba", "-"],
        check=True, capture_output=True).stdout
    return width, height, raw, meta


def blend(canvas, width, image, source, at):
    """Alpha-blends the source rectangle (x, y, w, h) of image onto canvas at (x, y)."""
    image_width, _, raw, _ = image
    sx, sy, w, h = source
    for y in range(h):
        for x in range(w):
            i = ((sy + y) * image_width + sx + x) * 4
            r, g, b, a = raw[i:i + 4]
            if a == 0:
                continue
            at_index = (at[1] + y) * width + at[0] + x
            under = canvas[at_index]
            canvas[at_index] = tuple((c * a + u * (255 - a)) // 255 for c, u in zip((r, g, b), under)) + (255,)


def frame_of(animation, time):
    index = int(time * animation["fps"])
    if animation["loop"]:
        return index % animation["frames"]
    # One-shot animations repeat after a short hold on the last frame.
    return min(index % (animation["frames"] + 3), animation["frames"] - 1)


def render(name, rows):
    """rows is a list of lists of tiles; a tile is (species, animation, effect or None)."""
    sheets = {s: load(ASSETS / "sprites" / f"{s}.png") for s in ("duck", "dog", "cat")}
    effects = load(ASSETS / "effects" / "effects.png")
    width, height = TILE[0] * max(map(len, rows)), TILE[1] * len(rows)
    frames = []
    for number in range(int(FPS * SECONDS)):
        time = number / FPS
        canvas = [BACKGROUND] * (width * height)
        for row, tiles in enumerate(rows):
            for y in range(row * TILE[1] + 53, (row + 1) * TILE[1]):
                canvas[y * width:(y + 1) * width] = [GROUND] * width
            for column, (species, animation_name, effect_name) in enumerate(tiles):
                sheet = sheets[species]
                animation = sheet[3]["animations"][animation_name]
                x = column * TILE[0] + 8
                y = row * TILE[1] + 24
                blend(canvas, width, sheet, (frame_of(animation, time) * 32, animation["row"] * 32, 32, 32), (x, y))
                if effect_name:
                    effect = effects[3]["effects"][effect_name]
                    blend(canvas, width, effects,
                          (frame_of(effect, time) * 32, effect["row"] * 24, 32, 24), (x, y - 20))
        frames.append(b"".join(bytes(p) for p in canvas))
    subprocess.run(
        ["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", f"{width}x{height}",
         "-r", str(FPS), "-i", "-", "-vf",
         f"scale=iw*{SCALE}:ih*{SCALE}:flags=neighbor,split[a][b];[a]palettegen=stats_mode=full[p];"
         "[b][p]paletteuse=dither=none", "-loop", "0", str(OUT / f"{name}.gif")],
        input=b"".join(frames), check=True)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    pets = ("duck", "dog", "cat")
    render("hero", [[("duck", "walk", None), ("dog", "happy", "sun"), ("cat", "petted", "hearts")]])
    for pet in pets:
        render(pet, [
            [(pet, "idle", None), (pet, "walk", None), (pet, "run", None), (pet, "signature", None)],
            [(pet, "eat", None), (pet, "sleep", "zzz"), (pet, "jump_flip", None), (pet, "roll", None)],
        ])
    moods = [
        [("sad", "rain"), ("tantrum", "anger"), ("happy", "sun"), ("petted", "hearts")],
        [("grumpy", "smoke"), ("think", "think"), ("listen", "waves"), ("bored", "bubble")],
        [("confused", "question"), ("surprised", "exclaim"), ("excited", "sparkles"), ("dragged", "sweat")],
    ]
    render("moods", [[(pets[(r + c) % 3], a, e) for c, (a, e) in enumerate(row)] for r, row in enumerate(moods)])


if __name__ == "__main__":
    main()
