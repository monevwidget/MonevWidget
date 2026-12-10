"""Report how an AI mesh is built: size, face count and the connected parts (islands).

Run: blender -b --python inspect_mesh.py -- <mesh.glb>
Parts that are separate islands can be posed directly; fused parts need vertex groups.
"""
import sys

import bpy

path = sys.argv[sys.argv.index("--") + 1]

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=path)

meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
print(f"RESULT objects={len(meshes)}")
for o in meshes:
    me = o.data
    print(f"RESULT obj={o.name} verts={len(me.vertices)} faces={len(me.polygons)} dims={tuple(round(v, 3) for v in o.dimensions)}")

    parent = list(range(len(me.vertices)))

    def find(a):
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a

    for e in me.edges:
        ra, rb = find(e.vertices[0]), find(e.vertices[1])
        if ra != rb:
            parent[ra] = rb

    islands = {}
    for v in me.vertices:
        islands.setdefault(find(v.index), []).append(v.co)
    ranked = sorted(islands.values(), key=len, reverse=True)
    print(f"RESULT islands={len(ranked)}")
    for i, cos in enumerate(ranked[:12]):
        xs, ys, zs = zip(*[(c.x, c.y, c.z) for c in cos])
        print(
            f"RESULT island{i} verts={len(cos)} "
            f"x=[{min(xs):.3f},{max(xs):.3f}] y=[{min(ys):.3f},{max(ys):.3f}] z=[{min(zs):.3f},{max(zs):.3f}]"
        )
