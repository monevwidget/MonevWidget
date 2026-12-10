"""Bejo: the lucky orange cat who waves one paw, with a collar and a bell.

The raised arm, the collar and the bell are real geometry; the stripes, the white muzzle and belly and the face exist
only in the colour reference. Run: python make_concept.py   (see ../../concept_tools.py)
"""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
from concept_tools import SHADING, build, fur_defs, tube, wrap  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ORANGE = dict(body=("#F8C079", "#F2A24B", "#CC7C26"), limb=("#FAC783", "#F4A955", "#CF8030"), ear=("#F2B363", "#E59A3F", "#C47422"))
TAIL = "M310 806 C190 826 130 710 172 626"
ARM_UP = "M668 652 Q742 572 782 452"
ARM_DOWN = "M350 650 Q312 730 332 830"
EAR_L = "M312 312 L352 150 L450 246 Z"
EAR_R = "M648 312 L608 150 L510 246 Z"


def make_svg(color, dx, dy):
    pal = ORANGE if color else SHADING
    defs = fur_defs("", pal["body"], pal["limb"], pal["ear"])
    t_in, t_out = (("#F4A955", "#A9631C") if color else ("#FFF6EC", "#DCC9B0"))
    a_in, a_out = (("#F4A955", "#C47422") if color else ("#FFF6EC", "#DCC9B0"))
    p = [tube(TAIL, 48, t_in, t_out)]
    p += [
        f'<path d="{EAR_L}" fill="url(#ear)" stroke="url(#ear)" stroke-width="38"/>',
        f'<path d="{EAR_R}" fill="url(#ear)" stroke="url(#ear)" stroke-width="38"/>',
    ]
    if color:
        p += [
            '<path d="M346 282 L358 204 L416 252 Z" fill="#F7BFA8" stroke="#F7BFA8" stroke-width="12"/>',
            '<path d="M614 282 L602 204 L544 252 Z" fill="#F7BFA8" stroke="#F7BFA8" stroke-width="12"/>',
        ]
    p += [
        tube(ARM_UP, 84, a_in, a_out),
        '<circle cx="784" cy="438" r="54" fill="url(#limb)"/>',
        '<ellipse cx="390" cy="888" rx="80" ry="46" fill="url(#limb)"/><ellipse cx="570" cy="888" rx="80" ry="46" fill="url(#limb)"/>',
        '<ellipse cx="480" cy="690" rx="190" ry="215" fill="url(#fur)"/>',
        tube(ARM_DOWN, 76, a_in, a_out),
    ]
    if color:
        p += [
            '<ellipse cx="480" cy="760" rx="105" ry="120" fill="#FFE9CC" opacity="0.9"/>',
            '<path d="M340 700 q40 20 50 60 M620 700 q-40 20 -50 60" stroke="#B8651C" stroke-width="14" fill="none"/>',
        ]
    p += ['<circle cx="480" cy="372" r="172" fill="url(#fur)"/>']
    if color:
        p += [
            '<path d="M458 215 l0 50 M480 208 l0 64 M502 215 l0 50" stroke="#B8651C" stroke-width="13" fill="none"/>',
            '<ellipse cx="480" cy="440" rx="82" ry="58" fill="#FFF1DC"/>',
            '<path d="M392 372 q38 -48 76 0 M492 372 q38 -48 76 0" stroke="#3A2E3F" stroke-width="12" fill="none"/>',
            '<path d="M450 438 q30 44 60 0 z" fill="#D9566B" stroke="#3A2E3F" stroke-width="6"/>',
        ]
    gold = "#E8B53A" if color else "url(#fur)"
    gold_edge = "#9B6F10" if color else "#CDB89C"
    p += [
        f'<path d="M372 548 Q480 616 588 548" fill="none" stroke="{gold_edge}" stroke-width="46"/>',
        f'<path d="M372 548 Q480 616 588 548" fill="none" stroke="{gold}" stroke-width="32"/>',
        f'<circle cx="480" cy="598" r="30" fill="{gold}" stroke="{gold_edge}" stroke-width="6"/>',
    ]
    return wrap("".join(p), defs, dx, dy)


build("bejo", make_svg, HERE)
