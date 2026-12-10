# Asset provenance (mascot and theme art)

Every generated or hand-made mascot asset that ships in the app is recorded here before it is merged: where it came from,
what produced it, and what it cost. This protects the paid theme bundle if anyone asks where an asset came from.

## Rules

- Original character only. No Finch art, silhouette, name or trademark, and no copy of any other app's character.
- Hunyuan3D outputs: the HY 3D Global API terms (updated 2026-03-10) assign rights in the Output to the customer
  (section 6.3(c)) but state the output "may not be unique" (6.4(e)). Never claim exclusivity. It is not confirmed that
  those terms govern TokenHub or model `hy-3d-3.6`; re-check before the first paid release. This is not legal advice.
- Reference images made with another AI tool are also bound by that tool's terms; note the tool and date.
- Never write API keys, signed result URLs (`q-ak=`, `q-signature=`) or key file contents here.
- Credits: run `--dry-run` first, log every real call, and report to the owner at each ~500 credits.

## Liveness checks (no credits)

| Date | Check | Result |
|---|---|---|
| 2026-12-10 | TokenHub `POST /v1/api/3d/query` with a job id that cannot exist (client `hy3d_generate.py`, key never printed) | HTTP 200, `status: failed`, `FailedOperation.JobNotFound`: endpoint reachable and the key is accepted. `--dry-run` never contacts the server, so this is the only real check so far. |

Not yet verified on TokenHub 3.6: that `generate_type: Geometry` is honoured (read the job result for mode and credits),
and the multi-view field shape. The pilot uses a single front view.

Raw output goes to `tools/mascot-pipeline/_raw/` and Blender work files to `_work/`; both are gitignored because the
job result holds signed URLs and the meshes are large.

## Credit log

| Date | Job id | Model and mode | Credits | Purpose | Result file |
|---|---|---|---|---|---|
| 2026-12-10 | 1522463050131628032 | `hy-3d-3.6`, `Geometry`, no PBR, single front view | not reported by the API (the job result has no credit field); owner to read it from the TokenHub console. Pro-API price list says about 15 for Geometry | Pilot mesh for Moci | `_raw/moci/moci_1.glb` (local only, 36 MB, about 2M faces); finished in about 2 minutes |
| 2026-12-10 | none returned (submit failed with a TLS error before any reply) | `hy-3d-3.6`, `Geometry`, no PBR, single view | unknown; the server may have created one duplicate job that cannot be listed | Chlowie mesh, first attempt | none |
| 2026-12-10 | 1522488973497262080 | `hy-3d-3.6`, `Geometry`, no PBR, single front view (shading only: no face marks, no colour patches) | not reported by the API; owner to read it from the TokenHub console | Chlowie mesh | `_raw/chlowie/chlowie_1.glb` (local only, 35 MB, about 2M faces); finished in about 2 minutes |
| 2026-12-10 | 1522500708425859072 | `hy-3d-3.6`, `Geometry`, no PBR, single front view (shading only) | not reported by the API; owner to read it from the TokenHub console | Mbul mesh | `_raw/mbul/mbul_1.glb` (local only, 35 MB, about 2M faces); finished in about 3.5 minutes |
| 2026-12-10 | 1522516703597092864 | `hy-3d-3.6`, `Geometry`, no PBR, single front view (shading only) | not reported by the API; owner to read it from the TokenHub console | Cimol mesh | `_raw/cimol/cimol_1.glb` (local only, 35 MB, about 2M faces) |
| 2026-12-10 | 1522516704385622016 | same settings | failed on the server (`FailedOperation.InnerError`, "url is not a COS link or the link is unavailable"); failed jobs are documented as costing 0 credits | Supri mesh, first attempt (four jobs were running at once) | none |
| 2026-12-10 | 1522517057520852992 | same settings | not reported by the API; owner to read it from the TokenHub console | Supri mesh (retry) | `_raw/supri/supri_1.glb` (local only, 35 MB, about 2M faces) |
| 2026-12-10 | 1522516711188783104 | same settings | not reported by the API; owner to read it from the TokenHub console | Bejo mesh | `_raw/bejo/bejo_1.glb` (local only, 35 MB, about 2M faces) |
| 2026-12-10 | none (submit rejected with `RequestLimitExceeded.JobNumExceed`, "task limit reached") | same settings | 0 (no job was created) | Bleki mesh, first attempt (a fourth concurrent job) | none |
| 2026-12-10 | 1522517992041144320 | same settings | not reported by the API; owner to read it from the TokenHub console | Bleki mesh (retry) | `_raw/bleki/bleki_1.glb` (local only, 35 MB, about 2M faces) |

