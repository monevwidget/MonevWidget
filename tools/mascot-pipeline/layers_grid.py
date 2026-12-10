"""The rest render with a metre grid, so membership polygons can be read off in the mesh's own x and z coordinates.

Run: python layers_grid.py <render_dir> <out.png> [x0 x1 z0 z1] [--layer=<name>]
Lines every 0.05 (labels every 0.1). With --layer the grid is drawn over that layer's render instead of the whole cat.
"""
import json
import os
import sys

from PIL import Image, ImageDraw

args = [a for a in sys.argv[1:] if not a.startswith("--")]
layer = next((a[len("--layer="):] for a in sys.argv[1:] if a.startswith("--layer=")), None)
render_dir, out = args[0], args[1]
cam = json.load(open(os.path.join(render_dir, "camera.json")))
S = cam["size"]


def px(x, z):
    return (S / 2 + (x - cam["center"][0]) / cam["ortho"] * S, S / 2 - (z - cam["center"][1]) / cam["ortho"] * S)


def inv(u, v):
    return ((u - S / 2) / S * cam["ortho"] + cam["center"][0], -(v - S / 2) / S * cam["ortho"] + cam["center"][1])


name = "rest_color.png" if layer is None else f"layer_{layer}_color.png"
im = Image.open(os.path.join(render_dir, name)).convert("RGBA")
bg = Image.new("RGBA", im.size, (120, 120, 130, 255))
bg.alpha_composite(im)
if len(args) >= 6:
    x0, x1, z0, z1 = (float(v) for v in args[2:6])
else:
    x0, z1 = inv(0, 0)
    x1, z0 = inv(S, S)
(u0, v1), (u1, v0) = px(x0, z0), px(x1, z1)
box = (max(0, int(u0)), max(0, int(v0)), min(S, int(u1)), min(S, int(v1)))
scale = max(1, 1100 // max(box[2] - box[0], 1))
g = ImageDraw.Draw(bg)
import math

for i in range(int(math.floor(x0 * 20)), int(math.ceil(x1 * 20)) + 1):
    x = i / 20
    u, _ = px(x, 0)
    major = i % 2 == 0
    g.line([(u, 0), (u, S)], fill=(255, 255, 0, 255) if major else (255, 255, 0, 110), width=1)
    if major:
        g.text((u + 2, box[1] + 2), f"x{x:.1f}", fill=(255, 255, 255, 255))
for i in range(int(math.floor(z0 * 20)), int(math.ceil(z1 * 20)) + 1):
    z = i / 20
    _, v = px(0, z)
    major = i % 2 == 0
    g.line([(0, v), (S, v)], fill=(0, 255, 255, 255) if major else (0, 255, 255, 110), width=1)
    if major:
        g.text((box[0] + 2, v - 11), f"z{z:.1f}", fill=(255, 255, 255, 255))
crop = bg.crop(box).convert("RGB")
crop = crop.resize((crop.size[0] * scale, crop.size[1] * scale), Image.LANCZOS)
crop.save(out)
print("saved", out, crop.size, "x", f"{x0:.2f}..{x1:.2f}", "z", f"{z0:.2f}..{z1:.2f}")
