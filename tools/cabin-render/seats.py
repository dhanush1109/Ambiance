# Seats: padded shapes with sewn-in inserts, bolsters, seams and thread.
import numpy as np

from lib import *


def _sd(x, y, boxes, r=0.035):
    """Signed distance to the nearest sewn insert (negative inside)."""
    best = np.full(np.shape(x), 9.0)
    for xa, xb, ya, yb in boxes:
        qx = np.abs(x - (xa + xb) / 2) - (xb - xa) / 2 + r
        qy = np.abs(y - (ya + yb) / 2) - (yb - ya) / 2 + r
        d = np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r
        best = np.minimum(best, d)
    return best


def _groove(d, depth, k):
    return -depth * np.exp(-(np.abs(d) / k) ** 1.4)


def pad(x0, x1, L, t, boxes, hb, flutes, seed, R=(0.045, 0.045, 0.042), res=0.0052, back=False, taper=0.0, roll=0.032, hm=None):
    """Returns mesh and the function that shapes it. Local: x across, y along, z out of the soft side."""
    w = x1 - x0
    V, F = rbox((w, L, t), R, res, 7)
    V[:, 0] += (x0 + x1) / 2
    hl, hr = hb
    hm = (hl + hr) / 2 if hm is None else hm
    first, last = boxes[0][0], boxes[-1][1]

    def shape(P):
        x, y, z = P[:, 0].copy(), P[:, 1].copy(), P[:, 2].copy()
        v = (y + L / 2) / L
        top = smooth(-0.10 * t, 0.46 * t, z)
        sd = _sd(x, y, boxes)
        h = np.where(x < first + 0.02, hl, np.where(x > last - 0.02, hr, hm))
        raise_ = h * smooth(-0.004, 0.060, sd)
        inside = smooth(0.002, -0.012, sd)
        if back:
            raise_ = raise_ * (1 - 0.72 * smooth(0.52, 0.92, v)) * smooth(-0.10, 0.16, v)
            dz = raise_ + 0.016 * np.exp(-((v - 0.26) / 0.17) ** 2) - 0.010 * smooth(0.55, 0.8, v)
            dz -= 0.016 * smooth(0.90, 1.0, v)
        else:
            raise_ = raise_ * lerp(0.75, 1.0, smooth(0.0, 0.4, v)) * (1 - 0.45 * smooth(0.80, 1.0, v))
            dz = raise_ - roll * smooth(0.70, 1.0, v) ** 1.3 + 0.010 * (1 - smooth(0.0, 0.25, v))
        dz = dz + _groove(sd, 0.0085, 0.0075)
        for yk in flutes:
            dz = dz + inside * _groove(y - yk, 0.0070, 0.0085)
        # the insert sags a little where one sits, and leather is never quite even
        for xa, xb, ya, yb in boxes:
            dz = dz - 0.007 * np.exp(-((x - (xa + xb) / 2) / (0.36 * (xb - xa))) ** 2 - ((y - (ya + yb) / 2) / (0.34 * (yb - ya))) ** 2)
        dz = dz + 0.0022 * noise2(x, y, seed, 0.075) + 0.0010 * noise2(x, y, seed + 1, 0.024)
        z = z + top * dz
        if taper:
            c = (x0 + x1) / 2
            x = c + (x - c) * (1 - taper * smooth(0.50, 1.0, v) - 0.05 * smooth(0.22, 0.0, v))
        return np.stack([x, y, z], 1)
    return shape(V), F, shape


def seam_path(box, off, r=0.035, open_bottom=False):
    """Round the insert, off metres outside its seam."""
    xa, xb, ya, yb = box[0] - off, box[1] + off, box[2] - off, box[3] + off
    r = r + off
    q = np.linspace(0, PI / 2, 12)
    cs = [(xb - r, ya + r, -PI / 2), (xb - r, yb - r, 0), (xa + r, yb - r, PI / 2), (xa + r, ya + r, PI)]
    P = [np.stack([cx + r * np.cos(a0 + q), cy + r * np.sin(a0 + q)], 1) for cx, cy, a0 in cs]
    P = np.vstack(P + [P[0][:1]])
    d = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(P, axis=0), axis=1))])
    n = int(d[-1] / 0.004)
    u = np.linspace(0, d[-1], n)
    return np.stack([np.interp(u, d, P[:, 0]), np.interp(u, d, P[:, 1])], 1)