## Asset log

| Asset | Created | Tool chain | Source references | Licence note | Reviewer |
|---|---|---|---|---|---|
| Moci, five poses (`moci/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`moci/concept/moci_front.svg`), rendered to PNG with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless (decimate, bone weights, toon emission shader, posing), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Roster names and personalities from the app owner | Hunyuan output may not be unique (see Rules); the face, outline and expressions are drawn by us, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
| Chlowie, five poses (`chlowie/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`chlowie/concept/make_concept.py`: shading-only input and a coloured reference), rendered with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless via `characters/chlowie.json` (decimate, bone weights for body, head, ears, tail and feet, toon emission shader with painted calico patches and bow), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Name and personality from the app owner | Hunyuan output may not be unique (see Rules); the patches, face, outline and expressions are ours, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
| Mbul, five poses (`mbul/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`mbul/concept/make_concept.py`: shading-only input and a grey tabby reference), rendered with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless via `characters/mbul.json` (decimate, bone weights for body, head, ears, tail and paws, toon emission shader with painted stripes, pale cheeks and belly), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Name and personality from the app owner | Hunyuan output may not be unique (see Rules); the stripes, face, outline and expressions are ours, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
| Cimol, five poses (`cimol/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`cimol/concept/make_concept.py` with `concept_tools.py`: shading-only input and a coloured reference), rendered with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless via `characters/cimol.json` (decimate, bone weights for body, head, ears, tail and paws, toon shader with painted belly, cheeks and inner ears), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Name and personality from the app owner | Hunyuan output may not be unique (see Rules); the golden colour, the face, outline and expressions are ours, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
| Supri, five poses (`supri/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`supri/concept/make_concept.py` with `concept_tools.py`: shading-only input and a coloured reference), rendered with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless via `characters/supri.json` (decimate, bone weights, toon shader with painted tuxedo markings, muzzle, tie and inner ears), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Name and personality from the app owner | Hunyuan output may not be unique (see Rules); the tuxedo markings and tie colour, the face, outline and expressions are ours, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
| Bejo, five poses (`bejo/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`bejo/concept/make_concept.py` with `concept_tools.py`: shading-only input and a coloured reference), rendered with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless via `characters/bejo.json` (decimate, bone weights including the waving arm, toon shader with painted stripes, muzzle, belly, collar and bell), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Name and personality from the app owner | Hunyuan output may not be unique (see Rules); the stripes and collar colour, the face, outline and expressions are ours, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
| Bleki, five poses (`bleki/sprites/`) | 2026-12-10 | Drawn as SVG by the assistant (`bleki/concept/make_concept.py` with `concept_tools.py`: shading-only input and a coloured reference), rendered with headless Chrome, Hunyuan3D `hy-3d-3.6` Geometry (job above), Blender 5.2.3 headless via `characters/bleki.json` (decimate, bone weights, toon shader with a rim-lit dark ramp, yellow slit-pupil eyes drawn in 2D, light outline), Python/OpenCV/Pillow (outline, 2D face, WebP) | None. Original drawing; no other app's character or art used. Name and personality from the app owner | Hunyuan output may not be unique (see Rules); the colour and rim light, the face, outline and expressions are ours, the body shape is the model's. No image-generation tool with its own terms was used. | pending the owner's review |
