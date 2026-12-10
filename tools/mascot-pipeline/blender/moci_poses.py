"""Bone transforms for Moci's poses, shared by the preview and the final render.

Each pose maps a bone to (location xyz, rotation degrees xyz, scale xyz) in the bone's local space.
Vertical bones: local X = world X, local Y = along the bone (world Z, so lift uses Y), local Z = world -Y (depth).
Rotating a vertical bone about local Z tilts it in the front-view plane.
The body bone pivots at the ground so squash and stretch keep the feet planted.
"""

IDENTITY = ((0, 0, 0), (0, 0, 0), (1, 1, 1))

POSES = {
    # Belum absen: sitting up, a little taller, ears pricked, tail up
    "alert": {
        "body": ((0, 0, 0), (0, 0, 0), (0.97, 1.06, 0.97)),
        "earL": ((0, 0, 0), (0, 0, -8), (1, 1, 1)),
        "earR": ((0, 0, 0), (0, 0, 8), (1, 1, 1)),
        "tail": ((0, 0, 0), (0, 0, 38), (1, 1, 1)),
    },
    # Sudah absen: mid-bounce, whole cat up, feet tucked, ears back, tail flicking
    "happy": {
        "root": ((0, 0.12, 0), (0, 0, 0), (1, 1, 1)),
        "body": ((0, 0, 0), (0, 0, 0), (0.98, 1.05, 0.98)),
        "earL": ((0, 0, 0), (0, 0, 18), (1, 1, 1)),
        "earR": ((0, 0, 0), (0, 0, -18), (1, 1, 1)),
        "tail": ((0, 0, 0), (0, 0, 55), (1, 1, 1)),
        "footFL": ((0, 0.035, 0), (0, 0, 0), (1, 1, 1)),
        "footFR": ((0, 0.035, 0), (0, 0, 0), (1, 1, 1)),
        "footBL": ((0, 0.035, 0), (0, 0, 0), (1, 1, 1)),
        "footBR": ((0, 0.035, 0), (0, 0, 0), (1, 1, 1)),
    },
    # Libur: curled up asleep, squashed wide and low, ears drooped, tail down
    "sleep": {
        "body": ((0, 0, 0), (0, 0, 0), (1.10, 0.80, 1.06)),
        "earL": ((0, 0, 0), (0, 0, 32), (1, 1, 1)),
        "earR": ((0, 0, 0), (0, 0, -32), (1, 1, 1)),
        "tail": ((0, 0, 0), (0, 0, -35), (1, 1, 1)),
    },
    # Perlu perbaikan: head-tilt (whole body rolls a little), one ear down and one up, unsure
    "revision": {
        "body": ((0, 0, 0), (0, 0, 7), (1.0, 0.99, 1.0)),
        "earL": ((0, 0, 0), (0, 0, 30), (1, 1, 1)),
        "earR": ((0, 0, 0), (0, 0, 10), (1, 1, 1)),
        "tail": ((0, 0, 0), (0, 0, -12), (1, 1, 1)),
    },
    # Sesi habis: worn out, slumped, ears down, tail down (the sprite is also desaturated in compose)
    "expired": {
        "body": ((0, 0, 0), (0, 0, 0), (1.06, 0.90, 1.04)),
        "earL": ((0, 0, 0), (0, 0, 24), (1, 1, 1)),
        "earR": ((0, 0, 0), (0, 0, -24), (1, 1, 1)),
        "tail": ((0, 0, 0), (0, 0, -30), (1, 1, 1)),
    },
}
