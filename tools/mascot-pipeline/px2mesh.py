"""Help write a character config: convert points read off the concept PNG into mesh coordinates.

The concept is a front view and Hunyuan keeps its proportions, so a pixel (px, py) maps to
  x = x0 + (px - px0) / scale        z = (py_bottom - py) / scale
with scale = silhouette height in px / mesh height. This only PRINTS numbers for you to review and paste into the
config (check them against slice_mesh.py output); the pipeline never maps automatically.

Run: python px2mesh.py <concept.png> <mesh_height> <px0> <x0> <px,py> [<px,py> ...]
  px0, x0: a pixel column and the mesh x it corresponds to (for example the body centre line and the shifted x of 0)
"""
import sys

import numpy as np
from PIL import Image

png, mesh_height, px0, x0 = sys.argv[1], float(sys.argv[2]), float(sys.argv[3]), float(sys.argv[4])
im = np.array(Image.open(png).convert("RGB")).astype(int)
bg = im[2, 2]
mask = np.abs(im - bg).sum(axis=2) > 12
ys, xs = np.nonzero(mask)
height_px = ys.max() - ys.min() + 1
scale = height_px / mesh_height
print(f"silhouette bbox x[{xs.min()},{xs.max()}] y[{ys.min()},{ys.max()}], height {height_px}px -> {scale:.1f} px per unit")
for pair in sys.argv[5:]:
    px, py = (float(v) for v in pair.split(","))
    print(f"  ({px:.0f},{py:.0f}) -> x {x0 + (px - px0) / scale:+.3f}  z {(ys.max() - py) / scale:.3f}")
