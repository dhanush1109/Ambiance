# Dash, wheel, console, doors, floor.
import numpy as np

from body import cowl_y, rim_z, side_s, side_x, at, PERIM, top_z
from lib import *


def lip(x):
    """The rear edge of the dash, seen from above."""
    return 1.030 - 0.032 * (np.asarray(x) / 0.74) ** 2


def pad_z(x, y):
    """Height of the dash top."""
    x, y = np.asarray(x, float), np.asarray(y, float)
    d = y - lip(x)
    z = 1.012 + 0.040 * smooth(0.0, 0.22, d) - 0.010 * smooth(0.20, 0.40, d) + 0.006 * np.sin(PI * np.clip(d / 0.20, 0, 1))
    z = z - 0.0045 * np.exp(-(np.abs(d - 0.052) / 0.0060) ** 1.4)      # sewn edge
    z = z + 0.0012 * noise2(x, y, 5, 0.09)
    return z - 0.020 * np.clip((np.abs(x) - 0.700) / 0.038, 0, 1) ** 2.5


def dash():
    soft = mat('dash_soft', 0.058, 0.44, bumps=[(330, 0.12, 0.0008), (60, 0.05, 0.0015)], mottle=0.08, rough_var=0.12)
    gloss = mat('gloss_black')
    satin = mat('satin')
    chrome = mat('chrome')
    dark = mat('trim_black_in')
    plastic = mat('plastic')
    thread = mat('thread')
    gap = mat('gap_in', 0.002, 0.9, spec=0.0)

    # upper pad, rolled over at the edge towards the seats
    x = np.linspace(-0.738, 0.738, 420)
    y0 = np.minimum(cowl_y(x) - 0.105, 1.385)
    ye = lip(x)
    prof = []
    for t in np.linspace(0, 1, 70):
        y = lerp(y0, ye + 0.020, t)
        prof.append(np.stack([x, y, pad_z(x, y)], 1))
    zt = prof[-1][:, 2]
    for th in np.linspace(0, PI / 2, 10)[1:]:
        prof.append(np.stack([x, ye + 0.020 - 0.020 * np.sin(th), zt - 0.020 * (1 - np.cos(th))], 1))
    for dy, dz in ((0.0008, 0.026), (0.004, 0.032), (0.010, 0.036), (0.018, 0.037)):
        prof.append(np.stack([x, ye + dy, zt - dz], 1))
    add('dash_pad', np.stack(prof, 1), gridf(len(x), len(prof)), soft)
    for off in (0.0455, 0.0585):
        xs = np.linspace(-0.70, 0.70, 500)
        add('dash_thread', *dashes(np.stack([xs, lip(xs) + off, pad_z(xs, lip(xs) + off) + 0.0004], 1)), thread)
    # demister slot and small round speakers
    xs = np.linspace(-0.54, 0.54, 200)
    ys = cowl_y(xs) - 0.152
    B = np.stack([np.stack([xs, ys + o, pad_z(xs, ys + o) + 0.0012 * (1 - (o / 0.0095) ** 6)], 1) for o in np.linspace(-0.0095, 0.0095, 9)], 1)
    add('demister', B, gridf(200, 9), gap)
    for o in (-0.0048, 0.0, 0.0048):
        add('demister_rib', *tube(np.stack([xs[3:-3], ys[3:-3] + o, pad_z(xs[3:-3], ys[3:-3] + o) + 0.0016], 1), 0.0010, 6), plastic)
    for sx in (-1, 1):
        c = (sx * 0.605, 1.128, float(pad_z(0.605, 1.128)) + 0.0004)
        v, f = lathe([(0.0005, 0.0046), (0.018, 0.0042), (0.027, 0.0028), (0.0295, 0.0005)], 40)
        add('tweeter', place(v, c), f, mat('mesh', 0.03, 0.5, metal=0.4, bumps=[(1500, 0.8, 0.0006)]))
        v, f = ring(0.0305, 0.0016, 56, 8)
        add('tweeter_ring', place(v, c), f, satin)

    # shiny shelf under the strips: it mirrors them
    x = np.linspace(-0.602, 0.602, 360)
    ye = lip(x)
    e = 0.012 * np.clip((np.abs(x) - 0.585) / 0.017, 0, 1) ** 2
    rows = [np.stack([x, ye + 0.0160, np.full_like(x, 0.977)], 1), np.stack([x, ye + 0.0155, np.full_like(x, 0.950)], 1),
            np.stack([x, ye + 0.0130, np.full_like(x, 0.9440)], 1), np.stack([x, ye + 0.0080, np.full_like(x, 0.9415)], 1)]
    for t in np.linspace(0, 1, 26)[1:]:
        rows.append(np.stack([x, ye + 0.008 - 0.090 * t, 0.9415 + 0.0030 * np.sin(PI * t) - 0.0030 * t - e], 1))
    for th in np.linspace(0, PI / 2, 10)[1:]:
        rows.append(np.stack([x, ye - 0.082 - 0.015 * np.sin(th), 0.9385 - 0.015 * (1 - np.cos(th)) - e], 1))
    rows.append(np.stack([x, ye - 0.0965, 0.905 - e], 1))
    rows.append(np.stack([x, ye - 0.0890, 0.898 - e], 1))
    add('dash_shelf', np.stack(rows, 1), gridf(len(x), len(rows)), gloss)
    xs = np.linspace(-0.598, 0.598, 240)
    add('dash_shelf_trim', *tube(np.stack([xs, lip(xs) - 0.0975, np.full_like(xs, 0.9085)], 1), 0.0026, 10), satin)

    # lower dash, with the glove box
    x = np.linspace(-0.735, 0.735, 200)
    ye = lip(x)
    sec = spline([(-0.080, 0.898), (-0.094, 0.880), (-0.099, 0.835), (-0.092, 0.770), (-0.060, 0.700), (0.020, 0.640), (0.140, 0.600)], 46)
    lower = np.stack([np.stack([x, ye + a, np.full_like(x, b)], 1) for a, b in sec], 1)
    add('dash_low', lower, gridf(200, 46), soft)
    fx = lambda xx, zz: np.interp(-zz, -sec[:, 1], sec[:, 0]) + lip(xx) - 0.0006
    gb = seamed_rect(-0.555, -0.165, 0.715, 0.872, 0.018)
    P = np.stack([gb[:, 0], fx(gb[:, 0], gb[:, 1]), gb[:, 1]], 1)
    add('glovebox', *tube(P, 0.0022, 8, closed=True, up=(0, 1, 0)), gap)
    v, f = rbox((0.095, 0.010, 0.014), 0.004, 0.02, 3)
    add('glove_handle', place(v, (-0.36, float(fx(-0.36, 0.846)) - 0.003, 0.846)), f, satin)

    # round vents at both ends
    tilt = 46
    for sx in (-1, 1):
        c = np.array([sx * 0.662, float(lip(0.662)) - 0.040, 0.950])
        put = lambda V: place(V, c, rx=tilt, rz=sx * 6)
        v, f = lathe([(0.030, -0.095), (0.046, -0.080), (0.0535, -0.030), (0.0545, -0.006), (0.0515, 0.001), (0.047, 0.002)], 72)
        add('vent_pod', put(v), f, gloss)
        v, f = ring(0.0475, 0.0036, 84, 12)
        add('vent_bezel', put(v), f, chrome)
        v, f = lathe([(0.0435, 0.001), (0.0415, -0.010), (0.038, -0.024), (0.0005, -0.026)], 60)
        add('vent_cup', put(v), f, gloss)
        for yy in (-0.0195, 0.0, 0.0195):
            half = math.sqrt(max(0.0385 ** 2 - yy ** 2, 1e-6))
            v, f = rbox((2 * half, 0.0085, 0.0024), (0.001, 0.0035, 0.001), 0.01, 3)
            add('vent_vane', put(place(v, (0, yy, -0.0085), rx=-24)), f, dark)
        v, f = rbox((0.0024, 0.070, 0.0040), 0.001, 0.02, 2)
        add('vent_spine', put(place(v, (0, 0, -0.0125))), f, dark)
        v, f = lathe([(0.0005, 0.0052), (0.0055, 0.0048), (0.0082, 0.0022), (0.0088, -0.006)], 32)
        add('vent_knob', put(v), f, satin)
        v, f = rbox((0.150, 0.080, 0.090), (0.02, 0.03, 0.03), 0.02, 5)
        add('vent_block', place(v, (sx * 0.672, c[1] + 0.042, 0.915)), f, soft)

    # instrument binnacle over the wheel
    xc = 0.365
    a = np.linspace(0, PI, 90)
    rows = []
    for t in np.linspace(0, 1, 40):
        yb = lip(xc) + 0.040 + 0.165 * t
        hh = 0.066 * (1 - smooth(0.35, 1.0, t) * 0.85)
        ww = 0.182 * (1 - 0.16 * t)
        xx = xc + ww * np.sign(np.cos(a)) * np.abs(np.cos(a)) ** 0.55
        zz = 1.012 + 0.010 * smooth(0, 0.6, t) + hh * np.sin(a) ** 0.62
        rows.append(np.stack([xx, yb + 0.022 * (1 - np.sin(a)) * (1 - t), zz], 1))
    under = []
    for sw, sh, dy in ((0.985, 0.935, 0.0010), (0.972, 0.885, 0.0040), (0.966, 0.865, 0.0120), (0.955, 0.850, 0.0600)):
        c, n = np.cos(a), np.sin(a)
        under.append(np.stack([xc + 0.182 * sw * np.sign(c) * np.abs(c) ** 0.55, lip(xc) + 0.040 + dy + 0.022 * (1 - n), 1.012 + 0.066 * sh * n ** 0.62], 1))
    B = np.stack(under[::-1] + rows, 1)
    add('binnacle', B, gridf(90, len(under) + 40), soft)
    th = rows[3] + np.array([0, 0, 0.0008])
    add('binnacle_thread', *dashes(th[8:-8]), thread)
    v, f = rbox((0.258, 0.068, 0.008), (0.012, 0.012, 0.003), 0.02, 4)
    add('cluster', place(v, (xc, lip(xc) + 0.046, 1.032), rx=50), f, mat('screen_glass', 0.006, 0.035, coat=1.0, coat_r=0.015))

    # the free-standing screen
    sc = np.array([0.0, lip(0) - 0.062, 1.024])
    put = lambda V: place(V, sc, rx=50)
    v, f = rbox((0.268, 0.160, 0.014), (0.010, 0.010, 0.005), 0.02, 5)
    add('screen_case', put(v), f, dark)
    v, f = rbox((0.260, 0.152, 0.0030), (0.008, 0.008, 0.0012), 0.02, 4)
    add('screen', put(place(v, (0, 0, 0.0070))), f, mat('screen_glass'))
    P = seamed_rect(-0.1325, 0.1325, -0.0785, 0.0785, 0.010)
    add('screen_edge', put(tube(np.column_stack([P, np.full(len(P), 0.0056)]), 0.0019, 8, closed=True)[0]), gridf(len(P), 8, True, True), chrome)
    v, f = rbox((0.11, 0.07, 0.030), 0.010, 0.02, 4)
    add('screen_foot', place(v, (0, lip(0) - 0.022, 0.965), rx=20), f, gloss)

    # centre stack that runs down into the console
    put = lambda V: place(V, (0, 0.868, 0.818), rx=54)
    v, f = rbox((0.236, 0.250, 0.040), (0.018, 0.018, 0.010), 0.02, 5)
    add('stack', put(v), f, gloss)
    P = seamed_rect(-0.1185, 0.1185, -0.125, 0.125, 0.018)
    add('stack_edge', put(tube(np.column_stack([P, np.full(len(P), 0.0125)]), 0.0022, 8, closed=True)[0]), gridf(len(P), 8, True, True), satin)
    for sx in (-1, 1):
        v, f = rbox((0.098, 0.034, 0.004), (0.006, 0.006, 0.0015), 0.02, 3)
        add('mid_vent', put(place(v, (sx * 0.054, 0.088, 0.0205))), f, gap)
        for k in (-0.009, 0.0, 0.009):
            v, f = rbox((0.092, 0.0050, 0.0030), 0.0012, 0.02, 2)
            add('mid_vane', put(place(v, (sx * 0.054, 0.088 + k, 0.0225), rx=-20)), f, satin if k == 0 else dark)
        v, f = lathe([(0.0005, 0.0170), (0.0150, 0.0165), (0.0180, 0.0140), (0.0188, 0.0), ], 48)
        add('knob', put(place(v, (sx * 0.078, 0.020, 0.0195))), f, dark)
        v, f = ring(0.0188, 0.0018, 48, 8)
        add('knob_ring', put(place(v, (sx * 0.078, 0.020, 0.0330))), f, chrome)
        add('knob_foot', put(place(ring(0.0215, 0.0012, 48, 8)[0], (sx * 0.078, 0.020, 0.0205))), ring(0.0215, 0.0012, 48, 8)[1], satin)
    for i in range(4):
        v, f = rbox((0.0215, 0.014, 0.005), (0.003, 0.003, 0.0015), 0.02, 3)
        add('key', put(place(v, (-0.0375 + 0.025 * i, 0.020, 0.0215))), f, dark)
        add('key2', put(place(v, (-0.0375 + 0.025 * i, -0.012, 0.0215))), f, dark)


