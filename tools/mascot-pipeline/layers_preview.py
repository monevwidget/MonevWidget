"""Python preview of the layered cat: put the styled layers together, rotate parts about their pivots, write stills and a GIF.

Run: python layers_preview.py <work_dir> <out_dir>      (work_dir from layers_build.py)
This is the reference for the Compose renderer: same order, same pivots, premultiplied-alpha rotation.
Every layer with a pivot in layers.json turns (tail, head, arm); the head layer carries the face. Swing sizes come from
layers.json "ranges" (default tail 25, head 15, arm 20 degrees, the extremes the layers were checked for).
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
PIVOTS = spec["pivots"]
RANGES = {"tail": 25, "head": 15, "arm": 20, **spec.get("ranges", {})}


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


def frame(angles=None, face="alert", size=512, bg=(251, 244, 232, 255)):
    angles = angles or {}
    canvas = Image.new("RGBA", (SS, SS), (0, 0, 0, 0))
    for n in spec["order"]:
        part = rotate(parts[n], angles.get(n, 0.0), PIVOTS[n]) if n in PIVOTS else parts[n]
        canvas.alpha_composite(part)
        if n == "head":
            canvas.alpha_composite(rotate(faces[face], angles.get("head", 0.0), PIVOTS["head"]))
        elif n == "body" and "head" not in spec["order"]:  # a head-less cat wears its face on the body
            canvas.alpha_composite(faces[face])
    canvas = canvas.resize((size, size), Image.LANCZOS)
    flat = Image.new("RGBA", (size, size), bg)
    flat.alpha_composite(canvas)
    return flat.convert("RGB")


# --- extremes on a light and a dark surface at the hero size, plus zoomed joints
cases = [("rest", {})]
for joint in PIVOTS:
    r = RANGES[joint]
    cases += [(f"{joint} +{r}", {joint: r}), (f"{joint} -{r}", {joint: -r})]
cases.append(("all", {j: RANGES[j] * (0.8 if i % 2 == 0 else -0.8) for i, j in enumerate(PIVOTS)}))
rows = []
for bg in ((251, 244, 232, 255), (74, 18, 25, 255)):
    rows.append(np.hstack([np.array(frame(a, size=240, bg=bg)) for _, a in cases]))
Image.fromarray(np.vstack(rows)).save(os.path.join(out, "preview_extremes_hero_size.png"))

zoom = []
for joint in PIVOTS:
    r = RANGES[joint]
    cx, cy = PIVOTS[joint][0] * SS, PIVOTS[joint][1] * SS
    x0, y0 = int(min(max(cx - 230, 0), SS - 460)), int(min(max(cy - 230, 0), SS - 460))
    pair = []
    for sign in (1, -1):
        f = frame({joint: sign * r}, size=SS)
        pair.append(np.array(f.crop((x0, y0, x0 + 460, y0 + 460)).resize((340, 340), Image.LANCZOS)))
    zoom.append(np.hstack(pair))
Image.fromarray(np.vstack(zoom)).save(os.path.join(out, "preview_joints_zoom.png"))

# --- idle loop: every joint swings, a blink
N = 24
gif = []
for i in range(N):
    t = i / N
    face = "sleep" if i in (18, 19) else "alert"
    angles = {j: (RANGES[j] * 0.8 if j == "tail" else RANGES[j] * 0.35) * math.sin(2 * math.pi * t - 0.6 * k) for k, j in enumerate(PIVOTS)}
    gif.append(frame(angles, face=face, size=256))
gif[0].save(os.path.join(out, "idle_layers.gif"), save_all=True, append_images=gif[1:], duration=83, loop=0, optimize=True, disposal=2)
print("wrote", out)
