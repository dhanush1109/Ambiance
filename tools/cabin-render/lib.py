# Mesh, material and lamp helpers. Everything is made of numpy grids, in metres.
# Axes: x to the car's right, y towards the nose, z up from the ground.
import math

import bpy
import numpy as np
from mathutils import Matrix, Vector

PI = math.pi
MATS = {}


# ---------- numbers ----------

def smooth(a, b, x):
    t = np.clip((np.asarray(x, dtype=float) - a) / (b - a), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def lerp(a, b, t):
    return a + (b - a) * t


def spline(P, n, closed=False):
    """Cubic spline through P, n points evenly spaced along it."""
    P = np.asarray(P, float)
    if closed:
        P = np.vstack([P, P[:1]])
    d = np.maximum(np.linalg.norm(np.diff(P, axis=0), axis=1), 1e-9)
    t = np.concatenate([[0], np.cumsum(d)])
    N = len(P)
    h = np.diff(t)
    A = np.zeros((N, N))
    R = np.zeros((N, P.shape[1]))
    for i in range(1, N - 1):
        A[i, i - 1] = h[i - 1]
        A[i, i] = 2 * (h[i - 1] + h[i])
        A[i, i + 1] = h[i]
        R[i] = 6 * ((P[i + 1] - P[i]) / h[i] - (P[i] - P[i - 1]) / h[i - 1])
    if closed:
        A[0, 0] = 2 * (h[0] + h[-1])
        A[0, 1] = h[0]
        A[0, N - 2] = h[-1]
        R[0] = 6 * ((P[1] - P[0]) / h[0] - (P[-1] - P[-2]) / h[-1])
        A[-1, 0] = 1
        A[-1, -1] = -1
    else:
        A[0, 0] = 1
        A[-1, -1] = 1
    M = np.linalg.solve(A, R)

    def ev(q):
        i = np.clip(np.searchsorted(t, q, side='right') - 1, 0, N - 2)
        hi = h[i][:, None]
        a = (t[i + 1] - q)[:, None] / hi
        b = (q - t[i])[:, None] / hi
        return a * P[i] + b * P[i + 1] + ((a ** 3 - a) * M[i] + (b ** 3 - b) * M[i + 1]) * hi * hi / 6

    q = np.linspace(0, t[-1], max(n, N) * 10)
    C = ev(q)
    L = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(C, axis=0), axis=1))])
    out = ev(np.interp(np.linspace(0, L[-1], n + 1 if closed else n), L, q))
    return out[:-1] if closed else out


def noise2(x, y, seed, scale):
    """Soft value noise, for creases and softness that no hand would make even."""
    rng = np.random.default_rng(seed)
    G = rng.uniform(-1, 1, (64, 64))
    u = np.asarray(x) / scale + 31.7
    v = np.asarray(y) / scale + 17.3
    i = np.floor(u).astype(int)
    j = np.floor(v).astype(int)
    fu = u - i
    fv = v - j
    fu = fu * fu * (3 - 2 * fu)
    fv = fv * fv * (3 - 2 * fv)
    g = lambda a, b: G[a % 64, b % 64]
    return ((g(i, j) * (1 - fu) + g(i + 1, j) * fu) * (1 - fv)
            + (g(i, j + 1) * (1 - fu) + g(i + 1, j + 1) * fu) * fv)


# ---------- meshes ----------

def gridf(nu, nv, cu=False, cv=False):
    I, J = np.meshgrid(np.arange(nu if cu else nu - 1), np.arange(nv if cv else nv - 1), indexing='ij')
    a, b = (I + 1) % nu, (J + 1) % nv
    return np.stack([I * nv + J, a * nv + J, a * nv + b, I * nv + b], -1).reshape(-1, 4)


