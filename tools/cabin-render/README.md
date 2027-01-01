# The picture of the car

Makes the light maps that the app adds up in the colours of the moment: the owner's car from above, roof off, in the dark.
Everything is built from numbers in these scripts; there is no model file and nothing to download.

```
powershell -ExecutionPolicy Bypass -File make.ps1 -Blender <path to blender.exe>
```

This builds the car, renders it, cleans the noise and writes the finished files into `out/` beside this folder.
The picture is 1080 x 2340, a whole phone screen. `-Passes 4` sets the quality (8 samples a pass). `-More` adds passes
to what is already in `work/final`, also after a stop. `-Width 720 -Height 1560 -Name half -Out <folder>` makes a quick
smaller set without touching the finished one.
Blender 4.5 LTS, and Python 3 with numpy and Pillow. Seeds are fixed: the same scripts give the same picture. The set in
the app was added up from several runs of this scene, one of them larger, so a new run looks the same but is not equal
byte for byte. On a four-core laptop with nothing else running, expect
something like ten minutes (an estimate from small runs); beside other builds it takes several times that.

| File | What it does |
|---|---|
| `lib.py` | Grids, tubes, rounded boxes, stitches, materials, lamps |
| `body.py` | Shell: nose, bonnet, flanks, tail, pillars, mirrors |
| `seats.py` | The three rows of seats |
| `cabin.py` | Dash, wheel, console, doors, floor |
| `scene.py` | Materials, the 19 lamps, the moonlight, the camera |
| `render.py` | Renders in passes and keeps their mean in `work/<name>/mean.npz` |
| `denoise.py` | OpenImageDenoise on each light group |
| `web.py` | The same maps for the page on the car's screen, from the finished files: `web/src/assets/cabin/planes.webp`, `web/src/data/cabinMap.js`. Run it after every new picture |
| `compose.py` | Lens glow, soft border, encoding, `cabin.json`, and previews with the app's own formula |

## The files

- `cabin_a.webp`: red = front cabin lamps, green = handles and feet, blue = the unlit car by moonlight
- `cabin_b.webp`: red = where the car is, green and blue = the lamps' own surfaces
- `cabin_a_small.webp`, `cabin_b_small.webp`: the same at 288 x 624
- `cabin.json`: size, one scale for each map, the car's box and outline, and where each of the 19 pieces is

Stored value = 255 x sqrt(light / scale). The one exception is the car's shape, which is stored as it is. In the large
`cabin_a.webp` a value between two steps is shared out between both, pixel by pixel, so that soft gradients show no
contour lines; reading it back needs nothing special.

## Where to turn

- Brightness of each kind of lamp: `W` in `scene.py`. What the camera sees of a lamp, and what shiny things mirror of
  it, are set apart from the light it throws (`LOOK`, `GLOSS` in `lib.py`), because no screen can show both truly.
- Some light has no lamp to be seen: what the windscreen and the roof lining would throw back, and the end of the rear
  door lines on the third row (`glow.*` and `HEADLINER` in `scene.py`).
- Front colour on the carpet, feet light on the second row's backs, moonlight on leather and lens glow need no new
  render: top of `compose.py`.
