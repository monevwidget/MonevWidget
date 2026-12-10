"""Draw Mbul's front view twice from one set of shapes (see chlowie/concept/make_concept.py for the reasoning).

  mbul_input.svg  shading only, for Hunyuan3D: no face marks, no stripes, no colour.
  mbul_color.svg  the same shapes in grey tabby with stripes, pale cheeks and belly and a sleepy face: the paint map.

Mbul is the chubby one: a wide loaf of a body under a wide head, a stubby tail, small paws.
Run: python make_concept.py   (then render each SVG to PNG with headless Chrome, see ../../README.md)
"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
DX, DY = -39, -50  # centre the silhouette (the tail sticks out to the right) on the 1024 canvas

EAR_L = "M300 345 L322 218 L440 300 Z"
EAR_R = "M724 345 L702 218 L584 300 Z"


def svg(color: bool) -> str:
    if color:
        fur = "url(#gfur)"
        limb = "url(#glimb)"
        ear = "url(#gear)"
    else:
        fur, limb, ear = "url(#fur)", "url(#limb)", "url(#ear)"
    p = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">',
        "<defs>",
        '<radialGradient id="fur" cx="42%" cy="30%" r="80%"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.55" stop-color="#FFF6EC"/><stop offset="1" stop-color="#E4D2BC"/></radialGradient>',
        '<radialGradient id="limb" cx="45%" cy="30%" r="80%"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.6" stop-color="#FFF3E4"/><stop offset="1" stop-color="#E0CDB6"/></radialGradient>',
        '<radialGradient id="ear" cx="50%" cy="68%" r="85%"><stop offset="0" stop-color="#FFF6EC"/><stop offset="0.7" stop-color="#F1E1CC"/><stop offset="1" stop-color="#DCC7AE"/></radialGradient>',
        '<radialGradient id="gfur" cx="42%" cy="30%" r="80%"><stop offset="0" stop-color="#C9CFD6"/><stop offset="0.55" stop-color="#A9B1BA"/><stop offset="1" stop-color="#848C97"/></radialGradient>',
        '<radialGradient id="glimb" cx="45%" cy="30%" r="80%"><stop offset="0" stop-color="#CDD3DA"/><stop offset="0.6" stop-color="#AEB6BF"/><stop offset="1" stop-color="#8A929C"/></radialGradient>',
        '<radialGradient id="gear" cx="50%" cy="68%" r="85%"><stop offset="0" stop-color="#B5BCC5"/><stop offset="0.7" stop-color="#9DA5AF"/><stop offset="1" stop-color="#7F8792"/></radialGradient>',
        '<linearGradient id="belly" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#C9B49B" stop-opacity="0"/><stop offset="1" stop-color="#C9B49B" stop-opacity="0.4"/></linearGradient>',
        '<clipPath id="bodyClip"><ellipse cx="512" cy="700" rx="330" ry="190"/></clipPath>',
        '<clipPath id="headClip"><ellipse cx="512" cy="470" rx="272" ry="202"/></clipPath>',
        '<clipPath id="tailClip"><ellipse cx="842" cy="765" rx="72" ry="56"/></clipPath>',
        "</defs>",
        '<rect width="1024" height="1024" fill="#D9DDE3"/>',
        f'<g transform="translate({DX},{DY})" stroke-linejoin="round" stroke-linecap="round">',
        f'<ellipse cx="842" cy="765" rx="72" ry="56" fill="{limb}"/>',
    ]
    if color:
        p += [
            '<g clip-path="url(#tailClip)"><path d="M820 700 L820 830 M860 700 L860 830" stroke="#6F7782" stroke-width="16" fill="none"/></g>',
        ]
    p += [
        f'<path d="{EAR_L}" fill="{ear}" stroke="{ear}" stroke-width="36"/>',
        f'<path d="{EAR_R}" fill="{ear}" stroke="{ear}" stroke-width="36"/>',
    ]
    if color:
        p += [
            '<path d="M338 322 L344 256 L404 296 Z" fill="#E6B8C0" stroke="#E6B8C0" stroke-width="12"/>',
            '<path d="M686 322 L680 256 L620 296 Z" fill="#E6B8C0" stroke="#E6B8C0" stroke-width="12"/>',
        ]
    p += [
        f'<ellipse cx="512" cy="700" rx="330" ry="190" fill="{fur}"/>',
        '<ellipse cx="512" cy="700" rx="330" ry="190" fill="url(#belly)"/>',
    ]
    if color:
        p += [
            '<g clip-path="url(#bodyClip)" fill="none" stroke="#6F7782" stroke-width="18">',
            '<path d="M232 650 q60 30 40 110"/><path d="M300 600 q60 30 40 120"/><path d="M792 650 q-60 30 -40 110"/><path d="M724 600 q-60 30 -40 120"/>',
            "</g>",
            '<ellipse cx="512" cy="800" rx="190" ry="85" fill="#E8E3DB" opacity="0.9" clip-path="url(#bodyClip)"/>',
        ]
    p += [f'<ellipse cx="512" cy="470" rx="272" ry="202" fill="{fur}"/>']
    if color:
        p += [
            '<g clip-path="url(#headClip)">',
            '<ellipse cx="340" cy="535" rx="92" ry="64" fill="#E8E3DB"/><ellipse cx="684" cy="535" rx="92" ry="64" fill="#E8E3DB"/>',
            '<path d="M486 290 l0 62 M512 280 l0 76 M538 290 l0 62" stroke="#6F7782" stroke-width="16" fill="none"/>',
            "</g>",
        ]
    p += [
        f'<ellipse cx="396" cy="884" rx="88" ry="50" fill="{limb}"/>',
        f'<ellipse cx="628" cy="884" rx="88" ry="50" fill="{limb}"/>',
    ]
    if color:
        p += [
            '<path d="M392 478 q45 32 92 0" stroke="#3A2E3F" stroke-width="13" fill="none"/>',
            '<path d="M540 478 q45 32 92 0" stroke="#3A2E3F" stroke-width="13" fill="none"/>',
            '<path d="M490 560 q11 14 22 0 q11 14 22 0" stroke="#3A2E3F" stroke-width="9" fill="none"/>',
        ]
    p += ["</g>", "</svg>"]
    return "\n".join(p)


for name, color in (("mbul_input.svg", False), ("mbul_color.svg", True)):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as fh:
        fh.write(svg(color))
    print("wrote", name)
