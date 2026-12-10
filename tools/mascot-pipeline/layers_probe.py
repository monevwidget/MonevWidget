r"""Draw the layered cat at chosen angles, side by side, to see how a joint holds up beyond the checked range.

Run: python layers_probe.py <work_dir> <out.png> tail=46 head=0 arm=0 [ ... ]      (a lone "x" between groups starts a new panel)
Example: python layers_probe.py _work/layers_cimol/build probe.png tail=46 x tail=-46 x head=13 x head=-13
Angles are counter-clockwise degrees, the same as layers_preview.py (which this reuses for the compositing).
"""
import os
import sys

import numpy as np
from PIL import Image

target = sys.argv[2]
panels, cur = [], {}
for a in sys.argv[3:]:
    if a == "x":
        panels.append(cur)
        cur = {}
    else:
        k, v = a.split("=")
        cur[k] = float(v)
panels.append(cur)
sys.argv = ["layers_preview.py", sys.argv[1], os.path.join(sys.argv[1], "_probe_tmp")]
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "layers_preview.py"), encoding="utf-8").read().split("# --- extremes")[0]
exec(src)
row = [np.array(frame(p, size=360)) for p in panels]
Image.fromarray(np.hstack(row)).save(target)
print("saved", target)
