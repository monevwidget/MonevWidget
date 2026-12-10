"""Load a character config for the Blender scripts.

Run a Blender script as: blender -b --factory-startup [<rig.blend>] --python <script> -- <config.json> <out_dir>
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))


def load():
    args = sys.argv[sys.argv.index("--") + 1 :]
    with open(os.path.abspath(args[0]), encoding="utf-8") as fh:
        cfg = json.load(fh)
    cfg["_args"] = args[1:]
    cfg["_root"] = ROOT
    return cfg
