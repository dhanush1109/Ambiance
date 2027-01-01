# The finished light maps for the page (the car's screen), from those of the app: six grey pictures side by side in one file.
# python web.py      reads web/android/app/src/main/assets/cabin, writes web/src/assets/cabin/planes.webp and web/src/data/cabinMap.js
#
# Grey, because WebP halves the size of colour, and these "colours" are six separate things. The cube root, not the square root:
# a step of the stored value is then one or two steps of the screen's however dark it is, and soft light shows no rings.
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.join(HERE, '..', '..', 'web')
FROM = os.path.join(WEB, 'android', 'app', 'src', 'main', 'assets', 'cabin')
W, H = 432, 936
CROP = (0.012, 0.036, 0.988, 0.964)     # the car with its mirrors, and little else


def half(v, w, h):
    """Smaller, each px the mean of the light it stands for."""
    im = Image.fromarray(v.astype(np.float32), 'F')
    return np.asarray(im.resize((w, h), Image.BOX if w * 2 <= im.width else Image.LANCZOS)).clip(0)


about = json.load(open(os.path.join(FROM, 'cabin.json')))
s = about['scale']
a = (np.asarray(Image.open(os.path.join(FROM, 'cabin_a.webp')).convert('RGB')).astype(np.float32) / 255) ** 2
b8 = np.asarray(Image.open(os.path.join(FROM, 'cabin_b.webp')).convert('RGB')).astype(np.float32) / 255
b = b8 ** 2
x0, y0, x1, y1 = [int(round(c * n)) for c, n in zip(CROP, (about['width'], about['height']) * 2)]
cut = lambda v: v[y0:y1, x0:x1]
TOP = 9.0     # the brightest lamp with its own surface added
front = cut(a[..., 0] * s['z1'] + 0.6 * b[..., 1] * s['core1'])
feet = cut(a[..., 1] * s['z2'] + 0.6 * b[..., 2] * s['core2'])
moon = cut(a[..., 2] * s['base'] * 0.9)
there = cut(b8[..., 0])
h = int(round(W * (y1 - y0) / (x1 - x0)))
planes = [np.cbrt(half(front, W, h) / TOP), np.cbrt(half(feet, W, h) / TOP), np.cbrt(half(moon, W, h)), half(there, W, h)]
sheet = np.concatenate([(p.clip(0, 1) * 255 + 0.5).astype(np.uint8) for p in planes], axis=1)
out = os.path.join(WEB, 'src', 'assets', 'cabin')
os.makedirs(out, exist_ok=True)
Image.fromarray(sheet).convert('RGB').save(os.path.join(out, 'planes.webp'), quality=90, method=6)

U = 1000     # the overlay's own units: the cut picture is 1000 wide
k = U / (x1 - x0)
at = lambda p: [round((p[0] * about['width'] - x0) * k, 1), round((p[1] * about['height'] - y0) * k, 1)]
pieces = {p['id']: [at(q) for q in p['path']] for p in about['pieces']}
line = about['outline'][::2]
with open(os.path.join(WEB, 'src', 'data', 'cabinMap.js'), 'w', encoding='utf-8', newline='\n') as f:
    f.write('// Written by tools/cabin-render/web.py: where things are in the rendered car (assets/cabin/planes.webp), which is 1000 wide here.\n')
    f.write(f"export const CABIN = {{ width: {U}, height: {round((y1 - y0) * k, 1)}, px: [{W}, {h}], top: {TOP} }}\n\n")
    f.write('/** Each of the 19 pieces: the points its lamp runs through. */\nexport const CABIN_AT = {\n')
    for i, p in pieces.items():
        f.write(f"  '{i}': {json.dumps(p)},\n")
    f.write('}\n\n/** The body, for the sweep of light when the lights connect. */\n')
    f.write("export const CABIN_OUTLINE =\n  '" + 'M' + ' L'.join(f'{x:.0f} {y:.0f}' for x, y in map(at, line)) + " Z'\n")
print(sheet.shape, os.path.getsize(os.path.join(out, 'planes.webp')))
