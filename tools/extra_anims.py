"""Extra walks, runs, jumps, emotions and tricks, drawn on top of gen_sprites' pose model.

[build] returns them in sheet order; gen_sprites appends them below the original rows.
"""
CELL = 32
g = None  # the gen_sprites module, handed to [build]
HEART = (255, 92, 138, 255)
STAR = (255, 220, 80, 255)
DUST = (225, 225, 230, 220)


def frame(animal, p):
    """One drawn pose as {(x, y): rgba}."""
    img = g.draw_animal(animal, p)
    return {(x, y): img.getpixel((x, y)) for y in range(CELL) for x in range(CELL) if img.getpixel((x, y))[3]}


def add(art, pixels, color):
    for x, y in pixels:
        if 0 <= x < CELL and 0 <= y < CELL:
            art[(x, y)] = color
    return art


def moved(art, dx=0, dy=0):
    return {(x + dx, y + dy): c for (x, y), c in art.items() if 0 <= x + dx < CELL and 0 <= y + dy < CELL}


def rotated(art, quarters, dy=0):
    """Turns the drawing clockwise around its own centre, which stays lossless in quarter turns."""
    xs, ys = [x for x, _ in art], [y for _, y in art]
    cx, cy = (min(xs) + max(xs)) // 2, (min(ys) + max(ys)) // 2
    out = dict(art)
    for _ in range(quarters % 4):
        out = {(cx - (y - cy), cy + (x - cx)): c for (x, y), c in out.items()}
    return moved(out, 0, dy)


def heart(x, y):
    return [(x, y), (x + 2, y), (x, y + 1), (x + 1, y + 1), (x + 2, y + 1), (x + 1, y + 2)]


def spark(x, y):
    return [(x, y), (x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)]


def head_of(animal):
    return (21, 13) if animal == "duck" else (22, 14)


def bow(animal, tail):
    """Chest to the floor, rump in the air: the invitation to play."""
    pal = g.PAL[animal]
    c = g.Canvas(CELL, CELL)
    leg = pal["leg"] if animal == "duck" else pal["body"]
    for x in (7, 11):
        c.line(x, 20, x, 29, leg, 1 if animal == "duck" else 2)
    g.draw_tail(c, g.pose(tail=tail), animal, pal, 10, 18, 6)
    c.ell(11, 20, 6, 5, pal["body"], pal["shade"])
    c.ell(17, 24, 6, 4, pal["body"], pal["shade"])
    c.rect(19, 28, 27, 29, leg if animal == "duck" else pal["paw"])
    hx, hy = 22, 21
    p = g.pose(eye="happy" if tail % 2 else "wide", mouth="open", ears="up")
    g.draw_head_shape(c, p, animal, pal, hx, hy)
    c.outline()
    g.draw_face(c, p, animal, pal, hx, hy)
    return dict(c.px)


