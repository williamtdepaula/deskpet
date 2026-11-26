"""The few Pillow operations the sprite generator needs, for machines without Pillow."""
import house_art


class Image:
    NEAREST = 0

    def __init__(self, size, color=(0, 0, 0, 0)):
        self.width, self.height = size
        self.pixels = [color] * (self.width * self.height)

    @staticmethod
    def new(_mode, size, color):
        return Image(size, color)

    def getpixel(self, xy):
        return self.pixels[xy[1] * self.width + xy[0]]

    def putpixel(self, xy, color):
        self.pixels[xy[1] * self.width + xy[0]] = tuple(color)

    def paste(self, other, at):
        for y in range(other.height):
            for x in range(other.width):
                self.putpixel((at[0] + x, at[1] + y), other.getpixel((x, y)))

    def crop(self, box):
        out = Image((box[2] - box[0], box[3] - box[1]))
        for y in range(out.height):
            for x in range(out.width):
                sx, sy = box[0] + x, box[1] + y
                if 0 <= sx < self.width and 0 <= sy < self.height:
                    out.putpixel((x, y), self.getpixel((sx, sy)))
        return out

    def resize(self, size, _method):
        out = Image(size)
        for y in range(out.height):
            for x in range(out.width):
                out.putpixel((x, y), self.getpixel((x * self.width // out.width, y * self.height // out.height)))
        return out

    def save(self, path):
        house_art.save(path, self.width, self.height, self.pixels)
