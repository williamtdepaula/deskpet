"""Procedural pixel-art generator for the desktop pet (duck, dog, cat).

Outputs (in OUT dir):
  sprites/<animal>.png + <animal>.json   32x32 cells, rows = animations
  effects/effects.png + effects.json     32x24 cells, rows = effects
  props/*.png + props.json               houses, food, bowls
  icons/<animal>_tray.png                16x16 menu bar icons
"""
import json
import math
import os
import sys

import extra_anims
import house_art
import toy_art

try:
    from PIL import Image
except ModuleNotFoundError:
    from pixel_image import Image

OUT = sys.argv[1]
CELL = 32
FX_W, FX_H = 32, 24

OUTLINE = (40, 26, 18, 255)
EYE = (24, 16, 12, 255)
WHITE = (255, 255, 255, 255)
PINK = (255, 140, 170, 255)
TEAR = (120, 190, 255, 255)
BLUSH = (255, 120, 150, 200)


class Canvas:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.px = {}

    def put(self, x, y, c):
        x, y = int(round(x)), int(round(y))
        if 0 <= x < self.w and 0 <= y < self.h:
            self.px[(x, y)] = c

    def get(self, x, y):
        return self.px.get((x, y))

    def ell(self, cx, cy, rx, ry, col, shade=None, shade_from=0.35):
        for y in range(int(cy - ry) - 1, int(cy + ry) + 2):
            for x in range(int(cx - rx) - 1, int(cx + rx) + 2):
                dx = (x + 0.5 - cx) / max(rx, 0.1)
                dy = (y + 0.5 - cy) / max(ry, 0.1)
                if dx * dx + dy * dy <= 1.0:
                    use = shade if (shade and (y + 0.5 - cy) > ry * shade_from) else col
                    self.put(x, y, use)

    def rect(self, x0, y0, x1, y1, col):
        for y in range(int(y0), int(y1) + 1):
            for x in range(int(x0), int(x1) + 1):
                self.put(x, y, col)

    def line(self, x0, y0, x1, y1, col, t=1):
        steps = int(max(abs(x1 - x0), abs(y1 - y0)) * 2) + 1
        for i in range(steps + 1):
            x = x0 + (x1 - x0) * i / steps
            y = y0 + (y1 - y0) * i / steps
            for ox in range(t):
                for oy in range(t):
                    self.put(x + ox, y + oy, col)

    def tri(self, ax, ay, bx, by, cx, cy, col):
        minx, maxx = int(min(ax, bx, cx)), int(max(ax, bx, cx)) + 1
        miny, maxy = int(min(ay, by, cy)), int(max(ay, by, cy)) + 1

        def sgn(px, py, x1, y1, x2, y2):
            return (px - x2) * (y1 - y2) - (x1 - x2) * (py - y2)

        for y in range(miny, maxy + 1):
            for x in range(minx, maxx + 1):
                px, py = x + 0.5, y + 0.5
                d1 = sgn(px, py, ax, ay, bx, by)
                d2 = sgn(px, py, bx, by, cx, cy)
                d3 = sgn(px, py, cx, cy, ax, ay)
                neg = d1 < 0 or d2 < 0 or d3 < 0
                pos = d1 > 0 or d2 > 0 or d3 > 0
                if not (neg and pos):
                    self.put(x, y, col)

    def outline(self, col=OUTLINE):
        filled = set(self.px)
        add = []
        for (x, y) in filled:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = (x + dx, y + dy)
                if n not in filled and 0 <= n[0] < self.w and 0 <= n[1] < self.h:
                    add.append(n)
        for n in add:
            self.px[n] = col

    def merge(self, other):
        self.px.update(other.px)

    def image(self):
        img = Image.new("RGBA", (self.w, self.h), (0, 0, 0, 0))
        for (x, y), c in self.px.items():
            img.putpixel((x, y), c)
        return img


# ---------------------------------------------------------------- palettes
PAL = {
    "duck": dict(body=(255, 214, 74, 255), shade=(240, 178, 48, 255), wing=(236, 168, 40, 255),
                 beak=(255, 148, 56, 255), beak_d=(214, 104, 30, 255), leg=(255, 148, 56, 255)),
    "dog": dict(body=(248, 243, 234, 255), shade=(222, 210, 192, 255), muzzle=(255, 252, 246, 255),
                ear=(214, 160, 96, 255), gold=(214, 160, 96, 255), gold_d=(184, 128, 70, 255),
                nose=(40, 26, 18, 255), paw=(222, 210, 192, 255), bow=(240, 90, 130, 255),
                bow_d=(200, 60, 100, 255)),
    "cat": dict(body=(150, 156, 170, 255), shade=(118, 124, 140, 255), stripe=(92, 98, 114, 255),
                muzzle=(236, 236, 240, 255), inner=(255, 160, 180, 255), nose=(240, 120, 150, 255),
                paw=(236, 236, 240, 255)),
}

