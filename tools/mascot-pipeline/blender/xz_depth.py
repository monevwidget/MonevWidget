"""Print the front and back surface (smallest and largest y) of the rest mesh on a grid of x and z cells, to see where a part
such as a tail lobe sits in front of or inside the body.

Run: blender -b --factory-startup <name>_rigged.blend --python xz_depth.py -- <config.json> <x0> <x1> <z0> <z1> [step]
Rows are z from high to low, columns x from low to high; each cell shows "front/back" in centimetres (y * 100).
"""
import sys

import bpy
import numpy as np

sys.path.insert(0, __import__("os").path.dirname(__import__("os").path.abspath(__file__)))
import charcfg  # noqa: E402

cfg = charcfg.load()
a = cfg["_args"]
x0, x1, z0, z1 = (float(v) for v in a[:4])
step = float(a[4]) if len(a) > 4 else 0.03
obj = bpy.data.objects[cfg["name"].capitalize()]
rest = np.empty(len(obj.data.vertices) * 3, dtype=np.float32)
obj.data.vertices.foreach_get("co", rest)
rest = rest.reshape(-1, 3)
xs = np.arange(x0, x1 + 1e-9, step)
zs = np.arange(z1, z0 - 1e-9, -step)
print("RESULT x:", " ".join(f"{x:7.3f}" for x in xs))
for z in zs:
    cells = []
    for x in xs:
        m = (np.abs(rest[:, 0] - x) < step / 2) & (np.abs(rest[:, 2] - z) < step / 2)
        if m.any():
            cells.append(f"{rest[m, 1].min() * 100:+4.0f}/{rest[m, 1].max() * 100:+3.0f}")
        else:
            cells.append("   .   ")
    print(f"RESULT z={z:6.3f} " + " ".join(f"{c:>7s}" for c in cells))