def seamed_rect(xa, xb, ya, yb, r, step=0.003):
    q = np.linspace(0, PI / 2, 10)
    cs = [(xb - r, ya + r, -PI / 2), (xb - r, yb - r, 0), (xa + r, yb - r, PI / 2), (xa + r, ya + r, PI)]
    P = np.vstack([np.stack([cx + r * np.cos(a + q), cy + r * np.sin(a + q)], 1) for cx, cy, a in cs])
    P = np.vstack([P, P[:1]])
    d = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(P, axis=0), axis=1))])
    u = np.linspace(0, d[-1], max(24, int(d[-1] / step)), endpoint=False)
    return np.stack([np.interp(u, d, P[:, 0]), np.interp(u, d, P[:, 1])], 1)


def wheel():
    leather = mat('wheel_leather', 0.055, 0.36, bumps=[(420, 0.10, 0.0007)], rough_var=0.1)
    gloss = mat('gloss_black')
    satin = mat('satin')
    chrome = mat('chrome')
    dark = mat('trim_black_in')
    c = np.array([0.365, 0.795, 0.962])
    tilt = 52
    put = lambda V: place(V, c, rx=tilt)
    a = np.linspace(0, 2 * PI, 200, endpoint=False)
    R = 0.184
    y = R * np.sin(a)
    y = np.where(y < -0.80 * R, -0.80 * R + (y + 0.80 * R) * 0.45, y)
    rim = np.stack([R * np.cos(a), y, 0 * a], 1)
    grip = 0.0150 + 0.0018 * (np.exp(-((np.mod(a - 0.62, 2 * PI)) / 0.30) ** 2) + np.exp(-((np.mod(a - 2.52, 2 * PI) - 0) / 0.30) ** 2))
    v, f = tube(rim, grip, 18, closed=True)
    add('wheel_rim', put(v), f, leather)
    inner = rim * np.array([0.945, 0.945, 1]) + np.array([0, 0, 0.0112])
    add('wheel_thread', put(dashes(np.vstack([inner, inner[:1]]))[0]), dashes(np.vstack([inner, inner[:1]]))[1], mat('thread'))
    v, f = rbox((0.150, 0.112, 0.050), (0.050, 0.046, 0.022), 0.007, 7)
    v[:, 0] *= 1 - 0.16 * smooth(0.0, -0.056, v[:, 1])
    v[:, 2] -= 0.35 * (v[:, 0] ** 2 + v[:, 1] ** 2) * (v[:, 2] > 0)
    add('wheel_hub', put(place(v, (0, -0.004, 0.012))), f, leather)
    v, f = ring(0.0195, 0.0021, 48, 8, 0.72)
    add('wheel_badge', put(place(v, (0, 0.002, 0.0372))), f, chrome)
    for sx in (-1, 1):
        P = spline([(sx * 0.060, 0.006, 0.004), (sx * 0.110, 0.014, 0.004), (sx * 0.178, 0.018, 0.000)], 24)
        v, f = sweep(P, [(-0.020, -0.004), (-0.021, 0.004), (-0.014, 0.0085), (0.014, 0.0085), (0.021, 0.004), (0.020, -0.004)], closed_sec=True)
        add('wheel_spoke', put(v), f, gloss)
        add('wheel_spoke_edge', put(tube(P + np.array([0, -0.0205, 0.0058]), 0.0022, 8)[0]), tube(P, 0.0022, 8)[1], satin)
        for k in range(3):
            v, f = rbox((0.0135, 0.0115, 0.004), (0.003, 0.003, 0.0012), 0.02, 3)
            add('wheel_key', put(place(v, (sx * (0.094 + 0.017 * k), 0.0135, 0.0135))), f, dark)
        P = spline([(sx * 0.030, -0.045, 0.004), (sx * 0.034, -0.095, 0.002), (sx * 0.040, -0.160, 0.0)], 20)
        add('wheel_lower', put(tube(P, 0.0075, 10)[0]), tube(P, 0.0075, 10)[1], satin)
        P = spline([(0.365 + sx * 0.045, 0.868, 0.918), (0.365 + sx * 0.120, 0.880, 0.930), (0.365 + sx * 0.185, 0.882, 0.948)], 24)
        add('stalk', *tube(P, np.linspace(0.0052, 0.0085, 24), 12), dark)
    v, f = rbox((0.110, 0.200, 0.095), (0.030, 0.03, 0.030), 0.02, 5)
    add('column', place(v, (0.365, 0.905, 0.885), rx=-32), f, dark)
    metal = mat('satin')
    for px, pw, ph in ((0.445, 0.050, 0.110), (0.335, 0.075, 0.060), (0.225, 0.062, 0.060)):
        v, f = rbox((pw, ph, 0.010), (0.010, 0.010, 0.003), 0.02, 4)
        q = (px, 1.035, 0.500)
        add('pedal', place(v, q, rx=42), f, metal)
        for k in np.linspace(-0.36, 0.36, 4):
            v, f = rbox((pw * 0.74, 0.0055, 0.004), 0.0018, 0.02, 2)
            add('pedal_rib', place(place(v, (0, k * ph, 0.0056)), q, rx=42), f, mat('rubber_in', 0.018, 0.6))