# ---------------------------------------------------------------- pose model
BASE = dict(mode="stand", gx=0, gy=0, by=0, bw=0, bh=0, hx=0, hy=0, eye="open", mouth="none",
            ears="norm", tail=0, step=None, run=False, blush=False, tear=False, kick=0, low=0,
            # Explicit feet as (dx, lift) pairs, overriding the walk cycle.
            feet=None)


def pose(**kw):
    p = dict(BASE)
    p.update(kw)
    return p


def legs_quad(c, p, pal, bcx, bcy, ry, far):
    """Dog/cat legs (side view). far=True draws the far pair in shade."""
    col = pal["shade"] if far else pal["body"]
    paw = pal["shade"] if far else pal["paw"]
    ground = 29
    top = bcy + ry - 2
    step = p["step"]
    amp = 2 if p["run"] else 1
    if step is None:
        offs = [0, 0]
        lifts = [0, 0]
    else:
        ph = [0, 1, 0, -1][step % 4] * amp
        offs = [ph, -ph] if not far else [-ph, ph]
        lifts = [1 if (step % 2 == 1 and i == 0) else 0 for i in range(2)]
    xs = [bcx + 5, bcx - 6]
    if far:
        xs = [x + 1 for x in xs]
    if p["feet"] is not None:
        for i, x in enumerate(xs):
            dx, lift = p["feet"][i + (2 if far else 0)]
            bottom = (top + 4 if p["mode"] == "air" else ground) - lift
            c.line(x, top, x + dx, bottom, col, 2)
            c.rect(x + dx, bottom, x + dx + 1, bottom, paw)
        return
    for i, x in enumerate(xs):
        x += offs[i]
        bottom = ground - lifts[i] - p["low"]
        if p["mode"] == "air":
            bottom = top + 3
        c.rect(x, top, x + 1, bottom, col)
        c.rect(x, bottom, x + 1, bottom, paw)


def draw_tail(c, p, animal, pal, bcx, bcy, rx):
    t = p["tail"]
    bx = bcx - rx + 1
    if animal == "dog":
        wag = [0, 1, 0, -1][t % 4]
        down = p["ears"] == "back"
        if down:
            c.ell(bx - 2, bcy + 2, 2, 2.6, pal["gold"])
        else:
            c.line(bx, bcy - 2, bx - 1 + wag, bcy - 5, pal["gold"], 2)
            c.ell(bx + 1 + wag, bcy - 6, 3, 2.2, pal["gold"], pal["gold_d"], 0.4)
    elif animal == "cat":
        sw = [0, 1, 2, 1][t % 4]
        if p["ears"] == "back":
            c.line(bx, bcy + 1, bx - 5, bcy + 3, pal["body"], 2)
        else:
            c.line(bx, bcy, bx - 3, bcy - 3, pal["body"], 2)
            c.line(bx - 3, bcy - 3, bx - 3 + sw - 1, bcy - 9, pal["body"], 2)
    else:
        c.tri(bx, bcy - 3, bx + 3, bcy - 1, bx - 2, bcy - 6, pal["body"])


def draw_head_shape(c, p, animal, pal, hx, hy):
    if animal == "duck":
        c.ell(hx, hy, 4.6, 4.4, pal["body"], pal["shade"], 0.6)
        c.put(hx - 1, hy - 5, pal["body"])
        c.put(hx, hy - 6, pal["body"])
        if p["mouth"] in ("open", "yawn", "talk"):
            c.rect(hx + 4, hy - 1, hx + 7, hy, pal["beak"])
            c.rect(hx + 4, hy + 2, hx + 6, hy + 2, pal["beak_d"])
            c.rect(hx + 4, hy + 1, hx + 5, hy + 1, (120, 40, 30, 255))
        else:
            c.rect(hx + 4, hy, hx + 7, hy + 1, pal["beak"])
            c.rect(hx + 4, hy + 1, hx + 6, hy + 1, pal["beak_d"])
        return
    ears = p["ears"]
    if animal == "dog":
        c.ell(hx, hy - 6.5, 1.9, 1.9, pal["gold"])
        c.ell(hx, hy, 5.3, 4.8, pal["body"], pal["shade"], 0.7)
        c.ell(hx + 3, hy + 4, 2.4, 1.6, pal["body"])
        c.ell(hx + 3.5, hy + 2, 2.2, 1.8, pal["muzzle"])
        if ears == "up":
            c.ell(hx - 2, hy - 1, 2.2, 3.6, pal["ear"], pal["gold_d"], 0.5)
        elif ears == "back":
            c.ell(hx - 4, hy + 1, 3.4, 2.0, pal["ear"], pal["gold_d"], 0.5)
        else:
            c.ell(hx - 2, hy + 2, 2.4, 4.6, pal["ear"], pal["gold_d"], 0.5)
    else:  # cat
        c.ell(hx, hy, 5, 4.4, pal["body"], pal["shade"], 0.6)
        c.ell(hx + 3, hy + 2, 2.4, 1.8, pal["muzzle"])
        if ears == "back":
            c.tri(hx - 5, hy - 2, hx - 1, hy - 3, hx - 6, hy - 5, pal["body"])
            c.tri(hx - 2, hy - 3, hx + 2, hy - 4, hx - 3, hy - 6, pal["body"])
        else:
            lift = -1 if ears == "up" else 0
            c.tri(hx - 4, hy - 2, hx - 1, hy - 3, hx - 3, hy - 7 + lift, pal["body"])
            c.tri(hx, hy - 3, hx + 3, hy - 2, hx + 2, hy - 7 + lift, pal["body"])


