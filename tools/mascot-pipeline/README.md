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

Layered export (spike, Chlowie): for motion that moves the tail and the head on their own, `render_character.py ... --layers`
renders each layer of the rest pose separately (membership rules in the config `layers` section: geometric, not skin weights, with
all other surfaces and back faces transparent so hidden bases are included), `layers_check.py` verifies the layers add up to the
cat and holds up under rotation, `layers_build.py` plugs the neck, splits the body pixels in front of the head, adds outlines and
faces through `compose_character.py` and writes `layers.json` (order, pivots as 0..1 of the sprite square), and
`layers_preview.py` composites rotated parts (premultiplied alpha) into stills and a GIF. Ears stay with the head: the ear plates
are flush with the head surface, so any cut shows. Results and limits are in memory and in the commit message.

Regression check: Moci regenerates bit-identical from `characters/moci.json` (legacy stroke mode, pinned camera and face
numbers). Run steps 5 to 7 for Moci into a scratch folder and compare the decoded WebP pixels after any script change.
