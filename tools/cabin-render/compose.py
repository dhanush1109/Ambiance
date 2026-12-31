# Turns one render (work/<name>) into the app's light maps and into pictures of what the app will show.
# python compose.py --name final            previews only, into work/<name>
# python compose.py --name final --publish  also writes out/
import argparse
import json
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(os.path.dirname(HERE), 'work')
OUT = os.path.join(os.path.dirname(HERE), 'out')

# sigma in pixels of a 1440 wide picture, share of the lamp's light that the lens spreads that far
BLOOM = ((6, 0.13), (22, 0.10), (70, 0.09))
FRONT_OFF_FLOOR = 0.5     # share of the front colour taken off the carpet
MOON_ON_SOFT = 0.50        # moonlight left on leather and trim, so that it does not grey the colours
# The lamps under the front seats also reach the backs of the second row, where their colour looks like stains.
FEET_OFF_BACKS = 0.93
BACKS = (0.640, 0.672, 0.800, 0.840)     # where those backs are, down the picture: starts, full, full, ends
LOOKS = [
    ('Amber', '#ff8a3d', 7, '#c22f06', 4),
    ('Blue', '#2e6bff', 6, '#0b2b8a', 3),
    ('Mint and violet', '#4ff0c0', 6, '#7a2bff', 4),
    ('Red', '#ff2436', 8, '#ff5a0a', 5),
    ('Warm white', '#fff4e6', 9, '#ffe9cc', 8),
    ('Night', '#1e40a8', 2, '#2a1466', 1),
    ('Lights off', '#000000', 0, '#000000', 0),
]


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def blur(img, sigma):
    """Gaussian by FFT, dark beyond the edges."""
    pad = int(3.2 * sigma) + 2
    h, w = img.shape
    H, Wd = h + pad, w + pad
    fy = np.fft.fftfreq(H)[:, None]
    fx = np.fft.rfftfreq(Wd)[None]
    k = np.exp(-2 * (np.pi * sigma) ** 2 * (fy ** 2 + fx ** 2)).astype(np.float32)
    return np.fft.irfft2(np.fft.rfft2(img, (H, Wd)) * k, (H, Wd))[:h, :w].astype(np.float32)


def bloom(z, core, w):
    """The lens spreads a few percent of what is bright: the lamps, and what mirrors them."""
    k = w / 1440
    src = core + np.maximum(z - core, 0) * smooth(0.9, 2.6, np.maximum(z - core, 0))
    out = z - src * sum(s for _, s in BLOOM)
    for sigma, share in BLOOM:
        out = out + share * blur(src, sigma * k)
    return np.maximum(out, 0)


