"""Turn the raw Hunyuan mesh of Moci into a posable rig.

Steps: decimate (the raw mesh has ~2M faces), centre the body, weight regions to bones from measured extents
(see slice_mesh.py), build an armature, save a .blend and a front preview.

Run: blender -b --python prepare_moci.py -- <raw.glb> <out_dir>
Regions are fused in the AI mesh (one island), so ears, tail and feet get smooth weights instead of being cut off.
"""
import math
import os
import sys

import bpy
import numpy as np
from mathutils import Matrix, Vector

raw, out_dir = sys.argv[sys.argv.index("--") + 1 : sys.argv.index("--") + 3]
os.makedirs(out_dir, exist_ok=True)

TARGET_FACES = 300_000
SHIFT_X = 0.019  # measured body centre is x=-0.019; move it to 0 so left and right are symmetric
BODY_C = np.array([0.0, 0.004, 0.40])
BODY_A = np.array([0.43, 0.27, 0.35])

FEET = {  # name: (x, z) centres measured from the concept art (px / 775 per unit)
    "footFL": (-0.132, 0.067),
    "footFR": (0.132, 0.067),
    "footBL": (-0.33, 0.145),
    "footBR": (0.33, 0.145),
}


def sstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=raw)
obj = [o for o in bpy.context.scene.objects if o.type == "MESH"][0]
obj.name = "Moci"
bpy.context.view_layer.objects.active = obj
obj.select_set(True)

faces_before = len(obj.data.polygons)
mod = obj.modifiers.new("decimate", "DECIMATE")
mod.ratio = TARGET_FACES / faces_before
bpy.ops.object.modifier_apply(modifier=mod.name)
me = obj.data
me.transform(Matrix.Translation((SHIFT_X, 0.0, 0.0)))
for p in me.polygons:
    p.use_smooth = True
print(f"RESULT decimated faces {faces_before} -> {len(me.polygons)}, verts {len(me.vertices)}")

co = np.empty(len(me.vertices) * 3, dtype=np.float32)
me.vertices.foreach_get("co", co)
co = co.reshape(-1, 3).astype(np.float64)
x, y, z = co[:, 0], co[:, 1], co[:, 2]

r = np.sqrt(((x - BODY_C[0]) / BODY_A[0]) ** 2 + ((y - BODY_C[1]) / BODY_A[1]) ** 2 + ((z - BODY_C[2]) / BODY_A[2]) ** 2)

# The AI mesh embosses eyes, cheeks and mouth as shallow relief. Press that area back onto the body ellipsoid so the
# toon shading does not pick it up; the face is drawn in 2D later.
wf = (1.0 - sstep(0.30, 0.36, np.abs(x))) * sstep(0.27, 0.31, z) * (1.0 - sstep(0.52, 0.56, z)) * (1.0 - sstep(-0.16, -0.10, y))
wf = wf * (r < 1.12)
target = BODY_C + (co - BODY_C) / np.maximum(r, 1e-6)[:, None]
co = co + wf[:, None] * (target - co)
me.vertices.foreach_set("co", co.astype(np.float32).ravel())
me.update()
x, y, z = co[:, 0], co[:, 1], co[:, 2]
r = np.sqrt(((x - BODY_C[0]) / BODY_A[0]) ** 2 + ((y - BODY_C[1]) / BODY_A[1]) ** 2 + ((z - BODY_C[2]) / BODY_A[2]) ** 2)
print(f"RESULT flattened {int((wf > 0.01).sum())} face verts")

weights = {}
weights["tail"] = sstep(0.43, 0.52, x)
ear = sstep(0.03, 0.14, r - 1.0) * sstep(0.55, 0.66, z)
weights["earL"] = ear * (x < 0)
weights["earR"] = ear * (x >= 0)
for name, (fx, fz) in FEET.items():
    d2 = ((x - fx) / 0.11) ** 2 + ((z - fz) / 0.09) ** 2
    weights[name] = np.exp(-d2) * (1.0 - sstep(0.18, 0.26, z))

total = sum(weights.values())
scale = np.where(total > 1.0, 1.0 / np.maximum(total, 1e-9), 1.0)
for k in weights:
    weights[k] = weights[k] * scale
weights["body"] = np.clip(1.0 - sum(weights.values()), 0.0, 1.0)

for name, w in weights.items():
    vg = obj.vertex_groups.new(name=name)
    idx = np.nonzero(w > 0.002)[0]
    for i in idx:
        vg.add([int(i)], float(w[i]), "REPLACE")
    print(f"RESULT group {name}: {len(idx)} verts, max {w.max():.2f}")

# Armature. Bone local axes: for vertical bones, local Z tilts in the front-view plane.
arm_data = bpy.data.armatures.new("MociRig")
arm = bpy.data.objects.new("MociRig", arm_data)
bpy.context.scene.collection.objects.link(arm)
bpy.context.view_layer.objects.active = arm
bpy.ops.object.mode_set(mode="EDIT")


def bone(name, head, tail, parent=None):
    b = arm_data.edit_bones.new(name)
    b.head, b.tail = Vector(head), Vector(tail)
    if parent:
        b.parent = arm_data.edit_bones[parent]
    return b


bone("root", (0, 0, 0), (0, 0, 0.15))
bone("body", (0, 0, 0.05), (0, 0, 0.40), "root")
bone("earL", (-0.22, 0, 0.66), (-0.29, 0, 0.84), "body")
bone("earR", (0.22, 0, 0.66), (0.29, 0, 0.84), "body")
bone("tail", (0.43, 0, 0.30), (0.58, 0, 0.36), "body")
for name, (fx, fz) in FEET.items():
    bone(name, (fx, -0.05, fz + 0.03), (fx, -0.05, 0.0), "body")
bpy.ops.object.mode_set(mode="OBJECT")

obj.parent = arm
am = obj.modifiers.new("rig", "ARMATURE")
am.object = arm

# Front preview (Workbench, orthographic). Camera looks along +Y, so the face should be on the -Y side.
scene = bpy.context.scene
cam_data = bpy.data.cameras.new("cam")
cam_data.type = "ORTHO"
cam_data.ortho_scale = 1.45
cam = bpy.data.objects.new("cam", cam_data)
scene.collection.objects.link(cam)
cam.location = (0.06, -3.0, 0.44)
cam.rotation_euler = (math.radians(90), 0, 0)
scene.camera = cam
scene.render.engine = "BLENDER_WORKBENCH"
scene.display.shading.light = "STUDIO"
scene.display.shading.color_type = "SINGLE"
scene.render.resolution_x = scene.render.resolution_y = 512
scene.render.film_transparent = False
scene.render.filepath = os.path.join(out_dir, "preview_front.png")
bpy.ops.render.render(write_still=True)

bpy.ops.wm.save_as_mainfile(filepath=os.path.join(out_dir, "moci_rigged.blend"))
print("RESULT saved rigged blend and preview")
