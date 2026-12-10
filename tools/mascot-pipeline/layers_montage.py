"""Quick look at the layer renders: the rest pose, then each layer on its own, tinted so overlaps and gaps show.

Run: python layers_montage.py <render_dir> <out.png> [layer ...] [--crop=x0,y0,x1,y1]   (render_dir from render_character.py --layers)
Panel 1 is the rest render; panel 2 stacks the layers in colour (one hue per layer, so a pixel claimed by two layers or by none
stands out); the rest are the layers as rendered, each on a grey ground.
"""
import os
import sys

import numpy as np
from PIL import Image

args = [a for a in sys.argv[1:] if not a.startswith("--crop=")]
CROP = next((tuple(int(v) for v in a[len("--crop="):].split(",")) for a in sys.argv[1:] if a.startswith("--crop=")), None)
render_dir, out = args[0], args[1]
names = args[2:] or [f[len("layer_"):-len("_color.png")] for f in sorted(os.listdir(render_dir)) if f.startswith("layer_") and f.endswith("_color.png")]
TINTS = [(255, 70, 70), (70, 200, 90), (70, 120, 255), (255, 200, 40), (220, 70, 255), (40, 220, 220)]
rest = Image.open(os.path.join(render_dir, "rest_color.png")).convert("RGBA")
size = rest.size[0]
grey = Image.new("RGBA", rest.size, (120, 120, 130, 255))
panels = [Image.alpha_composite(grey, rest)]
layers = {n: Image.open(os.path.join(render_dir, f"layer_{n}_color.png")).convert("RGBA") for n in names}
tint = np.zeros((size, size, 3), np.float32)
count = np.zeros((size, size), np.int32)
for i, n in enumerate(names):
    a = np.array(layers[n])[:, :, 3] > 127
    tint[a] += np.array(TINTS[i % len(TINTS)], np.float32)
    count[a] += 1
overlay = np.clip(tint / np.maximum(count, 1)[:, :, None], 0, 255).astype(np.uint8)
overlay[count == 0] = (60, 60, 70)
overlay[count > 1] = (255, 255, 255)  # claimed twice
ra = np.array(rest)[:, :, 3] > 127
overlay[(count == 0) & ra] = (0, 0, 0)  # a pixel of the cat that no layer draws
panels.append(Image.fromarray(overlay).convert("RGBA"))
for n in names:
    panels.append(Image.alpha_composite(grey, layers[n]))
w = 420
if CROP:  # x0,y0,x1,y1 in render pixels: zoom into one area
    panels = [p.crop(CROP) for p in panels]
    w = 420 * (CROP[2] - CROP[0]) // max(CROP[2] - CROP[0], CROP[3] - CROP[1]) if False else 420
row = [np.array(p.convert("RGB").resize((w, w * (p.size[1]) // p.size[0]), Image.LANCZOS)) for p in panels]
Image.fromarray(np.hstack(row)).save(out)
print("layers:", names, "| uncovered cat px:", int(((count == 0) & ra).sum()), "| double px:", int((count > 1).sum()))
