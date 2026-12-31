"""What Ambiance tells Android's DynamicsProcessing, and what that effect then does to a sound, in numpy.

simulate.py tries numbers out with it, and measure.py compares a real phone with it. The steps are read from
the app's own source, so the two cannot drift apart. The effect follows AOSP's DPFrequency.cpp.
"""
import re
from pathlib import Path

import numpy as np

RATE, BLOCK = 48_000, 4096
SLOT = RATE / BLOCK
BARS = np.array([31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000.0])
_SOURCE = (Path(__file__).parents[2] / 'web/android/app/src/main/java/com/ambiance/hycross/sound/engine/BuzzGuard.kt').read_text(encoding='utf8')
_NUM = r'(-?[\d.]+)f'
#: filter Hz, hold above dBFS, punch dB, and the simple engine's fixed cut
STEPS = [tuple(map(float, m)) for m in re.findall(rf'^\s+BuzzGuard\({_NUM}, {_NUM}, {_NUM}, {_NUM}\)', _SOURCE, re.M)]
_const = lambda name: float(re.search(rf'val {name} = {_NUM}', _SOURCE).group(1))
SPLIT, RATIO, KNEE, ATTACK, RELEASE = (_const(n) for n in ('SPLIT_HZ', 'RATIO', 'KNEE_DB', 'ATTACK_MS', 'RELEASE_MS'))
assert len(STEPS) == 5, 'BuzzGuard.kt has changed its form'

db = lambda a: 20 * np.log10(np.maximum(a, 1e-9))
lin = lambda d: 10 ** (np.asarray(d, float) / 20)


def _edges(low, climb):
    e = [i * SLOT for i in range(1, low + 1)]
    while climb and e[-1] * 2 ** .25 < 20_000:
        e.append(e[-1] * 2 ** .25)
    return np.array(e + [22_000.0])


PRE, POST = _edges(17, True), _edges(20, False)


def _middles(e):
    m = e.copy()
    for i in range(1, len(e)):
        if e[i] - e[i - 1] >= 1.5 * SLOT:
            m[i] = np.sqrt(e[i - 1] * e[i])
    return m


def curve_at(curve, hz):
    return np.interp(np.log2(np.maximum(hz, 1)), np.log2(BARS), curve)


def chain(curve, step, own=False):
    """The same as Chain.of in the app. Step 0: no guard at all, as the test bench has it."""
    curve = np.asarray(curve, float)
    fc, hold, punch, _ = STEPS[max(step, 1) - 1]
    pre, post = _middles(PRE), _middles(POST)
    lift = 0 if own or not step else punch * np.exp(-.5 * (np.log2(pre / 105) / .42) ** 2)
    cut = np.maximum(-10 * np.log10(1 + (fc / post) ** 4), -40)
    cut[-1] = 0
    return dict(headroom=8.0 if own and curve.max() > 4 else 6.0, pre=np.round(curve_at(curve, pre) + lift, 1),
                hold=hold if step else 40.0, post=np.round(cut, 1) if step else np.zeros(len(POST)))