def draw_face(c, p, animal, pal, hx, hy):
    ex, ey = (hx + 1, hy - 1) if animal == "duck" else (hx + 2, hy - 1)
    e = p["eye"]
    if e == "open":
        c.put(ex, ey, EYE); c.put(ex, ey + 1, EYE)
    elif e == "up":
        c.put(ex, ey - 1, EYE); c.put(ex, ey, EYE)
    elif e == "closed":
        c.put(ex - 1, ey + 1, EYE); c.put(ex, ey + 1, EYE)
    elif e == "happy":
        c.put(ex - 1, ey + 1, EYE); c.put(ex, ey, EYE); c.put(ex + 1, ey + 1, EYE)
    elif e == "angry":
        c.put(ex, ey, EYE); c.put(ex, ey + 1, EYE)
        c.put(ex - 1, ey - 2, EYE); c.put(ex, ey - 1, EYE); c.put(ex + 1, ey - 1, EYE)
    elif e == "sad":
        c.put(ex, ey, EYE); c.put(ex, ey + 1, EYE)
        c.put(ex - 1, ey - 1, EYE); c.put(ex, ey - 2, EYE)
    elif e == "wide":
        c.rect(ex, ey - 1, ex + 1, ey + 1, EYE); c.put(ex, ey - 1, WHITE)
    elif e == "half":
        c.put(ex, ey + 1, EYE); c.put(ex + 1, ey + 1, EYE)
        c.put(ex, ey, pal["shade"]); c.put(ex + 1, ey, pal["shade"])
    elif e == "grumpy":
        c.put(ex, ey + 1, EYE); c.put(ex + 1, ey + 1, EYE)
        c.put(ex - 1, ey - 1, EYE); c.put(ex, ey, EYE); c.put(ex + 1, ey, EYE)
    elif e == "dizzy":
        for d in (-1, 1):
            c.put(ex + d, ey - 1, EYE); c.put(ex + d, ey + 1, EYE)
        c.put(ex, ey, EYE)
    if p["tear"]:
        c.put(ex, ey + 2, TEAR); c.put(ex, ey + 3, TEAR)
    if p["blush"]:
        c.put(hx, hy + 2, BLUSH); c.put(hx + 1, hy + 2, BLUSH)
    if animal == "cat":
        if p["ears"] != "back":
            c.put(hx - 3, hy - 4, pal["inner"]); c.put(hx + 1, hy - 4, pal["inner"])
        c.put(hx - 2, hy - 3, pal["stripe"]); c.put(hx - 1, hy - 4, pal["stripe"])
    if animal in ("dog", "cat"):
        if animal == "dog":
            c.put(hx - 1, hy - 5, pal["bow"]); c.put(hx + 1, hy - 5, pal["bow"]); c.put(hx, hy - 5, pal["bow_d"])
            c.put(hx - 2, hy - 3, pal["gold"]); c.put(hx - 1, hy - 3, pal["gold"]); c.put(hx - 3, hy - 2, pal["gold"])
        nx, ny = (hx + 5, hy + 1) if animal == "dog" else (hx + 5, hy + 1)
        c.put(nx, ny, pal["nose"])
        m = p["mouth"]
        if m in ("open", "talk"):
            c.put(nx - 1, ny + 2, EYE); c.put(nx - 2, ny + 2, EYE); c.put(nx - 1, ny + 3, PINK)
        elif m == "yawn":
            c.rect(nx - 2, ny + 1, nx - 1, ny + 3, EYE); c.put(nx - 1, ny + 3, PINK)
        elif m == "smile":
            c.put(nx - 2, ny + 1, EYE); c.put(nx - 1, ny + 2, EYE)
        elif m == "frown":
            c.put(nx - 2, ny + 2, EYE); c.put(nx - 1, ny + 2, EYE)


