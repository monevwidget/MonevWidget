"""Render Moci's poses as flat toon colour plus a depth map and face anchors, for compose_moci.py.

Run: blender -b --factory-startup <rig.blend> --python render_moci.py -- <out_dir>

Toon colour is computed in the material from the surface normal (emission only), so it needs no lights and is
identical every run. Pink cheeks and inner ears are painted in the shader from a per-vertex copy of the rest
position, so they follow the squash and stretch. Eyes and mouth are not 3D: compose_moci.py draws them as 2D at
the anchors written here, which is what lets one mesh have several expressions.
"""
import json
import math
import os
import sys

import bpy
import numpy as np
from bpy_extras.object_utils import world_to_camera_view

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from moci_poses import IDENTITY, POSES  # noqa: E402

out_dir = os.path.abspath(sys.argv[sys.argv.index("--") + 1])
os.makedirs(out_dir, exist_ok=True)
SIZE = 1024


def lin(hex_color):
    """sRGB hex to linear RGBA for node colours."""
    h = hex_color.lstrip("#")
    rgb = [int(h[i : i + 2], 16) / 255.0 for i in (0, 2, 4)]
    return tuple(((c + 0.055) / 1.055) ** 2.4 if c > 0.04045 else c / 12.92 for c in rgb) + (1.0,)


scene = bpy.context.scene
obj = bpy.data.objects["Moci"]
rig = bpy.data.objects["MociRig"]
me = obj.data

# Rest position per vertex, readable in the shader and unaffected by the pose.
rest = np.empty(len(me.vertices) * 3, dtype=np.float32)
me.vertices.foreach_get("co", rest)
if "rest" in me.attributes:
    me.attributes.remove(me.attributes["rest"])
attr = me.attributes.new(name="rest", type="FLOAT_VECTOR", domain="POINT")
attr.data.foreach_set("vector", rest)
rest = rest.reshape(-1, 3)

# --- materials -------------------------------------------------------------------------------------------------

def new_material(name):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    mat.node_tree.nodes.clear()
    return mat, mat.node_tree.nodes, mat.node_tree.links


def vmath(nodes, links, op, a=None, b=None):
    n = nodes.new("ShaderNodeMath")
    n.operation = op
    for i, v in enumerate((a, b)):
        if v is None:
            continue
        if isinstance(v, (int, float)):
            n.inputs[i].default_value = v
        else:
            links.new(v, n.inputs[i])
    return n.outputs[0]


def toon_ramp(nodes, links, fac, shadow, base, light):
    r = nodes.new("ShaderNodeValToRGB")
    r.color_ramp.interpolation = "CONSTANT"
    r.color_ramp.elements[0].position = 0.0
    r.color_ramp.elements[0].color = lin(shadow)
    r.color_ramp.elements[1].position = 0.05
    r.color_ramp.elements[1].color = lin(base)
    e = r.color_ramp.elements.new(0.90)
    e.color = lin(light)
    links.new(fac, r.inputs[0])
    return r.outputs[0]


def mask_triangle(nodes, links, px, pz, tri):
    """1 inside the (x, z) triangle, else 0."""
    cx = sum(p[0] for p in tri) / 3
    cz = sum(p[1] for p in tri) / 3
    out = None
    for i in range(3):
        ax, az = tri[i]
        bx, bz = tri[(i + 1) % 3]
        sign = 1.0 if ((bx - ax) * (cz - az) - (bz - az) * (cx - ax)) > 0 else -1.0
        # f = sign * ((bx-ax)*(pz-az) - (bz-az)*(px-ax)) > 0
        t1 = vmath(nodes, links, "MULTIPLY", vmath(nodes, links, "SUBTRACT", pz, az), sign * (bx - ax))
        t2 = vmath(nodes, links, "MULTIPLY", vmath(nodes, links, "SUBTRACT", px, ax), sign * (bz - az))
        f = vmath(nodes, links, "GREATER_THAN", vmath(nodes, links, "SUBTRACT", t1, t2), 0.0)
        out = f if out is None else vmath(nodes, links, "MULTIPLY", out, f)
    return out


def mask_ellipse(nodes, links, px, pz, cx, cz, rx, rz):
    dx = vmath(nodes, links, "DIVIDE", vmath(nodes, links, "SUBTRACT", px, cx), rx)
    dz = vmath(nodes, links, "DIVIDE", vmath(nodes, links, "SUBTRACT", pz, cz), rz)
    d2 = vmath(nodes, links, "ADD", vmath(nodes, links, "MULTIPLY", dx, dx), vmath(nodes, links, "MULTIPLY", dz, dz))
    return vmath(nodes, links, "LESS_THAN", d2, 1.0)


toon, nodes, links = new_material("toon")
geo = nodes.new("ShaderNodeNewGeometry")
light_dir = np.array([-0.45, -0.60, 0.66])
light_dir = light_dir / np.linalg.norm(light_dir)
dot = nodes.new("ShaderNodeVectorMath")
dot.operation = "DOT_PRODUCT"
dot.inputs[1].default_value = tuple(light_dir)
links.new(geo.outputs["Normal"], dot.inputs[0])
lit = dot.outputs["Value"]

cream = toon_ramp(nodes, links, lit, "#EEDCC6", "#FFF6EC", "#FFFAF4")
pink = toon_ramp(nodes, links, lit, "#EBA7B9", "#F8B6C6", "#FBC9D5")

