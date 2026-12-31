# Puts the whole car together: materials, parts, the 19 lamps, the moonlight and the camera.
import bpy
import numpy as np
from mathutils import Matrix, Vector

import body
import cabin
import lib
import seats
from lib import *


def palette():
    """Every material in one place, so that the greys can be weighed against each other."""
    mat('paint', 0.060, 0.32, metal=0.75, coat=1.0, coat_r=0.035, body=True)
    mat('paint_mirror', 0.060, 0.32, metal=0.75, coat=1.0, coat_r=0.035)
    mat('trim_black', 0.02, 0.45, body=True)
    mat('gloss_black', 0.012, 0.085, coat=0.5, coat_r=0.03, rough_var=0.12, var_scale=14)
    mat('screen_glass', 0.006, 0.035, coat=1.0, coat_r=0.015)
    mat('lamp_glass', 0.010, 0.05, coat=1.0, coat_r=0.02, body=True)
    mat('gap', 0.002, 0.9, spec=0.0, body=True)
    mat('gap_in', 0.002, 0.9, spec=0.0)
    mat('chrome', 0.78, 0.11, metal=1)
    mat('satin', 0.55, 0.27, metal=1)
    mat('drl', 0.42, 0.22, coat=0.8)
    mat('rubber', 0.018, 0.6)
    mat('rubber_in', 0.018, 0.6)
    mat('trim_black_in', 0.022, 0.42)
    mat('leather', 0.080, 0.37, coat=0.12, coat_r=0.20, bumps=[(300, 0.20, 0.0010), (85, 0.12, 0.0020)], mottle=0.10, rough_var=0.14, soft=True)
    mat('wheel_leather', 0.055, 0.36, bumps=[(420, 0.10, 0.0007)], rough_var=0.10, soft=True)
    mat('thread', 0.34, 0.6)
    mat('plastic', 0.030, 0.52, bumps=[(700, 0.05, 0.0004)])
    mat('dash_soft', 0.058, 0.44, bumps=[(330, 0.12, 0.0008), (60, 0.05, 0.0015)], mottle=0.08, rough_var=0.12, soft=True)
    mat('mesh', 0.03, 0.5, metal=0.4)


# ---------- lamps ----------

W = dict(dash=8.0, vent=1.3, line=8.5, pocket=3.6, handle=1.2, spill=2.4, foot=15.0, row2=21.0, screen=1.5, inner=0.55, third=2.4, side=6.5)
HEADLINER = 0.24     # how much of the light the missing roof lining would have thrown back


