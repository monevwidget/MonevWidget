"""Bleki: the slim black cat who acts mysterious but is a scaredy-cat, with a tail shaped like a question mark.

The shading-only input is cream-white like the others: the colour is painted later, so Hunyuan sees only the shape.
Run: python make_concept.py   (see ../../concept_tools.py for what it writes)
"""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
from concept_tools import SHADING, build, fur_defs, tube, wrap  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
DARK = dict(body=("#3E4560", "#1E2230", "#0F121C"), limb=("#3E4560", "#222637", "#12151F"), ear=("#343A55", "#1C2030", "#0E111A"))
TAIL = "M592 792 C742 802 802 642 742 562 C702 508 642 542 668 588"
EAR_L = "M322 306 L362 120 L462 238 Z"
EAR_R = "M638 306 L598 120 L498 238 Z"


def make_svg(color, dx, dy):
    pal = DARK if color else SHADING
    defs = fur_defs("", pal["body"], pal["limb"], pal["ear"])
    t_in, t_out = (("#222637", "#0A0C14") if color else ("#FFF6EC", "#DCC9B0"))
    p = [tube(TAIL, 44, t_in, t_out)]
    p += [
        f'<path d="{EAR_L}" fill="url(#ear)" stroke="url(#ear)" stroke-width="38"/>',
        f'<path d="{EAR_R}" fill="url(#ear)" stroke="url(#ear)" stroke-width="38"/>',
    ]
    if color:
        p += [
            '<path d="M356 282 L368 178 L432 250 Z" fill="#3A4060" stroke="#3A4060" stroke-width="12"/>',
            '<path d="M604 282 L592 178 L528 250 Z" fill="#3A4060" stroke="#3A4060" stroke-width="12"/>',
        ]
    p += [
        '<ellipse cx="424" cy="888" rx="54" ry="36" fill="url(#limb)"/><ellipse cx="536" cy="888" rx="54" ry="36" fill="url(#limb)"/>',
        '<ellipse cx="480" cy="680" rx="126" ry="204" fill="url(#fur)"/>',
        '<circle cx="480" cy="382" r="166" fill="url(#fur)"/>',
    ]
    if color:
        p += [
            '<ellipse cx="420" cy="380" rx="44" ry="56" fill="#FFD43B"/><ellipse cx="540" cy="380" rx="44" ry="56" fill="#FFD43B"/>',
            '<ellipse cx="420" cy="380" rx="11" ry="40" fill="#1E2230"/><ellipse cx="540" cy="380" rx="11" ry="40" fill="#1E2230"/>',
            '<circle cx="404" cy="356" r="11" fill="#fff"/><circle cx="524" cy="356" r="11" fill="#fff"/>',
            '<path d="M462 462 q18 14 36 0" stroke="#8E95B0" stroke-width="8" fill="none"/>',
            '<path d="M350 270 A166 166 0 0 1 430 226" stroke="#4A5578" stroke-width="12" fill="none"/>',
        ]
    return wrap("".join(p), defs, dx, dy)


build("bleki", make_svg, HERE)
