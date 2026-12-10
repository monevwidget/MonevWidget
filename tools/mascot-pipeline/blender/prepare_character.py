"""Turn a raw Hunyuan mesh into a posable rig, from a character config.

Run: blender -b --factory-startup --python prepare_character.py -- <config.json> <out_dir>

Steps: decimate (the raw mesh has about 2M faces), shift, optionally flatten embossed face marks onto an ellipsoid,
weight regions to bones by the rules in the config, build the armature, save <name>_rigged.blend.
The AI mesh is one fused island, so parts get smooth weights instead of being cut apart.

Weight rules (all in mesh units after the shift), each naming a bone:
  x_ramp             smoothstep over x, optionally faded out above z_fade
  z_ramp             smoothstep over z
  outside_ellipsoid  how far a vertex sits outside a named ellipsoid (ears, a tail leaving the body), times a z ramp,
                     optionally one side only
  inside_ellipsoid   1 inside a named ellipsoid, fading out between r0 and r1, optionally times a z ramp (a head)
  gauss_xz           a gaussian blob in x and z (feet)
weight_mode "normalize": rules combine per bone by max, and if the total passes 1 everything is scaled down.
weight_mode "priority":  earlier rules win; each rule only takes what is left, so list ears, tail and feet before the head.
Any rule can also carry z_fade [z0, z1] (fade out above), x_gate [x0, x1] (only beyond x) and x_gate_neg [a, b] (only below x).
Whatever is left goes to the bone named "body".
"""
import os
import sys

import bpy
import numpy as np
from mathutils import Matrix, Vector

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import charcfg  # noqa: E402

cfg = charcfg.load()
out_dir = os.path.abspath(cfg["_args"][0])
os.makedirs(out_dir, exist_ok=True)
name = cfg["name"]


def sstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def ellipsoid_r(ename, co):
    e = cfg["ellipsoids"][ename]
    return np.sqrt((((co - np.array(e["c"])) / np.array(e["a"])) ** 2).sum(axis=1))


def rule_weight(rule, co):
    x, y, z = co[:, 0], co[:, 1], co[:, 2]
    kind = rule["type"]
    if kind == "x_ramp":
        w = sstep(rule["x0"], rule["x1"], x)
    elif kind == "z_ramp":
        w = sstep(rule["z0"], rule["z1"], z)
    elif kind == "outside_ellipsoid":
        w = sstep(rule["r0"], rule["r1"], ellipsoid_r(rule["ellipsoid"], co) - 1.0) * sstep(rule["z0"], rule["z1"], z)
        if rule.get("side") == "L":
            w = w * (x < 0)
        elif rule.get("side") == "R":
            w = w * (x >= 0)
    elif kind == "inside_ellipsoid":
        w = 1.0 - sstep(rule["r0"], rule["r1"], ellipsoid_r(rule["ellipsoid"], co))
        if "z0" in rule:
            w = w * sstep(rule["z0"], rule["z1"], z)
    elif kind == "gauss_xz":
        w = np.exp(-(((x - rule["x"]) / rule["sx"]) ** 2 + ((z - rule["z"]) / rule["sz"]) ** 2))
    else:
        raise ValueError(f"unknown weight rule type {kind}")
    if "z_fade" in rule:
        w = w * (1.0 - sstep(rule["z_fade"][0], rule["z_fade"][1], z))
    if "x_gate" in rule:  # any rule can be limited to x beyond a point (a tail stub on a loaf-shaped body)
        w = w * sstep(rule["x_gate"][0], rule["x_gate"][1], x)
    if "x_gate_neg" in rule:  # ...or to x below a point on the left side: [a, b] with a < b, 1 below a and 0 above b
        w = w * (1.0 - sstep(rule["x_gate_neg"][0], rule["x_gate_neg"][1], x))
    return w


bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=os.path.join(cfg["_root"], cfg["mesh"]["glb"]))
obj = [o for o in bpy.context.scene.objects if o.type == "MESH"][0]
obj.name = name.capitalize()
bpy.context.view_layer.objects.active = obj
obj.select_set(True)

