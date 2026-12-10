"""Render a character's poses as flat toon colour plus a depth map and face anchors, for compose_character.py.

Run: blender -b --factory-startup <name>_rigged.blend --python render_character.py -- <config.json> <out_dir>

Toon colour is computed in the material from the surface normal (emission only), so it needs no lights and is
identical every run. Colour regions (cheeks, patches, bow, tail ...) are painted in the shader from a per-vertex copy
of the rest position, so they follow the posing. Eyes and mouth are not 3D: compose_character.py draws them in 2D at
the anchors written here, which is what lets one mesh have several expressions.

Config keys used: name, palette {ramps, base, thresholds, light_dir}, paint [regions], anchors, camera, poses.
With --layers after the out_dir (and a "layers" section in the config) it also renders each layer of the rest pose on its own,
with every other surface and all back faces transparent, so hidden bases of ears and tail are included (see layers_build.py).
--layers-only skips every pose except "rest" (quick tuning of the membership rules; layers_run.py passes it for `render-fast`).
"""
import json
import math
import os
import sys

import bpy
import numpy as np
from bpy_extras.object_utils import world_to_camera_view

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import charcfg  # noqa: E402

cfg = charcfg.load()
out_dir = os.path.abspath(cfg["_args"][0])
os.makedirs(out_dir, exist_ok=True)
SIZE = 1024
IDENTITY = ((0, 0, 0), (0, 0, 0), (1, 1, 1))
POSES = cfg["poses"]
name = cfg["name"]


def lin(hex_color):
    """sRGB hex to linear RGBA for node colours."""
    h = hex_color.lstrip("#")
    rgb = [int(h[i : i + 2], 16) / 255.0 for i in (0, 2, 4)]
    return tuple(((c + 0.055) / 1.055) ** 2.4 if c > 0.04045 else c / 12.92 for c in rgb) + (1.0,)


scene = bpy.context.scene
obj = bpy.data.objects[name.capitalize()]
rig = bpy.data.objects[f"{name.capitalize()}Rig"]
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

def new_material(mat_name):
    mat = bpy.data.materials.new(mat_name)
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


def toon_ramp(nodes, links, fac, colors, thresholds):
    shadow, base, light = colors
    r = nodes.new("ShaderNodeValToRGB")
    r.color_ramp.interpolation = "CONSTANT"
    r.color_ramp.elements[0].position = 0.0
    r.color_ramp.elements[0].color = lin(shadow)
    r.color_ramp.elements[1].position = thresholds[0]
    r.color_ramp.elements[1].color = lin(base)
    e = r.color_ramp.elements.new(thresholds[1])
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


def mask_box(nodes, links, px, pz, x0, x1, z0, z1):
    parts = [
        vmath(nodes, links, "GREATER_THAN", px, x0),
        vmath(nodes, links, "LESS_THAN", px, x1),
        vmath(nodes, links, "GREATER_THAN", pz, z0),
        vmath(nodes, links, "LESS_THAN", pz, z1),
    ]
    out = parts[0]
    for p in parts[1:]:
        out = vmath(nodes, links, "MULTIPLY", out, p)
    return out


pal = cfg["palette"]
thresholds = pal.get("thresholds", [0.05, 0.90])
toon, nodes, links = new_material("toon")
geo = nodes.new("ShaderNodeNewGeometry")
light_dir = np.array(pal.get("light_dir", [-0.45, -0.60, 0.66]), dtype=float)
light_dir = light_dir / np.linalg.norm(light_dir)
dot = nodes.new("ShaderNodeVectorMath")
dot.operation = "DOT_PRODUCT"
dot.inputs[1].default_value = tuple(light_dir)
links.new(geo.outputs["Normal"], dot.inputs[0])
lit = dot.outputs["Value"]

ramps = {rname: toon_ramp(nodes, links, lit, colors, thresholds) for rname, colors in pal["ramps"].items()}

rv = nodes.new("ShaderNodeAttribute")
rv.attribute_type = "GEOMETRY"
rv.attribute_name = "rest"
sep = nodes.new("ShaderNodeSeparateXYZ")
links.new(rv.outputs["Vector"], sep.inputs[0])
px, py, pz = sep.outputs[0], sep.outputs[1], sep.outputs[2]

# Start from the base fur ramp, then lay each colour region over it in order.
color = ramps[pal["base"]]
for region in cfg.get("paint", []):
    shape = region["shape"]
    if shape == "triangle":
        mask = mask_triangle(nodes, links, px, pz, region["points"])
    elif shape == "ellipse":
        mask = mask_ellipse(nodes, links, px, pz, *region["params"])
    elif shape == "box":
        mask = mask_box(nodes, links, px, pz, *region["params"])
    else:
        raise ValueError(f"unknown paint shape {shape}")
    if "front_y" in region:  # only the camera-facing surface: rest y below this value
        mask = vmath(nodes, links, "MULTIPLY", mask, vmath(nodes, links, "LESS_THAN", py, region["front_y"]))
    if "y_min" in region:  # and not the surface in front of it (a thin ear behind the head): rest y above this value
        mask = vmath(nodes, links, "MULTIPLY", mask, vmath(nodes, links, "GREATER_THAN", py, region["y_min"]))
    mix = nodes.new("ShaderNodeMix")
    mix.data_type = "RGBA"
    links.new(mask, mix.inputs[0])
    links.new(color, mix.inputs[6])
    links.new(ramps[region["ramp"]], mix.inputs[7])
    color = mix.outputs[2]