def draw_animal(animal, p):
    pal = PAL[animal]
    sil = Canvas(CELL, CELL)
    gx, gy = p["gx"], p["gy"]
    mode = p["mode"]

    if mode in ("stand", "air"):
        bcx, bcy = 14 + gx, 21 + p["by"] + gy + p["low"]
        rx, ry = 8 + p["bw"], 5 + p["bh"]
        hx, hy = (21, 13) if animal == "duck" else (22, 14)
        hx += gx + p["hx"]
        hy += gy + p["hy"] + p["by"] + p["low"]
        if animal != "duck":
            legs_quad(sil, p, pal, bcx, bcy, ry, far=True)
        draw_tail(sil, p, animal, pal, bcx, bcy, rx)
        sil.ell(bcx, bcy, rx, ry, pal["body"], pal["shade"])
        if animal == "duck":
            ground = 29
            st = p["step"]
            for i, lx in enumerate((bcx - 2, bcx + 2)):
                lift = 1 if (st is not None and st % 2 == 1 and i == st // 2 % 2) else 0
                dx = 0 if st is None else [0, 1, 0, -1][st % 4] * (1 if i == 0 else -1) * (2 if p["run"] else 1)
                if p["feet"] is not None:
                    dx, high = p["feet"][i]
                    bottom = (bcy + ry + 2 if mode == "air" else ground) - high
                    sil.line(lx, bcy + ry - 1, lx + dx, bottom, pal["leg"])
                    sil.rect(lx + dx, bottom, lx + dx + 2, bottom, pal["leg"])
                elif mode == "air":
                    sil.line(lx + dx, bcy + ry - 1, lx + dx, bcy + ry + 1, pal["leg"])
                    sil.rect(lx + dx, bcy + ry + 2, lx + dx + 2, bcy + ry + 2, pal["leg"])
                else:
                    sil.line(lx + dx, bcy + ry - 1, lx + dx, ground - lift, pal["leg"])
                    sil.rect(lx + dx, ground - lift, lx + dx + 2, ground - lift, pal["leg"])
        else:
            legs_quad(sil, p, pal, bcx, bcy, ry, far=False)
            if animal == "dog":
                sil.ell(bcx, bcy + 2.5, rx + 0.5, 3.6, pal["body"], pal["shade"], 0.1)
        draw_head_shape(sil, p, animal, pal, hx, hy)

    elif mode == "sit":
        if animal == "duck":
            bcx, bcy, rx, ry = 14 + gx, 25 + gy, 8, 4.5
            hx, hy = 20 + gx + p["hx"], 17 + gy + p["hy"]
            draw_tail(sil, p, animal, pal, bcx, bcy, rx)
            sil.ell(bcx, bcy, rx, ry + p["bh"], pal["body"], pal["shade"])
        else:
            bcx, bcy, rx, ry = 13 + gx, 22 + gy, 6 + p["bw"], 6 + p["bh"]
            hx, hy = 18 + gx + p["hx"], 12 + gy + p["hy"]
            draw_tail(sil, p, animal, pal, bcx, bcy + 4, rx)
            sil.ell(bcx - 1, 26 + gy, 5, 3.5, pal["shade"])
            sil.ell(bcx, bcy, rx, ry, pal["body"], pal["shade"])
            sil.rect(bcx + 3, bcy + 2, bcx + 4, 29, pal["body"])
            sil.rect(bcx + 3, 29, bcx + 4, 29, pal["paw"])
        draw_head_shape(sil, p, animal, pal, hx, hy)

    elif mode == "lie":
        bcx, bcy, rx, ry = 14 + gx, 25 + gy + p["by"], 9, 4 + p["bh"]
        hx, hy = (21 + gx, 22 + gy) if animal == "duck" else (22 + gx, 23 + gy)
        hx += p["hx"]
        hy += p["hy"]
        if animal == "cat":
            sil.line(bcx - 8, bcy + 2, bcx + 4, 29, pal["body"], 2)
        elif animal == "dog":
            sil.line(bcx - 8, bcy + 1, bcx - 11, bcy + 3, pal["body"], 2)
        else:
            draw_tail(sil, p, animal, pal, bcx, bcy, rx)
        sil.ell(bcx, bcy, rx, ry, pal["body"], pal["shade"])
        if animal != "duck":
            sil.rect(bcx + 5, 28, bcx + 9, 29, pal["paw"])
        draw_head_shape(sil, p, animal, pal, hx, hy)

    elif mode == "dangle":
        bcx, bcy, rx, ry = 15 + gx, 18 + gy, 5, 7
        hx, hy = 16 + gx, 8 + gy
        k = p["kick"]
        legc = pal["leg"] if animal == "duck" else pal["body"]
        for i, lx in enumerate((bcx - 3, bcx + 2)):
            sw = [0, 1, 0, -1][(k + i * 2) % 4]
            sil.line(lx, bcy + 5, lx + sw, bcy + 10, legc, 1 if animal == "duck" else 2)
        if animal == "cat":
            sil.line(bcx - 2, bcy + 5, bcx - 6, bcy + 11, pal["body"], 2)
        elif animal == "dog":
            sil.line(bcx - 3, bcy + 4, bcx - 6, bcy + 8, pal["body"], 2)
        sil.ell(bcx, bcy, rx, ry, pal["body"], pal["shade"])
        draw_head_shape(sil, p, animal, pal, hx, hy)

    sil.outline()
    if animal == "duck" and mode in ("stand", "air", "sit"):
        wy = (bcy - 1) if mode != "sit" else bcy - 1
        sil.ell(bcx - 1, wy, 4, 2.2, pal["wing"])
    if animal == "dog" and mode in ("stand", "air"):
        sil.ell(bcx - 1, bcy - 2, 4, 1.8, pal["gold"])
    if animal == "cat" and mode in ("stand", "air"):
        for sx in (bcx - 3, bcx, bcx + 3):
            sil.put(sx, bcy - ry + 1, pal["stripe"]); sil.put(sx, bcy - ry + 2, pal["stripe"])
    draw_face(sil, p, animal, pal, hx, hy)
    return sil.image()


# ---------------------------------------------------------------- animations
def anims(animal):
    A = {}
    A["idle"] = (4, [pose(), pose(), pose(by=1, bh=-0), pose(by=1, eye="closed")])
    A["walk"] = (8, [pose(step=i, by=[0, -1, 0, -1][i], tail=i) for i in range(4)])
    A["run"] = (12, [pose(step=i, run=True, bw=1, by=[0, -1, -2, -1][i], ears="back" if animal == "cat" else "norm", tail=i) for i in range(4)])
    A["jump"] = (8, [pose(by=2, bh=-1, bw=1, low=0), pose(mode="air", gy=-6), pose(mode="air", gy=-8, eye="wide"), pose(by=1, bw=1, bh=-1)])
    A["sit"] = (3, [pose(mode="sit", tail=i, eye="closed" if i == 3 else "open") for i in range(4)])
    A["sleep"] = (2, [pose(mode="lie", eye="closed", bh=[0, 0, 1, 1][i] * 0.5) for i in range(4)])
    A["eat"] = (6, [pose(hx=3, hy=10 if animal != "duck" else 11, mouth=["open", "none", "open", "none"][i], tail=i) for i in range(4)])
    if animal == "duck":
        A["signature"] = (10, [pose(), pose(hx=2, hy=6), pose(hx=3, hy=12, mouth="open"), pose(hx=2, hy=6)])
    elif animal == "dog":
        A["signature"] = (8, [pose(hx=2 + [0, 1, 0, 1][i], hy=9, mouth="none", tail=i, step=None) for i in range(4)])
    else:
        A["signature"] = (6, [pose(low=2, eye="wide", ears="up", tail=i, hx=1, hy=1) for i in range(4)])
    A["tantrum"] = (10, [pose(by=1, bw=1, bh=-1, eye="angry", ears="back", mouth="open"),
                         pose(mode="air", gy=-4, eye="angry", ears="back", mouth="open"),
                         pose(mode="air", gy=-6, eye="angry", ears="back", mouth="none"),
                         pose(mode="air", gy=-2, eye="angry", ears="back", mouth="open")])
    A["sad"] = (3, [pose(hy=2, eye="sad", ears="back", tear=i >= 2, mouth="frown") for i in range(4)])
    A["happy"] = (8, [pose(mode="air" if i in (1, 2) else "stand", gy=[0, -2, -3, -1][i], eye="happy", mouth="open", tail=i) for i in range(4)])
    A["petted"] = (4, [pose(eye="happy", blush=True, bw=i % 2, bh=-(i % 2), tail=i, hy=i % 2) for i in range(4)])
    A["dragged"] = (8, [pose(mode="dangle", kick=i, eye="wide", mouth="open" if i % 2 else "none") for i in range(4)])
    A["listen"] = (3, [pose(hy=-1, hx=1, ears="up", eye="closed" if i == 3 else "wide") for i in range(4)])
    A["talk"] = (8, [pose(mode="sit", mouth="talk" if i % 2 == 0 else "none") for i in range(4)])
    A["think"] = (3, [pose(mode="sit", eye="up", hy=-1, tail=i) for i in range(4)])
    A["surprised"] = (6, [pose(mode="air", gy=-2, eye="wide", ears="up", mouth="open"), pose(eye="wide", ears="up", mouth="open")])
    A["confused"] = (3, [pose(eye="dizzy" if i % 2 else "up", hx=[0, -1, 0, -1][i]) for i in range(4)])
    A["bored"] = (2, [pose(mode="lie", eye="half", mouth="yawn" if i == 2 else "none", hy=0) for i in range(4)])
    A["grumpy"] = (3, [pose(mode="sit", eye="grumpy", ears="back", tail=i, mouth="frown") for i in range(4)])
    A["excited"] = (12, [pose(mode="air" if i % 2 else "stand", gy=-2 if i % 2 else 0, eye="wide", mouth="open", tail=i, ears="up") for i in range(4)])
    return A


ORDER = ["idle", "walk", "run", "jump", "sit", "sleep", "eat", "signature", "tantrum", "sad", "happy",
         "petted", "dragged", "listen", "talk", "think", "surprised", "confused", "bored", "grumpy", "excited"]
LOOP = {"jump": False, "surprised": False}
SIGNATURE_NAME = {"duck": "peck", "dog": "sniff", "cat": "stalk"}


def cell_image(art):
    img = Image.new("RGBA", (CELL, CELL), (0, 0, 0, 0))
    for xy, c in art.items():
        img.putpixel(xy, c)
    return img


def build_sheet(animal):
    A = anims(animal)
    rows = [(name, A[name][0], [draw_animal(animal, p) for p in A[name][1]]) for name in ORDER]
    rows += [(name, fps, [cell_image(art) for art in frames])
             for name, fps, frames in extra_anims.build(animal, sys.modules[__name__])]
    cols = max(len(frames) for _, _, frames in rows)
    sheet = Image.new("RGBA", (cols * CELL, len(rows) * CELL), (0, 0, 0, 0))
    meta = {"frameWidth": CELL, "frameHeight": CELL, "facing": "right", "groundY": 29,
            "signatureAction": SIGNATURE_NAME[animal], "animations": {}}
    for r, (name, fps, frames) in enumerate(rows):
        for i, image in enumerate(frames):
            sheet.paste(image, (i * CELL, r * CELL))
        meta["animations"][name] = {"row": r, "frames": len(frames), "fps": fps, "loop": LOOP.get(name, True)}
    return sheet, meta


# ---------------------------------------------------------------- effects
def heart(c, x, y, col=(255, 92, 138, 255)):
    for dx, dy in [(0, 0), (1, 0), (3, 0), (4, 0), (0, 1), (1, 1), (2, 1), (3, 1), (4, 1), (1, 2), (2, 2), (3, 2), (2, 3)]:
        c.put(x + dx, y + dy, col)


def star(c, x, y, size, col):
    c.put(x, y, col)
    for d in range(1, size + 1):
        for dx, dy in ((d, 0), (-d, 0), (0, d), (0, -d)):
            c.put(x + dx, y + dy, col)
    if size >= 2:
        c.put(x, y, WHITE)


GLYPHS = {
    "?": ["01110", "10001", "00010", "00100", "00100", "00000", "00100"],
    "!": ["1", "1", "1", "1", "1", "0", "1"],
    "Z": ["11111", "00010", "00100", "01000", "11111"],
    "z": ["111", "010", "111"],
    "anger": ["0110110", "1000001", "1000001", "0000000", "1000001", "1000001", "0110110"],
}


def glyph(c, ch, x, y, col, outline=True, scale=1):
    g = GLYPHS[ch]
    pts = [(x + i * scale + a, y + j * scale + b) for j, row in enumerate(g) for i, v in enumerate(row)
           if v == "1" for a in range(scale) for b in range(scale)]
    if outline:
        for (px, py) in pts:
            c.put(px + 1, py + 1, OUTLINE)
    for (px, py) in pts:
        c.put(px, py, col)


def cloud(c, col, shade, ol):
    tmp = Canvas(c.w, c.h)
    tmp.ell(11, 8, 5, 4, col)
    tmp.ell(17, 6, 6, 5, col)
    tmp.ell(23, 8, 5, 4, col)
    tmp.rect(7, 8, 27, 11, col)
    for x in range(7, 28):
        tmp.put(x, 11, shade)
    tmp.outline(ol)
    c.merge(tmp)


def fx_frames(kind):
    frames = []
    for f in range(4):
        c = Canvas(FX_W, FX_H)
        if kind == "rain":
            cloud(c, (190, 198, 210, 255), (150, 158, 172, 255), (90, 98, 114, 255))
            for i, x in enumerate((10, 15, 20, 25)):
                y = 14 + ((f * 3 + i * 4) % 9)
                c.put(x, y, TEAR); c.put(x, y + 1, TEAR)
        elif kind == "storm":
            cloud(c, (100, 106, 120, 255), (78, 84, 98, 255), (40, 44, 56, 255))
            for i, x in enumerate((10, 24)):
                y = 14 + ((f * 3 + i * 5) % 9)
                c.put(x, y, TEAR); c.put(x, y + 1, TEAR)
            if f in (1, 2):
                bolt = [(17, 13), (16, 14), (15, 15), (16, 15), (17, 15), (16, 16), (15, 17), (14, 18)]
                for (x, y) in bolt:
                    c.put(x, y, (255, 212, 59, 255))
        elif kind == "sun":
            col = (255, 200, 61, 255)
            c.ell(23, 8, 4, 4, col)
            rays = [(0, -7), (0, 7), (-7, 0), (7, 0)] if f % 2 == 0 else [(-5, -5), (5, -5), (-5, 5), (5, 5)]
            for dx, dy in rays:
                c.line(23 + dx * 0.7, 8 + dy * 0.7, 23 + dx, 8 + dy, col)
            star(c, 6, 14 - (f % 2), 1 + (f % 2), (255, 230, 120, 255))
        elif kind == "hearts":
            for i, (x0, d) in enumerate(((6, 0), (20, 2), (13, 1))):
                y = 18 - ((f + d) % 4) * 4
                if (f + d) % 4 != 3:
                    heart(c, x0, y)
        elif kind == "smoke":
            g = (154, 163, 178, 255)
            for i, x0 in enumerate((6, 24)):
                k = (f + i * 2) % 4
                c.ell(x0 + (k % 2), 20 - k * 4, 1.5 + k * 0.6, 1.5 + k * 0.6, g)
        elif kind == "zzz":
            col = (200, 210, 255, 255)
            glyph(c, "z", 18 + (f % 2), 16 - f, col)
            if f >= 1:
                glyph(c, "Z", 23, 8 - (f - 1), col)
        elif kind == "sparkles":
            col = (255, 230, 120, 255)
            pts = [(5, 15), (26, 6), (12, 4), (22, 18)]
            for i, (x, y) in enumerate(pts):
                s = [0, 1, 2, 1][(f + i) % 4]
                if s:
                    star(c, x, y, s, col)
        elif kind == "question":
            glyph(c, "?", 18, 4 + (f % 2), (255, 255, 255, 255), scale=2)
        elif kind == "exclaim":
            glyph(c, "!", 22, 4 + (f % 2), (255, 220, 80, 255), scale=2)
        elif kind == "anger":
            glyph(c, "anger", 20 - (f % 2), 5 - (f % 2), (230, 60, 60, 255))
            if f % 2:
                c.put(19, 4, (230, 60, 60, 255)); c.put(27, 12, (230, 60, 60, 255))
        elif kind == "think":
            col = (235, 235, 240, 255)
            n = f % 4
            for i, (x, y, rr) in enumerate(((19, 18, 1), (22, 14, 1.5), (25, 8, 2.5))):
                if i < n or n == 0 and i == 0:
                    tmp = Canvas(FX_W, FX_H); tmp.ell(x, y, rr, rr, col); tmp.outline(OUTLINE); c.merge(tmp)
        elif kind == "waves":
            col = (120, 220, 160, 255)
            for i in range(2):
                if (f + i) % 4 != 3:
                    r = 4 + i * 4
                    for a in range(-50, 51, 5):
                        ang = math.radians(a)
                        c.put(20 + math.cos(ang) * r, 16 + math.sin(ang) * r, col)
                        c.put(21 + math.cos(ang) * r, 16 + math.sin(ang) * r, col)
        elif kind == "bubble":
            tmp = Canvas(FX_W, FX_H)
            tmp.ell(20, 9, 8, 5, (250, 250, 250, 255))
            tmp.tri(14, 12, 18, 13, 13, 17, (250, 250, 250, 255))
            tmp.outline(OUTLINE)
            c.merge(tmp)
            for i in range(3):
                if i <= f % 4 and f % 4 != 3 or f % 4 == 3:
                    c.put(16 + i * 3, 9, EYE)
        elif kind == "sweat":
            col = TEAR
            y = 10 + f
            c.put(25, y, col); c.put(25, y + 1, col); c.ell(25, y + 3, 2, 2, col); c.put(24, y + 2, WHITE)
        frames.append(c.image())
    return frames


FX_ORDER = ["rain", "storm", "sun", "hearts", "smoke", "zzz", "sparkles", "question", "exclaim", "anger",
            "think", "waves", "bubble", "sweat"]
FX_FPS = {"rain": 8, "storm": 6, "sun": 3, "hearts": 4, "smoke": 4, "zzz": 2, "sparkles": 6, "question": 3,
          "exclaim": 6, "anger": 6, "think": 3, "waves": 4, "bubble": 2, "sweat": 6}


def build_fx():
    sheet = Image.new("RGBA", (4 * FX_W, len(FX_ORDER) * FX_H), (0, 0, 0, 0))
    meta = {"frameWidth": FX_W, "frameHeight": FX_H,
            "anchor": "Desenhe com o canto superior esquerdo em (petX, petY - 20) na escala do sprite (32x32).",
            "effects": {}}
    for r, k in enumerate(FX_ORDER):
        for i, im in enumerate(fx_frames(k)):
            sheet.paste(im, (i * FX_W, r * FX_H))
        meta["effects"][k] = {"row": r, "frames": 4, "fps": FX_FPS[k], "loop": True}
    return sheet, meta


# ---------------------------------------------------------------- props
def prop_home(art):
    img = Image.new("RGBA", (house_art.W, house_art.H), (0, 0, 0, 0))
    for xy, c in art.items():
        img.putpixel(xy, c)
    return img


def prop_home_sized(art):
    img = Image.new("RGBA", (toy_art.SIZE, toy_art.SIZE), (0, 0, 0, 0))
    for xy, c in art.items():
        img.putpixel(xy, c)
    return img


def prop_food(kind):
    c = Canvas(16, 16)
    if kind == "bread":
        c.ell(8, 9, 6, 5, (230, 170, 90, 255))
        c.ell(8, 9, 4.5, 3.5, (250, 230, 180, 255))
        c.outline()
    elif kind == "bone":
        col = (245, 240, 225, 255)
        c.rect(5, 7, 11, 9, col)
        for x in (4, 12):
            c.ell(x, 6.5, 1.8, 1.8, col); c.ell(x, 9.5, 1.8, 1.8, col)
        c.outline()
    elif kind == "fish":
        col, d = (130, 190, 230, 255), (90, 150, 200, 255)
        c.ell(7, 8, 5, 3, col, d, 0.3)
        c.tri(11, 8, 15, 5, 15, 11, col)
        c.outline()
        c.put(4, 7, EYE)
    elif kind in ("bowl_dog", "bowl_cat"):
        food = (170, 100, 50, 255) if kind == "bowl_dog" else (230, 150, 120, 255)
        bowl = (214, 70, 60, 255) if kind == "bowl_dog" else (120, 150, 230, 255)
        c.ell(8, 9, 6, 2, food)
        c.rect(2, 10, 13, 13, bowl)
        c.rect(3, 14, 12, 14, bowl)
        c.outline()
    return c.image()


def tray_icon(animal):
    full = draw_animal(animal, pose())
    hx, hy = (21, 13) if animal == "duck" else (22, 14)
    box = (hx - 8, hy - 9, hx + 8, hy + 7)
    return full.crop(box)


def save_scaled(img, path, scale):
    img.resize((img.width * scale, img.height * scale), Image.NEAREST).save(path)


def main():
    for d in ("sprites", "effects", "props", "icons"):
        os.makedirs(os.path.join(OUT, d), exist_ok=True)
    for a in ("duck", "dog", "cat"):
        sheet, meta = build_sheet(a)
        sheet.save(os.path.join(OUT, "sprites", f"{a}.png"))
        with open(os.path.join(OUT, "sprites", f"{a}.json"), "w") as f:
            json.dump(meta, f, indent=2)
        icon = tray_icon(a)
        icon.save(os.path.join(OUT, "icons", f"{a}_tray.png"))
        save_scaled(icon, os.path.join(OUT, "icons", f"{a}_tray@2x.png"), 2)
    fx, fmeta = build_fx()
    fx.save(os.path.join(OUT, "effects", "effects.png"))
    with open(os.path.join(OUT, "effects", "effects.json"), "w") as f:
        json.dump(fmeta, f, indent=2)
    props = {name: prop_home(house_art.HOMES[name]()) for name in ("duck_house", "dog_house", "cat_house")}
    props |= {"duck_food": prop_food("bread"), "dog_food": prop_food("bone"), "cat_food": prop_food("fish"),
             "dog_bowl": prop_food("bowl_dog"), "cat_bowl": prop_food("bowl_cat")}
    props |= {name: prop_home_sized(toy_art.TOYS[name]()) for name in toy_art.TOYS}
    pmeta = {}
    for k, im in props.items():
        im.save(os.path.join(OUT, "props", f"{k}.png"))
        pmeta[k] = {"file": f"{k}.png", "width": im.width, "height": im.height, "anchor": "bottom-center"}
    with open(os.path.join(OUT, "props", "props.json"), "w") as f:
        json.dump(pmeta, f, indent=2)
    print("ok")


if __name__ == "__main__":
    main()
