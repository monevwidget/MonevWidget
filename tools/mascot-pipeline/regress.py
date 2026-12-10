"""Regression gates for the shared pipeline scripts: run after ANY change to render_character.py, compose_character.py or
layers_build.py. Both must report IDENTICAL.

Run: python regress.py [chlowie] [moci]      (no argument runs both; about three minutes in all)

moci     re-renders the five still poses of Moci from _work/moci/moci_rigged.blend with the current scripts into
         _work/regress_moci/ and compares the decoded pixels of all 15 WebP files with moci/sprites/ (legacy stroke mode).
chlowie  re-renders Chlowie's layers the way they were first shipped (rest pose only, so the camera frames the cat alone, and
         `layers_build.py --no-front`) into _work/regress_chlowie/ and compares the eight WebP files with chlowie/layers/.
         layers_run.py frames the layers like the stills instead, so it does NOT reproduce these files; this gate does.
"""
import json
import os
import shutil
import subprocess
import sys

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
BLENDER = r"M:\Apps\Blender\blender.exe"
PY = sys.executable


def run(cmd, log):
    with open(log, "w", encoding="utf-8") as fh:
        subprocess.run(cmd, check=True, stdout=fh, stderr=subprocess.STDOUT, cwd=HERE)


def worst_difference(pairs):
    worst = 0
    for a_path, b_path in pairs:
        a = np.array(Image.open(a_path).convert("RGBA")).astype(int)
        b = np.array(Image.open(b_path).convert("RGBA")).astype(int)
        worst = max(worst, 999 if a.shape != b.shape else int(np.abs(a - b).max()))
    return worst


def fresh(path):
    shutil.rmtree(path, ignore_errors=True)
    os.makedirs(path)
    return path


def moci():
    work = fresh(os.path.join(HERE, "_work", "regress_moci"))
    blend = os.path.join(HERE, "_work", "moci", "moci_rigged.blend")
    cfg = os.path.join(HERE, "characters", "moci.json")
    run([BLENDER, "-b", "--factory-startup", blend, "--python", os.path.join(HERE, "blender", "render_character.py"), "--", cfg, os.path.join(work, "render")], os.path.join(work, "render.log"))
    run([PY, os.path.join(HERE, "compose_character.py"), cfg, os.path.join(work, "render"), os.path.join(work, "sprites")], os.path.join(work, "compose.log"))
    names = sorted(f for f in os.listdir(os.path.join(HERE, "moci", "sprites")) if f.endswith(".webp"))
    diff = worst_difference((os.path.join(HERE, "moci", "sprites", f), os.path.join(work, "sprites", f)) for f in names)
    print(f"moci: {len(names)} files, {'IDENTICAL' if diff == 0 else f'DIFFERS (max {diff})'}")
    return diff == 0


def chlowie():
    work = fresh(os.path.join(HERE, "_work", "regress_chlowie"))
    cfg = json.load(open(os.path.join(HERE, "characters", "chlowie.json"), encoding="utf-8"))
    cfg["poses"] = {"rest": {}}
    ref = os.path.join(work, "ref.json")
    json.dump(cfg, open(ref, "w", encoding="utf-8"), indent=1)
    blend = os.path.join(HERE, "_work", "chlowie", "chlowie_rigged.blend")
    run([BLENDER, "-b", "--factory-startup", blend, "--python", os.path.join(HERE, "blender", "render_character.py"), "--", ref, os.path.join(work, "render"), "--layers"], os.path.join(work, "render.log"))
    run([PY, os.path.join(HERE, "layers_build.py"), ref, os.path.join(work, "render"), os.path.join(work, "build"), "--no-front"], os.path.join(work, "build.log"))
    pairs = []
    for part in ("body", "head", "tail"):
        pairs.append((f"chlowie_layer_{part}.webp", f"chlowie_layers_{part}_512.webp"))
    for face in ("alert", "expired", "happy", "revision", "sleep"):
        pairs.append((f"chlowie_face_{face}.webp", f"chlowie_layers_face_{face}_512.webp"))
    diff = worst_difference((os.path.join(HERE, "chlowie", "layers", a), os.path.join(work, "build", "sprites", b)) for a, b in pairs)
    print(f"chlowie: {len(pairs)} files, {'IDENTICAL' if diff == 0 else f'DIFFERS (max {diff})'}")
    return diff == 0


if __name__ == "__main__":
    gates = sys.argv[1:] or ["chlowie", "moci"]
    results = [{"moci": moci, "chlowie": chlowie}[g]() for g in gates]
    sys.exit(0 if all(results) else 1)