emit = nodes.new("ShaderNodeEmission")
links.new(color, emit.inputs[0])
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

# --- camera ----------------------------------------------------------------------------------------------------

camcfg = cfg.get("camera", {})
if "center" in camcfg:
    cx, cz = camcfg["center"]
    ortho = camcfg["ortho"]
else:
    # Frame the rest mesh plus the room the poses need: the tallest hop and a wide margin for swinging tails and ears.
    lift = max(p.get("root", IDENTITY)[0][1] for p in POSES.values())
    xmin, xmax = rest[:, 0].min(), rest[:, 0].max()
    zmin, zmax = rest[:, 2].min(), rest[:, 2].max() + lift
    cx, cz = (xmin + xmax) / 2, (zmin + zmax) / 2
    ortho = max((xmax - xmin) * 1.35, (zmax - zmin) * 1.2)
    print(f"RESULT camera auto center=({cx:.3f},{cz:.3f}) ortho={ortho:.3f}")
with open(os.path.join(out_dir, "camera.json"), "w", encoding="utf-8") as fh:
    json.dump({"center": [float(cx), float(cz)], "ortho": float(ortho), "size": SIZE}, fh)
cam_data = bpy.data.cameras.new("cam")
cam_data.type = "ORTHO"
cam_data.ortho_scale = ortho
cam = bpy.data.objects.new("cam", cam_data)
scene.collection.objects.link(cam)
cam.location = (cx, -3.0, cz)
cam.rotation_euler = (math.radians(90), 0, 0)
scene.camera = cam
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 16
scene.cycles.seed = 0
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


# --- anchors: rest-pose vertices on the front surface near the face features; their evaluated positions follow every pose
acfg = cfg["anchors"]


def pick_vertex(x, z):
    if acfg.get("mode") == "nearest_point":
        target = np.array([x, acfg["y"], z])
        return int(np.argmin(np.linalg.norm(rest - target, axis=1)))
    radius = acfg.get("radius", 0.03)
    near = np.nonzero(np.hypot(rest[:, 0] - x, rest[:, 2] - z) < radius)[0]
    return int(near[np.argmin(rest[near, 1])])  # the front-most vertex (smallest y) under the point


ANCHORS = {key: pick_vertex(*acfg[key]) for key in ("eyeL", "eyeR", "mouth")}


def project(evaluated_obj, vi):
    world = evaluated_obj.matrix_world @ evaluated_obj.data.vertices[vi].co
    ndc = world_to_camera_view(scene, cam, world)
    return [ndc.x * SIZE, (1.0 - ndc.y) * SIZE]


def apply_pose(bones):
    for pb in rig.pose.bones:
        loc, rot, scl = bones.get(pb.name, IDENTITY)
        pb.rotation_mode = "XYZ"
        pb.location = loc
        pb.rotation_euler = tuple(math.radians(a) for a in rot)
        pb.scale = scl
    bpy.context.view_layer.update()


anchors_out = {}
apply_pose({})
ev = obj.evaluated_get(bpy.context.evaluated_depsgraph_get())
anchors_out["_rest"] = {k: project(ev, vi) for k, vi in ANCHORS.items()}

for pose_name, bones in POSES.items():
    if "--layers-only" in cfg["_args"][1:] and pose_name != "rest":  # quick membership tuning: the rest pose and the layers
        continue
    apply_pose(bones)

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

    ev = obj.evaluated_get(bpy.context.evaluated_depsgraph_get())
    anchors_out[pose_name] = {k: project(ev, vi) for k, vi in ANCHORS.items()}
    print(f"RESULT {pose_name} anchors {anchors_out[pose_name]}")

with open(os.path.join(out_dir, "anchors.json"), "w", encoding="utf-8") as fh:
    json.dump(anchors_out, fh, indent=1)
print("RESULT done")


