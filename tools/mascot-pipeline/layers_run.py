"""Run the layered-parts pipeline for one cat: render, check, build, preview (and export).

Run: python layers_run.py <name> [render|render-fast] [check] [build] [preview] [export]   (no stage = render check build preview)
render-fast renders only the rest pose and the layers, enough to tune the membership rules.
Work goes to _work/layers_<name>/ (gitignored). `export` copies the finished sprites to <name>/layers/ and into
app/src/main/res/drawable-nodpi under the names the app uses (<name>_layer_<part>.webp, <name>_face_<expression>.webp).

What it adds to characters/<name>.json before calling the stage scripts (written to _work/layers_<name>/ref_config.json):
  - the still poses plus "rest" and two reference poses per joint (+- layers.ranges degrees), so the camera frames the cat
    exactly like the stills (same pixel size, same line weight) and layers_check.py can compare against the real 3D pose;
  - layers.tests, the matching list of checks;
  - layers.stroke, the line weight of the stills (union bounding box of the still renders / reference_extent), unless the
    config sets one.
Config layers.reference {joint: {"bone": name, "axis": [x, y, z]}} says how a joint turns in 3D (rotation in the bone's own axes;
vertical bones turn about local z, diagonal ones about local x); layers.ranges {joint: degrees} the swing to test.
"""
import json
import os
import subprocess
import sys

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
BLENDER = r"M:\Apps\Blender\blender.exe"
RES = os.path.abspath(os.path.join(HERE, "..", "..", "app", "src", "main", "res", "drawable-nodpi"))

name = sys.argv[1]
stages = [a for a in sys.argv[2:] if not a.startswith("--")] or ["render", "check", "build", "preview"]
cfg_path = os.path.join(HERE, "characters", f"{name}.json")
cfg = json.load(open(cfg_path, encoding="utf-8"))
work = os.path.join(HERE, "_work", f"layers_{name}")
os.makedirs(work, exist_ok=True)
render_dir, check_dir, build_dir, preview_dir = (os.path.join(work, d) for d in ("render", "check", "build", "preview"))
ref_path = os.path.join(work, "ref_config.json")


def static_stroke_scale():
    """The scale compose_character.py computes for the still sprites of this cat."""
    stroke = cfg.get("stroke", {})
    if stroke.get("mode") == "legacy":
        return {"mode": "legacy"}
    boxes = []
    for pose in cfg["poses"]:
        im = Image.open(os.path.join(HERE, "_work", name, "render", f"{pose}_color.png")).convert("RGBA")
        a = im.getchannel("A").point(lambda v: 255 if v > 127 else 0)
        boxes.append(a.getbbox())
    extent = max(max(b[2] for b in boxes) - min(b[0] for b in boxes), max(b[3] for b in boxes) - min(b[1] for b in boxes))
    return {"mode": "fixed", "scale": round(extent / float(stroke["reference_extent"]), 4)}


def build_ref():
    ref = json.loads(json.dumps(cfg))
    lay = ref["layers"]
    ranges = lay.get("ranges", {})
    ref["poses"] = {"rest": {}, **cfg["poses"]}
    tests = {}
    for joint, how in lay.get("reference", {}).items():
        deg = ranges[joint]
        for sign, tag in ((1, "p"), (-1, "m")):
            label = f"{joint}_{tag}{deg}"
            rot = [a * deg * sign for a in how["axis"]]
            ref["poses"][label] = {how["bone"]: [[0, 0, 0], rot, [1, 1, 1]]}
            tests[label] = {joint: deg * sign}
    lay["tests"] = tests
    lay.setdefault("stroke", static_stroke_scale())
    lay.setdefault("sizes", [512])
    json.dump(ref, open(ref_path, "w", encoding="utf-8"), indent=1)
    return ref


def run(cmd):
    print(">", " ".join(cmd), flush=True)
    subprocess.run(cmd, check=True)


ref = build_ref()
print("stroke", ref["layers"]["stroke"], "tests", list(ref["layers"]["tests"]))
py = sys.executable
if "render" in stages or "render-fast" in stages:
    blend = os.path.join(HERE, "_work", name, f"{name}_rigged.blend")
    run([BLENDER, "-b", "--factory-startup", blend, "--python", os.path.join(HERE, "blender", "render_character.py"), "--", ref_path, render_dir, "--layers"] + (["--layers-only"] if "render-fast" in stages else []))
if "check" in stages:
    run([py, os.path.join(HERE, "layers_check.py"), ref_path, render_dir, check_dir])
if "build" in stages:
    cmd = [py, os.path.join(HERE, "layers_build.py"), ref_path, render_dir, build_dir]
    if not ref["layers"].get("front"):
        cmd.append("--no-front")
    run(cmd)
if "preview" in stages:
    run([py, os.path.join(HERE, "layers_preview.py"), build_dir, preview_dir])
if "export" in stages:
    spec = json.load(open(os.path.join(build_dir, "layers.json"), encoding="utf-8"))
    out_dir = os.path.join(HERE, name, "layers")
    os.makedirs(out_dir, exist_ok=True)
    copies = {f"{name}_layers_{part}_512.webp": f"{name}_layer_{part}.webp" for part in spec["order"]}
    copies.update({f"{name}_layers_face_{f}_512.webp": f"{name}_face_{f}.webp" for f in spec["faces"]})
    total = 0
    for src, dst in copies.items():
        data = open(os.path.join(build_dir, "sprites", src), "rb").read()
        total += len(data)
        for folder in (out_dir, RES):
            open(os.path.join(folder, dst), "wb").write(data)
    json.dump(spec, open(os.path.join(out_dir, "layers.json"), "w", encoding="utf-8"), indent=1)
    print(f"exported {len(copies)} files, {total} bytes, to {out_dir} and the app resources")
