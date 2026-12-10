"""Print how far the mesh vertices sit outside a named ellipsoid, to pick membership margins from data.

Run: blender -b --factory-startup <rig.blend> --python ellipsoid_stats.py -- <config.json> <ellipsoid> [zmin] [abs_xmin] [side]
Histogram of r - 1 (r = normalised ellipsoid radius) for vertices above zmin with |x| above abs_xmin, optionally one side.
Ears and tails are far outside (large r - 1); the body or head surface itself clusters near 0.
"""
import json
import os
import sys

import bpy
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
args = sys.argv[sys.argv.index("--") + 1 :]
cfg = json.load(open(args[0], encoding="utf-8"))
ename = args[1]
zmin = float(args[2]) if len(args) > 2 else -9
axmin = float(args[3]) if len(args) > 3 else 0.0
side = args[4] if len(args) > 4 else None

obj = [o for o in bpy.data.objects if o.type == "MESH"][0]
co = np.empty(len(obj.data.vertices) * 3, dtype=np.float32)
obj.data.vertices.foreach_get("co", co)
co = co.reshape(-1, 3)
e = cfg["ellipsoids"][ename]
r = np.sqrt((((co - np.array(e["c"])) / np.array(e["a"])) ** 2).sum(axis=1))
m = (co[:, 2] > zmin) & (np.abs(co[:, 0]) > axmin)
if side == "L":
    m &= co[:, 0] < 0
elif side == "R":
    m &= co[:, 0] >= 0
vals = r[m] - 1.0
print(f"RESULT {ename} z>{zmin} |x|>{axmin} side={side}: {int(m.sum())} verts")
edges = [-0.2, -0.1, -0.05, -0.02, 0.0, 0.02, 0.04, 0.06, 0.08, 0.1, 0.15, 0.2, 0.3, 0.5, 1.0, 5.0]
hist, _ = np.histogram(vals, bins=edges)
for lo, hi, n in zip(edges[:-1], edges[1:], hist):
    print(f"RESULT   r-1 in [{lo:+.2f},{hi:+.2f}): {n}")
