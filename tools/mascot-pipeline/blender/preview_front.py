"""Quick Workbench front preview of a rigged blend.

Run: blender -b <rig.blend> --python preview_front.py -- <out.png>
"""
import os
import sys

import bpy

out = os.path.abspath(sys.argv[sys.argv.index("--") + 1])
scene = bpy.context.scene
scene.render.engine = "BLENDER_WORKBENCH"
scene.display.shading.light = "STUDIO"
scene.display.shading.color_type = "SINGLE"
scene.render.resolution_x = scene.render.resolution_y = 512
scene.render.image_settings.file_format = "PNG"
scene.render.use_file_extension = False
scene.render.filepath = out
bpy.ops.render.render(write_still=True)
print(f"RESULT wrote {out} exists={os.path.exists(out)}")
