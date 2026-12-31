# Run by Blender: blender -b --factory-startup -P denoise.py -- --name final
# Cleans each light group of work/<name>/mean.npz with OpenImageDenoise and leaves plain arrays (and EXRs) for compose.py.
import argparse
import os
import shutil
import sys
import time

import bpy
import numpy as np
import OpenImageIO as oiio

WORK = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'work')
ap = argparse.ArgumentParser()
ap.add_argument('--name', required=True)
ap.add_argument('--threads', type=int, default=6)
ap.add_argument('--prefilter', default='ACCURATE', choices=('ACCURATE', 'FAST', 'NONE'))
a = ap.parse_args(sys.argv[sys.argv.index('--') + 1:])
out = os.path.join(WORK, a.name)
tmp = os.path.join(out, 'dn')
os.makedirs(tmp, exist_ok=True)
t0 = time.time()
z = np.load(os.path.join(out, 'mean.npz'))
left, top, w, h, W, H = map(int, z['box'])


def write(path, px):
    px = np.ascontiguousarray(px, dtype=np.float32)
    o = oiio.ImageOutput.create(path)
    spec = oiio.ImageSpec(px.shape[1], px.shape[0], px.shape[2], oiio.FLOAT)
    spec.attribute('compression', 'zip')
    o.open(path, spec)
    o.write_image(px)
    o.close()


for n in ('z1', 'z2', 'base', 'normal', 'albedo'):
    px = np.nan_to_num(z[n])
    write(os.path.join(tmp, f'in_{n}.exr'), px if px.shape[-1] == 3 else np.repeat(px, 3, -1))
sc = bpy.context.scene
sc.render.resolution_x, sc.render.resolution_y, sc.render.resolution_percentage = w, h, 100
sc.render.threads_mode, sc.render.threads = 'FIXED', a.threads
sc.use_nodes = True
nt = sc.node_tree
nt.nodes.clear()


def image(n):
    im = bpy.data.images.load(os.path.join(tmp, f'in_{n}.exr'))
    im.colorspace_settings.name = 'Non-Color'
    k = nt.nodes.new('CompositorNodeImage')
    k.image = im
    return k.outputs['Image']


fo = nt.nodes.new('CompositorNodeOutputFile')
fo.base_path = tmp
fo.format.file_format, fo.format.color_depth, fo.format.exr_codec = 'OPEN_EXR', '32', 'ZIP'
fo.file_slots.clear()
nor, alb = image('normal'), image('albedo')
for n in ('z1', 'z2', 'base'):
    d = nt.nodes.new('CompositorNodeDenoise')
    d.use_hdr, d.prefilter, d.quality = True, a.prefilter, 'HIGH'
    nt.links.new(image(n), d.inputs['Image'])
    nt.links.new(nor, d.inputs['Normal'])
    nt.links.new(alb, d.inputs['Albedo'])
    fo.file_slots.new('out_' + n)
    nt.links.new(d.outputs['Image'], fo.inputs['out_' + n])
bpy.ops.render.render(write_still=False)


def whole(px):
    f = np.zeros((H, W), np.float32)
    f[top:top + h, left:left + w] = px
    return f


for n in ('z1', 'z2', 'base'):
    p = next(os.path.join(tmp, f) for f in os.listdir(tmp) if f.startswith('out_' + n))
    i = oiio.ImageInput.open(p)
    px = np.asarray(i.read_image(format=oiio.FLOAT)).reshape(h, w, -1)[..., :3].mean(-1)
    i.close()
    assert px.max() > 0, n
    np.save(os.path.join(out, n + '.npy'), whole(px))
    os.replace(p, os.path.join(out, n + '.exr'))
    np.save(os.path.join(out, 'raw_' + n + '.npy'), whole(z[n].mean(-1)))
for n in ('mask', 'body', 'floor', 'soft', 'core1', 'core2'):
    np.save(os.path.join(out, n + '.npy'), whole(z[n][..., 0]))
shutil.rmtree(tmp, ignore_errors=True)
print(f'DENOISE {time.time() - t0:.1f} s for {w}x{h}', flush=True)