def despeckle(v, dark, keep_lines=True):
    """Where a map is nearly black, a single stray sample shows as a dot. Such dots take the middle value around them.
    Only dots: a seam or a thin glint runs on to the rim of the window, and stays."""
    dy, dx = np.mgrid[0:9, 0:9].reshape(2, -1)
    rim = (dy == 0) | (dy == 8) | (dx == 0) | (dx == 8)
    for _ in range(2):
        around = blur(v, 3)
        y, x = np.where((v > 1.25 * around + 0.0006) & (around < 2 * dark))
        p = np.pad(v, 4, mode='edge')
        out = v.copy()
        for a, b in zip(np.array_split(y, 1 + len(y) // 40000), np.array_split(x, 1 + len(x) // 40000)):
            near = p[a[:, None] + dy, b[:, None] + dx]
            mid = np.median(near, axis=1)
            runs_on = keep_lines & ((near[:, rim] > (1.35 * mid + 0.0008)[:, None]).sum(1) > 1)
            hit = (v[a, b] > 1.5 * mid + 0.0010) & (mid < dark) & ~runs_on
            out[a[hit], b[hit]] = mid[hit]
        v = out
    return v


def fade(h, w):
    """To exactly nothing at the border."""
    x = np.arange(w) / (w - 1)
    y = np.arange(h) / (h - 1)
    fx = smooth(0, 0.042, np.minimum(x, 1 - x))
    fy = smooth(0, 0.032, np.minimum(y, 1 - y))
    return (fy[:, None] * fx[None]).astype(np.float32)


def load(name):
    d = os.path.join(WORK, name)
    g = lambda n: np.maximum(np.nan_to_num(np.load(os.path.join(d, n + '.npy'))), 0)
    m = {n: g(n) for n in ('z1', 'z2', 'base', 'mask', 'body', 'floor', 'soft', 'core1', 'core2')}
    # the carpet belongs to the feet: the front colour is held back there, so that both can be told apart
    m['z1'] *= 1 - FRONT_OFF_FLOOR * np.clip(m['floor'], 0, 1)
    m['base'] *= 1 - (1 - MOON_ON_SOFT) * np.clip(m['soft'], 0, 1)
    h, w = m['z1'].shape
    y = (np.arange(h) + 0.5)[:, None] / h
    backs = smooth(BACKS[0], BACKS[1], y) * (1 - smooth(BACKS[2], BACKS[3], y))
    m['z2'] *= 1 - FEET_OFF_BACKS * backs * np.clip(m['soft'], 0, 1)
    m['z2'] = np.minimum(despeckle(m['z2'], 0.03), 7.9)
    rear = int(0.765 * h)        # behind the second row there is next to no feet light: whatever stands out is stray
    m['z2'][rear:] = despeckle(m['z2'][rear:], 0.02, keep_lines=False)
    m['z1'] = np.minimum(despeckle(m['z1'], 0.012), 7.9)
    f = fade(h, w)
    m['z1'] = bloom(m['z1'], m['core1'], w) * f
    m['z2'] = bloom(m['z2'], m['core2'], w) * f
    m['base'] *= f
    # solid from flank to flank: a gap between two trims must not let the wall show through the car
    b = np.clip(m['body'], 0, 1)
    b = np.minimum(np.maximum.accumulate(b, 1), np.maximum.accumulate(b[:, ::-1], 1)[:, ::-1])
    m['mask'] = np.maximum(np.clip(m['mask'], 0, 1), b) * np.where(f > 0, 1, 0)
    for n in ('core1', 'core2'):
        m[n] *= f
    return m


def linear(hexa):
    c = np.array([int(hexa[i:i + 2], 16) for i in (1, 3, 5)]) / 255
    return np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4)


def shade(m, look):
    """The same sum as the app's shader."""
    _, c1, b1, c2, b2 = look
    c1, c2 = linear(c1), linear(c2)
    p1, p2 = (b1 / 9) ** 1.6, (b2 / 9) ** 1.6
    x = m['z1'][..., None] * c1 * p1 + m['z2'][..., None] * c2 * p2
    x = x + m['base'][..., None] * np.array([0.55, 0.63, 0.78]) * 0.9
    x = x + m['core1'][..., None] * c1 * p1 * 0.6 + m['core2'][..., None] * c2 * p2 * 0.6
    mx = x.max(-1, keepdims=True)
    k = 0.55 * smooth(1.2, 6.0, mx)
    x = x * (1 - k) + mx * k
    return np.round(255 * (1 - np.exp(-1.15 * x)) ** (1 / 2.2)).astype(np.uint8)


def encode(v, scale):
    return np.round(255 * np.sqrt(np.clip(v / scale, 0, 1))).astype(np.uint8)


def grain(h, w, seed):
    """Even spread of 0..1 with no clumps (fine, blue noise), as a tile."""
    n = 256
    v = np.random.default_rng(seed).random((n, n))
    f = np.fft.fftfreq(n)
    k = 1 - np.exp(-2 * (np.pi * 1.6) ** 2 * (f[:, None] ** 2 + f[None] ** 2))
    for _ in range(6):
        v = np.fft.ifft2(np.fft.fft2(v) * k).real
        r = np.empty(n * n)
        r[np.argsort(v, axis=None)] = (np.arange(n * n) + 0.5) / (n * n)
        v = r.reshape(n, n)
    return np.tile(v, (h // n + 1, w // n + 1))[:h, :w].astype(np.float32)


def encode_fine(v, scale, seed):
    """The same code, but values between two steps are shared out between both, pixel by pixel. One step is about three
    steps of the phone's screen in the dark parts: plain rounding would draw contour lines on the dash and in the glow."""
    s = 255 * np.sqrt(np.clip(v / scale, 0, 1))
    return np.where(s < 0.02, 0, np.floor(np.minimum(s + grain(*v.shape, seed), 255))).astype(np.uint8)


def decode(v, scale):
    return (v.astype(np.float32) / 255) ** 2 * scale


def shrink(v, h, w):
    """Mean over whole areas, also when the sizes do not divide."""
    def along(a, n):
        N = a.shape[0]
        c = np.concatenate([np.zeros((1,) + a.shape[1:]), np.cumsum(a, 0, dtype=np.float64)])
        e = np.linspace(0, N, n + 1)
        i = np.floor(e).astype(int).clip(0, N)
        f = (e - i).reshape((-1,) + (1,) * (a.ndim - 1))
        at = c[i] + f * (c[np.minimum(i + 1, N)] - c[i])
        return np.diff(at, axis=0) * n / N
    return along(along(v, h).T, w).T.astype(np.float32)


def save(img, path, **kw):
    tmp = path + '.part'
    img.save(tmp, **kw)
    os.replace(tmp, path)


def webp(chs, path):
    save(Image.fromarray(np.stack(chs, -1)), path, format='WEBP', lossless=True, quality=100, method=6, exact=True)


def publish(m, name, scale):
    os.makedirs(OUT, exist_ok=True)
    h, w = m['z1'].shape
    where = json.load(open(os.path.join(WORK, name, 'pieces.json')))
    pieces, line = where['pieces'], np.array(where['outline'])
    x0, y0, x1, y1 = line[:, 0].min(), line[:, 1].min(), line[:, 0].max(), line[:, 1].max()
    for tag, hh, ww in (('', h, w), ('_small', 624, 288)):
        g = (lambda v: v) if not tag else (lambda v: shrink(v, hh, ww))
        e = (lambda v, c, i: encode(v, c)) if tag else encode_fine
        webp([e(g(m[n]), scale[n], i) for i, n in enumerate(('z1', 'z2', 'base'))], os.path.join(OUT, f'cabin_a{tag}.webp'))
        webp([np.round(255 * np.clip(g(m['mask']), 0, 1)).astype(np.uint8), encode(g(m['core1']), scale['core1']), encode(g(m['core2']), scale['core2'])], os.path.join(OUT, f'cabin_b{tag}.webp'))
    info = {'width': w, 'height': h, 'scale': scale, 'car': [round(float(v), 5) for v in (x0, y0, x1, y1)],
            'outline': [[round(float(a), 5), round(float(b), 5)] for a, b in line], 'pieces': pieces}
    tmp = os.path.join(OUT, 'cabin.json.part')
    with open(tmp, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(info, f, separators=(',', ':'))
    os.replace(tmp, os.path.join(OUT, 'cabin.json'))
    # read back what the app will read
    a = np.asarray(Image.open(os.path.join(OUT, 'cabin_a.webp')).convert('RGB'))
    b = np.asarray(Image.open(os.path.join(OUT, 'cabin_b.webp')).convert('RGB'))
    assert a.shape == (h, w, 3) and np.array_equal(b[..., 1], encode(m['core1'], scale['core1'])), 'webp is not lossless'
    for i, n in enumerate(('z1', 'z2', 'base')):
        gap = np.abs(np.sqrt(np.clip(m[n] / scale[n], 0, 1)) * 255 - a[..., i])
        assert gap.max() <= 1.001, (n, gap.max())
        assert not (a[0, :, i].any() or a[-1, :, i].any() or a[:, 0, i].any() or a[:, -1, i].any()), 'light at the border'
    app = {'z1': decode(a[..., 0], scale['z1']), 'z2': decode(a[..., 1], scale['z2']), 'base': decode(a[..., 2], scale['base']),
           'core1': decode(b[..., 1], scale['core1']), 'core2': decode(b[..., 2], scale['core2'])}
    save(Image.fromarray(shade(app, LOOKS[0])), os.path.join(WORK, name, 'phone.png'), format='PNG')
    print('published', info['car'], scale, len(line), 'points', len(pieces), 'pieces')


def sheet(m, path, w=360):
    h = round(w * m['z1'].shape[0] / m['z1'].shape[1])
    s = {k: shrink(v, h, w) for k, v in m.items()} if m['z1'].shape[1] != w else m
    pad, cap = 14, 34
    im = Image.new('RGB', (pad + (w + pad) * len(LOOKS), h + cap + pad * 2))
    d = ImageDraw.Draw(im)
    try:
        font = ImageFont.truetype('segoeui.ttf', 17)
    except OSError:
        font = ImageFont.load_default()
    for i, look in enumerate(LOOKS):
        x = pad + i * (w + pad)
        im.paste(Image.fromarray(shade(s, look)), (x, pad))
        d.text((x + 6, h + pad + 8), f'{look[0]}  {look[1]}/{look[2]}  {look[3]}/{look[4]}', fill=(150, 150, 150), font=font)
    save(im, path, format='PNG')


if __name__ == '__main__':
    ap = argparse.ArgumentParser()
    ap.add_argument('--name', default='final')
    ap.add_argument('--publish', action='store_true')
    ap.add_argument('--sheet', action='store_true')
    ap.add_argument('--looks', default='0')
    ap.add_argument('--out', help='another folder for the finished files')
    a = ap.parse_args()
    if a.out:
        OUT = a.out
    m = load(a.name)
    d = os.path.join(WORK, a.name)
    q = lambda v, p: float(np.percentile(v[m['mask'] > 0.5], p))
    for n in ('z1', 'z2', 'base'):
        print(n, 'median %.4f  p90 %.3f  p99 %.3f  max %.2f' % (q(m[n], 50), q(m[n], 90), q(m[n], 99), m[n].max()))
    scale = {'z1': 8.0, 'z2': 8.0, 'base': 1.0, 'core1': 8.0, 'core2': 8.0}
    for n in scale:
        over = float((m[n] > scale[n]).mean())
        if over > 0:
            print(n, 'clipped share', over, 'max', float(m[n].max()))
    for i in map(int, a.looks.split(',')):
        save(Image.fromarray(shade(m, LOOKS[i])), os.path.join(d, f'look{i}.png'), format='PNG')
    if a.sheet or a.publish:
        sheet(m, os.path.join(d, 'sheet.png'))
    if a.publish:
        publish(m, a.name, scale)