def lamps(k=None):
    w = dict(W)
    w.update(k or {})
    lip = cabin.lip
    down_back = (0, -0.80, -0.60)
    for pid, x0, x1, n in (('dash-l', -0.588, 0.100, 6), ('dash-r', 0.235, 0.588, 4)):
        x = np.linspace(x0, x1, n + 1)
        strip(pid, 1, np.stack([x, lip(x) - 0.0008, np.full_like(x, 0.9655)], 1), w['dash'], down_back, r=0.0031)
    for pid, sx in (('vent-l', -1), ('vent-r', 1)):
        c = np.array([sx * 0.662, float(lip(0.662)) - 0.040, 0.950])
        put = lambda V: place(V, c, rx=46, rz=sx * 6)
        v, f = ring(0.0412, 0.0023, 96, 10)
        lamp_body(pid, 1, put(v + np.array([0, 0, 0.0018])), f)
        nrm = put(np.array([[0, 0, 1.0]]))[0] - c
        area(pid + '.out', 'z1', c + nrm * 0.006, nrm, 0.080, 0.080, w['vent'], glossy=False, disk=True)
        area(pid + '.in', 'z1', c + nrm * 0.020, -nrm, 0.076, 0.076, w['vent'] * 0.10, glossy=False, disk=True)
        area(pid + '.g', 'z1', c + nrm * 0.004, nrm, 0.080, 0.080, 16 * 4 * 0.005, diffuse=False, disk=True)
        PIECES[pid] = (1, [tuple(map(float, c))])
    for sx, a in ((-1, 'l'), (1, 'r')):
        for row, b in (('front', 'f'), ('rear', 'r')):
            D = cabin.DOORS[row]
            y = np.linspace(*D['line'], 5)
            X = body.side_x(y) - 0.1618        # far enough in to be seen whole from above, past the edge of the pad
            strip(f'line-{b}{a}', 1, np.stack([sx * X, y, 0.9612 + body.rim_z(y) - 1.03], 1), w['line'], (-sx * 0.66, 0, -0.75), r=0.0029, parts=3, off=0.017)
            # the same line seen by the seats: its light goes across the cabin too, on backs and headrests
            for a0, a1 in zip(y[[0, 2]], y[[2, 4]]):
                m = (a0 + a1) / 2
                area(f'line-{b}{a}.side', 'z1', (sx * (body.side_x(m) - 0.170), m, 0.972 + body.rim_z(m) - 1.03), (-sx * 0.97, 0, 0.24), abs(a1 - a0), 0.008,
                     w['side'] * abs(a1 - a0), along=(0, 1, 0), glossy=False)
            y = np.linspace(*D['lamp'], 3)
            X = body.side_x(y) - 0.2245
            strip(f'pocket-{b}{a}', 1, np.stack([sx * X, y, np.full_like(y, 0.602)], 1), w['pocket'], (-sx * 0.50, 0, -0.86), r=0.0024, parts=2, look=lib.LOOK * 0.8)
            # the lamp hides under the armrest: the piece is where its light is seen
            PIECES[f'pocket-{b}{a}'] = (1, [(sx * (body.side_x(q) - 0.262), q, 0.580) for q in y])
            yh, zc = D['handle'], 0.886
            q = np.array([-0.046, 0.046])
            X = body.side_x(yh) - cabin.mid_n(zc + 0.019) + 0.0050
            P = np.stack([np.full(2, sx * X), yh + q, np.full(2, zc + 0.0185)], 1)
            pid = f'handle-{b}{a}'
            strip(pid, 2, P, w['handle'] / 0.092, (sx * 0.30, 0, -0.95), r=0.0022, gloss=60, look=lib.LOOK * 0.8, parts=1, width=0.006, off=0.004)
            Xs = body.side_x(yh) - cabin.mid_n(zc) - 0.016
            area(pid + '.spill', 'z2', (sx * Xs, yh, zc + 0.006), (-sx * 0.45, 0, -0.89), 0.095, 0.022, w['spill'], along=(0, 1, 0), glossy=False)
            PIECES[pid] = (2, [(sx * (X - 0.01), yh, zc)])
        area(f'foot-f{a}', 'z2', (sx * 0.365, 0.995, 0.612), (0, -0.46, -0.89), 0.24, 0.050, w['foot'], spread=130)
        PIECES[f'foot-f{a}'] = (2, [(sx * 0.365, 0.830, 0.385)])
        area(f'foot-row2{a}', 'z2', (sx * 0.365, -0.040, 0.470), (0, -0.66, -0.75), 0.34, 0.050, w['row2'])
    # Light that has no lamp of its own to be seen: what the windscreen sends back on the dash, what reaches the inner
    # side of the front seats, and the end of the rear door lines on the edges of the third row.
    x = np.linspace(-0.60, 0.60, 4)
    for a, b in zip(x[:-1], x[1:]):
        m = (a + b) / 2
        p = (m, body.cowl_y(m) - 0.150, 1.185)
        area('glow.screen', 'z1', p, (0, -0.55, -0.84), b - a, 0.05, w['screen'] * (b - a), glossy=False)
        area('glow.screen.g', 'z1', p, (0, -0.55, -0.84), b - a, 0.05, 16 * 4 * (b - a) * 0.05, diffuse=False)
    area('glow.inner', 'z1', (0, 0.40, 1.16), (0, -0.25, -1), 0.10, 0.50, w['inner'], glossy=False)
    for sx in (-1, 1):
        X = body.side_x(-1.6) - 0.180
        area('glow.third', 'z1', (sx * X, -1.62, 1.005), (-sx * 0.78, 0, -0.62), 0.70, 0.016, w['third'] * 0.70, along=(0, 1, 0), glossy=False)
        area('glow.third.g', 'z1', (sx * X, -1.62, 1.005), (-sx * 0.78, 0, -0.62), 0.70, 0.010, 40 * 4 * 0.70 * 0.010, along=(0, 1, 0), diffuse=False)
    PIECES['foot-row2'] = (2, [(x, -0.400, 0.385) for x in (-0.50, -0.25, 0.0, 0.25, 0.50)])


