"""Render every pose of a rig in Workbench, to check that the bones move the right parts the right way.

Run: blender -b --factory-startup <name>_rigged.blend --python pose_test.py -- <config.json> <out_dir>
Fast (seconds); use it to tune pose angles before the full toon render.
"""
import math
import os
import sys

import bpy
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import charcfg  # noqa: E402

cfg = charcfg.load()
out_dir = os.path.abspath(cfg["_args"][0])
os.makedirs(out_dir, exist_ok=True)
IDENTITY = ((0, 0, 0), (0, 0, 0), (1, 1, 1))
name = cfg["name"]

scene = bpy.context.scene
obj = bpy.data.objects[name.capitalize()]
rig = bpy.data.objects[f"{name.capitalize()}Rig"]
co = np.empty(len(obj.data.vertices) * 3, dtype=np.float32)
obj.data.vertices.foreach_get("co", co)
co = co.reshape(-1, 3)
lift = max(p.get("root", IDENTITY)[0][1] for p in cfg["poses"].values())
xmin, xmax, zmin, zmax = co[:, 0].min(), co[:, 0].max(), co[:, 2].min(), co[:, 2].max() + lift
cam_data = bpy.data.cameras.new("cam")
cam_data.type = "ORTHO"
cam_data.ortho_scale = max((xmax - xmin) * 1.35, (zmax - zmin) * 1.2)
cam = bpy.data.objects.new("cam", cam_data)
scene.collection.objects.link(cam)
cam.location = ((xmin + xmax) / 2, -3.0, (zmin + zmax) / 2)
cam.rotation_euler = (math.radians(90), 0, 0)
scene.camera = cam

scene.render.engine = "BLENDER_WORKBENCH"
scene.display.shading.light = "STUDIO"
scene.display.shading.color_type = "SINGLE"
scene.render.resolution_x = scene.render.resolution_y = 384
scene.render.image_settings.file_format = "PNG"
scene.render.use_file_extension = False

for pose_name, bones in cfg["poses"].items():
    for pb in rig.pose.bones:
        loc, rot, scl = bones.get(pb.name, IDENTITY)
        pb.rotation_mode = "XYZ"
        pb.location = loc
        pb.rotation_euler = tuple(math.radians(a) for a in rot)
        pb.scale = scl
    bpy.context.view_layer.update()
    scene.render.filepath = os.path.join(out_dir, f"pose_{pose_name}.png")
    bpy.ops.render.render(write_still=True)
    print(f"RESULT rendered {pose_name}")
