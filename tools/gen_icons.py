#!/usr/bin/env python3
"""Génère ic_launcher / ic_launcher_round depuis mario_source.* (fallback si absente)."""
import glob
import os
from PIL import Image, ImageDraw

DIR = "app/src/main/res/drawable-nodpi"
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

def find_source():
    for f in sorted(glob.glob(os.path.join(DIR, "*"))):
        n = os.path.basename(f).lower()
        if n.startswith("mario_source") and n.endswith((".png", ".jpg", ".jpeg")):
            return f
    return None

def base():
    src = find_source()
    if src:
        print("Source :", src)
        im = Image.open(src).convert("RGBA")
        w, h = im.size
        s = min(w, h)
        top = int((h - s) * 0.15)       # cadrage vers le haut : visage + casquette
        left = (w - s) // 2
        return im.crop((left, top, left + s, top + s))
    print("mario_source.* absente -> icône de secours")
    im = Image.new("RGBA", (512, 512), (229, 37, 33, 255))
    d = ImageDraw.Draw(im)
    d.ellipse((96, 96, 416, 416), fill=(255, 255, 255, 255))
    d.rectangle((236, 200, 276, 312), fill=(229, 37, 33, 255))
    return im

src = base()
for dens, px in SIZES.items():
    out = f"app/src/main/res/mipmap-{dens}"
    os.makedirs(out, exist_ok=True)
    im = src.resize((px, px), Image.LANCZOS)
    im.save(f"{out}/ic_launcher.png")
    mask = Image.new("L", (px * 4, px * 4), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, px * 4 - 1, px * 4 - 1), fill=255)
    mask = mask.resize((px, px), Image.LANCZOS)
    rnd = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    rnd.paste(im, (0, 0), mask)
    rnd.save(f"{out}/ic_launcher_round.png")
print("Icônes générées.")