# ---------- moonlight ----------

def card(name, at, to, sx, sy, look, along=(1, 0, 0), power=1.6, power_long=None):
    """A soft white panel that only shiny things see: bright in the middle, nothing at its edges."""
    pl = power if power_long is None else power_long
    key = f'card_{look:.3f}_{power:.2f}_{pl:.2f}'
    if key not in lib.MATS:
        m = bpy.data.materials.new(key)
        m.use_nodes = True
        nt = m.node_tree
        nt.nodes.remove(nt.nodes['Principled BSDF'])
        tc = nt.nodes.new('ShaderNodeTexCoord')
        sep = nt.nodes.new('ShaderNodeSeparateXYZ')
        nt.links.new(tc.outputs['UV'], sep.inputs['Vector'])

        def op(kind, a, b=None):
            n = nt.nodes.new('ShaderNodeMath')
            n.operation = kind
            for k, v in enumerate((a, b)):
                if v is None:
                    continue
                if isinstance(v, (int, float)):
                    n.inputs[k].default_value = v
                else:
                    nt.links.new(v, n.inputs[k])
            return n.outputs['Value']
        hill = [op('POWER', op('MAXIMUM', op('SINE', op('MULTIPLY', sep.outputs[k], PI)), 0.0), q) for k, q in (('X', pl), ('Y', power))]
        e = nt.nodes.new('ShaderNodeEmission')
        nt.links.new(op('MULTIPLY', op('MULTIPLY', hill[0], hill[1]), look), e.inputs['Strength'])
        nt.links.new(e.outputs['Emission'], nt.nodes['Material Output'].inputs['Surface'])
        m.cycles.emission_sampling = 'NONE'
        lib.MATS[key] = m
    z = -(Vector(to) - Vector(at)).normalized()
    x = Vector(along)
    x = (x - z * x.dot(z)).normalized()
    y = z.cross(x)
    me = bpy.data.meshes.new(name)
    me.from_pydata([(-sx / 2, -sy / 2, 0), (sx / 2, -sy / 2, 0), (sx / 2, sy / 2, 0), (-sx / 2, sy / 2, 0)], [], [(0, 1, 2, 3)])
    uv = me.uv_layers.new(name='uv')
    for k, c in enumerate(((0, 0), (1, 0), (1, 1), (0, 1))):
        uv.data[k].uv = c
    me.materials.append(lib.MATS[key])
    ob = bpy.data.objects.new(name, me)
    ob.matrix_world = Matrix(((x.x, y.x, z.x, at[0]), (x.y, y.y, z.y, at[1]), (x.z, y.z, z.z, at[2]), (0, 0, 0, 1)))
    bpy.context.scene.collection.objects.link(ob)
    ob.lightgroup = 'base'
    ob.visible_camera = ob.visible_diffuse = ob.visible_shadow = ob.visible_transmission = False
    return ob


def moon(k=1.0):
    def light(name, at, to, sx, sy, watts, along=(1, 0, 0)):
        ob = area(name, 'base', at, Vector(to) - Vector(at), sx, sy, watts * k, along=along, glossy=False)
        ob.data.cycles.use_multiple_importance_sampling = False      # the lining below must not hide them
    light('key', (-3.4, 2.4, 5.4), (0, 0.1, 0.8), 3.0, 3.0, 34)
    light('fill', (2.8, -3.5, 5.0), (0, -0.6, 0.8), 3.0, 3.0, 6)
    # The car is drawn by its edges: long panels low on both sides, in front and behind. The big ones overhead are dim.
    card('sheen', (-1.2, 7.6, 6.0), (0, 1.8, 1.0), 11.0, 6.5, 0.42 * k, power=1.3)
    card('soft_top', (-2.6, 0.8, 6.5), (0, 0, 1.0), 7.0, 8.0, 0.16 * k)
    card('rim_left', (-4.2, 0.8, 1.95), (-0.8, 0.8, 1.0), 13.0, 1.9, 6.0 * k, along=(0, 1, 0), power=1.2, power_long=0.6)
    card('rim_right', (4.2, 0.8, 1.90), (0.8, 0.8, 1.0), 13.0, 1.7, 4.4 * k, along=(0, 1, 0), power=1.2, power_long=0.6)
    card('rim_front', (0, 7.2, 2.1), (0, 2.0, 1.0), 8.0, 1.7, 4.0 * k, power=1.2, power_long=0.8)
    card('rim_tail', (0, -6.4, 2.1), (0, -2.0, 1.0), 8.0, 1.7, 4.0 * k, power=1.2, power_long=0.8)
    card('screen_sheen', (-1.0, -5.4, 3.4), (0, 0.9, 1.0), 2.4, 1.2, 1.6 * k, along=(1, 0, 0.55))


