"""Draw Chlowie's front view twice from one set of shapes.

  chlowie_input.svg  shading only: what Hunyuan3D gets. No face marks and no colour patches, because the model turns
                     any painted mark into relief (Moci's face did). Shapes that must become geometry (bow, tail, ears,
                     paws, gaps) stay.
  chlowie_color.svg  the same shapes with calico patches, face and bow colours: the paint map and style reference.

Run: python make_concept.py   (then render each SVG to PNG with headless Chrome, see ../../README.md)
"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
DX, DY = -95, -13  # centre the whole silhouette (the tail sticks out to the right) on the 1024 canvas

TAIL = "M615 805 C790 850 910 720 862 548 C838 466 782 444 750 480"
EAR_L = "M345 330 L380 168 L475 258 Z"
EAR_R = "M679 330 L644 168 L549 258 Z"
INNER_L = "M382 296 L395 215 L452 262 Z"
INNER_R = "M642 296 L629 215 L572 262 Z"


def svg(color: bool) -> str:
    fur_ear = "url(#ear)"
    ear_r_fill = "#2A2D3E" if color else fur_ear
    tail_inner = "#F2A24B" if color else "#FFF6EC"
    tail_outer = "#B9722A" if color else "#DCC9B0"
    bow_fill = "#9B7FE0" if color else "url(#fur)"
    bow_edge = "#6F55B8" if color else "#CDB89C"

    parts = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">',
        "<defs>",
        '<radialGradient id="fur" cx="42%" cy="30%" r="80%"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.55" stop-color="#FFF6EC"/><stop offset="1" stop-color="#E4D2BC"/></radialGradient>',
        '<radialGradient id="limb" cx="45%" cy="30%" r="80%"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.6" stop-color="#FFF3E4"/><stop offset="1" stop-color="#E0CDB6"/></radialGradient>',
        '<radialGradient id="ear" cx="50%" cy="68%" r="85%"><stop offset="0" stop-color="#FFF6EC"/><stop offset="0.7" stop-color="#F1E1CC"/><stop offset="1" stop-color="#DCC7AE"/></radialGradient>',
        '<linearGradient id="belly" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#C9B49B" stop-opacity="0"/><stop offset="1" stop-color="#C9B49B" stop-opacity="0.4"/></linearGradient>',
        '<clipPath id="headClip"><circle cx="512" cy="400" r="172"/></clipPath>',
        '<clipPath id="bodyClip"><ellipse cx="512" cy="660" rx="148" ry="195"/></clipPath>',
        "</defs>",
        '<rect width="1024" height="1024" fill="#D9DDE3"/>',
        f'<g transform="translate({DX},{DY})" stroke-linejoin="round" stroke-linecap="round">',
        # tail first: it leaves the body at the hip and curls up, clear of the body and head
        f'<path d="{TAIL}" fill="none" stroke="{tail_outer}" stroke-width="56"/>',
        f'<path d="{TAIL}" fill="none" stroke="{tail_inner}" stroke-width="38"/>',
        f'<path d="{EAR_L}" fill="{fur_ear}" stroke="{fur_ear}" stroke-width="40"/>',
        f'<path d="{EAR_R}" fill="{ear_r_fill}" stroke="{ear_r_fill}" stroke-width="40"/>',
    ]
    if color:
        parts += [
            f'<path d="{INNER_L}" fill="#F6B8C6" stroke="#F6B8C6" stroke-width="14"/>',
            f'<path d="{INNER_R}" fill="#F6B8C6" stroke="#F6B8C6" stroke-width="14"/>',
        ]
    parts += [
        '<ellipse cx="400" cy="838" rx="56" ry="38" fill="url(#limb)"/>',
        '<ellipse cx="624" cy="838" rx="56" ry="38" fill="url(#limb)"/>',
        '<ellipse cx="512" cy="660" rx="148" ry="195" fill="url(#fur)"/>',
        '<ellipse cx="512" cy="660" rx="148" ry="195" fill="url(#belly)"/>',
    ]
    if color:
        parts += [
            '<g clip-path="url(#bodyClip)">',
            '<ellipse cx="440" cy="770" rx="95" ry="115" fill="#F2A24B"/>',
            '<ellipse cx="610" cy="690" rx="52" ry="85" fill="#2A2D3E"/>',
            "</g>",
        ]
    parts += [
        '<circle cx="512" cy="400" r="172" fill="url(#fur)"/>',
    ]
    if color:
        parts += [
            '<g clip-path="url(#headClip)">',
            '<ellipse cx="430" cy="318" rx="100" ry="82" fill="#F2A24B"/>',
            '<ellipse cx="612" cy="330" rx="86" ry="84" fill="#2A2D3E"/>',
            "</g>",
        ]
    parts += [
        '<ellipse cx="448" cy="866" rx="62" ry="40" fill="url(#limb)"/>',
        '<ellipse cx="576" cy="866" rx="62" ry="40" fill="url(#limb)"/>',
        f'<path d="M512 590 L428 545 L428 637 Z" fill="{bow_fill}" stroke="{bow_edge}" stroke-width="5"/>',
        f'<path d="M512 590 L596 545 L596 637 Z" fill="{bow_fill}" stroke="{bow_edge}" stroke-width="5"/>',
        f'<circle cx="512" cy="590" r="19" fill="{bow_fill}" stroke="{bow_edge}" stroke-width="5"/>',
    ]
    if color:
        parts += [
            '<ellipse cx="400" cy="462" rx="36" ry="24" fill="#F9B4C4" opacity="0.85"/>',
            '<ellipse cx="624" cy="462" rx="36" ry="24" fill="#F9B4C4" opacity="0.85"/>',
            '<ellipse cx="456" cy="412" rx="24" ry="36" fill="#3A2E3F"/>',
            '<ellipse cx="568" cy="412" rx="24" ry="36" fill="#3A2E3F"/>',
            '<circle cx="464" cy="397" r="9" fill="#FFFFFF"/><circle cx="576" cy="397" r="9" fill="#FFFFFF"/>',
            '<path d="M492 470 Q502 486 512 470 Q522 486 532 470" fill="none" stroke="#3A2E3F" stroke-width="8"/>',
        ]
    parts += ["</g>", "</svg>"]
    return "\n".join(parts)


for name, color in (("chlowie_input.svg", False), ("chlowie_color.svg", True)):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as fh:
        fh.write(svg(color))
    print("wrote", name)
