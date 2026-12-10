"""Turn Blender's toon colour and depth renders into finished 2D sprites: outline, 2D face, sizes, contact sheets.

Run (system Python with numpy, Pillow, opencv): python compose_character.py <config.json> <render_dir> <out_dir>

Outline = silhouette ring + lines where depth jumps (feet over body, ears behind head). The face is drawn here, not
modelled, at anchors that Blender measured on the posed mesh, so each pose can have its own expression.

Line weight (config "stroke"):
  mode "legacy"        Moci's original behaviour: face strokes follow the face stretch, outline fixed at 9 and 3 px.
  mode "match_extent"  every stroke scales with the cat's size in the render (union bbox of all poses divided by
                       reference_extent), so after the final crop and downscale all cats have the same line weight.
Face size (config "face"): rest_gap and rest_eye_mouth in render px (default: measured from the rest pose anchors),
and scale, a multiplier on the whole face.
"""
import json
import math
import os
import sys

import cv2
import numpy as np
from PIL import Image, ImageDraw

with open(sys.argv[1], encoding="utf-8") as fh:
    cfg = json.load(fh)
render_dir, out_dir = sys.argv[2], sys.argv[3]
os.makedirs(out_dir, exist_ok=True)
NAME = cfg["name"]

INK = (58, 46, 63, 255)
PINK_MOUTH = (217, 86, 107, 255)
WHITE = (255, 255, 255, 255)
SIDE = 1024
SIL_PX = 9  # silhouette outline width at 1024, for a cat at the reference size
LINE_PX = 3  # interior line width at 1024
DEPTH_JUMP = 0.007  # normalised depth difference that counts as an edge (0.01 = 1 cm)
SMALL_BOOST = cfg.get("small_boost", 1.6)  # the 256 px export is shown at 130 to 200 px (widget), so strokes get thicker
DESATURATE = cfg.get("desaturate", {})  # pose -> how far toward grey the body goes
STROKE = cfg.get("stroke", {"mode": "match_extent"})
LEGACY = STROKE.get("mode") == "legacy"
FACE = cfg.get("face", {})
DISC = tuple(cfg.get("widget", {}).get("disc", [251, 244, 232])) + (255,)
SIZES = cfg.get("sizes", [512, 256])  # layer builds only need 512; the 256 and widget exports are for the still poses
PAD = cfg.get("pad", 12)  # room around the cat in the crop


def _rgba(value, default):
    return tuple(value) + (255,) if value is not None else default


# Dark cats need light lines: "ink" is the outline colour, face.line the colour of face strokes, face.eye_fill the
# eye colour and face.pupil an optional slit pupil. Without them everything stays the dark ink.
OUTLINE = _rgba(cfg.get("ink"), INK)
LINE = _rgba(FACE.get("line"), INK)
EYE = _rgba(FACE.get("eye_fill"), INK)
PUPIL = _rgba(FACE.get("pupil"), None)
PUPIL_SIZE = FACE.get("pupil_size", [6, 28])  # rx, ry in the units of the alert eye; the revision eye is a little smaller
MOUTH = _rgba(FACE.get("mouth"), LINE)  # the mouth can differ from the eye lines (a white muzzle needs a dark mouth)

anchors = json.load(open(os.path.join(render_dir, "anchors.json"), encoding="utf-8"))
rest_anchors = anchors.pop("_rest")
poses = list(anchors.keys())

if "rest_gap" in FACE:
    REST_EYE_GAP = float(FACE["rest_gap"])
else:
    REST_EYE_GAP = rest_anchors["eyeR"][0] - rest_anchors["eyeL"][0]
if "rest_eye_mouth" in FACE:
    REST_EYE_MOUTH = float(FACE["rest_eye_mouth"])
else:
    REST_EYE_MOUTH = rest_anchors["mouth"][1] - (rest_anchors["eyeL"][1] + rest_anchors["eyeR"][1]) / 2
FACE_SCALE = FACE.get("scale", 1.0)


def kernel(px):
    return cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (2 * px + 1, 2 * px + 1))


def load_render(pose):
    color = cv2.imread(os.path.join(render_dir, f"{pose}_color.png"), cv2.IMREAD_UNCHANGED)
    depth = cv2.imread(os.path.join(render_dir, f"{pose}_depth.png"), cv2.IMREAD_UNCHANGED)
    color_rgba = cv2.cvtColor(color, cv2.COLOR_BGRA2RGBA)
    amount = DESATURATE.get(pose, 0.0)
    if amount:
        rgb = color_rgba[:, :, :3].astype(np.float32)
        grey = (rgb * np.array([0.30, 0.59, 0.11], np.float32)).sum(axis=2, keepdims=True) * np.array([0.97, 0.99, 1.04], np.float32)
        color_rgba[:, :, :3] = np.clip(rgb * (1 - amount) + grey * amount, 0, 255).astype(np.uint8)
    return color_rgba, depth[:, :, 2].astype(np.float32) / 65535.0  # BGRA: channel 2 is red


