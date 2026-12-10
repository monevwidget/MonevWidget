"""Print the extent of a mesh per height band, to place body, ear, foot and tail regions from real numbers.

Run: blender -b --python slice_mesh.py -- <mesh.glb>
"""
import sys

import bpy
import numpy as np

path = sys.argv[sys.argv.index("--") + 1]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=path)
me = [o for o in bpy.context.scene.objects if o.type == "MESH"][0].data

co = np.empty(len(me.vertices) * 3, dtype=np.float32)
me.vertices.foreach_get("co", co)
co = co.reshape(-1, 3)
x, y, z = co[:, 0], co[:, 1], co[:, 2]

print("RESULT z-band  count   x_min   x_max   y_min   y_max")
step = 0.05
for z0 in np.arange(0.0, 0.9, step):
    m = (z >= z0) & (z < z0 + step)
    if m.sum() == 0:
        continue
    print(f"RESULT {z0:.2f}-{z0 + step:.2f} {m.sum():7d} {x[m].min():7.3f} {x[m].max():7.3f} {y[m].min():7.3f} {y[m].max():7.3f}")

# which way is the face? the face relief sits on the side where the surface is flattest around the body centre
front = y < -0.2
back = y > 0.2
print(f"RESULT verts with y<-0.2: {front.sum()}, y>0.2: {back.sum()}")