if "--layers" in cfg["_args"][1:]:
    lcfg = cfg["layers"]
    lx, ly, lz = rest[:, 0], rest[:, 1], rest[:, 2]

    def ell_r(ename):
        e = cfg["ellipsoids"][ename]
        return np.sqrt((((rest - np.array(e["c"])) / np.array(e["a"])) ** 2).sum(axis=1))

    # Layer membership is geometric and crisp (not skin weights, which are made to blend): first matching rule wins,
    # anything unmatched is "body". A rule with "copy": true adds its vertices to its layer without taking them from the layer
    # that owns them (rules that come after it still see them as free): the hidden base of a part that turns under its neighbour.
    # One-hot attributes are interpolated and thresholded at 0.5 in the shader.
    assigned = np.zeros(len(rest), bool)
    member = {n: np.zeros(len(rest), bool) for n in lcfg["order"]}
    for rule in lcfg["membership"]:
        kind = rule["kind"]
        if kind == "outside":
            cond = ell_r(rule["ellipsoid"]) - 1.0 > rule["margin"]
        elif kind == "inside":
            cond = ell_r(rule["ellipsoid"]) < rule["r"]
        elif kind == "ellipse_xz":
            cond = (((lx - rule["x"]) / rule["rx"]) ** 2 + ((lz - rule["z"]) / rule["rz"]) ** 2) < 1.0
        elif kind == "all":
            cond = np.ones(len(rest), bool)
        elif kind == "sphere":  # a ball in rest coordinates: c [x, y, z], r
            cond = np.linalg.norm(rest - np.array(rule["c"]), axis=1) < rule["r"]
        elif kind == "polygon_xz":  # inside a polygon of [x, z] points (even-odd rule), any depth
            cond = np.zeros(len(rest), bool)
            pts = rule["points"]
            for i in range(len(pts)):
                (ax, az), (bx, bz) = pts[i], pts[(i + 1) % len(pts)]
                crosses = (az > lz) != (bz > lz)
                with np.errstate(divide="ignore", invalid="ignore"):
                    x_at = ax + (lz - az) * (bx - ax) / (bz - az)
                cond ^= crosses & (lx < x_at)
        else:
            raise ValueError(f"unknown membership kind {kind}")
        if rule.get("side") == "L":
            cond = cond & (lx < 0)
        elif rule.get("side") == "R":
            cond = cond & (lx >= 0)
        if "x_gt" in rule:
            cond = cond & (lx > rule["x_gt"])
        if "x_lt" in rule:
            cond = cond & (lx < rule["x_lt"])
        if "z_gt" in rule:
            cond = cond & (lz > rule["z_gt"])
        if "z_lt" in rule:
            cond = cond & (lz < rule["z_lt"])
        if "y_gt" in rule:
            cond = cond & (ly > rule["y_gt"])
        if "y_lt" in rule:
            cond = cond & (ly < rule["y_lt"])
        if rule.get("copy"):  # also drawn in this layer, but stays in the layer that owns it: a hidden base under a neighbour
            member[rule["layer"]] |= cond
            continue
        take = cond & ~assigned
        member[rule["layer"]] |= take
        assigned |= take
    member["body"] |= ~assigned
    for n in lcfg["order"]:
        if f"m_{n}" in me.attributes:
            me.attributes.remove(me.attributes[f"m_{n}"])
        a = me.attributes.new(name=f"m_{n}", type="FLOAT", domain="POINT")
        a.data.foreach_set("value", member[n].astype(np.float32))
        print(f"RESULT layer {n}: {int(member[n].sum())} verts")

    def layered(base_mat, layer):
        m = base_mat.copy()
        m.name = f"{base_mat.name}_{layer}"
        nt = m.node_tree
        nodes_, links_ = nt.nodes, nt.links
        out_node = [n for n in nodes_ if n.type == "OUTPUT_MATERIAL"][0]
        emit_node = [n for n in nodes_ if n.type == "EMISSION"][0]
        attr_node = nodes_.new("ShaderNodeAttribute")
        attr_node.attribute_type = "GEOMETRY"
        attr_node.attribute_name = f"m_{layer}"
        geo_node = nodes_.new("ShaderNodeNewGeometry")
        keep = vmath(nodes_, links_, "GREATER_THAN", attr_node.outputs["Fac"], 0.5)
        front = vmath(nodes_, links_, "SUBTRACT", 1.0, geo_node.outputs["Backfacing"])
        visible = vmath(nodes_, links_, "MULTIPLY", keep, front)
        clear = nodes_.new("ShaderNodeBsdfTransparent")
        mix_node = nodes_.new("ShaderNodeMixShader")
        links_.new(visible, mix_node.inputs[0])
        links_.new(clear.outputs[0], mix_node.inputs[1])
        links_.new(emit_node.outputs[0], mix_node.inputs[2])
        links_.new(mix_node.outputs[0], out_node.inputs[0])
        return m

    scene.cycles.transparent_max_bounces = 32
    apply_pose({})
    for n in lcfg["order"]:
        set_material(layered(toon, n))
        scene.view_settings.view_transform = "Standard"
        scene.render.image_settings.color_depth = "8"
        scene.render.filepath = os.path.join(out_dir, f"layer_{n}_color.png")
        bpy.ops.render.render(write_still=True)
        set_material(layered(depth_mat, n))
        scene.view_settings.view_transform = "Raw"
        scene.render.image_settings.color_depth = "16"
        scene.render.filepath = os.path.join(out_dir, f"layer_{n}_depth.png")
        bpy.ops.render.render(write_still=True)
    print("RESULT layers done")
