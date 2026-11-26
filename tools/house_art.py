"""The pets' homes, in 48x40 pixels: a dog house, a duck pond and a cat box.

Standard library only: `python3 tools/house_art.py assets` rewrites just these three PNGs.
"""
import struct
import sys
import zlib

W, H = 48, 40


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def C(**colors):
    return {name: rgb(value) for name, value in colors.items()}


O = rgb("281a12")
WOOD_L, WOOD, WOOD_D, WOOD_X = rgb("e8a766"), rgb("cc8c4e"), rgb("aa6e36"), rgb("835028")
ROOF_L, ROOF, ROOF_D, ROOF_X = rgb("f0776a"), rgb("d6463c"), rgb("aa2e28"), rgb("7e1e1e")
CREAM, CREAM_D = rgb("fae6be"), rgb("d9bd8c")
DARK, DARK_2 = rgb("2e1c14"), rgb("4a2c1c")
PINK, PINK_D = rgb("f05a82"), rgb("c83c64")
GRASS, GRASS_D = rgb("7cc252"), rgb("4e8c34")
WHITE = rgb("fffcf6")
WATER_O = rgb("285a8c")


class House:
    def __init__(self):
        self.px = {}

    def put(self, x, y, c):
        if 0 <= x < W and 0 <= y < H:
            self.px[(x, y)] = c

    def stamp(self, x, y, rows, colors):
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch != ".":
                    self.put(x + i, y + j, colors[ch])

    def outline(self, col=O):
        filled = set(self.px)
        for x, y in filled:
            for ox, oy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if (x + ox, y + oy) not in filled:
                    self.put(x + ox, y + oy, col)