def _slots(edges, gains, block):
    """The gain of every slot: a band goes up to and with the slot its edge falls into."""
    out, nxt = np.zeros(block // 2 + 1), 0
    for e, g in zip(edges, gains):
        stop = int(.5 + e * block / RATE)
        out[nxt:stop + 1] = g
        nxt = stop + 1
    return out


def response(c, hz, block=BLOCK):
    """What the chain does to a quiet tone, dB."""
    k = np.round(np.asarray(hz) * block / RATE).astype(int)
    return -c['headroom'] + _slots(PRE, c['pre'], block)[k] + _slots(POST, c['post'], block)[k]


def run(x, c, block=BLOCK):
    """One channel through the effect. Returns the sound and how far the bass was held back in each block, dB."""
    hop = block // 2
    w = np.sqrt(.5 - .5 * np.cos(2 * np.pi * np.arange(block) / block))
    rms = np.sqrt(np.mean(w ** 2))
    pre, post = lin(-c['headroom'] + _slots(PRE, c['pre'], block)), lin(_slots(POST, c['post'], block))
    low = slice(0, int(.5 + SPLIT * block / RATE) + 1)
    x = np.concatenate([np.zeros(block), x, np.zeros(block)])
    at = np.arange(0, len(x) - block + 1, hop)[:, None] + np.arange(block)
    z = np.fft.rfft(x[at] * w, axis=1) * pre
    level = np.sqrt(2 * np.sum(np.abs(z[:, low]) ** 2, axis=1)) / (block * rms)
    up, down = (np.exp(-1 / (ms / 1000 * RATE / hop)) for ms in (ATTACK, RELEASE))
    env, held = 0.0, np.zeros(len(level))
    for i, v in enumerate(level):
        t = up if v > env else down
        env = (1 - t) * v + t * env
        over, k = float(db(env)) - c['hold'], KNEE / 2
        held[i] = (1 / RATIO - 1) * (over if over > k else (over + k) ** 2 / (4 * k) if over > -k else 0)
    z[:, low] *= lin(held)[:, None]
    y = np.zeros(len(x))
    np.add.at(y, at, np.fft.irfft(z * post, block, axis=1) * w)
    return y[block:-block], held


def dirt(y, hz, rate=RATE):
    """What a tone has around it that is not the tone, dB below it."""
    s = np.abs(np.fft.rfft(y * np.blackman(len(y)))) ** 2
    f = np.fft.rfftfreq(len(y), 1 / rate)
    tone = np.abs(f - hz) < max(5, 4 * rate / len(y))
    return float(10 * np.log10(s[~tone & (f > 15) & (f < 20_000)].sum() / s[tone].sum()))


def band(y, a, b, rate=RATE):
    s = np.abs(np.fft.rfft(y)) ** 2
    f = np.fft.rfftfreq(len(y), 1 / rate)
    return float(10 * np.log10(s[(f >= a) & (f < b)].sum() + 1e-12))


def loudness(x):
    """About what LUFS means, for the same sound left and right."""
    X, f = np.fft.rfft(x), np.fft.rfftfreq(len(x), 1 / RATE)
    s = 1j * np.maximum(f, 1e-6) / 38
    k = np.abs(s * s / (s * s + 2 * s + 1)) * (1 + (10 ** .2 - 1) / (1 + (1500 / np.maximum(f, 1)) ** 4))
    return -.691 + 10 * np.log10(2 * np.mean(np.fft.irfft(X * k, len(x)) ** 2))


def songs(seconds=6):
    """Made-up songs, from much bass to none: what a real one does with 30 to 130 Hz, and noise for the rest."""
    t = np.arange(RATE * seconds) / RATE
    X = np.fft.rfft(np.random.default_rng(1).standard_normal(len(t)))
    f = np.fft.rfftfreq(len(t), 1 / RATE)
    rest = np.fft.irfft(X * ((f > 150) & (f < 12_000)) / np.sqrt(np.maximum(f, 20)), len(t))
    hit = lambda hz, every, fade: np.exp(-(t % every) * fade) * np.sin(2 * np.pi * hz * (t % every))
    unit = lambda v: v / np.sqrt(np.mean(v ** 2))
    make = lambda *parts: np.sqrt(1 - sum(p for _, p in parts)) * unit(rest) + sum(np.sqrt(p) * unit(v) for v, p in parts)
    return {
        'Rap, long 808 (45 Hz)': make((hit(45, .9, 2), .50), (hit(90, .9, 6), .08)),
        'Punjabi dhol (62 + 110 Hz)': make((hit(62, .5, 7), .38), (hit(110, .25, 9), .14)),
        'Dance kick (55 + 100 Hz)': make((hit(55, .47, 8), .34), (hit(100, .47, 12), .10)),
        'Normal pop (75 + 110 Hz)': make((hit(75, .5, 10), .18), (hit(110, .5, 9), .08)),
        'Romantic (50 + 95 Hz)': make((hit(50, 1, 4), .03), (hit(95, 1, 4), .08)),
        'Thin old song (100 Hz)': make((hit(100, .6, 8), .03)),
    }