def headrest(name, xc, base, up, nrm, w=0.265, h=0.170, t=0.105, posts=0.060, leather=None, chrome=None, lean=0.0, seed=0, mirror=False, lift=0.030):
    X = np.array([1.0, 0, 0])
    a = math.radians(lean)
    U = np.array(up) * math.cos(a) + np.array(nrm) * math.sin(a)
    N = np.array(nrm) * math.cos(a) - np.array(up) * math.sin(a)
    V, F = rbox((w, h, t), (0.055, 0.052, 0.046), 0.0055, 8)
    x, y, z = V.T.copy()
    k = y / h + 0.5
    edge = np.maximum(np.abs(x) / (w / 2), np.abs(y) / (h / 2))
    z = z - 0.55 * x ** 2 / w * smooth(-t / 2, t / 2, z) + 0.006 * np.exp(-((k - 0.45) / 0.3) ** 2)
    s = 1 + _groove(z - 0.010, 0.030, 0.0050) * smooth(0.55, 0.9, edge)
    x, y = x * s * (1 - 0.13 * smooth(0.35, 1.0, k)), y * s
    front = smooth(0.2 * t, 0.45 * t, z)
    z = z + front * _groove(np.abs(x) - 0.30 * w, 0.0055, 0.0065) * smooth(0.98, 0.80, edge)
    z = z + front * 0.0016 * noise2(x, y, seed + 40, 0.05)
    o = np.array(base) + np.array(up) * lift + U * (h / 2) + np.array([xc, 0, 0])
    add(name, frame(np.stack([x, y, z], 1), o + N * 0.004, X, U, N), F, leather, mirror=mirror, flip=True)
    for sx in (-posts, posts):
        p0 = np.array(base) - np.array(up) * 0.03 + np.array([xc + sx, 0, 0])
        p1 = o - U * (h / 2 - 0.03) + X * sx
        add(name + '_post', *tube(np.linspace(p0, p1, 6), 0.0058, 12, up=(1, 0, 0)), chrome, mirror=mirror)
        c = np.array(base) + np.array(up) * 0.002 + np.array([xc + sx, 0, 0])
        v, f = lathe([(0.0062, 0.010), (0.013, 0.008), (0.0145, 0.0), (0.0145, -0.01)], 24)
        add(name + '_collar', frame(v, c, X, np.array(nrm) * -1, up), f, mat('trim_black_in', 0.022, 0.42), mirror=mirror)


def seat_part(name, args, kw, o, X, Y, Z, leather, thread, mirror=False, stitch=True):
    V, F, shape = pad(*args, **kw)
    left = np.linalg.det(np.array([X, Y, Z], float)) < 0
    add(name, frame(V, o, X, Y, Z), F, leather, mirror=mirror, flip=left)
    if not stitch:
        return
    t, boxes = args[3], args[4]
    parts = []
    for b in boxes:
        for off in (0.0075,):
            P = seam_path(b, off)
            P3 = shape(np.column_stack([P, np.full(len(P), t / 2)]))
            P3[:, 2] += 0.0004
            d = dashes(P3)
            if d:
                parts.append(d)
    v, f = join(parts)
    add(name + '_thread', frame(v, o, X, Y, Z), f, thread, mirror=mirror)


def slope(deg):
    a = math.radians(deg)
    return np.array([0, -math.sin(a), math.cos(a)]), np.array([0, math.cos(a), math.sin(a)])


