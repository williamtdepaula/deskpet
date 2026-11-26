"""The toys thrown for the pet: 16x16, resting on the bottom edge. Runs without Pillow:
`python3 tools/toy_art.py assets`.
"""
import sys

import house_art

SIZE = 16
OUTLINE = (40, 26, 18, 255)
WHITE = (255, 255, 255, 255)


def ball(paint):
    """A round toy of radius 4; [paint] picks the color of each pixel from its offset to the centre."""
    cx, cy, r = 8.0, 11.0, 4.0
    inside = {(x, y) for y in range(SIZE) for x in range(SIZE)
              if (x + 0.5 - cx) ** 2 + (y + 0.5 - cy) ** 2 <= r * r}
    art = {(x, y): paint(x + 0.5 - cx, y + 0.5 - cy) for x, y in inside}
    for x, y in inside:
        for n in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if n not in inside:
                art[n] = OUTLINE
    return art


def tennis():
    def paint(dx, dy):
        if dx < -1 and dy < -1.5:
            return (240, 255, 150, 255)
        if abs((dx + 6) ** 2 + dy ** 2 - 36) < 6:
            return WHITE
        return (150, 185, 40, 255) if dx + dy > 3 else (196, 232, 60, 255)
    return ball(paint)


def yarn():
    def paint(dx, dy):
        if (int(dx - dy + 20) % 3) == 0:
            return (200, 60, 100, 255)
        return (255, 165, 190, 255) if dx < -1 and dy < -1 else (240, 90, 130, 255)
    art = ball(paint)
    for xy in ((12, 14), (13, 15), (14, 15)):
        art[xy] = (200, 60, 100, 255)
    return art


def beach():
    def paint(dx, dy):
        if dx * dx + (dy + 4) ** 2 < 3:
            return WHITE
        slice_ = int((dx + 5) / 2.5)
        return [(230, 70, 60, 255), WHITE, (70, 140, 230, 255), (255, 200, 61, 255)][min(slice_, 3)]
    return ball(paint)


TOYS = {"dog_toy": tennis, "cat_toy": yarn, "duck_toy": beach}

if __name__ == "__main__":
    for name, draw in TOYS.items():
        art = draw()
        house_art.save(f"{sys.argv[1]}/props/{name}.png", SIZE, SIZE,
                       [art.get((x, y), (0, 0, 0, 0)) for y in range(SIZE) for x in range(SIZE)])