def console():
    soft = mat('dash_soft')
    leather = mat('leather')
    gloss = mat('gloss_black')
    satin = mat('satin')
    chrome = mat('chrome')
    dark = mat('trim_black_in')
    thread = mat('thread')
    cups = [(0.0, 0.468), (0.0, 0.372)]
    hole = lambda x, y, z: np.any([np.hypot(x - a, y - b) < 0.0395 for a, b in cups], axis=0) & (z > 0.6)
    v, f = rbox((0.204, 0.990, 0.350), (0.026, 0.030, 0.026), 0.0045, 5)
    v = place(v, (0, 0.335, 0.533))
    add('console', v, cut(v, f, hole), soft)
    v, f = rbox((0.158, 0.560, 0.010), (0.022, 0.022, 0.0035), 0.0030, 4)
    v = place(v, (0, 0.550, 0.7085))
    add('console_top', v, cut(v, f, hole), gloss)
    P = seamed_rect(-0.080, 0.080, 0.269, 0.831, 0.023)
    add('console_edge', *tube(np.column_stack([P, np.full(len(P), 0.7105)]), 0.0024, 10, closed=True), satin)
    for a, b in cups:
        v, f = lathe([(0.0392, 0.0040), (0.0385, -0.004), (0.0365, -0.050), (0.0300, -0.058), (0.0005, -0.058)], 64)
        add('cup', place(v, (a, b, 0.7125)), f, dark)
        v, f = ring(0.0405, 0.0032, 72, 10)
        add('cup_ring', place(v, (a, b, 0.7140)), f, chrome)
        for q in (0.5, 2.6, 4.7):
            v, f = rbox((0.012, 0.010, 0.030), 0.003, 0.02, 3)
            add('cup_grip', place(v, (a + 0.036 * math.cos(q), b + 0.036 * math.sin(q), 0.692), rz=math.degrees(q)), f, mat('rubber_in'))
    # gear lever in its boot
    g = np.array([0.0, 0.652, 0.713])
    v, f = rbox((0.100, 0.150, 0.006), (0.018, 0.018, 0.002), 0.01, 4)
    add('gate', place(v, g + np.array([0, 0, 0.001])), f, dark)
    P = seamed_rect(-0.050, 0.050, -0.075, 0.075, 0.018)
    add('gate_edge', *tube(np.column_stack([P, np.full(len(P), 0.004)]) + g, 0.0020, 8, closed=True), chrome)
    prof = [(0.046, 0.002), (0.040, 0.014), (0.034, 0.018), (0.031, 0.028), (0.025, 0.033), (0.0225, 0.043), (0.016, 0.052)]
    v, f = lathe(spline(prof, 26), 48)
    v[:, 1] *= 1.12
    add('boot', v + g, f, leather)
    v, f = ring(0.0165, 0.0030, 40, 8)
    add('knob_collar', v + g + np.array([0, -0.004, 0.056]), f, chrome)
    v, f = rbox((0.050, 0.062, 0.050), (0.022, 0.026, 0.021), 0.005, 7)
    v[:, 0] *= 1 + 0.10 * smooth(-0.03, 0.03, v[:, 1])
    add('gear_knob', place(v, g + np.array([0, -0.010, 0.084]), rx=8), f, mat('wheel_leather', 0.055, 0.36))
    v, f = rbox((0.026, 0.032, 0.003), (0.008, 0.008, 0.001), 0.01, 3)
    add('gear_cap', place(v, g + np.array([0, -0.0125, 0.1085]), rx=8), f, chrome)
    for i in range(3):
        for sx in (-1, 1):
            v, f = rbox((0.017, 0.022, 0.004), (0.003, 0.003, 0.0012), 0.02, 3)
            add('console_key', place(v, (sx * 0.064, 0.615 + 0.030 * i, 0.7145)), f, dark)
    # armrest lid
    from seats import pad, seam_path
    V, F, shape = pad(-0.099, 0.099, 0.350, 0.075, [(-0.066, 0.066, -0.136, 0.136)], (0.004, 0.004), [], 88, R=(0.026, 0.030, 0.026), res=0.004, roll=0.006)
    o = np.array([0, 0.040, 0.7400])
    add('armrest', V + o, F, leather)
    P = seam_path((-0.066, 0.066, -0.136, 0.136), 0.0065)
    P3 = shape(np.column_stack([P, np.full(len(P), 0.0375)]))
    v, f = dashes(P3 + np.array([0, 0, 0.0004]))
    add('armrest_thread', v + o, f, thread)
    # what faces the second row: two vents and a tray edge
    v, f = rbox((0.150, 0.012, 0.060), (0.010, 0.004, 0.010), 0.02, 4)
    add('rear_vent', place(v, (0, -0.164, 0.640), rx=-12), f, gloss)
    for k in (-0.016, 0.0, 0.016):
        v, f = rbox((0.132, 0.006, 0.004), 0.0015, 0.02, 2)
        add('rear_vane', place(v, (0, -0.172, 0.640 + k), rx=-12), f, satin)


