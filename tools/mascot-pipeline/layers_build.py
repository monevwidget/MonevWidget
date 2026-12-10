"""Turn the per-layer renders into styled sprite layers (outline, face) and a layer spec, using compose_character.py.

Run: python layers_build.py <config.json> <render_dir> <work_dir>
  render_dir: render_character.py output made with --layers (layer_<name>_color/depth.png, camera.json, anchors.json).
  Writes <work_dir>/compose_in (masked inputs), <work_dir>/sprites (styled layers) and <work_dir>/layers.json.

Steps: plug the hole where the head's volume meets the body, split off the body pixels that are nearer than the head
(drawn again above it, like a bow in front of the chin), give every layer a depth map, draw each face expression as its own
layer, then let compose_character.py add the outline per layer. Pivots are saved as 0..1 coordinates of the sprite square.

Config "layers" keys beyond order and membership (all optional, the defaults reproduce Chlowie):
  joints  {layer: "contact:<parent layer>" | "bone:<bone>"}  where the layer turns; default tail contact:body, head bone:head
  plug    false for a cat whose head layer does not sit on a body surface (Moci's ball)
  stroke  {"mode": "fixed", "scale": n} or {"mode": "legacy"}: the line weight of the layer sprites (default fixed 0.997)
  pad     pixels of room around the cat in the crop (default 12; compose_character.py "pad")
  no_depth_lines  layers that keep their silhouette outline but lose interior lines (a hidden base makes false depth jumps)
"""
import json
import os
import subprocess
import sys

import cv2
import numpy as np
from PIL import Image

cfg = json.load(open(sys.argv[1], encoding="utf-8"))
render_dir, work_dir = sys.argv[2], sys.argv[3]
inp = os.path.join(work_dir, "compose_in")
out = os.path.join(work_dir, "sprites")
os.makedirs(inp, exist_ok=True)
cam = json.load(open(os.path.join(render_dir, "camera.json"), encoding="utf-8"))
SIZE = cam["size"]
NAME = cfg["name"]
ORDER = list(cfg["layers"]["order"])  # back to front, before the front-of-head layer is added
JOINTS = cfg["layers"].get("joints", {"tail": "contact:body", "head": "bone:head"})


def px(x, z):
    return (SIZE / 2 + (x - cam["center"][0]) / cam["ortho"] * SIZE, SIZE / 2 - (z - cam["center"][1]) / cam["ortho"] * SIZE)


def read_rgba(path):
    return np.array(Image.open(path).convert("RGBA"))


def read_depth(name):
    d = cv2.imread(os.path.join(render_dir, f"layer_{name}_depth.png"), cv2.IMREAD_UNCHANGED)
    return d[:, :, 2].astype(np.float32) / 65535.0


def nearest_fill(arr, valid):
    """Fill every pixel outside `valid` with the value of the nearest valid pixel."""
    _, labels = cv2.distanceTransformWithLabels((~valid).astype(np.uint8), cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL)
    ys, xs = np.nonzero(valid)
    table = np.zeros((labels.max() + 1, 2), int)
    table[labels[valid]] = np.stack([xs, ys], axis=1)
    nxy = table[labels]
    return arr[nxy[..., 1], nxy[..., 0]]


color = {n: read_rgba(os.path.join(render_dir, f"layer_{n}_color.png")) for n in ORDER}
depth = {n: read_depth(n) for n in ORDER}
valid0 = {n: color[n][:, :, 3] > 127 for n in ORDER}  # what each layer covers before the plug and the smoothing

# 1. plug the neck: inside the head's silhouette and the body ellipse, where the body has no surface of its own
body_valid = color["body"][:, :, 3] > 127
if cfg["layers"].get("plug", True):
    e = cfg["ellipsoids"]["body"]
    bx, bz = px(e["c"][0], e["c"][2])
    ellipse = np.zeros((SIZE, SIZE), np.uint8)
    cv2.ellipse(ellipse, (int(bx), int(bz)), (int(e["a"][0] / cam["ortho"] * SIZE * 1.05), int(e["a"][2] / cam["ortho"] * SIZE * 1.05)), 0, 0, 360, 255, -1)
    head_a = cv2.dilate((color["head"][:, :, 3] > 127).astype(np.uint8), np.ones((3, 3), np.uint8)) > 0
    plug = head_a & (ellipse > 0) & ~body_valid
    body_rgba = color["body"].copy()
    fill = nearest_fill(body_rgba, body_valid)
    body_rgba[plug] = fill[plug]
    body_rgba[plug, 3] = 255
    body_depth = depth["body"].copy()
    body_depth[plug] = nearest_fill(body_depth, body_valid)[plug]
    color["body"], depth["body"] = body_rgba, body_depth
else:
    plug = np.zeros((SIZE, SIZE), bool)



def smooth_edge(rgba, depth_map, sigma=1.6):
    """Cut membership boundaries are ragged at triangle size: blur the alpha, re-threshold softly, and give any newly covered
    pixel the colour and depth of its nearest solid neighbour so no dark fringe appears."""
    a = rgba[:, :, 3].astype(np.float32) / 255.0
    g = cv2.GaussianBlur(a, (0, 0), sigma)
    t = np.clip((g - 0.35) / 0.30, 0.0, 1.0)
    alpha = t * t * (3 - 2 * t)
    solid = rgba[:, :, 3] > 127
    if not solid.any():
        return rgba, depth_map
    filled = nearest_fill(rgba, solid)
    out_rgba = filled.copy()
    out_rgba[:, :, 3] = (alpha * 255).astype(np.uint8)
    return out_rgba, nearest_fill(depth_map, solid)


