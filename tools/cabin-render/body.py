# The shell: nose, bonnet, flanks, tail, cut-off pillars, mirrors. All of it follows one outline.
import numpy as np

from lib import *

HALF = [(0, 2.3775), (0.24, 2.370), (0.46, 2.340), (0.63, 2.276), (0.752, 2.170), (0.832, 2.020), (0.880, 1.83),
        (0.910, 1.58), (0.917, 1.36), (0.909, 1.08), (0.906, 0.60), (0.910, 0.05), (0.916, -0.5), (0.923, -1.0),
        (0.927, -1.40), (0.917, -1.74), (0.886, -2.00), (0.822, -2.190), (0.70, -2.302), (0.49, -2.352),
        (0.25, -2.372), (0, -2.3775)]
_ring = HALF + [(-x, y) for x, y in HALF[-2:0:-1]]
OUT = spline(_ring, 2400, closed=True)
_t = np.roll(OUT, -1, 0) - np.roll(OUT, 1, 0)
_t /= np.linalg.norm(_t, axis=1, keepdims=True)
INW = np.stack([_t[:, 1], -_t[:, 0]], 1)
_seg = np.linalg.norm(np.roll(OUT, -1, 0) - OUT, axis=1)
PERIM = _seg.sum()
_S = np.concatenate([[0], np.cumsum(_seg)])
_px = [np.concatenate([a[:, k], a[:1, k]]) for a in (OUT, INW) for k in (0, 1)]


def at(s):
    """Outline point and inward direction at arc length s from the nose; plus is the car's right side."""
    q = np.mod(np.asarray(s, float), PERIM)
    return [np.interp(q, _S, a) for a in _px]


_right = OUT[:, 0] >= -1e-9
_yr = OUT[_right][:, 1]
_xr = OUT[_right][:, 0]
_sr = _S[:-1][_right]


def side_x(y):
    """Half width of the outline at y."""
    i = np.argsort(_yr)
    return np.interp(y, _yr[i], _xr[i])


def side_s(y):
    i = np.argsort(_yr)
    return np.interp(y, _yr[i], _sr[i])


_prof = spline([(0.8, 1.092), (1.3, 1.090), (1.5, 1.082), (1.75, 1.066), (2.0, 1.041), (2.2, 1.008), (2.3775, 0.962), (2.5, 0.92)], 200)


def rim_z(y):
    return 1.030 + 0.018 * smooth(0.2, -2.0, y)


def crease_x(y):
    return np.interp(y, [1.2, 2.35], [0.545, 0.345])


def top_z(x, y):
    """Height of the bonnet, and of the belt line further back."""
    ax = np.abs(x)
    z = np.interp(y, _prof[:, 0], _prof[:, 1])
    z = z - 0.030 * (ax / 0.85) ** 2 - 0.026 * (ax / 0.85) ** 5
    xc = crease_x(y)
    fadein = smooth(2.32, 2.05, y)
    z = z + 0.0085 * (1 - smooth(xc - 0.004, xc + 0.120, ax))             # raised middle
    z = z + 0.0042 * fadein * np.exp(-np.sqrt((ax - xc) ** 2 + 0.004 ** 2) / 0.034)   # the crease itself
    z = z - 0.005 * np.exp(-(ax / 0.17) ** 2) * fadein                    # slight hollow along the middle
    z = z + 0.012 * np.exp(-((ax - 0.79) / 0.055) ** 2) * smooth(1.05, 1.5, y) * smooth(2.2, 1.85, y)
    return lerp(rim_z(y), z, smooth(1.02, 1.28, y))


def weights(s):
    x, y, nx, ny = at(s)
    return smooth(0.30, 0.95, -ny), smooth(0.35, 0.95, ny)


def surf(s, d, lift=0.0):
    """Point on the painted skin, d metres in from the outline, over the rounded edge."""
    x, y, nx, ny = at(s)
    nose, tail = weights(s)
    Rh = 0.066 + 0.170 * nose + 0.026 * tail
    Rv = 0.060 + 0.125 * nose + 0.024 * tail
    c = np.clip(1 - d / Rh, 0, 1)
    X, Y = x + nx * d, y + ny * d
    return np.stack([X, Y, top_z(X, Y) - Rv * (1 - np.sqrt(1 - c * c)) + lift], -1)


def cowl_y(x):
    return 1.235 + 0.235 * (1 - np.clip(np.abs(x) / 0.80, 0, 1.2) ** 2.3)