def _run(y0, y1, sec, n=170, end=0.014, zfix=True):
    """A trim section (depth from the outline, height) carried along the side of the car."""
    S = spline(sec, 44) if len(sec) > 3 else np.asarray(sec, float)
    y = np.linspace(y0, y1, n)
    e = np.minimum(np.abs(y - y0), np.abs(y - y1))
    k = np.clip(e / end, 0, 1)
    back = end * (1 - np.sqrt(1 - (1 - k) ** 2))
    X = side_x(y)
    dz = rim_z(y) - 1.03 if zfix else 0 * y
    V = np.stack([np.stack([X - (b - back * smooth(0.105, 0.14, b)), y, np.full_like(y, c) + dz], 1) for b, c in S], 1)
    return V, gridf(n, len(S))


UPPER = [(0.1065, 1.006), (0.1085, 1.0225), (0.117, 1.0310), (0.132, 1.0325), (0.148, 1.0262), (0.1600, 1.0105), (0.1645, 0.9910), (0.1625, 0.9750), (0.1545, 0.9680)]
MID = [(0.1545, 0.9535), (0.1635, 0.9500), (0.1730, 0.9300), (0.1880, 0.8900), (0.2020, 0.8500), (0.2120, 0.8150), (0.2150, 0.7850)]
LOW = [(0.215, 0.785), (0.213, 0.740), (0.209, 0.660), (0.213, 0.560), (0.223, 0.460), (0.226, 0.360)]