def add(name, V, F, mat, mirror=False, sub=0, flip=False, smooth_faces=True):
    """Put a mesh of quads into the scene. mirror=True adds its twin on the other side of the car."""
    V = np.asarray(V, float).reshape(-1, 3)
    F = np.asarray(F, np.int64)
    if flip:
        F = F[:, ::-1]
    obs = []
    for side in ((1, -1) if mirror else (1,)):
        W = V * np.array([side, 1, 1])
        G = F if side == 1 else F[:, ::-1]
        me = bpy.data.meshes.new(name)
        me.vertices.add(len(W))
        me.vertices.foreach_set('co', W.astype(np.float32).ravel())
        k = G.shape[1]
        me.loops.add(G.size)
        me.loops.foreach_set('vertex_index', G.astype(np.int32).ravel())
        me.polygons.add(len(G))
        me.polygons.foreach_set('loop_start', np.arange(0, G.size, k, dtype=np.int32))
        me.polygons.foreach_set('use_smooth', np.full(len(G), smooth_faces))
        me.update(calc_edges=True)
        me.validate()
        me.materials.append(mat)
        ob = bpy.data.objects.new(name + ('' if side == 1 else '.m'), me)
        bpy.context.scene.collection.objects.link(ob)
        if sub:
            m = ob.modifiers.new('sub', 'SUBSURF')
            m.levels = m.render_levels = sub
        obs.append(ob)
    return obs[0] if len(obs) == 1 else obs


def cut(V, F, inside):
    """Drop the faces whose middle is inside a shape, to make a real hole."""
    c = V[F].mean(axis=1)
    return F[~inside(c[:, 0], c[:, 1], c[:, 2])]


def rbox(size, r, res=0.01, seg=4):
    """A box of quads with rounded edges. r may differ per axis."""
    s = np.array(size, float) / 2
    r = np.minimum(np.broadcast_to(np.asarray(r, float), (3,)).copy(), s * 0.999)
    res = np.broadcast_to(np.asarray(res, float), (3,))
    ax = []
    for k in range(3):
        core = s[k] - r[k]
        mid = np.linspace(-core, core, max(1, int(round(2 * core / res[k]))) + 1)
        e = np.tan(np.linspace(0, 1, seg + 1)[1:] * PI / 4)
        ax.append(np.concatenate([-(core + r[k] * e[::-1]), mid, core + r[k] * e]))
    verts, faces, off = [], [], 0
    for k in range(3):
        i, j = (k + 1) % 3, (k + 2) % 3
        A, B = np.meshgrid(ax[i], ax[j], indexing='ij')
        for sg in (1, -1):
            P = np.zeros(A.shape + (3,))
            P[..., i] = A
            P[..., j] = B
            P[..., k] = sg * s[k]
            f = gridf(*A.shape) + off
            verts.append(P.reshape(-1, 3))
            faces.append(f if sg > 0 else f[:, ::-1])
            off += A.size
    V = np.concatenate(verts)
    F = np.concatenate(faces)
    key = np.round(V / 1e-6).astype(np.int64)
    _, first, inv = np.unique(key, axis=0, return_index=True, return_inverse=True)
    V = V[first]
    F = inv.reshape(-1)[F]
    inner = np.clip(V, -(s - r), s - r)
    d = (V - inner) / r
    L = np.linalg.norm(d, axis=1, keepdims=True)
    L[L == 0] = 1
    return inner + d / L * r, F


def place(V, o=(0, 0, 0), rx=0.0, ry=0.0, rz=0.0):
    """Turn about x, then y, then z (degrees), then move."""
    a, b, c = (math.radians(q) for q in (rx, ry, rz))
    X = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    Y = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    Z = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return np.asarray(V, float) @ (Z @ Y @ X).T + np.asarray(o, float)


def frame(V, o, X, Y, Z):
    return np.asarray(V, float) @ np.array([X, Y, Z], float) + np.asarray(o, float)


def _frames(P, up, closed):
    T = (np.roll(P, -1, 0) - np.roll(P, 1, 0)) if closed else np.gradient(P, axis=0)
    T /= np.maximum(np.linalg.norm(T, axis=1, keepdims=True), 1e-12)
    N = np.cross(np.broadcast_to(np.asarray(up, float), T.shape), T)
    n = np.linalg.norm(N, axis=1, keepdims=True)
    if (n < 1e-4).any():
        N = np.where(n < 1e-4, np.cross(np.array([0.0, 1.0, 0.0]), T), N)
        n = np.linalg.norm(N, axis=1, keepdims=True)
    N /= np.maximum(n, 1e-12)
    return T, N, np.cross(T, N)