renders = {p: load_render(p) for p in poses}

# The framing must hold every pose: an opaque pixel on the border means the camera cut the cat off.
for p, (rgba, _) in renders.items():
    a = rgba[:, :, 3]
    if a[0].any() or a[-1].any() or a[:, 0].any() or a[:, -1].any():
        raise SystemExit(f"pose {p} touches the render border: widen the camera")

boxes0 = [b for b in (Image.fromarray(rgba[:, :, 3]).point(lambda v: 255 if v > 127 else 0).getbbox() for rgba, _ in renders.values()) if b]
extent = max(max(b[2] for b in boxes0) - min(b[0] for b in boxes0), max(b[3] for b in boxes0) - min(b[1] for b in boxes0))
if LEGACY:
    STROKE_SCALE = 1.0
elif STROKE.get("mode") == "fixed":
    STROKE_SCALE = float(STROKE["scale"])
else:
    STROKE_SCALE = extent / float(STROKE["reference_extent"])
print(f"extent {extent}px, stroke scale {STROKE_SCALE:.3f}, face gap {REST_EYE_GAP:.1f} eye-mouth {REST_EYE_MOUTH:.1f}")


def outline_layer(color_rgba, depth, boost=1.0):
    sil = int(round(SIL_PX * boost * STROKE_SCALE))
    line = max(1, int(round(LINE_PX * boost * STROKE_SCALE)))
    alpha = color_rgba[:, :, 3]
    inside = (alpha > 127).astype(np.uint8)
    ring = cv2.dilate(inside, kernel(sil)) - inside

    # depth jumps between neighbouring covered pixels, away from the silhouette where the ring already draws
    d = depth.astype(np.float32)
    jump = np.zeros_like(inside)
    for dx, dy in ((1, 0), (0, 1), (1, 1), (1, -1)):
        shifted = np.roll(np.roll(d, dy, axis=0), dx, axis=1)
        covered = np.roll(np.roll(inside, dy, axis=0), dx, axis=1) & inside
        jump |= ((np.abs(d - shifted) > DEPTH_JUMP) & (covered > 0)).astype(np.uint8)
    core = cv2.erode(inside, kernel(sil // 2 + 2))
    jump = jump & core
    # drop specks: real contour lines are long, noise is a few pixels
    n, lab, stats, _ = cv2.connectedComponentsWithStats(jump, connectivity=8)
    keep = np.zeros(n, dtype=bool)
    keep[1:] = stats[1:, cv2.CC_STAT_AREA] >= int(60 * STROKE_SCALE ** 2)
    jump = cv2.dilate(keep[lab].astype(np.uint8), kernel(line // 2))
    return ring, jump


def draw_face(pose, pts, boost=1.0):
    """Draw eyes and mouth on a 2x layer, then shrink to SIDE for clean edges. boost thickens strokes."""
    pose = cfg.get("pose_expression", {}).get(pose, pose)  # a frame of a loop can borrow another pose's face
    if pose == "none":  # a body part layer carries no face
        return Image.new("RGBA", (SIDE, SIDE), (0, 0, 0, 0))
    k = 2
    layer = Image.new("RGBA", (SIDE * k, SIDE * k), (0, 0, 0, 0))
    g = ImageDraw.Draw(layer)
    eL, eR, mo = pts["eyeL"], pts["eyeR"], pts["mouth"]
    sx = (eR[0] - eL[0]) / REST_EYE_GAP * FACE_SCALE
    sy = ((mo[1] - (eL[1] + eR[1]) / 2) / REST_EYE_MOUTH) * FACE_SCALE

    def P(x, y):
        return (x * k, y * k)

    def dot(cx, cy, rx, ry, fill):
        g.ellipse([P(cx - rx * sx, cy - ry * sy), P(cx + rx * sx, cy + ry * sy)], fill=fill)

    def w_line(base):  # stroke width of a straight line, at the 2x layer
        return int(base * boost * k * (sx if LEGACY else STROKE_SCALE))

    def stroke_arc(cx, cy, w, h, start, end, width, color=None):
        bbox = [P(cx - w * sx, cy - h * sy), P(cx + w * sx, cy + h * sy)]
        factor = (sx + sy) / 2 if LEGACY else STROKE_SCALE
        g.arc(bbox, start, end, fill=color or LINE, width=int(width * boost * k * factor))

    def cap(cx, cy, base_r):
        r = base_r * (sx if LEGACY else STROKE_SCALE) * boost
        g.ellipse([P(cx - r, cy - r), P(cx + r, cy + r)], fill=LINE)

    if pose == "alert":
        for cx, cy in (eL, eR):
            dot(cx, cy, 25, 38, EYE)
            if PUPIL:
                dot(cx, cy, PUPIL_SIZE[0], PUPIL_SIZE[1], PUPIL)
            dot(cx + 8 * sx, cy - 14 * sy, 9, 9, WHITE)
            dot(cx - 8 * sx, cy + 13 * sy, 4, 4, WHITE)
        # worried brows, slanting up toward the middle
        for cx, cy, s in ((eL[0], eL[1], 1), (eR[0], eR[1], -1)):
            x0, y0 = cx - s * 34 * sx, cy - 58 * sy
            x1, y1 = cx + s * 16 * sx, cy - 70 * sy
            g.line([P(x0, y0), P(x1, y1)], fill=LINE, width=w_line(8))
        dot(mo[0], mo[1] + 6 * sy, 8, 11, MOUTH)
    elif pose == "happy":
        for cx, cy in (eL, eR):
            stroke_arc(cx, cy + 14 * sy, 30, 26, 200, 340, 10)
            cap(cx - 28 * sx, cy + 8 * sy, 5)
            cap(cx + 28 * sx, cy + 8 * sy, 5)
        g.pieslice([P(mo[0] - 24 * sx, mo[1] - 22 * sy), P(mo[0] + 24 * sx, mo[1] + 22 * sy)], 0, 180, fill=PINK_MOUTH)
        stroke_arc(mo[0], mo[1], 24, 22, 0, 180, 7, MOUTH)
        g.line([P(mo[0] - 24 * sx, mo[1]), P(mo[0] + 24 * sx, mo[1])], fill=MOUTH, width=w_line(7))
    elif pose == "revision":
        for cx, cy in (eL, eR):
            dot(cx, cy, 22, 32, EYE)
            if PUPIL:
                dot(cx, cy, PUPIL_SIZE[0] * 0.88, PUPIL_SIZE[1] * 0.86, PUPIL)
            dot(cx + 7 * sx, cy - 12 * sy, 8, 8, WHITE)
        # one brow low and flat, one raised: unsure
        bw = w_line(8)
        g.line([P(eL[0] - 30 * sx, eL[1] - 52 * sy), P(eL[0] + 16 * sx, eL[1] - 46 * sy)], fill=LINE, width=bw)
        g.line([P(eR[0] - 16 * sx, eR[1] - 74 * sy), P(eR[0] + 30 * sx, eR[1] - 64 * sy)], fill=LINE, width=bw)
        wave = [P(mo[0] - 24 * sx + i * 4 * sx, mo[1] + 6 * sy * math.sin(i * 0.9)) for i in range(13)]
        g.line(wave, fill=MOUTH, width=w_line(7), joint="curve")
        drop = (154, 215, 240, 255)
        dx, dy = eR[0] + 52 * sx, eR[1] - 34 * sy
        g.ellipse([P(dx - 9 * sx, dy), P(dx + 9 * sx, dy + 22 * sy)], fill=drop)
        g.polygon([P(dx, dy - 14 * sy), P(dx - 8 * sx, dy + 6 * sy), P(dx + 8 * sx, dy + 6 * sy)], fill=drop)
    elif pose == "expired":
        lw = w_line(10)
        # heavy-lidded eyes, the outer end lower
        g.line([P(eL[0] - 28 * sx, eL[1] + 8 * sy), P(eL[0] + 28 * sx, eL[1] - 2 * sy)], fill=LINE, width=lw)
        g.line([P(eR[0] - 28 * sx, eR[1] - 2 * sy), P(eR[0] + 28 * sx, eR[1] + 8 * sy)], fill=LINE, width=lw)
        g.line([P(mo[0] - 14 * sx, mo[1] + 4 * sy), P(mo[0] + 14 * sx, mo[1] + 4 * sy)], fill=MOUTH, width=w_line(7))
    else:  # sleep
        for cx, cy in (eL, eR):
            stroke_arc(cx, cy - 6 * sy, 30, 22, 25, 155, 9)
            cap(cx - 27 * sx, cy + 2 * sy, 4.5)
            cap(cx + 27 * sx, cy + 2 * sy, 4.5)
        stroke_arc(mo[0] - 6 * sx, mo[1], 7, 6, 10, 170, 6, MOUTH)
        stroke_arc(mo[0] + 6 * sx, mo[1], 7, 6, 10, 170, 6, MOUTH)
    return layer.resize((SIDE, SIDE), Image.LANCZOS)


def compose(pose, boost=1.0):
    color_rgba, depth_n = renders[pose]
    ring, jump = outline_layer(color_rgba, depth_n, boost)
    if pose in cfg.get("no_outline", []):  # a layer that only repeats pixels of another one (see layers_build.py)
        ring, jump = np.zeros_like(ring), np.zeros_like(jump)
    if pose in cfg.get("no_depth_lines", []):  # keep the silhouette ring, drop interior lines (a hidden base makes false depth jumps)
        jump = np.zeros_like(jump)
    base = Image.fromarray(color_rgba)

    sheet = Image.new("RGBA", (SIDE, SIDE), (0, 0, 0, 0))
    ring_img = np.zeros((SIDE, SIDE, 4), np.uint8)
    ring_img[ring > 0] = OUTLINE
    sheet.alpha_composite(Image.fromarray(ring_img))
    sheet.alpha_composite(base)
    line_img = np.zeros((SIDE, SIDE, 4), np.uint8)
    line_img[jump > 0] = OUTLINE
    sheet.alpha_composite(Image.fromarray(line_img))
    sheet.alpha_composite(draw_face(pose, anchors[pose], boost))
    return sheet


full = {p: compose(p) for p in poses}
full_small = {p: compose(p, SMALL_BOOST) for p in poses} if 256 in SIZES else {}

# Same crop for every pose so sprites line up when the app swaps them.
boxes = [im.getbbox() for im in full.values()]
x0 = min(b[0] for b in boxes)
y0 = min(b[1] for b in boxes)
x1 = max(b[2] for b in boxes)
y1 = max(b[3] for b in boxes)
pad = PAD
box = (max(0, x0 - pad), max(0, y0 - pad), min(SIDE, x1 + pad), min(SIDE, y1 + pad))
w, h = box[2] - box[0], box[3] - box[1]
side = max(w, h)
print(f"crop box {box}, square side {side}")
json.dump({"box": list(box), "w": w, "h": h, "side": side}, open(os.path.join(out_dir, "layout.json"), "w", encoding="utf-8"))


def squares(images):
    out = {}
    for p, im in images.items():
        sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
        sq.alpha_composite(im.crop(box), ((side - w) // 2, (side - h) // 2))
        out[p] = sq
    return out


# Both exports use the crop measured on the normal-weight art, so the two sizes frame the cat identically.
sprites = squares(full)
sprites_small = squares(full_small) if full_small else {}

sizes = {}
for p in poses:
    for px_size, source in ((512, sprites), (256, sprites_small)):
        if px_size not in SIZES:
            continue
        im = source[p].resize((px_size, px_size), Image.LANCZOS)
        png_path = os.path.join(out_dir, f"{NAME}_{p}_{px_size}.png")
        webp_path = os.path.join(out_dir, f"{NAME}_{p}_{px_size}.webp")
        im.save(png_path, optimize=True)
        im.save(webp_path, "WEBP", quality=90, method=6)
        sizes[f"{p}_{px_size}"] = (os.path.getsize(png_path), os.path.getsize(webp_path))
    # Widget version: the thick-stroke art on a disc. The widget tints its own surface, so the cat brings its ground.
    if 256 not in SIZES:
        continue
    disc = Image.new("RGBA", (256, 256), (0, 0, 0, 0))
    ImageDraw.Draw(disc).ellipse([0, 0, 255, 255], fill=DISC)
    disc.alpha_composite(sprites_small[p].resize((220, 220), Image.LANCZOS), (18, 18))
    widget_path = os.path.join(out_dir, f"{NAME}_{p}_widget_256.webp")
    disc.save(widget_path, "WEBP", quality=90, method=6)
    sizes[f"{p}_widget_256"] = (0, os.path.getsize(widget_path))

print("bytes png / webp per sprite:")
for key, (a, b) in sizes.items():
    print(f"  {key}: {a:7d} / {b:7d}")
total512 = sum(b for key, (a, b) in sizes.items() if key.endswith("512"))
total256 = sum(b for key, (a, b) in sizes.items() if key.endswith("_256") and "widget" not in key)
total_widget = sum(b for key, (a, b) in sizes.items() if "widget" in key)
print(f"WebP total, {len(poses)} poses: 512px {total512 / 1024:.1f} KB, 256px {total256 / 1024:.1f} KB, widget disc {total_widget / 1024:.1f} KB")

# Contact sheets on light and dark backgrounds, and the widget sizes on the widget colours
for sheet_name, bg in (("light", (251, 244, 232, 255)), ("dark", (28, 24, 32, 255))):
    sheet = Image.new("RGBA", (512 * len(poses), 512), bg)
    for i, p in enumerate(poses):
        sheet.alpha_composite(sprites[p].resize((512, 512), Image.LANCZOS), (i * 512, 0))
    sheet.convert("RGB").save(os.path.join(out_dir, f"contact_{sheet_name}.png"))