def mid_n(z):
    S = spline(MID, 60)
    return np.interp(-np.asarray(z), -S[:, 1], S[:, 0])


def pocket_n(y, y0, y1, deep=0.300, flat=0.232):
    yc, h = (y0 + y1) / 2, abs(y1 - y0) / 2
    k = np.clip(np.abs(y - yc) / h, 0, 1)
    return flat + (deep - flat) * (1 - k ** 5) ** 0.5


DOORS = {
    'front': dict(span=(1.050, -0.055), line=(0.945, 0.000), handle=0.700, arm=(0.560, -0.015), pocket=(0.660, -0.020), lamp=(0.470, 0.050)),
    'rear': dict(span=(-0.135, -1.165), line=(-0.195, -1.105), handle=-0.355, arm=(-0.495, -1.110), pocket=(-0.420, -1.080), lamp=(-0.590, -0.990)),
}
POCKET_TOP = 0.602


def doors():
    leather = mat('leather')
    soft = mat('dash_soft')
    panel = mat('door_panel', 0.048, 0.36, coat=0.25, coat_r=0.22, bumps=[(300, 0.05, 0.0008)], rough_var=0.10)
    plastic = mat('plastic')
    gloss = mat('gloss_black')
    satin = mat('satin')
    chrome = mat('chrome')
    dark = mat('trim_black_in')
    thread = mat('thread')
    felt = mat('felt', 0.055, 0.95, spec=0.1)
    for name, D in DOORS.items():
        y0, y1 = D['span']
        yh = D['handle']
        V, F = _run(y0, y1, UPPER)
        add(f'door_{name}_top', V, F, soft, mirror=True)
        V, F = _run(y0, y1, [(0.1550, 0.972), (0.1515, 0.965), (0.1515, 0.957), (0.1550, 0.951)])
        add(f'door_{name}_groove', V, F, gloss, mirror=True)
        ys = np.linspace(y0 - 0.02, y1 + 0.02, 500)
        P = np.stack([side_x(ys) - 0.1535, ys, 1.0243 + rim_z(ys) - 1.03 + 0.0006], 1)
        add(f'door_{name}_thread', *dashes(P), thread, mirror=True)
        # the panel has a real hole for the handle
        V, F = _run(y0, y1, MID, n=420)
        zc = 0.886
        hole = lambda x, y, z: ((y - yh) / 0.066) ** 2 + ((z - zc) / 0.026) ** 2 < 1
        add(f'door_{name}_mid', V, cut(V.reshape(-1, 3), F, hole), panel, mirror=True)
        V, F = _run(y0, y1, LOW, n=120)
        add(f'door_{name}_low', V, F, plastic, mirror=True)
        # handle bowl, bright ring, and the lever across it
        a = np.linspace(0, 2 * PI, 72, endpoint=False)
        zz = zc + 0.0275 * np.sin(a)
        yy = yh + 0.0680 * np.cos(a)
        rimp = np.stack([side_x(yy) - mid_n(zz) - 0.0010, yy, zz], 1)
        add('handle_ring', *tube(rimp, 0.0030, 10, closed=True, up=(1, 0, 0)), chrome, mirror=True)
        rows = []
        ctr = np.array([side_x(yh) - mid_n(zc), yh, zc])
        for k in np.linspace(1, 0.02, 14):
            q = ctr + (rimp - ctr) * k
            q[:, 0] += 0.030 * (1 - k ** 2.6)
            q[:, 2] -= 0.004 * (1 - k)
            rows.append(q)
        add('handle_bowl', np.stack(rows, 0), gridf(len(rows), 72, False, True), mat('bowl', 0.16, 0.34), mirror=True)
        v, f = rbox((0.0085, 0.088, 0.0150), (0.0035, 0.007, 0.0055), 0.01, 5)
        v[:, 0] += 0.9 * (v[:, 1]) ** 2 * 1.2
        add('handle_lever', place(v, ctr + np.array([-0.0030, -0.004, 0.0010]), ry=22), f, chrome, mirror=True)
        # armrest and switches
        A0, A1 = D['arm']
        L = abs(A0 - A1)
        yc = (A0 + A1) / 2
        v, f = rbox((0.086, L, 0.058), (0.026, 0.040, 0.024), 0.006, 6)
        v[:, 2] += 0.0009 * noise2(v[:, 1], v[:, 0], 44, 0.05) + 0.020 * smooth(L * 0.25, L * 0.5, v[:, 1])
        xa = side_x(yc) - 0.2230
        add(f'arm_{name}', place(v, (xa, yc, 0.786)), f, leather, mirror=True)
        ys = np.linspace(-L / 2 + 0.03, L / 2 - 0.185, 200)
        add(f'arm_{name}_thread', *dashes(np.stack([np.full_like(ys, xa - 0.020), yc + ys, 0.8152 + 0.020 * smooth(L * 0.25, L * 0.5, ys)], 1)), thread, mirror=True)
        v, f = rbox((0.052, 0.150, 0.006), (0.010, 0.012, 0.002), 0.01, 4)
        ysw = A0 - 0.105
        zsw = 0.8190
        add('switch_plate', place(v, (xa + 0.003, ysw, zsw + 0.006), rx=5), f, gloss, mirror=True)
        P = seamed_rect(-0.026, 0.026, -0.075, 0.075, 0.012)
        add('switch_edge', place(tube(np.column_stack([P, np.zeros(len(P))]), 0.0014, 8, closed=True)[0], (xa + 0.003, ysw, zsw + 0.0085), rx=5), gridf(len(P), 8, True, True), satin, mirror=True)
        many = ((-0.012, 0.030), (0.012, 0.030), (-0.012, -0.012), (0.012, -0.012)) if name == 'front' else ((0.0, 0.005),)
        for dx, dy in many:
            v, f = rbox((0.015, 0.027, 0.007), (0.004, 0.005, 0.002), 0.01, 3)
            add('switch', place(v, (xa + 0.003 + dx, ysw + dy, zsw + 0.0105 + dy * 0.087), rx=9), f, dark, mirror=True)
            v, f = rbox((0.010, 0.0022, 0.0016), 0.0006, 0.01, 2)
            add('switch_mark', place(v, (xa + 0.003 + dx, ysw + dy + 0.008, zsw + 0.0152 + dy * 0.087), rx=9), f, satin, mirror=True)
        # pocket: a trough with a soft lip
        p0, p1 = D['pocket']
        y = np.linspace(p0, p1, 130)
        n = pocket_n(y, p0, p1)
        X = side_x(y)
        sec = [(0.004, 0.375), (0.002, 0.45), (0.0, 0.545), (0.0, POCKET_TOP - 0.006), (-0.002, POCKET_TOP - 0.0015), (-0.005, POCKET_TOP),
               (-0.008, POCKET_TOP - 0.0015), (-0.010, POCKET_TOP - 0.006), (-0.011, 0.55), (-0.012, 0.47), (-0.016, 0.452), (-0.050, 0.447), (-0.090, 0.450)]
        V = np.stack([np.stack([X - np.maximum(n + a, 0.205), y, np.full_like(y, b)], 1) for a, b in sec], 1)
        add(f'pocket_{name}', V, gridf(130, len(sec)), plastic, mirror=True)
        P = np.stack([X - n + 0.005, y, np.full_like(y, POCKET_TOP)], 1)[3:-3]
        add(f'pocket_{name}_lip', *tube(P, 0.0050, 10), mat('lip', 0.06, 0.30, coat=0.3), mirror=True)

    # pillar trims between the doors and behind them, set back a little, so that no black hole is left
    post = [(0.1065, 1.004), (0.1100, 1.0180), (0.1200, 1.0240), (0.1420, 1.0200), (0.1580, 1.0000), (0.1680, 0.9500), (0.1880, 0.8700), (0.2040, 0.8000), (0.2120, 0.6600), (0.2200, 0.3600)]
    front = [(0.1065, 1.004), (0.1100, 1.0180), (0.1200, 1.0240), (0.1400, 1.0190), (0.1560, 0.9980), (0.1720, 0.9500), (0.1900, 0.8600), (0.2000, 0.7000)]
    for name, ya, yb in (('a', 1.2300, 1.0545), ('b', -0.0585, -0.1315), ('c', -1.1685, -1.2615)):
        V, F = _run(ya, yb, front if name == 'a' else post, n=40, end=0.008)
        add(f'post_{name}', V, F, plastic, mirror=True)


