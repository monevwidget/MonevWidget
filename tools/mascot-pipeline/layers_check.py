"""Geometry check of the per-layer renders, before any styling: do the layers add up to the cat, and do they hold together
when a part rotates about its joint?

Run: python layers_check.py <config.json> <render_dir> <out_dir>
  render_dir comes from render_character.py with --layers (rest render, reference poses, layer_<name>_color/depth.png).

Checks (all in render coordinates, raw colours, no outlines):
  1. boundaries: each layer's outline drawn over the rest render. A boundary between a moving layer and its neighbour must be
     the front layer's true outline or hidden behind it; one that crosses a visible surface is a bad membership rule.
  2. stack: layers composited at zero rotation against the full rest render (should differ only at antialiased edges).
  3. motion: head +-15, tail +-25 degrees (config layers.tests: {"head_p15": {"head": 15}, ...} for others, e.g. an arm) about
     the joint, premultiplied rotation, against the real 3D render of the same pose (rotated about the bone, so it differs at the
     neck where skinning bends), plus a count of holes (transparent pixels enclosed by the cat) that the rotation opens up.
     Joints come from config layers.joints ("contact:<parent>" or "bone:<bone>"; default tail contact:body, head bone:head).
"""
import json
import os
import sys

import cv2
import numpy as np
from PIL import Image

cfg = json.load(open(sys.argv[1], encoding="utf-8"))
render_dir, out_dir = sys.argv[2], sys.argv[3]
os.makedirs(out_dir, exist_ok=True)
cam = json.load(open(os.path.join(render_dir, "camera.json"), encoding="utf-8"))
SIZE = cam["size"]
ORDER = cfg["layers"]["order"]  # back to front
JOINTS = cfg["layers"].get("joints", {"tail": "contact:body", "head": "bone:head"})
HAS_HEAD = "head" in ORDER


def load(name):
    return Image.open(os.path.join(render_dir, name)).convert("RGBA")


layers = {n: load(f"layer_{n}_color.png") for n in ORDER}
rest = load("rest_color.png")


def alpha(img):
    return np.array(img)[:, :, 3]


def px(x, z):
    return (SIZE / 2 + (x - cam["center"][0]) / cam["ortho"] * SIZE, SIZE / 2 - (z - cam["center"][1]) / cam["ortho"] * SIZE)


def nearest_fill(rgba, valid):
    """Fill every pixel outside `valid` with the colour of the nearest valid pixel."""
    dist, labels = cv2.distanceTransformWithLabels((~valid).astype(np.uint8), cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL)
    ys, xs = np.nonzero(valid)
    lab_to_xy = np.zeros((labels.max() + 1, 2), int)
    ids = labels[valid]
    lab_to_xy[ids] = np.stack([xs, ys], axis=1)
    nxy = lab_to_xy[labels]
    return rgba[nxy[..., 1], nxy[..., 0]]


# the body has no surface where the head's volume meets it: plug that hole inside the body ellipse projection
body_arr = np.array(layers["body"])
plug = np.zeros((SIZE, SIZE), bool)
if HAS_HEAD and cfg["layers"].get("plug", True):
    body_e = cfg["ellipsoids"]["body"]
    bx, bz = px(body_e["c"][0], body_e["c"][2])
    rx, rz = body_e["a"][0] / cam["ortho"] * SIZE * 1.05, body_e["a"][2] / cam["ortho"] * SIZE * 1.05
    ellipse = np.zeros((SIZE, SIZE), np.uint8)
    cv2.ellipse(ellipse, (int(bx), int(bz)), (int(rx), int(rz)), 0, 0, 360, 255, -1)
    head_a = cv2.dilate((alpha(layers["head"]) > 127).astype(np.uint8), np.ones((3, 3), np.uint8))
    plug = (head_a > 0) & (ellipse > 0) & (body_arr[:, :, 3] < 128)
    filled = nearest_fill(body_arr, body_arr[:, :, 3] > 127)
    body_arr[plug] = filled[plug]
    body_arr[plug, 3] = 255
    layers["body"] = Image.fromarray(body_arr)
print(f"plug pixels: {int(plug.sum())}")


