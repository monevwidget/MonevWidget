"""Python preview of the layered cat: put the styled layers together, rotate parts about their pivots, write stills and a GIF.

Run: python layers_preview.py <work_dir> <out_dir>      (work_dir from layers_build.py)
This is the reference for the Compose renderer: same order, same pivots, premultiplied-alpha rotation.
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image

work, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
spec = json.load(open(os.path.join(work, "layers.json"), encoding="utf-8"))
NAME = spec["name"]
SS = 1024  # work at this size and shrink, so rotation does not blur the 512 px art twice


def sprite(layer):
    im = Image.open(os.path.join(work, "sprites", f"{NAME}_layers_{layer}_512.png")).convert("RGBA")
    return im.resize((SS, SS), Image.BICUBIC)


parts = {n: sprite(n) for n in spec["order"]}
faces = {f: sprite(f"face_{f}") for f in spec["faces"]}


def rotate(img, deg, pivot):
    if deg == 0:
        return img
    cx, cy = pivot[0] * SS, pivot[1] * SS
    return img.convert("RGBa").rotate(deg, resample=Image.BICUBIC, center=(cx, cy)).convert("RGBA")


def frame(tail=0.0, head=0.0, face="alert", size=512, bg=(251, 244, 232, 255)):
    canvas = Image.new("RGBA", (SS, SS), (0, 0, 0, 0))
    for n in spec["order"]:
        if n == "tail":
            canvas.alpha_composite(rotate(parts[n], tail, spec["pivots"]["tail"]))
        elif n == "head":
            canvas.alpha_composite(rotate(parts[n], head, spec["pivots"]["head"]))
            canvas.alpha_composite(rotate(faces[face], head, spec["pivots"]["head"]))
        else:
            canvas.alpha_composite(parts[n])
    canvas = canvas.resize((size, size), Image.LANCZOS)
    flat = Image.new("RGBA", (size, size), bg)
    flat.alpha_composite(canvas)
    return flat.convert("RGB")


# --- extremes on a light and a dark surface at the hero size, plus zoomed joints
cases = [("rest", 0, 0), ("head +15", 0, 15), ("head -15", 0, -15), ("tail +25", 25, 0), ("tail -25", -25, 0), ("both", 20, -12)]
rows = []
for bg in ((251, 244, 232, 255), (74, 18, 25, 255)):
    rows.append(np.hstack([np.array(frame(t, h, size=300, bg=bg)) for _, t, h in cases]))
Image.fromarray(np.vstack(rows)).save(os.path.join(out, "preview_extremes_hero_size.png"))

zoom = []
for label, t, h in cases[1:5]:
    f = frame(t, h, size=1024)
    box = (180, 380, 640, 700) if "head" in label else (460, 700, 920, 1020)  # neck / tail root
    zoom.append(np.array(f.crop(box).resize((420, 292), Image.LANCZOS)))
Image.fromarray(np.vstack([np.hstack(zoom[:2]), np.hstack(zoom[2:])])).save(os.path.join(out, "preview_joints_zoom.png"))

# --- idle loop: tail swing, head sway, a blink
N = 24
gif = []
for i in range(N):
    t = i / N
    face = "sleep" if i in (18, 19) else "alert"
    gif.append(frame(20 * math.sin(2 * math.pi * t), 5 * math.sin(2 * math.pi * t - 0.6), face=face, size=256))
gif[0].save(os.path.join(out, "idle_layers.gif"), save_all=True, append_images=gif[1:], duration=83, loop=0, optimize=True, disposal=2)
print("wrote", out)
