# Run by Blender: blender -b --factory-startup -P render.py -- --name final --w 1440 --h 3120 --passes 12 --spp 16
# Renders in passes and keeps their mean on disk after each one, so a long render can be stopped, looked at and continued.
import argparse
import json
import os
import shutil
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
import OpenImageIO as oiio
from bpy_extras.object_utils import world_to_camera_view
from mathutils import Vector

import body
import lib
import scene as S

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(os.path.dirname(HERE), 'work')
GROUPS = ('z1', 'z2', 'base')
FLAGS = ('mask', 'body', 'floor', 'soft', 'core1', 'core2')

ap = argparse.ArgumentParser()
ap.add_argument('--name', default='draft')
ap.add_argument('--w', type=int, default=360)
ap.add_argument('--h', type=int, default=780)
ap.add_argument('--spp', type=int, default=16, help='samples of one pass')
ap.add_argument('--passes', type=int, default=1)
ap.add_argument('--more', action='store_true', help='add passes to what is already there')
ap.add_argument('--cam', default='E')
ap.add_argument('--fill', type=float, default=0.90)
ap.add_argument('--threads', type=int, default=6)
ap.add_argument('--crop', help='x0,y0,x1,y1 in 0..1 of the image, y down')
ap.add_argument('--save', action='store_true')
a = ap.parse_args(sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else [])


def read(path):
    i = oiio.ImageInput.open(path)
    s = i.spec()
    px = np.asarray(i.read_image(format=oiio.FLOAT)).reshape(s.height, s.width, -1)
    i.close()
    return px[..., :3].copy() if px.shape[-1] >= 3 else px[..., :1].copy()


t0 = time.time()
S.build()
sc = bpy.context.scene
r = sc.render
r.resolution_x, r.resolution_y, r.resolution_percentage = a.w, a.h, 100
cam = S.camera(a.cam, a.fill)
if a.crop:
    x0, y0, x1, y1 = map(float, a.crop.split(','))
    r.use_border = r.use_crop_to_border = True
    r.border_min_x, r.border_max_x, r.border_min_y, r.border_max_y = x0, x1, 1 - y1, 1 - y0

r.engine = 'CYCLES'
r.threads_mode, r.threads = 'FIXED', a.threads
r.film_transparent = True
r.use_persistent_data = True
c = sc.cycles
c.device = 'CPU'
c.samples = a.spp
c.use_adaptive_sampling = False
c.use_denoising = False
c.use_light_tree = True
c.max_bounces, c.diffuse_bounces, c.glossy_bounces = 5, 3, 3
c.transmission_bounces, c.transparent_max_bounces = 2, 8
c.sample_clamp_indirect = 1.5
c.sample_clamp_direct = 0
c.blur_glossy = 0.6
c.caustics_reflective = c.caustics_refractive = False
c.pixel_filter_type, c.filter_width = 'BLACKMAN_HARRIS', 1.5
c.use_auto_tile = False

vl = sc.view_layers[0]
for g in GROUPS:
    vl.lightgroups.add(name=g)
for n in FLAGS:
    v = vl.aovs.add()
    v.name, v.type = n, 'VALUE'
vl.cycles.denoising_store_passes = True

out = os.path.join(WORK, a.name)
if not a.more:
    shutil.rmtree(out, ignore_errors=True)
tmp = os.path.join(out, 'pass')
os.makedirs(tmp, exist_ok=True)
sc.use_nodes = True
nt = sc.node_tree
nt.nodes.clear()
rl = nt.nodes.new('CompositorNodeRLayers')
fo = nt.nodes.new('CompositorNodeOutputFile')
fo.base_path = tmp
fo.format.file_format = 'OPEN_EXR'
fo.format.color_depth = '32'
fo.format.exr_codec = 'NONE'
fo.file_slots.clear()
WANT = {**{g: f'Combined_{g}' for g in GROUPS}, **{n: n for n in FLAGS}, 'normal': 'Denoising Normal', 'albedo': 'Denoising Albedo'}
for n, sock in WANT.items():
    fo.file_slots.new(n)
    if n != 'normal':       # everything here is grey: one channel is enough
        fo.file_slots[-1].use_node_format = False
        for k in ('file_format', 'color_mode', 'color_depth', 'exr_codec'):
            setattr(fo.file_slots[-1].format, k, {'file_format': 'OPEN_EXR', 'color_mode': 'BW', 'color_depth': '32', 'exr_codec': 'NONE'}[k])
    nt.links.new(rl.outputs[sock], fo.inputs[n])

