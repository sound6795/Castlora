"""Draws the Castlora icon: a bold gold castle tower on deep navy (contrast about 11:1)."""
from PIL import Image, ImageDraw
import os, sys
RES = sys.argv[1]
NAVY, GOLD, WHITE = (11, 31, 77, 255), (255, 212, 0, 255), (255, 255, 255, 255)

def tower(d, cx, cy, h, fill, outline=None, ow=0):
    """A rook-like castle tower, h tall, centred on (cx, cy)."""
    u = h / 100.0
    top = cy - 50 * u
    pts = [  # outline clockwise, from bottom left
        (-36, 50), (36, 50), (36, 38), (28, 38), (24, 30), (22, -16), (30, -24), (30, -50),
        (18, -50), (18, -38), (6, -38), (6, -50), (-6, -50), (-6, -38), (-18, -38), (-18, -50),
        (-30, -50), (-30, -24), (-22, -16), (-24, 30), (-28, 38), (-36, 38)]
    poly = [(cx + x * u, cy + y * u) for x, y in pts]
    if outline:
        d.line(poly + [poly[0]], fill=outline, width=int(ow * u), joint="curve")
    d.polygon(poly, fill=fill)
    # door: an arch in the background colour shows the shape is a building
    return u

def render(size, scale_h, bg, fg, door, outline=None, ow=0, circle=False):
    big = size * 4
    im = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if bg:
        if circle: d.ellipse([0, 0, big - 1, big - 1], fill=bg)
        else: d.rectangle([0, 0, big, big], fill=bg)
    u = tower(d, big / 2, big / 2 + big * 0.01, big * scale_h, fg, outline, ow)
    if door:
        cx, cy = big / 2, big / 2 + big * 0.01
        d.rounded_rectangle([cx - 9 * u, cy + 14 * u, cx + 9 * u, cy + 38 * u], radius=9 * u, fill=door)
    return im.resize((size, size), Image.LANCZOS)

dens = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for name, f in dens.items():
    os.makedirs(f"{RES}/mipmap-{name}", exist_ok=True)
    # Older launchers: round icon with its own background.
    render(int(48 * f), 0.62, NAVY, GOLD, NAVY, circle=True).save(f"{RES}/mipmap-{name}/ic_launcher.png")
    # Adaptive icon layers, 108 dp; the tower stays inside the 66 dp safe zone.
    render(int(108 * f), 0.52, None, GOLD, NAVY).save(f"{RES}/mipmap-{name}/ic_launcher_foreground.png")
    render(int(108 * f), 0.52, None, WHITE, (0, 0, 0, 0)).save(f"{RES}/mipmap-{name}/ic_launcher_monochrome.png")
os.makedirs(f"{RES}/mipmap-anydpi-v26", exist_ok=True)
open(f"{RES}/mipmap-anydpi-v26/ic_launcher.xml", "w").write('''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/icon_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome" />
</adaptive-icon>
''')
# Preview for people: large icon, small icon, round and squircle masks.
prev = Image.new("RGBA", (900, 300), (240, 240, 240, 255))
full = render(256, 0.52, NAVY, GOLD, NAVY)
mask = Image.new("L", (256, 256), 0); ImageDraw.Draw(mask).ellipse([0, 0, 255, 255], fill=255)
prev.paste(full, (20, 22), mask)
sq = Image.new("L", (256, 256), 0); ImageDraw.Draw(sq).rounded_rectangle([0, 0, 255, 255], radius=70, fill=255)
prev.paste(full, (310, 22), sq)
small = render(48, 0.62, NAVY, GOLD, NAVY, circle=True)
prev.paste(small, (640, 126), small)
mono = render(96, 0.52, (60, 60, 60, 255), WHITE, (60, 60, 60, 255), circle=True)
prev.paste(mono, (740, 102), mono)
prev.save(sys.argv[2])
