"""Supri: the tall, earnest tuxedo cat with big ears and a little tie.

The tie is real geometry (a knot and a blade). The tuxedo markings, the white muzzle and the face exist only in the
colour reference; the shading-only input has none of them.
Run: python make_concept.py   (see ../../concept_tools.py for what it writes)
"""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
from concept_tools import SHADING, build, fur_defs, tube, wrap  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
INK = dict(body=("#4A4F66", "#2A2D3E", "#171A26"), limb=("#4A4F66", "#2E3144", "#1A1D2A"), ear=("#3C4058", "#252838", "#151823"))
TAIL = "M640 770 C730 780 760 690 728 626"
EAR_L = "M358 330 L352 100 L498 232 Z"
EAR_R = "M666 330 L672 100 L526 232 Z"


def make_svg(color, dx, dy):
    pal = INK if color else SHADING
    defs = fur_defs("", pal["body"], pal["limb"], pal["ear"])
    tail_in, tail_out = (("#2E3144", "#10121C") if color else ("#FFF6EC", "#DCC9B0"))
    p = [tube(TAIL, 42, tail_in, tail_out)]
    p += [
        f'<path d="{EAR_L}" fill="url(#ear)" stroke="url(#ear)" stroke-width="40"/>',
        f'<path d="{EAR_R}" fill="url(#ear)" stroke="url(#ear)" stroke-width="40"/>',
    ]
    if color:
        p += [
            '<path d="M392 296 L388 176 L458 246 Z" fill="#E8A6B4" stroke="#E8A6B4" stroke-width="12"/>',
            '<path d="M632 296 L636 176 L566 246 Z" fill="#E8A6B4" stroke="#E8A6B4" stroke-width="12"/>',
        ]
    p += [
        '<ellipse cx="448" cy="874" rx="60" ry="38" fill="url(#limb)"/><ellipse cx="576" cy="874" rx="60" ry="38" fill="url(#limb)"/>',
        '<ellipse cx="512" cy="660" rx="142" ry="208" fill="url(#fur)"/>',
    ]
    if color:
        p += ['<ellipse cx="512" cy="708" rx="78" ry="142" fill="#FFFFFF" opacity="0.95"/>']
    p += ['<circle cx="512" cy="360" r="176" fill="url(#fur)"/>']
    if color:
        p += [
            '<ellipse cx="512" cy="425" rx="76" ry="58" fill="#FFFFFF"/>',
            '<ellipse cx="450" cy="352" rx="36" ry="42" fill="#FFFFFF"/><ellipse cx="574" cy="352" rx="36" ry="42" fill="#FFFFFF"/>',
            '<circle cx="456" cy="358" r="19" fill="#3A2E3F"/><circle cx="568" cy="358" r="19" fill="#3A2E3F"/>',
            '<path d="M404 302 L474 286 M620 302 L550 286" stroke="#FFFFFF" stroke-width="9" fill="none"/>',
            '<path d="M500 410 L524 410 L512 426 Z" fill="#E8A6B4"/>',
            '<path d="M488 448 Q500 436 512 448 Q524 436 536 448" stroke="#3A2E3F" stroke-width="8" fill="none"/>',
        ]
    tie_fill = "#D6453D" if color else "url(#fur)"
    tie_edge = "#8F2B26" if color else "#CDB89C"
    p += [
        f'<path d="M512 548 L498 566 L512 584 L526 566 Z" fill="{tie_fill}" stroke="{tie_edge}" stroke-width="5"/>',
        f'<path d="M512 584 L486 622 L512 716 L538 622 Z" fill="{tie_fill}" stroke="{tie_edge}" stroke-width="5"/>',
    ]
    return wrap("".join(p), defs, dx, dy)


build("supri", make_svg, HERE)