def build():
    X = np.array([1.0, 0, 0])
    leather = mat('leather', 0.074, 0.40, spec=0.5, bumps=[(260, 0.10, 0.0010), (70, 0.08, 0.0020)], mottle=0.10, rough_var=0.14)
    thread = mat('thread', 0.34, 0.6)
    chrome = mat('chrome')
    plastic = mat('plastic', 0.030, 0.55, bumps=[(700, 0.05, 0.0004)])
    satin = mat('satin')

    # ---- front buckets ----
    xc, w = 0.362, 0.484
    a = math.radians(5)
    Y, Z = np.array([0, math.cos(a), math.sin(a)]), np.array([0, -math.sin(a), math.cos(a)])
    fl = [-0.150, -0.095, -0.040, 0.015, 0.070, 0.125]
    seat_part('front_cushion', (xc - w / 2, xc + w / 2, 0.50, 0.15, [(xc - 0.150, xc + 0.150, -0.30, 0.182)], (0.040, 0.040), fl, 3),
              {}, (0, 0.285, 0.612), X, Y, Z, leather, thread, mirror=True)
    U, N = slope(25)
    base = np.array([0, 0.052, 0.640])
    fl = [-0.170, -0.115, -0.060, -0.005, 0.050, 0.105]
    seat_part('front_back', (xc - w / 2, xc + w / 2, 0.60, 0.115, [(xc - 0.146, xc + 0.146, -0.36, 0.155)], (0.058, 0.058), fl, 9),
              dict(back=True, taper=0.17, R=(0.060, 0.070, 0.050)), base + U * 0.30, X, U, N, leather, thread, mirror=True)
    headrest('front_head', xc, base + U * 0.60, U, N, w=0.270, h=0.182, t=0.112, leather=leather, chrome=chrome, lean=9, seed=3, mirror=True, lift=0.056)
    v, f = rbox((0.455, 0.44, 0.15), (0.03, 0.04, 0.03), 0.03, 4)
    add('front_base', place(v, (xc, 0.27, 0.485)), f, plastic, mirror=True)
    for dx in (-0.165, 0.165):
        v, f = rbox((0.030, 0.62, 0.022), (0.004, 0.006, 0.004), 0.05, 3)
        add('rail', place(v, (xc + dx, 0.31, 0.378)), f, satin, mirror=True)
    # the shell behind each front seat, with a net pocket: this is what the second row looks at
    v, f = rbox((0.40, 0.42, 0.030), (0.06, 0.06, 0.012), 0.02, 5)
    add('front_shell', frame(v, base + U * 0.25 - N * 0.062 + X * xc, X, U, N), f, plastic, mirror=True, flip=True)

    # ---- second row, 40:60 ----
    Y2, Z2 = Y, Z
    fl = [-0.140, -0.085, -0.030, 0.025, 0.080, 0.135]
    parts = [(-0.603, -0.2085, [(-0.545, -0.262)], (0.030, 0.014)),
             (-0.2015, 0.603, [(-0.130, 0.130), (0.262, 0.545)], (0.012, 0.030))]
    U2, N2 = slope(25)
    b2 = np.array([0, -1.050, 0.632])
    for i, (x0, x1, ins, hb) in enumerate(parts):
        seat_part(f'row2_cushion{i}', (x0, x1, 0.475, 0.15, [(p, q, -0.30, 0.172) for p, q in ins], hb, fl, 21 + i), dict(hm=0.012),
                  (0, -0.843, 0.600), X, Y2, Z2, leather, thread)
        fb = [-0.165, -0.110, -0.055, 0.0, 0.055, 0.110]
        seat_part(f'row2_back{i}', (x0, x1, 0.58, 0.115, [(p, q, -0.35, 0.160) for p, q in ins], hb, fb, 31 + i),
                  dict(back=True, hm=0.014, R=(0.045, 0.060, 0.045)), b2 + U2 * 0.29, X, U2, N2, leather, thread)
    for xh, wh in ((-0.404, 0.262), (0.0, 0.215), (0.404, 0.262)):
        headrest('row2_head', xh, b2 + U2 * 0.58, U2, N2, w=wh, h=0.165 if xh else 0.130, t=0.110, posts=0.055 if xh else 0.045,
                 leather=leather, chrome=chrome, lean=4, seed=int(50 + 9 * xh), lift=0.050)
    v, f = rbox((1.16, 0.40, 0.15), (0.03, 0.04, 0.03), 0.04, 4)
    add('row2_base', place(v, (0, -0.86, 0.470)), f, plastic)

    # ---- third row ----
    a = math.radians(6)
    Y3, Z3 = np.array([0, math.cos(a), math.sin(a)]), np.array([0, -math.sin(a), math.cos(a)])
    U3, N3 = slope(19)
    b3 = np.array([0, -1.868, 0.668])
    fl = [-0.105, -0.052, 0.001, 0.054, 0.107]
    for i, (x0, x1, ins, hb) in enumerate([(-0.560, -0.0035, [(-0.500, -0.150)], (0.024, 0.010)), (0.0035, 0.560, [(0.150, 0.500)], (0.010, 0.024))]):
        seat_part(f'row3_cushion{i}', (x0, x1, 0.40, 0.135, [(p, q, -0.26, 0.142) for p, q in ins], hb, fl, 61 + i), {},
                  (0, -1.690, 0.640), X, Y3, Z3, leather, thread)
        fb = [-0.125, -0.072, -0.019, 0.034, 0.087]
        seat_part(f'row3_back{i}', (x0, x1, 0.46, 0.105, [(p, q, -0.29, 0.118) for p, q in ins], hb, fb, 71 + i),
                  dict(back=True, R=(0.045, 0.055, 0.042)), b3 + U3 * 0.23, X, U3, N3, leather, thread)
    for xh, wh in ((-0.325, 0.245), (0.0, 0.19), (0.325, 0.245)):
        headrest('row3_head', xh, b3 + U3 * 0.46, U3, N3, w=wh, h=0.130 if xh else 0.105, t=0.095, posts=0.050 if xh else 0.040,
                 leather=leather, chrome=chrome, lean=2, seed=int(80 + 9 * xh), lift=0.034)
    v, f = rbox((1.08, 0.34, 0.24), (0.03, 0.04, 0.03), 0.05, 4)
    add('row3_base', place(v, (0, -1.70, 0.470)), f, plastic)
