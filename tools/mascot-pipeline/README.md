# Mascot pipeline

Turns one drawn front view of a cat into 2D sprites (several poses, outline, 2D face) for the app and the widget.
First used for Moci; the other six cats in `CHARACTERS.md` follow the same steps.

Needs: Python 3 with numpy, Pillow and opencv; Blender 5.2.3 at `M:\Apps\Blender\blender.exe`; Chrome for the SVG to PNG
step; the Hunyuan TokenHub client at `M:\Workspaces\MindaRoblox\scripts\hy3d_generate.py` (it reads its own key file; never
open, print or commit that file). Raw output and work files stay in `_raw/` and `_work/` (gitignored).

1. **Concept.** Draw the front view as SVG (`<name>/concept/<name>_front.svg`): full body centred on a plain light-grey
   background, soft volume shading, no outline, no whiskers, ears and tail clearly separate, small gaps between paws.
   Render: `chrome --headless=new --window-size=1024,1024 --screenshot=<png> file:///<svg>`.
2. **Mesh.** Dry-run first, then one job (Geometry only, no PBR, single view):
   `python hy3d_generate.py --image <png> --out-dir _raw/<name> --name <name> --generate-type Geometry --no-pbr [--dry-run]`.
   Log the job in `assets-provenance.md` and read the credit balance from the TokenHub console before and after.
3. **Rig.** `blender -b --factory-startup --python blender/prepare_moci.py -- <glb> _work/<name>` decimates, flattens
   the embossed face, weights body, ears, tail and feet to bones and saves `moci_rigged.blend`. The region boxes inside
   come from `blender/slice_mesh.py` run on the new mesh; they are measured per character, not reusable as they are.
4. **Render poses.** `blender -b --factory-startup _work/<name>/moci_rigged.blend --python blender/render_moci.py -- _work/<name>/render`
   writes toon colour, depth and face anchors per pose (poses live in `blender/moci_poses.py`).
5. **Compose.** `python compose_moci.py _work/<name>/render _work/<name>/sprites` adds the outline and the 2D face,
   crops every pose to one square, and writes 512 and 256 px PNG and WebP plus a light and a dark contact sheet. The 256 px
   export uses thicker face strokes and outline (`SMALL_BOOST`) because the widget shows it at about 130 to 200 px.
   Check the result at that size on the widget state colours before accepting it.
   Copy the WebP files and both contact sheets to `<name>/`.

Scripts still carry Moci's names and numbers (`moci_poses.py`, region boxes, anchor positions); generalise them when
the second character is made.