for _n in ORDER:
    color[_n], depth[_n] = smooth_edge(color[_n], depth[_n])

# 2. body pixels nearer to the camera than the head are drawn again above it (a bow in front of the chin)
# --no-front: let the head simply draw over the top of the bow. The front layer repeats body pixels without an outline, and its
# ragged edge showed as a fuzzy white rim on the chin, so the simpler stack looks cleaner (the bow is tucked a little under the chin).
USE_FRONT = "--no-front" not in sys.argv and "head" in ORDER
front = np.zeros((SIZE, SIZE), bool)
if "head" in ORDER:
    front = body_valid & (color["head"][:, :, 3] > 127) & (depth["body"] < depth["head"] - 0.003) & ~plug
    bf = color["body"].copy()
    bf[~front] = 0
    color["bodyfront"] = bf
    depth["bodyfront"] = np.where(front, depth["body"], 0).astype(np.float32)
layer_order = ORDER + (["bodyfront"] if USE_FRONT else [])
print(f"plug {int(plug.sum())} px, front-of-head {int(front.sum())} px")

# 3. compose inputs: parts, then one blank layer per face expression (compose draws the face at the anchors)
anchors_all = json.load(open(os.path.join(render_dir, "anchors.json"), encoding="utf-8"))
rest = anchors_all["_rest"]
anchors = {"_rest": rest}
expr = {}


def write_layer(name, rgba, dep):
    bgra = cv2.cvtColor(rgba, cv2.COLOR_RGBA2BGRA)
    cv2.imwrite(os.path.join(inp, f"{name}_color.png"), bgra)
    d16 = np.clip(dep * 65535.0, 0, 65535).astype(np.uint16)
    cv2.imwrite(os.path.join(inp, f"{name}_depth.png"), np.dstack([d16, d16, d16, np.full_like(d16, 65535)]))


for n in layer_order:
    write_layer(n, color[n], depth[n])
    anchors[n] = rest
    expr[n] = "none"
blank = np.zeros((SIZE, SIZE, 4), np.uint8)
faces = ["alert", "happy", "sleep", "revision", "expired"]
for f in faces:
    write_layer(f"face_{f}", blank, np.zeros((SIZE, SIZE), np.float32))
    anchors[f"face_{f}"] = rest
    expr[f"face_{f}"] = f
json.dump(anchors, open(os.path.join(inp, "anchors.json"), "w"))

lcfg = dict(cfg)
lcfg["name"] = f"{NAME}_layers"
lcfg["pose_expression"] = expr
lcfg["desaturate"] = {}
lcfg["no_outline"] = ["bodyfront"] if USE_FRONT else []  # it only repeats body pixels above the head; its own outline was a ragged frill
lcfg["stroke"] = cfg["layers"].get("stroke", {"mode": "fixed", "scale": 0.997})  # the weight the static sprites used, so layers and stills look alike
lcfg["pad"] = cfg["layers"].get("pad", 12)
lcfg["no_depth_lines"] = cfg["layers"].get("no_depth_lines", [])
lcfg["sizes"] = cfg["layers"].get("sizes", [512, 256])
cfg_path = os.path.join(work_dir, "compose_layers.json")
json.dump(lcfg, open(cfg_path, "w", encoding="utf-8"))
here = os.path.dirname(os.path.abspath(__file__))
subprocess.run([sys.executable, os.path.join(here, "compose_character.py"), cfg_path, inp, out], check=True)

# 4. spec: pivots as fractions of the sprite square
layout = json.load(open(os.path.join(out, "layout.json")))
box, w, h, side = layout["box"], layout["w"], layout["h"], layout["side"]


def norm(p):
    return [(p[0] - box[0] + (side - w) // 2) / side, (p[1] - box[1] + (side - h) // 2) / side]


bones = {b["name"]: b for b in cfg["bones"]}
pivots = {}
for joint_layer, how in JOINTS.items():
    if joint_layer not in ORDER:
        continue
    kind, _, target = how.partition(":")
    if kind == "contact":
        mine = color[joint_layer][:, :, 3] > 127
        touch = mine & (cv2.dilate(valid0[target].astype(np.uint8), np.ones((9, 9), np.uint8)) > 0)
        ys, xs = np.nonzero(touch)
        pivots[joint_layer] = norm((float(xs.mean()), float(ys.mean())))
    elif kind == "bone":
        hx, _, hz = bones[target]["head"]
        pivots[joint_layer] = norm(px(hx, hz))
    else:
        raise SystemExit(f"unknown joint {how}")
spec = {
    "name": NAME,
    "side": side,
    "order": layer_order,
    "faces": faces,
    "pivots": pivots,
    "ranges": cfg["layers"].get("ranges", {}),
    "parents": {"tail": "body", "head": "body", "arm": "body", "face": "head"},
    "note": "draw in order; the layers with a pivot rotate about it; the face layer follows the head; bodyfront never moves",
}
json.dump(spec, open(os.path.join(work_dir, "layers.json"), "w"), indent=1)
print("spec:", json.dumps(spec["pivots"]))