# where each piece is in the picture, y down
bpy.context.view_layer.update()
order = ['dash-l', 'dash-r', 'vent-l', 'vent-r', 'line-fl', 'line-fr', 'line-rl', 'line-rr', 'pocket-fl', 'pocket-fr', 'pocket-rl', 'pocket-rr',
         'handle-fl', 'handle-fr', 'handle-rl', 'handle-rr', 'foot-fl', 'foot-fr', 'foot-row2']
assert sorted(order) == sorted(lib.PIECES), sorted(lib.PIECES)
pieces = []
for pid in order:
    zone, pts = lib.PIECES[pid]
    q = [world_to_camera_view(sc, cam, Vector(p)) for p in pts]
    pieces.append({'id': pid, 'zone': zone, 'path': [[round(p.x, 5), round(1 - p.y, 5)] for p in q]})


def silhouette(n=100):
    """The shell's edge as the camera sees it, without the mirrors: for each point round the car, whichever part of the
    rounded shoulder reaches furthest out in the picture. Clockwise from the nose, y down, 0..1."""
    s = np.linspace(0, body.PERIM, 1601)[:-1]
    _, _, nx, ny = body.at(s)
    M = np.array(cam.calc_matrix_camera(bpy.context.evaluated_depsgraph_get(), x=a.w, y=a.h) @ cam.matrix_world.inverted())
    best, far = None, np.full(len(s), -1e9)
    for d in np.linspace(0, 0.18, 73):
        P = body.surf(s, np.full_like(s, d))
        q = np.column_stack([P, np.ones(len(P))]) @ M.T
        xy = np.stack([(q[:, 0] / q[:, 3] + 1) / 2 * a.w, (1 - q[:, 1] / q[:, 3]) / 2 * a.h], 1)
        reach = xy[:, 0] * -nx + xy[:, 1] * ny
        take = reach > far
        best = xy.copy() if best is None else np.where(take[:, None], xy, best)
        far = np.maximum(far, reach)
    L = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(np.vstack([best, best[:1]]), axis=0), axis=1))])
    u = np.linspace(0, L[-1], n + 1)[:-1]
    ring = np.vstack([best, best[:1]])
    return [[round(float(np.interp(k, L, ring[:, 0]) / a.w), 5), round(float(np.interp(k, L, ring[:, 1]) / a.h), 5)] for k in u]


json.dump({'pieces': pieces, 'outline': silhouette(), 'width': a.w, 'height': a.h}, open(os.path.join(out, 'pieces.json'), 'w'))
if a.save:
    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(out, 'scene.blend'))
print(f'BUILD {time.time() - t0:.1f} s', flush=True)

state = os.path.join(out, 'mean.npz')
mean, done = {}, 0
if a.more and os.path.exists(state):
    z = np.load(state)
    mean, done = {k: z[k] for k in WANT}, int(z['done'])
left, top = (int(r.border_min_x * a.w), None) if a.crop else (0, 0)
for i in range(a.passes):
    t1 = time.time()
    c.seed = 11 + done
    bpy.ops.render.render(write_still=False)
    for n in WANT:
        p = next(os.path.join(tmp, f) for f in os.listdir(tmp) if f.startswith(n) and f[len(n):].strip('_0123456789') == '.exr')
        px = read(p)
        os.remove(p)
        mean[n] = px if done == 0 else mean[n] + (px - mean[n]) / (done + 1)
    done += 1
    h, w = mean['z1'].shape[:2]
    if a.crop:
        top = a.h - int(r.border_min_y * a.h) - h
    np.savez(state + '.part.npz', done=done, spp=a.spp, box=np.array([left, top, w, h, a.w, a.h]), **mean)
    os.replace(state + '.part.npz', state)
    print(f'PASS {done} {time.time() - t1:.1f} s for {w}x{h} at {a.spp}', flush=True)
shutil.rmtree(tmp, ignore_errors=True)
print(f'RENDER {time.time() - t0:.1f} s, {done * a.spp} samples in all', flush=True)
