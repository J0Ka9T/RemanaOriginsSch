"""Om (U+0950) impact textures for the War Hammer: python -I tools/om_texture.py
fx/om.png      the user's Om (tools/om_reference.png), white on transparent (tinted gold in game)
fx/om_glow.png the same glyph blurred wide (halo and the dark ink backing)
fx/om_ring.png a thin ring with 16 small petals (the seal round the glyph)"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "neoforge", "src", "main", "resources",
                   "assets", "remanaoriginssch", "textures", "fx")
S = 256


REF = os.path.join(os.path.dirname(os.path.abspath(__file__)), "om_reference.png")  # the user's Om, black on white


def glyph():
    img = Image.open(REF).convert("L").point(lambda v: 0 if v > 215 else 255 - v)  # black ink -> alpha
    box = img.getbbox()
    assert box, "font has no Om glyph"
    crop = img.crop(box)
    k = 0.72 * S / max(crop.size)  # glyph fills 72% so the blur has room
    crop = crop.resize((max(1, int(crop.width * k)), max(1, int(crop.height * k))), Image.LANCZOS)
    out = Image.new("L", (S, S), 0)
    out.paste(crop, ((S - crop.width) // 2, (S - crop.height) // 2))
    return out


def save(alpha, name):
    rgba = Image.new("RGBA", (S, S), (255, 255, 255, 0))
    rgba.putalpha(alpha)
    rgba.save(os.path.join(OUT, name))


def ring():
    img = Image.new("L", (S * 4, S * 4), 0)
    d = ImageDraw.Draw(img)
    c, r = S * 2, S * 2 - 40
    d.ellipse((c - r, c - r, c + r, c + r), outline=255, width=14)
    d.ellipse((c - r + 46, c - r + 46, c + r - 46, c + r - 46), outline=255, width=6)
    for i in range(16):  # lotus petals between the two circles
        a = i / 16 * 2 * math.pi
        px, py = c + math.cos(a) * (r - 23), c + math.sin(a) * (r - 23)
        d.ellipse((px - 14, py - 14, px + 14, py + 14), fill=255)
    return img.resize((S, S), Image.LANCZOS)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    g = glyph()
    save(g, "om.png")
    save(g.filter(ImageFilter.GaussianBlur(9)).point(lambda v: min(255, int(v * 2.2))), "om_glow.png")
    save(ring(), "om_ring.png")
    print("ok", OUT)