def build():
    paint = mat('paint', 0.055, 0.33, metal=0.75, coat=1.0, coat_r=0.035, body=True, bumps=[(900, 0.03, 0.0004)])
    black = mat('trim_black', 0.02, 0.45, body=True)
    gloss = mat('gloss_black', 0.012, 0.07, coat=0.6, coat_r=0.03)
    chrome = mat('chrome', 0.78, 0.10, metal=1)
    satin = mat('satin', 0.55, 0.27, metal=1)
    rubber = mat('rubber', 0.018, 0.6)
    gap = mat('gap', 0.002, 0.9, spec=0.0, body=True)
    lens = mat('lamp_glass', 0.010, 0.05, coat=1.0, coat_r=0.02, body=True)
    drl = mat('drl', 0.42, 0.22, coat=0.8)

    # nose, bonnet and front wings, up to the windscreen
    s_end = side_s(1.235)
    s = np.linspace(-s_end, s_end, 761)
    x, y, nx, ny = at(s)
    nose, tail = weights(s)
    Rh = 0.066 + 0.170 * nose
    rows = []
    z0 = surf(s, np.zeros_like(s))[:, 2]
    for f in np.linspace(0, 1, 9)[:-1]:
        rows.append(np.stack([x - nx * 0.004, y - ny * 0.004, lerp(0.30, z0, f)], -1))
    for th in np.linspace(0, PI / 2, 22):
        rows.append(surf(s, Rh * (1 - np.cos(th))))
    edge = rows[-1]
    q = s / s_end
    cx = 0.80 * np.sign(q) * np.abs(q) ** 1.05
    C = np.stack([cx, cowl_y(cx)], -1)
    for t in np.linspace(0, 1, 150)[1:]:
        xy = lerp(edge[:, :2], C, t)
        rows.append(np.column_stack([xy, top_z(xy[:, 0], xy[:, 1])]))
    add('nose', np.stack(rows, 1), gridf(len(s), len(rows)), paint, flip=True)

    # flanks and tail: the skin rolls over the shoulder and dives into the window slot
    s = np.linspace(s_end, PERIM - s_end, 1100)
    x, y, nx, ny = at(s)
    nose, tail = weights(s)
    Rh = 0.066 + 0.026 * tail
    z0 = surf(s, np.zeros_like(s))[:, 2]
    rows = [np.stack([x, y, lerp(0.30, z0, f)], -1) for f in np.linspace(0, 1, 9)[:-1]]
    rows += [surf(s, Rh * (1 - np.cos(th))) for th in np.linspace(0, PI / 2, 18)]
    e = surf(s, Rh)
    for d, dz in ((0.006, 0), (0.0105, -0.0015), (0.013, -0.005), (0.0135, -0.05)):
        rows.append(np.stack([e[:, 0] + nx * d, e[:, 1] + ny * d, e[:, 2] + dz], -1))
    add('flanks', np.stack(rows, 1), gridf(len(s), len(rows)), paint, flip=True)

    # seals and the cut edge of the side and rear glass
    def follow(d, z):
        r = surf(s, Rh + d)
        r[:, 2] = rim_z(r[:, 1]) + z
        return r[::3]
    rx, rf = tube(follow(0.0185, 0.001), 0.0058, 8)
    add('seal_out', rx, rf, rubber)
    rx, rf = tube(follow(0.0345, 0.001), 0.0062, 8)
    add('seal_in', rx, rf, rubber)
    cutglass = mat('glass_edge', 0.16, 0.12, coat=1.0, coat_r=0.02)
    rx, rf = sweep(follow(0.0265, 0.0), [(-0.0022, -0.03), (-0.0022, 0.0155), (-0.0012, 0.0172), (0.0012, 0.0172), (0.0022, 0.0155), (0.0022, -0.03)])
    add('glass_cut', rx, rf, cutglass)

    # shut lines, as dark threads lying in the skin
    def line(name, P, r=0.0026, m=gap, mirror=True, lift=-0.0006):
        P = np.array(P, float)
        P[:, 2] += lift
        add(name, *tube(P, r, 8), m, mirror=mirror)

    def on_top(P, n=80):
        P = spline(P, n)
        return np.column_stack([P, top_z(P[:, 0], P[:, 1])])
    # rounded sheet edges on both sides of a gap, and the crest of a crease: they carry the thin bright lines
    edge = mat('paint_edge', 0.10, 0.22, metal=0.8, coat=1.0, coat_r=0.05, body=True)

    def crest(name, P, r=0.0030, off=0.0, sink=0.62, n=140):
        P = spline(P, n)
        T = np.gradient(P, axis=0)
        T /= np.linalg.norm(T, axis=1, keepdims=True)
        for o in ((off, -off) if off else (0.0,)):
            Q = P + np.stack([T[:, 1], -T[:, 0]], 1) * o
            line(name, np.column_stack([Q, top_z(Q[:, 0], Q[:, 1])]), r, edge, lift=-r * sink)
    side = [(0.752, 1.262), (0.752, 1.45), (0.741, 1.70), (0.715, 1.91), (0.660, 2.045)]
    front = [(0.660, 2.045), (0.592, 2.112), (0.46, 2.160), (0.25, 2.192), (0, 2.200)]
    crest('bonnet_side_edge', side, 0.0024, 0.0044)
    crest('bonnet_front_edge', front, 0.0024, 0.0044)
    yc = np.linspace(1.402, 2.165, 12)
    crest('crease', np.stack([crease_x(yc), yc], 1), 0.0040, sink=0.70)
    line('bonnet_side', on_top([(0.752, 1.262), (0.752, 1.45), (0.741, 1.70), (0.715, 1.91), (0.660, 2.045)]))
    line('bonnet_front', on_top([(0.660, 2.045), (0.592, 2.112), (0.46, 2.160), (0.25, 2.192), (0, 2.200)]))
    for yy in (1.085, -0.095, -1.205):
        ss = side_s(yy)
        d = np.linspace(-0.002, 0.082, 24)
        line('door_gap', surf(np.full_like(d, ss), np.maximum(d, 0)), 0.0032)
    d = np.linspace(0, 0.09, 24)
    line('tailgate_gap', surf(np.full_like(d, side_s(-2.17)), d), 0.0032)

    # headlights: a slim band that wraps the corner, dark glass with bright parts under it
    t = np.linspace(0, 1, 90)
    sl = lerp(0.398, 1.290, t)
    lo = lerp(0.074, 0.016, smooth(0, 1, t))
    hi = lo + 0.088 * np.clip(1 - t ** 3.0, 0, 1) ** 0.8 * lerp(0.60, 1.0, smooth(0, 0.40, t)) + 0.002
    B = np.stack([surf(sl, lerp(lo, hi, k), 0.0022 * (1 - (2 * k - 1) ** 6)) for k in np.linspace(0, 1, 16)], 1)
    add('headlight', B, gridf(90, 16), lens, mirror=True, flip=True)
    line('headlight_edge', np.vstack([surf(sl, lo), surf(sl[::-1], hi[::-1])]), 0.0022, lift=0.001)
    line('drl', surf(sl[3:80], lo[3:80] + 0.013, 0.003), 0.0046, drl, lift=0)
    line('drl_top', surf(sl[4:66], hi[4:66] - 0.011, 0.003), 0.0024, chrome, lift=0)
    for k in (0.17, 0.31, 0.45):
        i = int(k * 89)
        c = surf(sl[i:i + 1], np.array([lerp(lo[i], hi[i], 0.52)]), 0.001)[0]
        add('led_ring', place(ring(0.0175, 0.0026, 40, 8)[0], c, rx=-24, ry=16), ring(0.0175, 0.0026, 40, 8)[1], chrome, mirror=True)
        v, f = lathe([(0.0005, 0.0075), (0.006, 0.0065), (0.011, 0.0035), (0.0145, -0.001)], 32)
        add('led_eye', place(v, c, rx=-30, ry=18), f, mat('led_eye', 0.03, 0.03, coat=1), mirror=True, flip=True)

    # grille: black mesh between the headlights under one bright bar
    sg = np.linspace(-0.388, 0.388, 160)
    B = np.stack([surf(sg, np.full_like(sg, k), 0.0012) for k in np.linspace(0.006, 0.150, 14)], 1)
    add('grille', B, gridf(160, 14), black, flip=True)
    for k, r in ((0.040, 0.0026), (0.066, 0.0026), (0.092, 0.0026), (0.118, 0.0026)):
        line('grille_bar', surf(sg[4:-4], np.full(152, k), 0.002), r, satin, mirror=False, lift=0)
    line('grille_top', surf(np.linspace(-0.385, 0.385, 160), np.full(160, 0.146), 0.002), 0.0062, chrome, mirror=False, lift=0)

    # tail lamps on the rear corners, and the edge of the tailgate
    st = lerp(side_s(-1.93), PERIM / 2 - 0.40, np.linspace(0, 1, 80))
    tt = np.linspace(0, 1, 80)
    hi = 0.014 + 0.052 * np.sin(PI * np.clip(tt * 0.9 + 0.08, 0, 1)) ** 0.7
    B = np.stack([surf(st, lerp(0.002, hi, k), 0.0022 * (1 - (2 * k - 1) ** 6)) for k in np.linspace(0, 1, 12)], 1)
    add('tail_lamp', B, gridf(80, 12), lens, mirror=True, flip=True)
    line('tail_lamp_line', surf(st[4:-4], hi[4:-4] * 0.62, 0.003), 0.0036, drl, lift=0)
    line('tail_chrome', surf(np.linspace(PERIM / 2 - 0.40, PERIM / 2 + 0.40, 120), np.full(120, 0.034), 0.001), 0.0036, chrome, mirror=False, lift=0)

    # scuttle, wipers, and the cut edge of the windscreen
    u = np.linspace(-0.80, 0.80, 220)
    yy = cowl_y(u)
    zz = top_z(u, yy)
    back = np.linspace(0, 1, 14)
    B = np.stack([np.stack([u * (1 - 0.02 * k), yy - 0.075 * k, zz - 0.012 - 0.012 * np.sin(PI * k) - 0.0025 * np.cos(k * 40)], -1) for k in back], 1)
    add('scuttle', B, gridf(220, 14), black, flip=False)
    line('bonnet_back', np.stack([u, yy, zz], -1), 0.0045, gap, mirror=False, lift=-0.002)
    for x0, x1, dy in ((-0.60, 0.02, 0.0), (-0.03, 0.62, 0.012)):
        w = np.linspace(x0, x1, 60)
        P = np.stack([w, cowl_y(w) - 0.028 - dy + 0.010 * np.sin(PI * (w - x0) / (x1 - x0)), top_z(w, cowl_y(w)) + 0.004], -1)
        add('wiper', *tube(P, 0.0048, 8), rubber)
        add('wiper_arm', *tube(P[34:], np.linspace(0.005, 0.008, 26), 8), black)
    ug = np.linspace(-0.765, 0.765, 200)
    base = np.stack([ug, cowl_y(ug * 1.04) - 0.078, top_z(ug, cowl_y(ug)) - 0.012], -1)
    K = np.linspace(0, 1, 6)
    top = base + np.array([0, -0.070, 0.042])
    B = np.stack([lerp(base, top, k) for k in K], 1)
    add('windscreen', B, gridf(200, 6), glass(), flip=True)
    add('windscreen_cut', *tube(top, 0.0027, 8), cutglass)
    B = np.stack([lerp(base, top, k) + np.array([0, 0.0008, 0.0012]) for k in np.linspace(-0.05, 0.33, 5)], 1)
    add('windscreen_band', B, gridf(200, 5), gloss, flip=True)

    # pillars, cut off almost flush: low dark pads inside the flank, so that its line of light runs on without a break
    pad = mat('stump', 0.014, 0.50, spec=0.25, body=True)

    def stump(name, y0, y1, h=0.009, d0=0.034, d1=0.104):
        s = np.linspace(side_s(y0), side_s(y1), 60)
        x, y, nx, ny = at(s)
        a = np.sqrt(np.maximum(1 - np.abs(np.linspace(-1, 1, 60)) ** 5, 0))
        rows = []
        for q in np.linspace(-1, 1, 21):
            b = np.sqrt(max(1 - abs(q) ** 4, 0))
            d = lerp(d0, d1, (q + 1) / 2)
            rows.append(np.stack([x + nx * d, y + ny * d, rim_z(y) - 0.006 + (h + 0.006) * a * b], -1))
        add(name, np.stack(rows, 1), gridf(60, 21), pad, mirror=True, flip=True)
    stump('pillar_a', 1.250, 1.105)
    stump('pillar_b', -0.020, -0.170)
    stump('pillar_c', -1.165, -1.310)
    stump('pillar_d', -1.900, -2.110)

    # door mirrors
    v, f = rbox((0.180, 0.118, 0.140), (0.052, 0.054, 0.060), 0.007, 9)
    k = (v[:, 0] + 0.090) / 0.180
    v[:, 1] *= 1 - 0.20 * smooth(0.45, 1.0, k)
    v[:, 2] *= 1 - 0.16 * smooth(0.4, 1.0, k)
    v[:, 1] -= 0.020 * k ** 1.8
    v[:, 1] *= np.where(v[:, 1] < 0, 0.72, 1.0)
    add('mirror', place(v, (1.002, 1.040, 1.085), rz=-5), f, mat('paint_mirror'), mirror=True)
    v, f = rbox((0.150, 0.006, 0.104), (0.034, 0.0028, 0.034), 0.02, 5)
    add('mirror_glass', place(v, (0.999, 0.992, 1.082), rz=5), f, mat('mirror_glass', 0.7, 0.03, metal=1), mirror=True)
    add('mirror_line', *tube(spline([(0.940, 1.098, 1.083), (1.005, 1.094, 1.085), (1.068, 1.066, 1.083)], 30), 0.0030, 8), drl, mirror=True)
    v, f = rbox((0.090, 0.066, 0.026), (0.012, 0.022, 0.010), 0.02, 4)
    add('mirror_foot', place(v, (0.905, 1.045, 1.036), ry=-16), f, black, mirror=True)