def rear_sides():
    """Panels beside the third row, with a tray and a cup holder, and the inside of the tailgate."""
    soft = mat('dash_soft')
    plastic = mat('plastic')
    gloss = mat('gloss_black')
    satin = mat('satin')
    chrome = mat('chrome')
    dark = mat('trim_black_in')
    sec_top = UPPER[:-2] + [(0.1640, 0.9550), (0.1720, 0.9000), (0.1880, 0.8500), (0.2050, 0.8250)]
    s0, s1 = side_s(-1.265), side_s(-2.125)
    s = np.linspace(s0, s1, 200)
    x, y, nx, ny = at(s)

    def run(sec, k=46):
        S = spline(sec, k)
        dz = rim_z(y) - 1.03
        return np.stack([np.stack([x + nx * b, y + ny * b, c + dz], 1) for b, c in S], 1), gridf(len(s), k)
    V, F = run(sec_top)
    add('quarter_top', V, F, soft, mirror=True)
    P = np.stack([x + nx * 0.1535, y + ny * 0.1535, 1.0249 + rim_z(y) - 1.03], 1)
    add('quarter_thread', *dashes(P[5:-5]), mat('thread'), mirror=True)
    cup = (side_x(-1.545) - 0.268, -1.545)
    hole = lambda X, Y, Z: (np.hypot(X - cup[0], Y - cup[1]) < 0.038) & (Z > 0.7)
    n = 420
    s = np.linspace(s0, s1, n)
    x, y, nx, ny = at(s)
    wide = smooth(-1.27, -1.36, y) * 1.0
    S = spline([(0.2050, 0.8250), (0.2150, 0.8130), (0.2300, 0.8090), (0.3080, 0.8080), (0.3260, 0.8010), (0.3350, 0.7820), (0.3390, 0.7000), (0.3400, 0.5500), (0.3400, 0.3600)], 90)
    dz = rim_z(y) - 1.03
    V = np.stack([np.stack([x + nx * (0.205 + (b - 0.205) * lerp(0.35, 1.0, wide)), y + ny * (0.205 + (b - 0.205) * lerp(0.35, 1, wide)), c + dz * smooth(0.6, 0.8, c)], 1) for b, c in S], 1)
    F = gridf(n, 90)
    add('quarter_low', V, cut(V.reshape(-1, 3), F, hole), plastic, mirror=True)
    v, f = lathe([(0.0385, 0.0035), (0.0375, -0.006), (0.0355, -0.045), (0.030, -0.052), (0.0005, -0.052)], 56)
    add('quarter_cup', place(v, (*cup, 0.819)), f, dark, mirror=True)
    v, f = ring(0.0395, 0.0030, 64, 10)
    add('quarter_cup_ring', place(v, (*cup, 0.8245)), f, chrome, mirror=True)
    xx = side_x(-1.76) - 0.262
    v, f = rbox((0.070, 0.215, 0.006), (0.016, 0.018, 0.002), 0.01, 4)
    add('quarter_tray', place(v, (xx, -1.755, 0.8285), rz=-2), f, gloss, mirror=True)
    P = seamed_rect(-0.035, 0.035, -0.1075, 0.1075, 0.017)
    add('quarter_tray_edge', place(tube(np.column_stack([P, np.zeros(len(P))]), 0.0018, 8, closed=True)[0], (xx, -1.755, 0.8312), rz=-2), gridf(len(P), 8, True, True), satin, mirror=True)

    # tailgate
    c = PERIM / 2
    s = np.linspace(c - 0.900, c + 0.900, 420)
    x, y, nx, ny = at(s)
    rows = []
    for b, z in spline([(0.1265, 1.006), (0.1285, 1.0225), (0.137, 1.0310), (0.150, 1.0325), (0.164, 1.0262), (0.1740, 1.0105), (0.1780, 0.985), (0.1840, 0.90), (0.198, 0.80), (0.206, 0.68), (0.206, 0.50)], 50):
        rows.append(np.stack([x + nx * b, y + ny * b, z + rim_z(y) - 1.03], 1))
    add('tailgate_in', np.stack(rows, 1), gridf(len(s), 50), plastic)
    v, f = rbox((0.090, 0.030, 0.016), (0.006, 0.006, 0.005), 0.02, 3)
    add('latch', place(v, (0, -2.3775 + 0.148, 1.0740)), f, dark)