faces_before = len(obj.data.polygons)
mod = obj.modifiers.new("decimate", "DECIMATE")
mod.ratio = cfg["mesh"]["target_faces"] / faces_before
bpy.ops.object.modifier_apply(modifier=mod.name)
me = obj.data
me.transform(Matrix.Translation(tuple(cfg["mesh"].get("shift", [0, 0, 0]))))
for p in me.polygons:
    p.use_smooth = True
print(f"RESULT decimated faces {faces_before} -> {len(me.polygons)}, verts {len(me.vertices)}")

co = np.empty(len(me.vertices) * 3, dtype=np.float32)
me.vertices.foreach_get("co", co)
co = co.reshape(-1, 3).astype(np.float64)

flat = cfg.get("flatten_face")
if flat:
    # The AI mesh embosses painted face marks as shallow relief. Press that area back onto the body ellipsoid so the
    # toon shading does not pick it up; the face is drawn in 2D later. (Send Hunyuan a face-less input to avoid this.)
    e = cfg["ellipsoids"][flat["ellipsoid"]]
    c = np.array(e["c"])
    x, y, z = co[:, 0], co[:, 1], co[:, 2]
    r = ellipsoid_r(flat["ellipsoid"], co)
    wf = (
        (1.0 - sstep(flat["x"][0], flat["x"][1], np.abs(x)))
        * sstep(flat["z"][0], flat["z"][1], z)
        * (1.0 - sstep(flat["z"][2], flat["z"][3], z))
        * (1.0 - sstep(flat["y"][0], flat["y"][1], y))
    )
    wf = wf * (r < flat["max_r"])
    target = c + (co - c) / np.maximum(r, 1e-6)[:, None]
    co = co + wf[:, None] * (target - co)
    me.vertices.foreach_set("co", co.astype(np.float32).ravel())
    me.update()
    print(f"RESULT flattened {int((wf > 0.01).sum())} face verts")

mode = cfg.get("weight_mode", "normalize")
weights = {}
total = np.zeros(len(co))
for rule in cfg["weights"]:
    w = rule_weight(rule, co)
    bone = rule["bone"]
    if mode == "priority":
        w = np.minimum(w, 1.0 - total)
        weights[bone] = weights.get(bone, 0.0) + w
        total = total + w
    else:
        weights[bone] = np.maximum(weights.get(bone, 0.0), w)
if mode != "priority":
    total = sum(weights.values())
    scale = np.where(total > 1.0, 1.0 / np.maximum(total, 1e-9), 1.0)
    for k in weights:
        weights[k] = weights[k] * scale
weights["body"] = np.clip(1.0 - sum(weights.values()), 0.0, 1.0)

for bone_name, w in weights.items():
    vg = obj.vertex_groups.new(name=bone_name)
    idx = np.nonzero(w > 0.002)[0]
    for i in idx:
        vg.add([int(i)], float(w[i]), "REPLACE")
    print(f"RESULT group {bone_name}: {len(idx)} verts, max {w.max():.2f}")

# Armature. Bone local axes: for vertical bones, local Y is up, local Z tilts in the front-view plane.
arm_data = bpy.data.armatures.new(f"{name.capitalize()}Rig")
arm = bpy.data.objects.new(f"{name.capitalize()}Rig", arm_data)
bpy.context.scene.collection.objects.link(arm)
bpy.context.view_layer.objects.active = arm
bpy.ops.object.mode_set(mode="EDIT")
for spec in cfg["bones"]:
    b = arm_data.edit_bones.new(spec["name"])
    b.head, b.tail = Vector(spec["head"]), Vector(spec["tail"])
    if spec.get("parent"):
        b.parent = arm_data.edit_bones[spec["parent"]]
bpy.ops.object.mode_set(mode="OBJECT")

obj.parent = arm
am = obj.modifiers.new("rig", "ARMATURE")
am.object = arm

bpy.ops.wm.save_as_mainfile(filepath=os.path.join(out_dir, f"{name}_rigged.blend"))
print("RESULT saved rigged blend")
