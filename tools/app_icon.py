"""The app icon: the three pets peeking out of the cat's cardboard box.

Standard library plus the macOS `iconutil`: `python3 tools/app_icon.py` rewrites app/desktop/icon.icns.
"""
import math
import struct
import subprocess
import tempfile
import zlib
from pathlib import Path

PROJECT = Path(__file__).resolve().parent.parent
ROOT = PROJECT / "assets"
N = 1024


def load(path):
    d = open(path, "rb").read(); i = 8; idat = b""
    while i < len(d):
        n = struct.unpack(">I", d[i:i+4])[0]; t = d[i+4:i+8]; body = d[i+8:i+8+n]; i += 12 + n
        if t == b"IHDR": w, h, depth, kind = struct.unpack(">IIBB", body[:10]); assert (depth, kind) == (8, 6)
        if t == b"IDAT": idat += body
    raw = zlib.decompress(idat); rows = []; prev = bytearray(w*4); p = 0
    for _ in range(h):
        f = raw[p]; line = bytearray(raw[p+1:p+1+w*4]); p += 1 + w*4
        for x in range(len(line)):
            a = line[x-4] if x >= 4 else 0; b = prev[x]; c = prev[x-4] if x >= 4 else 0
            if f == 1: line[x] = (line[x]+a) & 255
            elif f == 2: line[x] = (line[x]+b) & 255
            elif f == 3: line[x] = (line[x]+(a+b)//2) & 255
            elif f == 4:
                q = a+b-c; pa, pb, pc = abs(q-a), abs(q-b), abs(q-c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(line); prev = line
    return rows


def png(path, box):
    rows = load(path)
    x0, y0, w, h = box
    return {(x, y): tuple(rows[y0 + y][(x0 + x) * 4:(x0 + x) * 4 + 4]) for y in range(h) for x in range(w)
            if rows[y0 + y][(x0 + x) * 4 + 3] > 127}


def bounds(art):
    xs, ys = [p[0] for p in art], [p[1] for p in art]
    return min(xs), min(ys), max(xs), max(ys)


class Icon:
    """A macOS icon: an 824 px rounded square centred on a transparent 1024 px canvas."""

    def __init__(self, top, bottom):
        self.px = [(0, 0, 0, 0)] * (N * N)
        half, radius = 412, 186
        for y in range(100, 924):
            # Banded sky: flat stripes keep the pixel-art feel.
            t = ((y - 100) // 32) / 25
            c = tuple(int(a + (b - a) * t) for a, b in zip(top, bottom))
            for x in range(100, 924):
                dx = max(abs(x + .5 - 512) - (half - radius), 0)
                dy = max(abs(y + .5 - 512) - (half - radius), 0)
                cover = min(max(radius - math.hypot(dx, dy) + .5, 0), 1)
                if cover:
                    self.px[y * N + x] = c + (int(255 * cover),)

    def dot(self, x, y, c):
        i = y * N + x
        if 0 <= x < N and 0 <= y < N and self.px[i][3]:
            self.px[i] = c[:3] + (self.px[i][3],)

    def block(self, x, y, w, h, c):
        for j in range(y, y + h):
            for i in range(x, x + w):
                self.dot(i, j, c)

    def art(self, art, scale, cx, bottom):
        x0, y0, x1, y1 = bounds(art)
        ox = int(cx - (x0 + x1 + 1) * scale / 2)
        oy = bottom - (y1 + 1) * scale
        for (x, y), c in art.items():
            self.block(ox + x * scale, oy + y * scale, scale, scale, c)


def ground(icon, y, top, body, speck):
    icon.block(100, y, 824, 924 - y, body)
    icon.block(100, y, 824, 24, top)
    for i, x in enumerate(range(150, 900, 96)):
        icon.block(x, y + 56 + 40 * (i % 2), 48, 16, speck)


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


# Front faces, left half only: the right half mirrors it.
HALVES = {
    "dog": ("""
........oo
.......ogg
.......ogg
......oopp
....ooopqq
...owwwwoo
..oddgwwww
.odggggwww
.odgghewww
oddggeeeww
oddggmmmmm
oddgmmmmee
oddgmmmmme
oddgmmmomo
.oddommmoo
.odoosmott
..oo.ossot
......oooo
""", dict(o="281a12", w="f8f3ea", g="d6a060", d="b88046", p="f05a82", q="c83c64", m="fffcf6", e="180c0a",
          h="ffffff", s="ded2c0", t="ff8caa")),
    "duck": ("""
.........o
.......oob
......ooob
....oobbbb
...obbbbbb
..obbbbbbb
.obbbbbbbb
.obbhebbbb
obbbeebbbb
obbbeebooo
obkkbboxxx
obkkboxxxx
obbbboaaaa
.obbbbocca
.osbbbbooo
..ossbbbbb
...oosssss
.....ooooo
""", dict(o="281a12", b="ffd64a", s="f0b230", e="180c0a", h="ffffff", k="ff9a80", x="ffbc62", a="ff9438",
          c="d6681e")),
    "cat": ("""
.oo.......
.ogo......
.opgo.....
.oppgooooo
.ogpggggtg
oggggggtgt
oggggggggt
ogghegggtg
oggeeegggg
oggeeggwww
ogkggwwwnn
oggwwwwwwn
ogwwwwwowo
.ogwwwwwow
..oggwwwww
...ooggggg
.....ooooo
""", dict(o="281a12", g="969caa", t="5c6272", w="ececf0", p="ffa0b4", n="f07896", e="180c0a", h="ffffff",
          k="ffa8b4")),
}


def head(name):
    text, colors = HALVES[name]
    art = {}
    for y, row in enumerate(text.strip("\n").split("\n")):
        for x, ch in enumerate(row + row[::-1]):
            if ch != ".":
                art[(x, y)] = rgb(colors[ch])
    return art


def draw():
    """All three squeezed into the cat's box."""
    icon = Icon((150, 128, 206), (222, 208, 244))
    for x, y in ((220, 220), (770, 200), (810, 400), (180, 420)):
        icon.block(x + 16, y, 16, 48, (255, 240, 170)); icon.block(x, y + 16, 48, 16, (255, 240, 170))
    ground(icon, 780, (226, 188, 132), (190, 144, 92), (160, 116, 70))
    home = png(f"{ROOT}/props/cat_house.png", (0, 0, 48, 40))
    scale = 15
    icon.art(home, scale, 512, 868)
    left = 512 - (bounds(home)[2] + bounds(home)[0] + 1) * scale // 2
    top = 868 - (bounds(home)[3] + 1) * scale
    # The heads sit in the opening, behind the front wall of the box.
    rim = 22
    icon.art(head("duck"), 14, 330, top + rim * scale + 50)
    icon.art(head("cat"), 14, 696, top + rim * scale + 50)
    icon.art(head("dog"), 16, 512, top + rim * scale + 36)
    front = {(x, y): c for (x, y), c in home.items() if y >= rim}
    for (x, y), c in front.items():
        icon.block(left + x * scale, top + y * scale, scale, scale, c)
    return icon


def save(path, w, h, pixels):
    raw = b"".join(b"\0" + bytes(v for x in range(w) for v in pixels[y * w + x]) for y in range(h))
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
                           + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def shrink(pixels, size):
    """Averages blocks of the 1024 px drawing, weighting colours by how opaque they are."""
    step = N // size
    out = []
    for y in range(size):
        for x in range(size):
            block = [pixels[(y * step + j) * N + x * step + i] for j in range(step) for i in range(step)]
            alpha = sum(p[3] for p in block)
            colour = tuple(sum(p[k] * p[3] for p in block) // alpha if alpha else 0 for k in range(3))
            out.append(colour + (alpha // len(block),))
    return out


def main():
    pixels = draw().px
    with tempfile.TemporaryDirectory() as folder:
        iconset = Path(folder) / "icon.iconset"
        iconset.mkdir()
        for points in (16, 32, 128, 256, 512):
            for factor, suffix in ((1, ""), (2, "@2x")):
                size = points * factor
                save(iconset / f"icon_{points}x{points}{suffix}.png", size, size,
                     pixels if size == N else shrink(pixels, size))
        subprocess.run(["/usr/bin/iconutil", "-c", "icns", str(iconset), "-o",
                        str(PROJECT / "app/desktop/icon.icns")], check=True)


if __name__ == "__main__":
    main()