def tube(path, r, sides=10, closed=False, up=(0, 0, 1), flat=1.0):
    """Round bar along a path, with round ends."""
    P = np.asarray(path, float)
    R = np.broadcast_to(np.asarray(r, float), (len(P),)).copy()
    T, N, B = _frames(P, up, closed)
    if not closed:
        k = np.array([0.0, 0.35, 0.65, 0.9]) * PI / 2
        head = [P[0] - T[0] * R[0] * math.cos(q) for q in k]
        tail = [P[-1] + T[-1] * R[-1] * math.sin(q) for q in (PI / 2 - k[::-1])]
        rh = [max(R[0] * math.sin(q), R[0] * 0.02) for q in k]
        rt = [max(R[-1] * math.cos(q), R[-1] * 0.02) for q in (PI / 2 - k[::-1])]
        P = np.vstack([head, P, tail])
        R = np.concatenate([rh, R, rt])
        N = np.vstack([np.repeat(N[:1], 4, 0), N, np.repeat(N[-1:], 4, 0)])
        B = np.vstack([np.repeat(B[:1], 4, 0), B, np.repeat(B[-1:], 4, 0)])
    a = np.linspace(0, 2 * PI, sides, endpoint=False)
    V = P[:, None] + R[:, None, None] * (np.cos(a)[None, :, None] * N[:, None] + flat * np.sin(a)[None, :, None] * B[:, None])
    return V.reshape(-1, 3), gridf(len(P), sides, closed, True)


def sweep(path, sec, up=(0, 0, 1), closed=False, closed_sec=False):
    """Carry a section (sideways, up) along a path."""
    P = np.asarray(path, float)
    S = np.asarray(sec, float)
    _, N, B = _frames(P, up, closed)
    V = P[:, None] + S[None, :, 0, None] * N[:, None] + S[None, :, 1, None] * B[:, None]
    return V.reshape(-1, 3), gridf(len(P), len(S), closed, closed_sec)


def ring(R, r, n=72, sides=10, squash=1.0):
    a = np.linspace(0, 2 * PI, n, endpoint=False)
    return tube(np.stack([R * np.cos(a), R * squash * np.sin(a), 0 * a], 1), r, sides, closed=True)


def disc(R, n=48, rings=6, dish=0.0, squash=1.0):
    """Round plate; dish > 0 makes it a bowl."""
    k = np.linspace(1e-3, 1, rings)
    a = np.linspace(0, 2 * PI, n, endpoint=False)
    K, A = np.meshgrid(k, a, indexing='ij')
    V = np.stack([R * K * np.cos(A), R * squash * K * np.sin(A), -dish * (1 - K ** 2)], -1)
    return V.reshape(-1, 3), gridf(rings, n, False, True)


def lathe(prof, n=48):
    """Turn a (radius, height) line about z."""
    S = np.asarray(prof, float)
    a = np.linspace(0, 2 * PI, n, endpoint=False)
    V = np.stack([S[:, None, 0] * np.cos(a), S[:, None, 0] * np.sin(a), np.repeat(S[:, None, 1], n, 1)], -1)
    return V.reshape(-1, 3), gridf(len(S), n, False, True)


def join(parts):
    V, F, off = [], [], 0
    for v, f in parts:
        V.append(np.asarray(v).reshape(-1, 3))
        F.append(np.asarray(f) + off)
        off += len(V[-1])
    return np.concatenate(V), np.concatenate(F)


def dashes(path, length=0.0062, gap=0.0034, r=0.00105):
    """Thread seen as stitches along a line."""
    P = np.asarray(path, float)
    L = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(P, axis=0), axis=1))])
    at = np.arange(gap, L[-1] - length, length + gap)
    if len(at) == 0:
        return None
    pt = lambda q: np.stack([np.interp(q, L, P[:, k]) for k in range(3)], -1)
    A, B = pt(at), pt(at + length)
    T = B - A
    T /= np.maximum(np.linalg.norm(T, axis=1, keepdims=True), 1e-9)
    ref = np.where(np.abs(T[:, 2:3]) > 0.9, np.array([[1.0, 0, 0]]), np.array([[0, 0, 1.0]]))
    N = np.cross(ref, T)
    N /= np.linalg.norm(N, axis=1, keepdims=True)
    M = np.cross(T, N)
    a = np.linspace(0, 2 * PI, 6, endpoint=False)
    stations = [(0.0, 0.25), (0.18, 1.0), (0.82, 1.0), (1.0, 0.25)]
    V = np.stack([A[:, None] * (1 - s) + B[:, None] * s
                  + r * k * (np.cos(a)[None, :, None] * N[:, None] + np.sin(a)[None, :, None] * M[:, None])
                  for s, k in stations], 1)
    f = gridf(4, 6, False, True)
    F = (f[None] + (np.arange(len(at)) * 24)[:, None, None]).reshape(-1, 4)
    return V.reshape(-1, 3), F