def build(animal, generator):
    """(name, fps, frames) for [animal]; each frame is {(x, y): rgba}."""
    global g
    g = generator
    P, duck = g.pose, animal == "duck"

    def f(**kw):
        return frame(animal, P(**kw))

    def feet(*pairs):
        # A duck has two feet; the others four (front near, back near, front far, back far).
        return [pairs[0], pairs[1]] if duck else list(pairs)

    hx, hy = head_of(animal)
    A = []

    def anim(name, fps, frames):
        A.append((name, fps, frames))

    # ---- walking
    step = [(2, 0), (1, 0), (0, 0), (-1, 0), (-2, 0), (-1, 1), (0, 2), (1, 1)]
    at = lambda i, o: step[(i + o) % 8]
    anim("walk_trot", 12,
         [f(feet=feet(at(i, 0), at(i, 4), at(i, 4), at(i, 0)), by=[0, -1, -2, -1][i % 4], tail=i,
            hy=[0, 0, 1, 0][i % 4], eye="happy" if i % 4 == 2 else "open", mouth="smile") for i in range(8)])
    anim("walk_sneak", 7,
         [f(feet=feet(at(i, 0), at(i, 4), at(i, 2), at(i, 6)), low=2, hx=2, hy=1, eye="wide" if i % 4 else "half",
            ears="back", tail=i // 2) for i in range(8)])
    anim("walk_proud", 8,
         [f(feet=feet((at(i, 0)[0], at(i, 0)[1] * 2), at(i, 4), at(i, 4), (at(i, 0)[0], at(i, 0)[1] * 2)),
            hy=-2 + (i % 4 == 2), hx=-1, eye="happy", ears="up", tail=i, by=-(i % 2)) for i in range(8)])

    # ---- running
    gallop = [  # body offset, stretch, feet
        (0, 1, feet((4, 1), (-4, 1), (3, 2), (-3, 2))),
        (-2, 2, feet((5, 3), (-5, 3), (4, 4), (-4, 4))),
        (-3, 1, feet((3, 4), (-3, 4), (2, 4), (-2, 4))),
        (-1, 0, feet((1, 2), (-1, 2), (0, 3), (0, 3))),
        (0, -1, feet((-2, 0), (3, 0), (-1, 1), (2, 1))),
        (0, 0, feet((1, 0), (0, 0), (2, 0), (-1, 0))),
    ]
    anim("run_gallop", 14,
         [f(by=by, bw=bw, feet=ft, ears="back" if animal == "cat" else "norm", tail=i, mouth="open")
          for i, (by, bw, ft) in enumerate(gallop)])
    zoom = []
    for i, (by, bw, ft) in enumerate(gallop):
        art = f(by=by, bw=bw, gx=1, hy=2, hx=1, feet=ft, ears="back", eye="happy", mouth="open", tail=i)
        for n, y in enumerate((14, 19, 24)):
            x = (i * 2 + n * 3) % 5
            add(art, [(x + k, y) for k in range(3)], DUST)
        zoom.append(art)
    anim("run_zoom", 16, zoom)
    hop = [(1, feet((0, 0), (0, 0), (1, 0), (-1, 0)), "stand", 0), (-1, feet((3, 2), (-2, 0), (2, 2), (-1, 0)), "stand", 0),
           (0, feet((2, 0), (-2, 0), (1, 0), (-1, 0)), "air", -5), (0, feet((1, 1), (-1, 1), (0, 1), (0, 1)), "air", -3)]
    anim("run_hop", 12,
         [f(by=0 if mode == "air" else by, mode=mode, gy=gy, feet=ft, tail=i, eye="happy", mouth="open", ears="up")
          for i, (by, ft, mode, gy) in enumerate(hop)])

    # ---- jumping
    crouch = f(low=0, by=2, bw=2, bh=-1, eye="wide", ears="back")
    land = f(by=2, bw=2, bh=-1, eye="happy", mouth="open")
    up = lambda gy, **kw: f(mode="air", gy=gy, **kw)
    anim("jump_high", 9,
         [f(), crouch, up(-4, bh=1, bw=-1, eye="wide"), up(-7, eye="happy", mouth="open", ears="up"),
          up(-8, eye="happy", mouth="open", ears="up", tail=1), up(-5, eye="wide"), land, f()])
    base = up(-6, eye="happy", mouth="open")
    anim("jump_flip", 11,
         [crouch, up(-3, eye="wide"), base, rotated(base, 3, 1), rotated(base, 2, 1), rotated(base, 1, 1), base, land])
    anim("jump_joy", 10,
         [crouch, add(up(-4, eye="happy", mouth="open", tail=0, ears="up"), spark(5, 6), STAR),
          add(up(-6, eye="happy", mouth="open", tail=1, ears="up"), spark(4, 12) + spark(28, 3), STAR), land,
          add(up(-3, eye="happy", mouth="open", tail=2), spark(5, 5), STAR),
          add(up(-5, eye="happy", mouth="open", tail=3), spark(28, 5) + spark(3, 10), STAR), land])

    # ---- emotions
    love = []
    for i in range(8):
        art = f(mode="sit", eye="happy", blush=True, mouth="smile", hx=[0, 1, 1, 0, 0, -1, -1, 0][i], tail=i)
        add(art, heart(3, 12 - i), HEART)
        add(art, heart(26, 8 - (i + 4) % 8), HEART)
        love.append(art)
    anim("love", 7, love)
    cry = []
    for i in range(4):
        art = f(mode="sit", eye="closed", mouth="open" if i % 2 else "frown", ears="back", hy=2 - i % 2)
        ey = hy + 2 - i % 2 - (0 if duck else 1)
        for side, x in enumerate((hx - 3, hx + 1)):
            drop = (i + side * 2) % 4
            add(art, [(x, ey + drop + 1), (x, ey + drop + 2)], g.TEAR)
        add(art, [(hx - 6 + k, 29) for k in range(2 + i)], g.TEAR)
        cry.append(art)
    anim("cry", 6, cry)
    anim("laugh", 11,
         [add(f(mode="sit", eye="happy", mouth="open" if i % 2 == 0 else "talk", hy=-(i % 2) * 2, by=0, bh=i % 2,
                blush=True, tail=i), [(3 + i % 2, 8), (4 + i % 2, 7), (29 - i % 2, 6), (30 - i % 2, 5)], g.WHITE)
          for i in range(4)])
    anim("scared", 14,
         [add(moved(f(low=2, eye="wide", ears="back", mouth="open", hy=2, hx=-1, bw=-1), [-1, 1, 0, 1][i]),
              [(28, 8 + i), (28, 9 + i), (29, 9 + i)], g.TEAR) for i in range(4)])
    anim("shy", 4,
         [f(mode="sit", eye="closed" if i in (1, 2) else "half", blush=True, hy=3, hx=-1 - (i == 2), ears="back", tail=i // 2)
          for i in range(4)])
    anim("proud", 5,
         [add(f(mode="sit", eye="happy", mouth="smile", hy=-1, ears="up", bw=i % 2, tail=i),
              spark(*[(4, 8), (28, 6), (5, 17), (29, 15)][i]), STAR) for i in range(4)])
    dizzy = []
    for i in range(4):
        art = f(mode="sit", eye="dizzy", mouth="open", hx=[-1, 0, 1, 0][i], hy=[0, 1, 0, 1][i])
        orbit = [(hx - 6, 4), (hx, 2), (hx + 6, 4), (hx, 6)]
        for n in (0, 2):
            add(art, spark(*orbit[(i + n) % 4]), STAR)
        dizzy.append(art)
    anim("dizzy", 8, dizzy)
    anim("yawn", 4,
         [f(mode="sit", eye="half", tail=0), f(mode="sit", eye="closed", mouth="yawn", hy=-1),
          f(mode="sit", eye="closed", mouth="yawn", hy=-2, bh=1), f(mode="sit", eye="closed", mouth="yawn", hy=-1),
          f(mode="sit", eye="half", hy=1), f(mode="sit", eye="closed", hy=2)])

    # ---- playing
    anim("playbow", 6, [bow(animal, i) for i in range(4)])
    lying = f(mode="lie", eye="happy", mouth="open")
    anim("roll", 7,
         [lying, rotated(lying, 1, -3), rotated(lying, 2), rotated(lying, 3, -3), lying, f(mode="sit", eye="happy", mouth="open")])
    sniff = [f(hx=2 + i % 2, hy=9 + i % 2, eye="closed" if i == 3 else "open", tail=i * 2,
               feet=feet((0, 0), (0, 0), (0, 0), (0, 0))) for i in range(4)]
    for i, art in enumerate(sniff):
        add(art, [(29, 27 - i % 2), (30, 25 + i % 2)], DUST)
    anim("dig", 10,
         [add(f(hx=2, hy=7, low=1, eye="happy", tail=i, feet=feet((3 if i % 2 else -1, i % 2 * 2), (0, 0), (-1 if i % 2 else 3, (i + 1) % 2 * 2), (0, 0))),
              [(x + dx, y + dy) for x, y in ((5 - i, 24 - i), (2 + i % 2, 28 - i), (6 - i % 3, 20 + i)) for dx in (0, 1) for dy in (0, 1)], (150, 100, 55, 255)) for i in range(4)])
    return A