def depth_of(name):
    d = cv2.imread(os.path.join(render_dir, f"layer_{name}_depth.png"), cv2.IMREAD_UNCHANGED)
    return d[:, :, 2].astype(np.float32) / 65535.0


if HAS_HEAD:
    bd, hd = depth_of("body"), depth_of("head")
    front = (body_arr[:, :, 3] > 127) & (alpha(layers["head"]) > 127) & (bd < hd - 0.003) & ~plug
    bf_arr = body_arr.copy()
    bf_arr[~front] = 0
    layers["bodyfront"] = Image.fromarray(bf_arr)
    ORDER = ORDER + ["bodyfront"]
    print(f"body-in-front-of-head pixels: {int(front.sum())}")

# --- 1. boundaries
colors = {"tail": (255, 60, 60), "earL": (60, 200, 60), "earR": (60, 120, 255), "body": (255, 255, 255), "head": (255, 60, 255), "arm": (60, 220, 220), "front": (255, 160, 0)}
overlay = np.array(Image.alpha_composite(Image.new("RGBA", (SIZE, SIZE), (60, 60, 70, 255)), rest).convert("RGB"))
for n in ORDER:
    cs, _ = cv2.findContours((alpha(layers[n]) > 127).astype(np.uint8), cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_NONE)
    cv2.drawContours(overlay, cs, -1, colors.get(n, (255, 255, 0)), 2)

# --- 2. stack at zero rotation
def stack(imgs):
    out = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    for im in imgs:
        out.alpha_composite(im)
    return out


zero = stack([layers[n] for n in ORDER])
a_rest, a_zero = alpha(rest).astype(int), alpha(zero).astype(int)
both = (a_rest > 127) & (a_zero > 127)
diff_rgb = np.abs(np.array(rest)[:, :, :3].astype(int) - np.array(zero)[:, :, :3].astype(int)).max(axis=2)
bad = both & (diff_rgb > 24)
alpha_mismatch = (np.abs(a_rest - a_zero) > 127)
area = int((a_rest > 127).sum())
print(f"stack: silhouette {area} px, colour differs >24 in {int(bad.sum())} px ({100*bad.sum()/area:.2f}%), alpha mismatch {int(alpha_mismatch.sum())} px ({100*alpha_mismatch.sum()/area:.2f}%)")
vis = np.array(Image.alpha_composite(Image.new("RGBA", (SIZE, SIZE), (255, 255, 255, 255)), rest).convert("RGB")).copy()
vis[bad] = (255, 0, 0)
vis[alpha_mismatch] = (0, 0, 255)

# --- joints: the centroid of where a layer touches its parent (where it is hidden), so rotating about it keeps the join covered
def contact(child, parent):
    c = alpha(layers[child]) > 127
    p = cv2.dilate((alpha(layers[parent]) > 127).astype(np.uint8), np.ones((9, 9), np.uint8)) > 0
    m = c & p
    ys, xs = np.nonzero(m)
    if len(xs) == 0:
        raise SystemExit(f"{child} never touches {parent}")
    return (float(xs.mean()), float(ys.mean())), int(m.sum())


pivots = {}
contact_pivots = {}
bones = {b["name"]: b for b in cfg["bones"]}
for n, how in JOINTS.items():
    kind, _, target = how.partition(":")
    if kind == "contact":
        pivots[n], count = contact(n, target)
        contact_pivots[n] = pivots[n]
        print(f"pivot {n}: ({pivots[n][0]:.0f},{pivots[n][1]:.0f}) from {count} contact px")
    else:
        hx, _, hz = bones[target]["head"]
        pivots[n] = px(hx, hz)
        print(f"pivot {n}: ({pivots[n][0]:.0f},{pivots[n][1]:.0f}) from bone {target}")
tail_pivot_bone = tail_pivot_contact = None
if "tail" in contact_pivots:
    tail_bone = bones["tail"]["head"]
    tail_pivot_bone = px(tail_bone[0], tail_bone[2])
    tail_pivot_contact = pivots["tail"]
    print(f"tail pivot at the bone: ({tail_pivot_bone[0]:.0f},{tail_pivot_bone[1]:.0f})")


def rotate(img, angle, pivot):
    if angle == 0:
        return img
    return img.convert("RGBa").rotate(angle, resample=Image.BICUBIC, center=pivot).convert("RGBA")