rv = nodes.new("ShaderNodeAttribute")
rv.attribute_type = "GEOMETRY"
rv.attribute_name = "rest"
sep = nodes.new("ShaderNodeSeparateXYZ")
links.new(rv.outputs["Vector"], sep.inputs[0])
px, py, pz = sep.outputs[0], sep.outputs[1], sep.outputs[2]

# Inner ears (front face only) and cheeks, in rest-pose coordinates measured from the concept art.
ear_front = vmath(nodes, links, "LESS_THAN", py, 0.004)
face_front = vmath(nodes, links, "LESS_THAN", py, -0.12)
tri_l = [(-0.284, 0.689), (-0.268, 0.785), (-0.175, 0.718)]
tri_r = [(-x, z) for x, z in tri_l]
ears = vmath(nodes, links, "ADD", mask_triangle(nodes, links, px, pz, tri_l), mask_triangle(nodes, links, px, pz, tri_r))
ears = vmath(nodes, links, "MULTIPLY", ears, ear_front)
cheeks = vmath(
    nodes,
    links,
    "ADD",
    mask_ellipse(nodes, links, px, pz, -0.245, 0.354, 0.058, 0.040),
    mask_ellipse(nodes, links, px, pz, 0.245, 0.354, 0.058, 0.040),
)
cheeks = vmath(nodes, links, "MULTIPLY", cheeks, face_front)
paint = vmath(nodes, links, "MAXIMUM", ears, cheeks)

mix = nodes.new("ShaderNodeMix")
mix.data_type = "RGBA"
links.new(paint, mix.inputs[0])
links.new(cream, mix.inputs[6])
links.new(pink, mix.inputs[7])
emit = nodes.new("ShaderNodeEmission")
links.new(mix.outputs[2], emit.inputs[0])
out = nodes.new("ShaderNodeOutputMaterial")
links.new(emit.outputs[0], out.inputs[0])

depth_mat, dn, dl = new_material("depth")
cam_data_node = dn.new("ShaderNodeCameraData")
norm = vmath(dn, dl, "DIVIDE", vmath(dn, dl, "SUBTRACT", cam_data_node.outputs["View Z Depth"], 2.5), 1.0)
combine = dn.new("ShaderNodeCombineXYZ")
for i in range(3):
    dl.new(norm, combine.inputs[i])
dem = dn.new("ShaderNodeEmission")
dl.new(combine.outputs[0], dem.inputs[0])
dout = dn.new("ShaderNodeOutputMaterial")
dl.new(dem.outputs[0], dout.inputs[0])

# --- camera and render settings -------------------------------------------------------------------------------

cam = bpy.data.objects["cam"]
cam.location = (0.07, -3.0, 0.50)
cam.data.ortho_scale = 1.30
scene.camera = cam
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 16
scene.cycles.use_denoising = False
scene.render.resolution_x = scene.render.resolution_y = SIZE
scene.render.film_transparent = True
scene.render.use_file_extension = False
scene.render.image_settings.file_format = "PNG"
scene.render.image_settings.color_mode = "RGBA"
scene.view_settings.look = "None"


def set_material(mat):
    obj.data.materials.clear()
    obj.data.materials.append(mat)


# Anchors: rest-pose vertices nearest to the face features; their evaluated positions follow every pose.
def nearest_vertex(x, z):
    target = np.array([x, -0.27, z])
    return int(np.argmin(np.linalg.norm(rest - target, axis=1)))


ANCHORS = {
    "eyeL": nearest_vertex(-0.142, 0.452),
    "eyeR": nearest_vertex(0.142, 0.452),
    "mouth": nearest_vertex(0.0, 0.374),
}

anchors_out = {}
for pose_name, bones in POSES.items():
    for pb in rig.pose.bones:
        loc, rot, scl = bones.get(pb.name, IDENTITY)
        pb.rotation_mode = "XYZ"
        pb.location = loc
        pb.rotation_euler = tuple(math.radians(a) for a in rot)
        pb.scale = scl
    bpy.context.view_layer.update()

    set_material(toon)
    scene.view_settings.view_transform = "Standard"
    scene.render.image_settings.color_depth = "8"
    scene.render.filepath = os.path.join(out_dir, f"{pose_name}_color.png")
    bpy.ops.render.render(write_still=True)

    set_material(depth_mat)
    scene.view_settings.view_transform = "Raw"
    scene.render.image_settings.color_depth = "16"
    scene.render.filepath = os.path.join(out_dir, f"{pose_name}_depth.png")
    bpy.ops.render.render(write_still=True)

    depsgraph = bpy.context.evaluated_depsgraph_get()
    ev = obj.evaluated_get(depsgraph)
    pts = {}
    for name, vi in ANCHORS.items():
        world = ev.matrix_world @ ev.data.vertices[vi].co
        ndc = world_to_camera_view(scene, cam, world)
        pts[name] = [ndc.x * SIZE, (1.0 - ndc.y) * SIZE]
    anchors_out[pose_name] = pts
    print(f"RESULT {pose_name} anchors {pts}")

with open(os.path.join(out_dir, "anchors.json"), "w", encoding="utf-8") as fh:
    json.dump(anchors_out, fh, indent=1)
print("RESULT done")