def floor():
    carpet = mat('carpet', 0.075, 1.0, spec=0.1, sheen=0.25, bumps=[(1400, 0.6, 0.0022), (180, 0.3, 0.003)], mottle=0.22, floor=True)
    matm = mat('mat', 0.095, 1.0, spec=0.1, sheen=0.3, bumps=[(1100, 0.7, 0.0028)], mottle=0.20, floor=True)
    piping = mat('piping', 0.075, 0.40, floor=True)
    satin = mat('satin')
    plastic = mat('plastic')
    x = np.linspace(-0.735, 0.735, 90)
    y = np.linspace(1.36, -2.24, 220)
    X, Y = np.meshgrid(x, y, indexing='ij')
    Z = 0.360 + 0.050 * np.exp(-(X / 0.115) ** 4) + 0.30 * smooth(1.02, 1.34, Y) ** 1.2 + 0.0025 * noise2(X, Y, 8, 0.12)
    Z = Z + 0.16 * smooth(-1.36, -1.48, Y) + 0.09 * smooth(-1.96, -2.02, Y)
    add('floor', np.stack([X, Y, Z], -1), gridf(90, 220), carpet)

    def rug(name, xa, xb, ya, yb, r, z, mirror=True):
        v, f = rbox((xb - xa, yb - ya, 0.012), (r, r, 0.005), (0.0035, 0.012, 0.012), 5)
        in_ = smooth(0.0, 0.02, (xb - xa) / 2 - 0.028 - np.abs(v[:, 0])) * smooth(0.0, 0.02, (yb - ya) / 2 - 0.028 - np.abs(v[:, 1]))
        v[:, 2] -= 0.0030 * in_ * (v[:, 2] > 0) * (0.5 + 0.5 * np.cos(v[:, 0] * 2 * PI / 0.0255)) ** 3    # ribs
        w = place(v, ((xa + xb) / 2, (ya + yb) / 2, z))
        w[:, 2] += 0.30 * smooth(1.02, 1.34, w[:, 1]) ** 1.2 + 0.003 * noise2(w[:, 0], w[:, 1], 12, 0.10)
        add(name, w, f, matm, mirror=mirror)
        P = seamed_rect(xa, xb, ya, yb, r)
        P3 = np.column_stack([P, z + 0.0040 + 0.30 * smooth(1.02, 1.34, P[:, 1]) ** 1.2 + 0.003 * noise2(P[:, 0], P[:, 1], 12, 0.10)])
        add(name + '_edge', *tube(P3, 0.0042, 8, closed=True), piping, mirror=mirror)
    rug('mat_front', 0.135, 0.600, 0.560, 1.130, 0.045, 0.372)
    rug('mat_rear', 0.130, 0.600, -0.640, -0.170, 0.045, 0.372)
    v, f = rbox((0.150, 0.180, 0.004), (0.020, 0.020, 0.0015), 0.02, 3)
    add('heel', place(v, (0.40, 0.800, 0.3800)), f, mat('rubber_in'))
    # bright sill plates between carpet and door
    for ya, yb in ((1.00, 0.02), (-0.17, -1.10)):
        v, f = rbox((0.052, abs(ya - yb), 0.012), (0.004, 0.010, 0.004), 0.05, 3)
        add('sill', place(v, (0.660, (ya + yb) / 2, 0.392)), f, satin, mirror=True)
    # load floor behind the third row
    v, f = rbox((1.44, 0.29, 0.02), (0.10, 0.06, 0.008), 0.02, 6)
    add('boot_floor', place(v, (0, -2.110, 0.640)), f, carpet)
    # nothing below may shine through
    v, f = rbox((1.70, 4.40, 0.02), 0.005, 0.2, 2)
    add('underside', place(v, (0, 0, 0.28)), f, mat('gap'))


def build():
    dash()
    wheel()
    console()
    doors()
    rear_sides()
    floor()
