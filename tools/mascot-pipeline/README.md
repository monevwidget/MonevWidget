# Mascot pipeline

Turns one drawn front view of a cat into 2D sprites (several poses, outline, 2D face) for the app and the widget.
Made for Moci, then generalised with Chlowie. Each cat has a config in `characters/<name>.json`; the scripts hold no
character-specific numbers. The other cats in `CHARACTERS.md` follow the same steps.

Needs: Python 3 with numpy, Pillow and opencv; Blender 5.2.3 at `M:\Apps\Blender\blender.exe`; Chrome for the SVG to PNG
step; the Hunyuan TokenHub client at `M:\Workspaces\MindaRoblox\scripts\hy3d_generate.py` (it reads its own key file; never
open, print or commit that file). Raw output and work files stay in `_raw/` and `_work/` (gitignored).

1. **Concept.** Draw the front view as SVG: full body centred on a plain light-grey background, soft volume shading, no
   outline, no whiskers, ears and tail clearly separate, gaps between paws. For Hunyuan draw a SHADING-ONLY version: no face
   marks and no colour patches, because the model turns every painted mark into embossed relief (Moci's face did and had to be
   flattened). Keep the shapes that must become geometry (bow, tail, ears, paws). Keep a coloured copy as the paint map
   (`chlowie/concept/make_concept.py` draws both from one set of shapes). Render with
   `chrome --headless=new --window-size=1024,1024 --screenshot=<png> file:///<svg>`.
2. **Mesh.** Dry-run first, then one job (Geometry only, no PBR, single view):
   `python hy3d_generate.py --image <png> --out-dir _raw/<name> --name <name> --generate-type Geometry --no-pbr [--dry-run]`.
   Log the job in `assets-provenance.md` and read the credit balance from the TokenHub console before and after. A TLS error
   during submit can leave no job id; retrying may create one duplicate job.
3. **Measure.** `blender -b --factory-startup --python blender/inspect_mesh.py -- <glb>` (islands) and `blender/slice_mesh.py`
   (extent per height) tell you the body and head shapes. `python px2mesh.py <concept.png> <mesh_height> <px0> <x0> <px,py> ...`
   prints mesh coordinates for points read off the concept. Write them into the config yourself; nothing maps automatically.
4. **Config.** `characters/<name>.json`: mesh (file, target faces, shift), ellipsoids, optional flatten_face, bones, weight
   rules and weight_mode, palette and paint regions, anchors, camera (omit for auto framing), poses, face, stroke, desaturate.
   `blender/prepare_character.py` documents the weight rule types. Tune pose angles fast with `blender/pose_test.py`.
5. **Rig.** `blender -b --factory-startup --python blender/prepare_character.py -- characters/<name>.json _work/<name>`
6. **Render poses.** `blender -b --factory-startup _work/<name>/<name>_rigged.blend --python blender/render_character.py -- characters/<name>.json _work/<name>/render`
   writes toon colour, depth and face anchors per pose.
7. **Compose.** `python compose_character.py characters/<name>.json _work/<name>/render _work/<name>/sprites` adds the outline
   and the 2D face, crops every pose to one square, and writes 512 and 256 px PNG and WebP, a widget version on a disc, and light
   and dark contact sheets. It stops if any pose touches the render border. Line weights scale with the cat's size in the render
   (`stroke.mode match_extent`, `reference_extent` 907 = Moci) so all cats end up with the same outline after the downscale. The
   256 px export uses thicker strokes (`small_boost`) because the widget shows it at about 130 to 200 px; check it at that size
   on the widget state colours before accepting.
   Copy the WebP files and both contact sheets to `<name>/`.

Concept drawings: `concept_tools.py` centres the silhouette and renders both versions; each cat has a small
`<name>/concept/make_concept.py` on top of it. Hunyuan runs at most about three jobs at once: submit them in parallel as real
background tasks (not a subshell with `&`, which dies when the call ends) but not more than three, and resend a job that fails with
`InnerError`.

Layered export (all seven cats): for motion that moves the tail, the head or an arm on their own, `render_character.py ... --layers`
renders each layer of the rest pose separately (membership rules in the config `layers` section: geometric, not skin weights, with
all other surfaces and back faces transparent so hidden bases are included), `layers_check.py` verifies the layers add up to the
cat and holds up under rotation, `layers_build.py` plugs the neck, adds outlines and faces through `compose_character.py` and
writes `layers.json` (order, pivots as 0..1 of the sprite square), and `layers_preview.py` composites rotated parts (premultiplied
alpha) into stills and a GIF. Ears stay with the head: the ear plates are flush with the head surface, so any cut shows.

`layers_run.py <name> [render|render-fast] [check] [build] [preview] [export]` runs the lot for one cat into `_work/layers_<name>/`
(`render-fast` renders only the rest pose and the layers, enough to tune membership). It frames the cat like the still poses, takes
the line weight of the stills, adds the reference poses the check compares against, and `export` copies the finished sprites to
`<name>/layers/` and into `app/src/main/res/drawable-nodpi`. Helpers for tuning: `layers_grid.py` (the rest render under a metre grid,
to read polygon points in mesh coordinates), `layers_montage.py` (layers tinted so overlaps and gaps show), `layers_probe.py` (the cat
at any angles, to see how a joint holds up beyond the checked range) and `blender/xz_depth.py` (front and back surface per cell,
to see what is in front of what).

The `layers` config section: `order` (back to front), `membership` (first rule wins, anything unmatched is body; kinds `inside`,
`outside`, `ellipse_xz`, `polygon_xz`, `sphere`, `all`, filtered by `side`, `x_gt`, `x_lt`, `y_gt`, `y_lt`, `z_gt`, `z_lt`; a rule with
`"copy": true` also draws its vertices in that layer without taking them from the layer that owns them, which is how a part gets a
hidden base under its neighbour: a narrow strip just inside the body's silhouette edge, wide enough for the cut edge to sweep),
`joints` (`contact:<layer>` = centroid of where the layer touches its parent, `bone:<name>` = a bone head), `ranges` and `reference`
(the swing to test and the bone rotation that makes it in 3D), `plug` (false when no head sits on a body surface), `stroke`, `pad`.
Kinds of cat so far: head, body and tail (Chlowie, Mbul, Cimol, Supri, Bleki); with an arm layer that turns about the shoulder (Bejo);
without a head (Moci: a ball, so the face rides on the body and the app squashes the body a little to make it breathe).

Regression check: Moci regenerates bit-identical from `characters/moci.json` (legacy stroke mode, pinned camera and face
numbers). Run steps 5 to 7 for Moci into a scratch folder and compare the decoded WebP pixels after any script change.
`python regress.py` does that for Moci's 15 still sprites and also regenerates Chlowie's shipped layers (the way they were first made:
rest-only camera, `--no-front`) and compares them; both must say IDENTICAL after any change to `render_character.py`,
`compose_character.py` or `layers_build.py`. All config keys the layer scripts gained are optional with the old behaviour as default.
