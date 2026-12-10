"""Render every pose of the rig in Workbench, to check that the bones move the right parts the right way.

Run: blender -b --factory-startup <rig.blend> --python pose_test.py -- <out_dir>
"""
import math
import os
import sys

import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from moci_poses import IDENTITY, POSES  # noqa: E402

out_dir = os.path.abspath(sys.argv[sys.argv.index("--") + 1])
os.makedirs(out_dir, exist_ok=True)

scene = bpy.context.scene
scene.render.engine = "BLENDER_WORKBENCH"
scene.display.shading.light = "STUDIO"
scene.display.shading.color_type = "SINGLE"
scene.render.resolution_x = scene.render.resolution_y = 384
scene.render.image_settings.file_format = "PNG"
scene.render.use_file_extension = False

rig = bpy.data.objects["MociRig"]
for pose_name, bones in POSES.items():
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