# ---------- materials ----------

def _aov(nt, name, value=1.0):
    n = nt.nodes.new('ShaderNodeOutputAOV')
    n.aov_name = name
    n.inputs['Value'].default_value = value
    return n


def mat(name, base=0.05, rough=0.5, metal=0.0, spec=0.5, coat=0.0, coat_r=0.05, sheen=0.0,
        bumps=(), mottle=0.0, rough_var=0.0, var_scale=9.0, body=False, floor=False, soft=False):
    """Grey material. bumps: (noise scale 1/m, strength, depth in m). mottle and rough_var break the evenness."""
    if name in MATS:
        return MATS[name]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    p = nt.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (base, base, base, 1)
    p.inputs['Roughness'].default_value = rough
    p.inputs['Metallic'].default_value = metal
    p.inputs['Specular IOR Level'].default_value = spec
    p.inputs['Coat Weight'].default_value = coat
    p.inputs['Coat Roughness'].default_value = coat_r
    p.inputs['Sheen Weight'].default_value = sheen
    p.inputs['Sheen Roughness'].default_value = 0.4
    tc = None
    if bumps or mottle or rough_var:
        tc = nt.nodes.new('ShaderNodeTexCoord')
    prev = None
    for scale, strength, depth in bumps:
        t = nt.nodes.new('ShaderNodeTexNoise')
        t.inputs['Scale'].default_value = scale
        t.inputs['Detail'].default_value = 2.0
        nt.links.new(tc.outputs['Object'], t.inputs['Vector'])
        b = nt.nodes.new('ShaderNodeBump')
        b.inputs['Strength'].default_value = strength
        b.inputs['Distance'].default_value = depth
        nt.links.new(t.outputs['Fac'], b.inputs['Height'])
        if prev:
            nt.links.new(prev.outputs['Normal'], b.inputs['Normal'])
        prev = b
    if prev:
        nt.links.new(prev.outputs['Normal'], p.inputs['Normal'])
    if mottle or rough_var:
        t = nt.nodes.new('ShaderNodeTexNoise')
        t.inputs['Scale'].default_value = var_scale
        t.inputs['Detail'].default_value = 3.0
        nt.links.new(tc.outputs['Object'], t.inputs['Vector'])
        for amount, value, sock in ((mottle, base, 'Base Color'), (rough_var, rough, 'Roughness')):
            if not amount:
                continue
            r = nt.nodes.new('ShaderNodeMapRange')
            r.inputs['From Min'].default_value = 0.3
            r.inputs['From Max'].default_value = 0.7
            r.inputs['To Min'].default_value = value * (1 - amount)
            r.inputs['To Max'].default_value = value * (1 + amount)
            nt.links.new(t.outputs['Fac'], r.inputs['Value'])
            nt.links.new(r.outputs['Result'], p.inputs[sock])
    _aov(nt, 'mask')
    if body:
        _aov(nt, 'body')
    if floor:
        _aov(nt, 'floor')
    if soft:
        _aov(nt, 'soft')
    MATS[name] = m
    return m


def glass(name='thin_glass', rough=0.02, tint=0.75, ior=1.5):
    """Thin pane: lets the view through, mirrors at a slant. No refraction, so no noise from it."""
    if name in MATS:
        return MATS[name]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.remove(nt.nodes['Principled BSDF'])
    t = nt.nodes.new('ShaderNodeBsdfTransparent')
    t.inputs['Color'].default_value = (tint, tint, tint, 1)
    g = nt.nodes.new('ShaderNodeBsdfAnisotropic')
    g.inputs['Roughness'].default_value = rough
    f = nt.nodes.new('ShaderNodeFresnel')
    f.inputs['IOR'].default_value = ior
    x = nt.nodes.new('ShaderNodeMixShader')
    nt.links.new(f.outputs['Fac'], x.inputs['Fac'])
    nt.links.new(t.outputs['BSDF'], x.inputs[1])
    nt.links.new(g.outputs['BSDF'], x.inputs[2])
    nt.links.new(x.outputs['Shader'], nt.nodes['Material Output'].inputs['Surface'])
    _aov(nt, 'mask')
    MATS[name] = m
    return m