def dog_house():
    px = {}

    def put(x, y, c):
        if 0 <= x < W and 0 <= y < H:
            px[(x, y)] = c


    def apex(x):
        """Top row of the roof at column x: a gable with its ridge in the middle."""
        return 2 + int(abs(x - 23.5) * 0.75)


    # walls: horizontal planks with lit top edges, staggered joints and nails
    for x in range(8, 40):
        for y in range(apex(x) + 6, 38):
            row = (y - 18) % 5
            c = WOOD_L if row == 0 else WOOD_D if row == 4 else WOOD
            if x >= 36:
                c = WOOD_D if row != 4 else WOOD_X
            put(x, y, c)
    for y0, xs in ((18, (14, 33)), (23, (11, 37)), (28, (14, 34)), (33, (11, 36))):
        for x in xs:
            for y in range(y0, y0 + 5):
                put(x, y, WOOD_X)
            put(x - 2, y0 + 2, O)
    for x, y in ((12, 21), (13, 21), (35, 31), (36, 31), (12, 31)):
        put(x, y, WOOD_D)
    # side posts
    for y in range(19, 38):
        put(8, y, WOOD_L); put(9, y, WOOD_D); put(38, y, WOOD_D); put(39, y, WOOD_X)

    # arched door with a cream frame, depth and a cushion peeking out
    for x in range(14, 34):
        for y in range(18, 38):
            dx = x + .5 - 24
            top = lambda r: 28.5 - (max(r * r - dx * dx, 0)) ** .5
            if abs(dx) < 9.5 and y + .5 >= top(9.5):
                if abs(dx) < 7.5 and y + .5 >= top(7.5):
                    inner = abs(dx) < 5.5 and y + .5 >= 29.5 - max(30 - dx * dx, 0) ** .5
                    put(x, y, DARK if inner else DARK_2)
                else:
                    put(x, y, CREAM if dx < 3 else CREAM_D)
    for x in range(15, 33):  # outline around the frame and the opening
        for y in range(16, 38):
            here = px.get((x, y))
            if here in (CREAM, CREAM_D):
                for ox, oy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    if px.get((x + ox, y + oy)) not in (CREAM, CREAM_D, DARK, DARK_2, O):
                        put(x + ox, y + oy, O)
    for x in range(18, 30):
        put(x, 35, PINK if 19 <= x <= 28 else PINK_D)
        put(x, 36, PINK_D); put(x, 37, PINK_D)
    for x in (18, 29):
        put(x, 35, DARK_2)
    for x in range(20, 25):
        put(x, 35, rgb("ff96b0"))

    # roof: overlapping scalloped shingles following the gable
    for x in range(2, 46):
        top = apex(x)
        for y in range(top, top + 8):
            d = y - top
            phase = (x + (3 if (d // 3) % 2 else 0)) % 6
            c = ROOF
            if d % 3 == 2:
                c = ROOF_D if phase not in (0, 5) else ROOF_X
            elif d % 3 == 0 and phase in (1, 2):
                c = ROOF_L
            elif phase == 0:
                c = ROOF_D
            if x >= 34:
                c = {ROOF_L: ROOF, ROOF: ROOF_D, ROOF_D: ROOF_X}.get(c, c)
            if d == 6:
                c = CREAM if x < 30 else CREAM_D  # fascia board
            if d == 7:
                c = O
            put(x, y, c)
    for x in range(22, 26):  # ridge cap
        put(x, apex(x), CREAM); put(x, apex(x) + 1, CREAM_D)

    # bone sign under the ridge
    bone = ["..oo......oo..",
            ".ohhoooooohho.",
            ".ohhhhhhhhhho.",
            "..oshhhhhhso..",
            ".ohhossssohho.",
            "..oo.oooo.oo.."]
    for j, row in enumerate(bone):
        for i, ch in enumerate(row):
            if ch != ".":
                put(17 + i, 9 + j, {"o": O, "h": rgb("fffcf6"), "s": CREAM_D}[ch])

    # wooden step and grass at the base
    for x in range(6, 42):
        put(x, 38, WOOD_D if 7 <= x <= 40 else WOOD_X)
    for gx in (3, 41):
        for x, y in ((0, 38), (1, 36), (1, 37), (1, 38), (2, 38), (3, 35), (3, 36), (3, 37), (3, 38), (4, 38)):
            put(gx + x - (1 if gx == 41 else 0), y, GRASS if y < 38 else GRASS_D)

    # outer outline
    filled = set(px)
    for x, y in filled:
        for ox, oy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            n = (x + ox, y + oy)
            if n not in filled:
                put(*n, O)
    return px


def layer(base, draw, outline=O):
    """Draws a part on its own, outlines it and lays it over what is already there."""
    part = House()
    draw(part)
    if outline:
        part.outline(outline)
    base.px.update(part.px)


def ellipse(part, cx, cy, rx, ry, color):
    for y in range(H):
        for x in range(W):
            dx, dy = (x + .5 - cx) / rx, (y + .5 - cy) / ry
            if dx * dx + dy * dy <= 1:
                part.put(x, y, color(x, y, dx, dy) if callable(color) else color)


def duck_pond():
    home = House()

    def water(p):
        def tone(x, y, dx, dy):
            edge = dx * dx + dy * dy
            if dy < -0.55:
                return rgb("a8e0fc")
            if edge > 0.72 and dy > 0:
                return rgb("3a84c4")
            return rgb("6ebef0") if dy < 0.25 else rgb("52a6e0")
        ellipse(p, 24, 32, 23, 7.2, tone)
        for x, y, n in ((5, 33, 4), (15, 36, 5), (24, 34, 3), (33, 37, 5), (41, 33, 3), (11, 29, 3), (20, 28, 4)):
            for i in range(n):
                p.put(x + i, y, rgb("d6f2ff") if 0 < i < n - 1 else rgb("a8e0fc"))
    layer(home, water, WATER_O)

    def reeds(p):
        for x, top in ((3, 17), (7, 13), (11, 20)):
            for y in range(top + 6, 30):
                p.put(x, y, GRASS_D)
            for y in range(top, top + 6):
                p.put(x, y, rgb("8c5028")); p.put(x + 1, y, rgb("6a3a1c"))
            p.put(x, top + 1, rgb("b8743c"))
            p.put(x, top - 1, rgb("c8b060"))
        p.stamp(4, 22, ["a....", "aa...", ".aa..", "..aa.", "...aa", "....a", "....a", "....a"], {"a": GRASS})
        p.stamp(11, 24, ["...a", "..aa", ".aa.", ".a..", "aa..", "a..."], {"a": GRASS})
    layer(home, reeds)

    def hut(p):
        for x in range(27, 43):
            for y in range(12 + int(abs(x - 34.5) * 0.78), 30):
                row = (y - 18) % 4
                c = rgb("f6dcae") if row == 0 else rgb("bd9664") if row == 3 else rgb("e1be8c")
                if x >= 39:
                    c = rgb("bd9664") if row != 3 else rgb("92704a")
                p.put(x, y, c)
        for x, y0 in ((30, 18), (40, 22), (29, 26)):
            for y in range(y0, y0 + 4):
                p.put(x, y, rgb("92704a"))
    layer(home, hut)

    def door(p):
        for x in range(29, 40):
            for y in range(18, 30):
                dx = x + .5 - 34.5
                if abs(dx) < 4.6 and y + .5 >= 24.5 - max(4.6 ** 2 - dx * dx, 0) ** .5:
                    inner = abs(dx) < 3 and y + .5 >= 25 - max(9 - dx * dx, 0) ** .5
                    p.put(x, y, DARK if inner else CREAM if abs(dx) >= 3 and dx < 1 else CREAM_D if abs(dx) >= 3 else DARK_2)
        for x in range(32, 38):
            p.put(x, 28, rgb("ffd24a")); p.put(x, 29, rgb("d99a24"))
        p.put(33, 28, rgb("ffe88c")); p.put(34, 28, rgb("ffe88c"))
    layer(home, door)

    def roof(p):
        for x in range(23, 46):
            top = 6 + int(abs(x - 34.5) * 0.78)
            for y in range(top, top + 7):
                d = y - top
                phase = (x + (3 if (d // 3) % 2 else 0)) % 5
                c = rgb("5cae58")
                if d % 3 == 2:
                    c = rgb("3c8a44") if phase else rgb("286634")
                elif d % 3 == 0 and phase in (1, 2):
                    c = rgb("96d67e")
                elif phase == 0:
                    c = rgb("3c8a44")
                if x >= 40:
                    c = {rgb("96d67e"): rgb("5cae58"), rgb("5cae58"): rgb("3c8a44"), rgb("3c8a44"): rgb("286634")}.get(c, c)
                if d == 5:
                    c = CREAM if x < 38 else CREAM_D
                if d == 6:
                    c = O
                p.put(x, y, c)
        for x in (33, 34, 35):
            p.put(x, 6, CREAM); p.put(x, 7, CREAM_D)
        p.stamp(33, 10, [".h.", "hhs", "hhs", ".s."], {"h": WHITE, "s": CREAM_D})
    layer(home, roof)

    def deck(p):
        for x in range(25, 46):
            plank = x % 5 == 0
            p.put(x, 30, rgb("835028") if plank else rgb("e8a766"))
            p.put(x, 31, rgb("835028") if plank else rgb("aa6e36"))
        for x in (27, 35, 42):
            for y in range(32, 35):
                p.put(x, y, rgb("aa6e36")); p.put(x + 1, y, rgb("835028"))
    layer(home, deck)
    for x in (26, 27, 28, 29, 34, 35, 36, 37, 41, 42, 43, 44):
        home.put(x, 36, rgb("d6f2ff"))

    def stones(p):
        grey = lambda x, y, dx, dy: rgb("d4d8e0") if dy < -0.2 and dx < 0.3 else rgb("a0a8b8") if dy < 0.35 else rgb("747c90")
        ellipse(p, 3.5, 35, 3, 2.2, grey)
        ellipse(p, 8, 37.5, 2.6, 1.8, grey)
        ellipse(p, 45, 35.5, 2.4, 2, grey)
    layer(home, stones)

    def lilies(p):
        pad = C(l="a8e078", a="70bc4c", d="468c34")
        p.stamp(11, 32, ["...llllll...", ".llaaaaaaaa.", "laaaaadaaaaa", "aaaaadaaa...", ".daaaaaaaad.", "...dddddd..."], pad)
        p.stamp(22, 37, [".laaa.", "aaad..", ".dddd."], pad)
    layer(home, lilies, rgb("245c2c"))

    def flower(p):
        p.stamp(12, 29, ["..w.w..", ".wpwpw.", "wppyppw", ".qpppq.", "..qqq.."],
                C(w="ffe0ec", p="ff9ab8", q="dc5c88", y="ffe064"))
    layer(home, flower, rgb("8c2c54"))
    return home.px


def cat_box():
    home = House()
    card = C(l="e8c088", a="d2a266", d="b07e48", x="875a30", i="6a4424", j="4c2e18")

    def back(p):  # inside of the box and the back flap, cut into two cat ears
        for x in range(10, 38):
            for y in range(13, 23):
                p.put(x, y, card["i"] if y >= 18 else card["d"] if y == 17 else card["a"])
        p.stamp(11, 6, ["...a.......", "..aaa......", "..apaa.....", ".aappa.....", ".apppaa....", "aapppaaa...", "aaaaaaaaa.."],
                {"a": card["a"], "p": rgb("ff9ab4")})
        p.stamp(28, 6, [".......a...", "......aaa..", ".....aapa..", ".....appaa.", "....aapppa.", "...aaapppaa", "..aaaaaaaaa"],
                {"a": card["a"], "p": rgb("ff9ab4")})
        for x in range(12, 36):
            p.put(x, 13, card["l"])
        for x in range(10, 38):
            p.put(x, 18, card["j"])
    layer(home, back)

    def pillow(p):
        def tone(x, y, dx, dy):
            if (x + y * 2) % 7 == 0 and dy < 0.3:
                return rgb("e4d2f4")
            return rgb("d2baee") if dy < -0.4 else rgb("b496d6") if dy < 0.3 else rgb("8c70b4")
        ellipse(p, 24, 21, 13, 4.5, tone)
    layer(home, pillow)

    def front(p):
        for x in range(8, 40):
            for y in range(22, 39):
                c = card["a"]
                if x % 3 == 0:
                    c = rgb("c8985e")  # corrugation
                if y == 22:
                    c = card["l"]
                if y >= 37:
                    c = card["d"]
                if x >= 35:
                    c = card["x"] if y >= 37 else card["d"]
                if x == 35:
                    c = card["x"]
                p.put(x, y, c)
        # packing tape, torn at the end
        tape = C(t="f2dca8", s="dcbc80", h="fff2cc")
        for x in range(21, 27):
            for y in range(22, 31 if x % 2 else 30):
                p.put(x, y, tape["h"] if x == 22 else tape["s"] if x == 26 else tape["t"])
        # paw print, and arrows for "this side up"
        p.stamp(11, 26, [".x...x.", "xx.x.xx", "...x...", "..xxx..", ".xxxxx.", ".xx.xx."], {"x": card["x"]})
        p.stamp(29, 31, [".x..x.", "xxxxxx", ".x..x.", ".x..x.", "xxxxxx"], {"x": card["x"]})
        # cat face scribbled with a marker
        p.stamp(16, 32, ["o.....o", "oo...oo", "o.ooo.o", "o.....o", "o.o.o.o", ".o...o.", "..ooo.."], {"o": card["j"]})
    layer(home, front)

    def flaps(p):
        p.stamp(1, 16, ["ll.......", "alll.....", "aaalll...", ".aaaaall.", "..daaaaal", "....ddaaa", "......dda", "........d"], card)
        p.stamp(38, 16, [".......ll", ".....llld", "...llladd", ".llaaadd.", "laaaadd..", "aaadd....", "add......", "d........"], card)
    layer(home, flaps)

    def yarn(p):
        wool = C(a="f05a82", b="ffa5be", c="c83c64")
        p.stamp(1, 31, ["..aaaa..", ".abbaac.", "abaacaac", "aaacaacb", "aacaabaa", "acaabaac", ".caaaac.", "..cccc.."], wool)
        p.stamp(8, 37, [".....aa", "aa..a..", "..aa..."], wool)
    layer(home, yarn)
    return home.px


HOMES = {"dog_house": dog_house, "duck_house": duck_pond, "cat_house": cat_box}


def save(path, w, h, pixels):
    raw = b"".join(b"\0" + bytes(v for x in range(w) for v in pixels[y * w + x]) for y in range(h))
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
                           + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


if __name__ == "__main__":
    for name, draw in HOMES.items():
        art = draw()
        save(f"{sys.argv[1]}/props/{name}.png", W, H,
             [art.get((x, y), (0, 0, 0, 0)) for y in range(H) for x in range(W)])
