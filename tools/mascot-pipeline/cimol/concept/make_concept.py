"""Cimol: the tiny round one, a big head on a small body, with a curly tail. Golden like the snack she is named after.

Run: python make_concept.py   (see ../../concept_tools.py for what it writes)
"""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
from concept_tools import SHADING, build, fur_defs, tube, wrap  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
GOLD = dict(body=("#FFF0BF", "#F4D58D", "#D2AC55"), limb=("#FFF3C9", "#F0CE84", "#CFA650"), ear=("#F6DC9A", "#E9C677", "#C79F4B"))
TAIL = "M640 812 C770 835 860 765 828 688 C806 633 742 638 748 690"
EAR_L = "M300 292 L335 160 L424 232 Z"
EAR_R = "M724 292 L689 160 L600 232 Z"


def make_svg(color, dx, dy):
    pal = GOLD if color else SHADING
    defs = fur_defs("", pal["body"], pal["limb"], pal["ear"])
    tail_in, tail_out = (("#F0CE84", "#B98A3A") if color else ("#FFF6EC", "#DCC9B0"))
    p = [tube(TAIL, 44, tail_in, tail_out)]
    p += [
        f'<path d="{EAR_L}" fill="url(#ear)" stroke="url(#ear)" stroke-width="38"/>',
        f'<path d="{EAR_R}" fill="url(#ear)" stroke="url(#ear)" stroke-width="38"/>',
    ]
    if color:
        p += [
            '<path d="M330 262 L342 200 L392 238 Z" fill="#F3B9A8" stroke="#F3B9A8" stroke-width="12"/>',
            '<path d="M694 262 L682 200 L632 238 Z" fill="#F3B9A8" stroke="#F3B9A8" stroke-width="12"/>',
        ]
    p += [
        '<ellipse cx="440" cy="896" rx="64" ry="40" fill="url(#limb)"/><ellipse cx="584" cy="896" rx="64" ry="40" fill="url(#limb)"/>',
        '<circle cx="512" cy="742" r="150" fill="url(#fur)"/>',
        '<circle cx="512" cy="430" r="245" fill="url(#fur)"/>',
    ]
    if color:
        p += [
            '<ellipse cx="372" cy="500" rx="48" ry="32" fill="#F6A9A0" opacity="0.85"/><ellipse cx="652" cy="500" rx="48" ry="32" fill="#F6A9A0" opacity="0.85"/>',
            '<ellipse cx="440" cy="425" rx="32" ry="46" fill="#3A2E3F"/><ellipse cx="584" cy="425" rx="32" ry="46" fill="#3A2E3F"/>',
            '<circle cx="451" cy="405" r="12" fill="#fff"/><circle cx="595" cy="405" r="12" fill="#fff"/>',
            '<ellipse cx="512" cy="522" rx="26" ry="22" fill="#D9566B" stroke="#3A2E3F" stroke-width="6"/>',
            '<ellipse cx="512" cy="760" rx="95" ry="85" fill="#FFF4D2" opacity="0.8"/>',
        ]
    return wrap("".join(p), defs, dx, dy)


build("cimol", make_svg, HERE)