def headliner():
    """The roof is off, but in the car its pale lining throws a little of every colour back down. Only matt light sees it."""
    m = bpy.data.materials.new('headliner')
    m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (HEADLINER,) * 3 + (1,)
    p.inputs['Roughness'].default_value = 1.0
    p.inputs['Specular IOR Level'].default_value = 0.0
    x, y = np.meshgrid(np.linspace(-0.74, 0.74, 9), np.linspace(-2.05, 1.05, 21), indexing='ij')
    ob = add('headliner', np.stack([x, y, 1.70 - 0.10 * (x / 0.74) ** 2], -1), gridf(9, 21), m)
    ob.visible_camera = ob.visible_glossy = ob.visible_transmission = ob.visible_shadow = False


# ---------- camera ----------

CAMS = {
    'A': dict(y=-0.35, h=4.4, tilt=0),       # straight down, lens shifted
    'B': dict(y=-0.75, h=3.9, tilt=0),       # further back and closer: more of the dash face and door faces
    'E': dict(y=-0.70, h=3.9, tilt=0),       # the one in use
    'D': dict(y=-0.92, h=3.95, tilt=4),      # the same with a little lean, as a person would hold a camera
    'C': dict(y=-1.35, h=4.5, tilt=13),      # from behind, leaning forward
}


def view_points():
    s = np.linspace(0, body.PERIM, 600, endpoint=False)
    return np.vstack([body.surf(s, np.full_like(s, d)) for d in (0.0, 0.015, 0.03, 0.05)])


def camera(name='A', height=0.90, **over):
    c = dict(CAMS[name], **over)
    cam = bpy.data.cameras.new('cam')
    ob = bpy.data.objects.new('cam', cam)
    bpy.context.scene.collection.objects.link(ob)
    ob.location = (0, c['y'], c['h'])
    ob.rotation_euler = (math.radians(c['tilt']), 0, 0)
    bpy.context.scene.camera = ob
    bpy.context.view_layer.update()
    P = view_points() - np.array(ob.location)
    R = np.array(ob.matrix_world.to_3x3())
    Q = P @ R
    u, v = Q[:, 0] / -Q[:, 2], Q[:, 1] / -Q[:, 2]
    cam.sensor_fit = 'VERTICAL'
    cam.sensor_height = 36
    f = height / (v.max() - v.min())
    cam.lens = 36 * f
    cam.shift_y = (v.max() + v.min()) / 2 * f
    cam.clip_start = 0.05
    r = bpy.context.scene.render
    asp = r.resolution_x / r.resolution_y
    print(f'CAMERA {name} {c} lens {cam.lens:.1f} body width {2 * u.max() * f / asp:.3f} of the image')
    return ob


def build(cam='A', over=None, w=None, moon_k=1.0):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    world = bpy.data.worlds.new('dark')
    sc.world = world
    world.use_nodes = True
    world.node_tree.nodes['Background'].inputs['Color'].default_value = (0, 0, 0, 1)
    lib.MATS.clear()
    palette()
    body.build()
    seats.build()
    cabin.build()
    lamps(w)
    moon(moon_k)
    headliner()
    n = sum(len(o.data.polygons) for o in bpy.data.objects if o.type == 'MESH')
    print('FACES', n, 'OBJECTS', len(bpy.data.objects))
