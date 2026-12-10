"""Shared helpers for the per-cat concept drawings (<name>/concept/make_concept.py).

Each cat is drawn twice from one set of shapes: a SHADING-ONLY input for Hunyuan3D (no face marks, no colour patches,
because the model turns every painted mark into relief) and a coloured reference. build() renders the shading-only
version once to find the silhouette, centres both on the 1024 canvas, and writes the SVG and PNG of each.
"""
import os
import subprocess

import numpy as np
from PIL import Image

CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"
BG = "#D9DDE3"


def fur_defs(prefix, body, limb, ear):
    """Radial gradients (light, mid, dark hex triples) for body, limbs and ears."""
    def grad(gid, cx, cy, r, colors):
        return (
            f'<radialGradient id="{prefix}{gid}" cx="{cx}%" cy="{cy}%" r="{r}%">'
            f'<stop offset="0" stop-color="{colors[0]}"/><stop offset="0.6" stop-color="{colors[1]}"/>'
            f'<stop offset="1" stop-color="{colors[2]}"/></radialGradient>'
        )
    return "".join([grad("fur", 42, 30, 80, body), grad("limb", 45, 30, 80, limb), grad("ear", 50, 68, 85, ear)])


SHADING = dict(body=("#FFFFFF", "#FFF6EC", "#E4D2BC"), limb=("#FFFFFF", "#FFF3E4", "#E0CDB6"), ear=("#FFF6EC", "#F1E1CC", "#DCC7AE"))


def tube(path, width, inner, outer):
    """A tube: a dark rim stroke with a lighter stroke on top, so it reads as round."""
    return (
        f'<path d="{path}" fill="none" stroke="{outer}" stroke-width="{width + 18}"/>'
        f'<path d="{path}" fill="none" stroke="{inner}" stroke-width="{width}"/>'
    )


def wrap(body_svg, defs, dx, dy):
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">'
        f"<defs>{defs}</defs>"
        f'<rect width="1024" height="1024" fill="{BG}"/>'
        f'<g transform="translate({dx},{dy})" stroke-linejoin="round" stroke-linecap="round">{body_svg}</g></svg>'
    )


def render_png(svg_path, png_path):
    subprocess.run(
        [CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
         "--window-size=1024,1024", f"--screenshot={png_path}", "file:///" + svg_path.replace("\\", "/")],
        check=True, capture_output=True,
    )


def silhouette(png_path):
    im = np.array(Image.open(png_path).convert("RGB")).astype(int)
    mask = np.abs(im - np.array([0xD9, 0xDD, 0xE3])).sum(axis=2) > 12
    ys, xs = np.nonzero(mask)
    return xs.min(), xs.max(), ys.min(), ys.max()


def build(name, make_svg, here):
    """make_svg(color, dx, dy) -> svg text. Writes <name>_input/color .svg and .png into `here`, centred."""
    probe_svg = os.path.join(here, f"{name}_probe.svg")
    probe_png = os.path.join(here, f"{name}_probe.png")
    open(probe_svg, "w", encoding="utf-8").write(make_svg(False, 0, 0))
    render_png(probe_svg, probe_png)
    x0, x1, y0, y1 = silhouette(probe_png)
    dx, dy = 512 - (x0 + x1) // 2, 512 - (y0 + y1) // 2
    os.remove(probe_svg)
    os.remove(probe_png)
    for color, tag in ((False, "input"), (True, "color")):
        svg_path = os.path.join(here, f"{name}_{tag}.svg")
        open(svg_path, "w", encoding="utf-8").write(make_svg(color, dx, dy))
        render_png(svg_path, os.path.join(here, f"{name}_{tag}.png"))
    x0, x1, y0, y1 = silhouette(os.path.join(here, f"{name}_input.png"))
    print(f"{name}: shift ({dx},{dy}), silhouette x[{x0},{x1}] y[{y0},{y1}]")