# ---------- lamps ----------
# A real light guide is hundreds of times brighter than the leather beside it. A photograph shows both only because
# the bright one is clipped. So each lamp is three things: the glowing surface the camera sees (LOOK), the light it
# throws on matt things (watts), and what shiny things mirror of it (GLOSS). All three can be tuned apart.
LOOK = 6.5
GLOSS = 110.0
LAMP_OBJECTS = []
PIECES = {}


def lamp_mat(zone, look):
    name = f'lamp{zone}_{look:.2f}'
    if name in MATS:
        return MATS[name]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.remove(nt.nodes['Principled BSDF'])
    e = nt.nodes.new('ShaderNodeEmission')
    e.inputs['Strength'].default_value = look
    nt.links.new(e.outputs['Emission'], nt.nodes['Material Output'].inputs['Surface'])
    m.cycles.emission_sampling = 'NONE'
    _aov(nt, 'mask')
    _aov(nt, f'core{zone}', look)
    MATS[name] = m
    return m


def lamp_body(name, zone, V, F, look=None, mirror=False):
    obs = add(name, V, F, lamp_mat(zone, LOOK if look is None else look), mirror=mirror)
    for ob in (obs if isinstance(obs, list) else [obs]):
        ob.lightgroup = f'z{zone}'
        ob.visible_diffuse = ob.visible_glossy = ob.visible_transmission = ob.visible_shadow = False
        LAMP_OBJECTS.append(ob)
    return obs


def area(name, group, at, aim, sx, sy, watts, along=(1, 0, 0), diffuse=True, glossy=True, spread=180, disk=False):
    """One flat light. aim: where it looks. along: direction of its long side."""
    L = bpy.data.lights.new(name, 'AREA')
    L.shape = 'ELLIPSE' if disk else 'RECTANGLE'
    L.size, L.size_y = sx, sy
    L.energy = watts
    L.spread = math.radians(spread)
    z = -Vector(aim).normalized()
    x = Vector(along).normalized()
    x = (x - z * x.dot(z)).normalized()
    y = z.cross(x)
    ob = bpy.data.objects.new(name, L)
    ob.matrix_world = Matrix((
        (x.x, y.x, z.x, at[0]), (x.y, y.y, z.y, at[1]), (x.z, y.z, z.z, at[2]), (0, 0, 0, 1)))
    bpy.context.scene.collection.objects.link(ob)
    ob.lightgroup = group
    ob.visible_camera = False
    ob.visible_diffuse = diffuse
    ob.visible_glossy = glossy
    ob.visible_transmission = False
    return ob


def strip(pid, zone, path, watts_per_m, aim, r=0.003, look=None, gloss=None, width=0.008, off=0.006, body=True, parts=None):
    """A light guide along a path (few knots), as a glowing rod plus flat lights for each stretch."""
    K = np.asarray(path, float)
    fine = spline(K, 80) if len(K) > 2 else np.linspace(K[0], K[-1], 40)
    if body:
        lamp_body(pid, zone, *tube(fine, r, 10), look=look)
    n = parts or max(1, len(K) - 1)
    Q = fine[np.linspace(0, len(fine) - 1, n + 1).round().astype(int)]
    g = GLOSS if gloss is None else gloss
    aim = np.asarray(aim, float) / np.linalg.norm(aim)
    for a, b in zip(Q[:-1], Q[1:]):
        L = float(np.linalg.norm(b - a))
        at = (a + b) / 2 + aim * off
        area(pid + '.d', f'z{zone}', at, aim, L, width, watts_per_m * L, b - a, True, False)
        if g:
            area(pid + '.g', f'z{zone}', (a + b) / 2 + aim * r, aim, L, 2 * r, g * 4 * L * 2 * r, b - a, False, True)  # Cycles: radiance = watts / (4 area)
    PIECES[pid] = (zone, [tuple(map(float, p)) for p in fine[np.linspace(0, len(fine) - 1, 6 if len(K) > 2 else 2).round().astype(int)]])