def build(rot):
    return stack([rotate(layers[n], rot.get(n, 0), pivots[n]) if n in pivots else layers[n] for n in ORDER])


def holes(img):
    a = (alpha(img) > 127).astype(np.uint8) * 255
    inv = 255 - a
    flood = inv.copy()
    mask = np.zeros((SIZE + 2, SIZE + 2), np.uint8)
    cv2.floodFill(flood, mask, (0, 0), 0)
    return int((flood > 0).sum())


tests = cfg["layers"].get("tests", {
    "head_p15": {"head": 15}, "head_m15": {"head": -15},
    "tail_p25": {"tail": 25}, "tail_m25": {"tail": -25},
})
base_holes = holes(zero)
print(f"holes at rest: {base_holes}")
rows = []
for name, rot in tests.items():
    ref = load(f"{name}_color.png")
    mine = build(rot)
    ra, ma = alpha(ref) > 127, alpha(mine) > 127
    mism = int((ra ^ ma).sum())
    cdiff = np.abs(np.array(ref)[:, :, :3].astype(int) - np.array(mine)[:, :, :3].astype(int)).max(axis=2)
    cbad = int((ra & ma & (cdiff > 40)).sum())
    h = holes(mine)
    print(f"{name:9s} silhouette mismatch vs 3D {mism:6d} px  colour mismatch {cbad:6d} px  holes {h - base_holes:+d}")
    rows.append((name, ref, mine))

# --- images
Image.fromarray(np.hstack([overlay, vis])).resize((1400, 700), Image.LANCZOS).save(os.path.join(out_dir, "check_boundaries_and_stack.png"))


def crop_around(key, half=260):
    cx, cy = pivots[key]
    x0 = int(min(max(cx - half, 0), SIZE - 2 * half))
    y0 = int(min(max(cy - half, 0), SIZE - 2 * half))
    return (x0, y0, x0 + 2 * half, y0 + 2 * half)


if cfg["layers"].get("tests") is None:  # Chlowie's fixed crops
    crops = {"head": (260, 140, 780, 660), "tail": (400, 700, 800, 980)}
else:
    crops = {k: crop_around(k) for k in pivots}
strip = []
for name, ref, mine in rows:
    key = name.split("_")[0]
    box = crops[key]
    bg = Image.new("RGBA", (SIZE, SIZE), (251, 244, 232, 255))
    a = Image.alpha_composite(bg, ref).crop(box).resize((340, 340), Image.LANCZOS)
    b = Image.alpha_composite(bg, mine).crop(box).resize((340, 340), Image.LANCZOS)
    strip.append(np.hstack([np.array(a.convert("RGB")), np.array(b.convert("RGB"))]))
if len(strip) % 2:
    strip.append(np.zeros_like(strip[0]))
Image.fromarray(np.vstack([np.hstack(strip[i:i + 2]) for i in range(0, len(strip), 2)])).save(os.path.join(out_dir, "check_motion_3d_vs_layers.png"))
if tail_pivot_bone is not None and "tail_p25" in tests:
    root_rows = []
    bg = Image.new("RGBA", (SIZE, SIZE), (251, 244, 232, 255))
    for label, piv in (("bone", tail_pivot_bone), ("contact", tail_pivot_contact)):
        pivots["tail"] = piv
        tiles = []
        for ang in (25, -25):
            ref = load(f"tail_{'p' if ang > 0 else 'm'}25_color.png")
            mine = build({"tail": ang})
            box = (420, 640, 860, 980)
            tiles += [np.array(Image.alpha_composite(bg, ref).crop(box).resize((330, 255), Image.LANCZOS).convert("RGB")),
                      np.array(Image.alpha_composite(bg, mine).crop(box).resize((330, 255), Image.LANCZOS).convert("RGB"))]
        root_rows.append(np.hstack(tiles))
    Image.fromarray(np.vstack(root_rows)).save(os.path.join(out_dir, "check_tail_root.png"))
    pivots["tail"] = tail_pivot_contact
json.dump({k: list(v) for k, v in pivots.items()}, open(os.path.join(out_dir, "pivots_render_px.json"), "w"))
print("images written")
