"""Measures what Ambiance really does to the sound of a phone, in about a minute.

    python measure.py SERIAL [--engine precise|short|simple] [--step 2] [--no-install]
    python measure.py SERIAL --app    the whole app instead of one engine: does it find the player and put the owner's
                                      own curve on it?
    python measure.py SERIAL --car    the same through Android Auto, with this laptop as the car (../car-sim). The phone
                                      has to be unlocked, its Android Auto in developer mode; needs "pip install
                                      soundcard". The laptop may be muted: what it would play is recorded all the same.

It uses "Ambiance test", which stands beside the real Ambiance and touches nothing of it (README.md says how to build
it). It plays exact signals with the test player, puts the engine on its stream, and records the phone's own digital
output with scrcpy: no microphone, no speaker. The phone is silent meanwhile. SCRCPY is the path to scrcpy.exe. Both
test apps are left installed; --clean takes them off.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import time
import wave
from pathlib import Path

import numpy as np

import sound_model as m
from sound_model import RATE, band, chain, db, dirt, lin, loudness, response, run

HERE = Path(__file__).resolve().parent
OUT = HERE / 'out'
ADB = os.environ.get('ADB') or 'adb'
REAL = 'com.ambiance.hycross'
APP, PLAYER = os.environ.get('PKG', REAL + '.desk'), 'com.hycross.testplayer'
BENCH = f'{APP}/com.ambiance.hycross.sound.bench.Bench'
APKS = {APP: HERE.parents[1] / 'web/android/app/build/outputs/apk/debug', PLAYER: HERE / 'player/build/outputs/apk/debug'}
FLAT = [0] * 10
TONES = (40, 50, 60, 80, 110)

ap = argparse.ArgumentParser()
ap.add_argument('serial')
ap.add_argument('--engine', default='precise', choices=('precise', 'short', 'simple'))
ap.add_argument('--step', type=int, default=2)
ap.add_argument('--no-install', action='store_true')
ap.add_argument('--app', action='store_true')
ap.add_argument('--car', type=Path, nargs='?', const=HERE.parent / 'car-sim')
ap.add_argument('--clean', action='store_true')
ap.add_argument('--read', action='store_true', help='only judge the last recording again')
a = ap.parse_args()
OUT.mkdir(exist_ok=True)


def adb(*args, **kw):
    r = subprocess.run([ADB, '-s', a.serial, *args], capture_output=True, text=True, encoding='utf8', errors='replace', timeout=60, **kw)
    if r.returncode:
        sys.exit(f'adb {" ".join(args)[:80]}: {(r.stderr or r.stdout).strip()}')
    return r.stdout.strip()


def words():
    """All the bench has said so far."""
    return [l for l in adb('shell', 'logcat -d -s AmbianceBench:* -v raw').splitlines() if l and not l.startswith('-')]


def bench(do, **extra):
    """Tells the bench what to do, and waits until it says that it has done it."""
    q = ['--es do ' + do]
    for k, v in extra.items():
        q.append(f'--ei {k} {v}' if isinstance(v, int) else f'--ez {k} {str(v).lower()}' if isinstance(v, bool) else f"--es {k} '{v}'")
    before = len(words())
    adb('shell', f'am broadcast -n {BENCH} ' + ' '.join(q))
    for _ in range(60):
        now = words()
        if len(now) > before:
            return now[-1]
        time.sleep(.15)
    return 'no answer'


def recorder_volume(to=None):
    """How loud the recorder hears the music: a device of its own to Android. The phone's own volume is never touched."""
    if to is not None:
        return adb('shell', f'cmd audio set-device-volume 3 {to} {0x8000} || true')
    said = adb('shell', 'dumpsys audio | sed -n "/^- STREAM_MUSIC:/,/^- STREAM_ALARM/p" | head -20')
    now, most = re.search(r'8000 \(remote_submix\): (\d+)', said), re.search(r'Max: (\d+)', said)
    return (int(now[1]) if now else None, int(most[1]) if most else 15)


def settings(q):
    """The whole app's own settings, as its screen would change them."""
    adb('shell', f'am broadcast -n {BENCH} --es do settings {q}')


if a.clean:
    for p in (APP, PLAYER):
        if p != REAL:  # with it would go the owner's looks
            subprocess.run([ADB, '-s', a.serial, 'uninstall', p])
    sys.exit()
if not a.no_install and not a.read:
    for app, folder in APKS.items():
        try:
            built = json.loads((folder / 'output-metadata.json').read_text(encoding='utf8'))
        except OSError:
            sys.exit(f'{app} is not built yet: see README.md')
        if built['applicationId'] != app:  # a debug build of the real Ambiance would take the place of the owner's
            sys.exit(f'{folder} holds {built["applicationId"]} and not {app}: see README.md')
        adb('install', '-r', '-t', str(folder / built['elements'][0]['outputFile']))

# ---- the signals

s = lambda seconds: round(RATE * seconds)
t = lambda seconds: np.arange(s(seconds)) / RATE
fade = lambda x: x * np.minimum(1, np.minimum(np.arange(len(x)), np.arange(len(x))[::-1]) / 480)
quiet = lambda seconds: np.zeros(s(seconds))
chirp = fade(.25 * np.sin(2 * np.pi * (1_500 * t(.12) + 15_000 * t(.12) ** 2)))
marks = np.unique(np.round(np.geomspace(30, 15_000, 40)))
phase = np.random.default_rng(3).uniform(0, 2 * np.pi, len(marks))
many = sum(np.sin(2 * np.pi * f * t(2.4) + p) for f, p in zip(marks, phase)) * lin(-46)  # too quiet for the guard
made = m.songs(3)
heavy = made['Rap, long 808 (45 Hz)']
heavy = heavy * lin(-14 - loudness(heavy))
loud = made['Punjabi dhol (62 + 110 Hz)']
loud = np.clip(loud * lin(-7 - loudness(loud)), -.98, .98)[:s(1.6)]

parts, at = [], {}


def put(name, x):
    at[name] = sum(map(len, parts))
    parts.extend([x, quiet(.25)])


put('chirp', chirp)
put('many', fade(many))
for f in TONES:
    put(f'tone {f}', fade(.5 * np.sin(2 * np.pi * f * t(1.1))))
put('heavy', fade(heavy))
put('loud', fade(loud))
signal = np.concatenate(parts)
steady = np.concatenate([chirp, quiet(.3), fade(.4 * np.sin(2 * np.pi * 200 * t(4.2)))])

def play(name):
    adb('shell', f'am start-foreground-service -n {PLAYER}/.Play --es file {name}.f32 --ez loop false >/dev/null')


# ---- play and record: first whether the recording holds the effect at all, then the signals

whole = len(signal) / RATE
runs = [('off', None), ('flat', dict(guard=0, curve='0,' * 9 + '0')), ('guard', dict(guard=a.step, curve='0,' * 9 + '0'))]
rec = OUT / f'{re.sub("[^A-Za-z0-9]", "_", a.serial)}-{a.engine}.wav'


def load():
    for name, x in (('signal', signal), ('steady', steady), ('silence', quiet(8)), ('many', np.concatenate([chirp, quiet(.25), fade(many)]))):
        (OUT / f'{name}.f32').write_bytes(np.repeat(x.astype('<f4'), 2).tobytes())
        adb('push', str(OUT / f'{name}.f32'), f'/data/local/tmp/{name}.f32')
        adb('shell', f'run-as {PLAYER} sh -c "mkdir -p files && cat > files/{name}.f32" < /data/local/tmp/{name}.f32; rm /data/local/tmp/{name}.f32')


def record():
    load()
    if call():
        sys.exit(f'The phone is in a call ({call()}). Nothing was played.')
    adb('shell', f'logcat -c; run-as {PLAYER} rm -f files/session')
    play('silence')  # only opens the stream
    for _ in range(40):
        time.sleep(.25)
        session = adb('shell', f'run-as {PLAYER} cat files/session 2>/dev/null || true')
        if session:
            break
    else:
        sys.exit('The test player does not play')
    session = int(session)
    length = 14 + (whole + 2.2) * len(runs) + 7
    rec.unlink(missing_ok=True)
    env = {**os.environ, 'ADB': ADB}  # its own adb would throw everyone else's out
    log = open(OUT / 'scrcpy.txt', 'w')
    cap = subprocess.Popen([os.environ.get('SCRCPY', 'scrcpy'), '-s', a.serial, '--no-video', '--no-window', '--no-playback', '--no-control',
                            '--audio-source=output', '--audio-codec=raw', f'--record={rec}', f'--time-limit={int(length)}'], stdout=log, stderr=subprocess.STDOUT, env=env)
    before = None
    try:
        for _ in range(40):  # until it records, the phone would play the tones aloud
            time.sleep(.25)
            if 'Recording started' in (OUT / 'scrcpy.txt').read_text(errors='replace'):
                break
        else:
            sys.exit('scrcpy does not record: ' + (OUT / 'scrcpy.txt').read_text(errors='replace')[-400:])
        time.sleep(1)
        before, most = recorder_volume()
        recorder_volume(most)
        said = bench('open', session=session, engine=a.engine, guard=0, curve='0,' * 9 + '0')
        if 'works=true' not in said:
            sys.exit(f'The engine does not start: {said}')
        play('steady')
        time.sleep(1.7)
        bench('dip')
        time.sleep(1.2)
        bench('undip')
        time.sleep(2.2)
        for name, setup in runs:
            if setup is None:
                bench('close')
            else:
                bench('open', session=session, engine=a.engine, **setup)
            time.sleep(.2)
            play('signal')
            time.sleep(whole + 1.0)
        play('steady')
        time.sleep(1.8)
        bench('glide', guard=5, curve='-6,-5,-4,-2,6,-6,3,2,0,-1')
        time.sleep(3.4)
    finally:
        bench('close')
        if before is not None:
            recorder_volume(before)
        adb('shell', f'am force-stop {PLAYER}')
        if cap.poll() is None:
            try:
                cap.wait(timeout=20)
            except subprocess.TimeoutExpired:
                cap.terminate()


MINE = [-6, -4, 4, -3, 0, 3, -3, 5, -5, 2]
#: Without it the app may not see that the player plays
LISTEN = f'cmd notification allow_listener {APP}/com.ambiance.hycross.afterglow.MusicListener'


def call():
    """What the phone is in, unless it is free."""
    said = re.search(r'MODE_\w+', adb('shell', 'dumpsys audio | grep -m1 -i "mode =" || true'))
    return said.group() if said and said.group() != 'MODE_NORMAL' else None


def judge_app():
    """Between the two times the sound was played, the curve has to have come in."""
    said = adb('shell', 'logcat -d -s AmbianceSound:* -v raw')
    print('  the app says: ' + ' | '.join(l for l in words() if l.startswith('settings')))
    y, found = recorded(2)
    got = [peaks(y[i + s(.12 + .25):i + s(.12 + .25) + s(2.6)]) for i in found]
    off = got[1] - got[0] - response(chain(MINE, a.step, own=True), marks)
    judge('precise' in said, 'the app found the player by itself: ' + (said.splitlines() or ['no word of it'])[-1])
    judge(np.abs(off[marks >= 80]).max() < 1.5 and np.abs(off[marks < 80]).max() < 3,
          f"the owner's own curve is what is heard, within {np.abs(off[marks >= 80]).max():.1f} dB from 80 Hz up, {np.abs(off[marks < 80]).max():.1f} dB below")
    done()


def android_auto():
    """Only in the car, and there through Android Auto: the app as the owner has it, with the laptop as the car."""
    import threading
    import soundcard
    if call():
        sys.exit(f'The phone is in a call ({call()}). Nothing was played.')
    if 'deviceLocked=1' in adb('shell', 'dumpsys trust | grep -m1 deviceLocked= || true'):
        sys.exit('The phone is locked. Please unlock it and leave it on.')
    load()
    adb('shell', f'{LISTEN}; logcat -c; am force-stop {PLAYER}')
    settings(f"--ez on true --ez everywhere false --es curve '{','.join(map(str, MINE))}' --ei guard {a.step}")
    tap = lambda *what: subprocess.run([sys.executable, str(a.car / 'tap.py'), a.serial, *what], capture_output=True, text=True, encoding='utf8', errors='replace')
    auto = 'com.google.android.projection.gearhead'
    adb('shell', f'am start -n {auto}/{auto}.companion.settings.DefaultSettingsActivity >/dev/null')
    time.sleep(1.5)
    tap('More options')
    if tap('Start head unit server').returncode:
        adb('shell', 'input keyevent KEYCODE_BACK')  # it runs already
    adb('forward', 'tcp:5277', 'tcp:5277')
    words_to_car = a.car / 'cmd.txt'
    words_to_car.write_text('')
    car = subprocess.Popen([sys.executable, 'head-unit.py', 'car.ini'], cwd=a.car, env={**os.environ, 'HIDE': '1'}, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    over = threading.Event()
    trouble = []

    def leave():
        with open(words_to_car, 'a') as f:
            f.write('quit\n')

    def guard():  # a call would go to the laptop
        while not over.wait(1):
            if call():
                trouble.append('a call came in')
                leave()
                return

    def listen():
        speaker = soundcard.default_speaker()
        with soundcard.get_microphone(speaker.id, include_loopback=True).recorder(RATE, channels=2) as m:
            x = m.record(s(24))
        with wave.open(str(rec), 'wb') as w:
            w.setnchannels(2), w.setsampwidth(2), w.setframerate(RATE)
            w.writeframes((np.clip(x, -1, 1) * 32767).astype('<i2').tobytes())

    try:
        threading.Thread(target=guard, daemon=True).start()
        for _ in range(60):
            if trouble or 'at work' in adb('shell', 'logcat -d -s AmbianceSound:* -v raw'):
                break
            time.sleep(.7)
        else:
            sys.exit('Android Auto did not connect')
        time.sleep(4)
        play('silence')  # takes the sound from Spotify, should it have started
        ears = threading.Thread(target=listen)
        ears.start()
        time.sleep(3)
        for on in (False, True):
            if trouble:
                break
            settings(f'--ez on {str(on).lower()}')
            time.sleep(2.5)
            play('many')
            time.sleep(4.6)
        print('  route: ' + ' '.join(adb('shell', 'dumpsys media.audio_policy | grep -E "DAP Primary Mix|DAP Secondary" | sort | uniq -c | head -4 || true').split()))
        ears.join()
    finally:
        over.set()
        adb('shell', f'am force-stop {PLAYER}')
        leave()
        settings('--ez own false --ez on false')
        try:
            car.wait(timeout=15)
        except subprocess.TimeoutExpired:
            car.terminate()
    if trouble:
        sys.exit(f'Stopped: {trouble[0]}')
    judge_app()


def whole_app():
    """The app finds the test player by itself and puts a curve on it that was set as the owner's own."""
    load()
    adb('shell', f'{LISTEN}; logcat -c; am force-stop {PLAYER}')
    settings(f"--ez on false --ez everywhere true --es curve '{','.join(map(str, MINE))}' --ei guard {a.step}")
    play('silence')
    env = {**os.environ, 'ADB': ADB}
    log = open(OUT / 'scrcpy.txt', 'w')
    cap = subprocess.Popen([os.environ.get('SCRCPY', 'scrcpy'), '-s', a.serial, '--no-video', '--no-window', '--no-playback', '--no-control',
                            '--audio-source=output', '--audio-codec=raw', f'--record={rec}', '--time-limit=26'], stdout=log, stderr=subprocess.STDOUT, env=env)
    before = None
    try:
        for _ in range(40):
            time.sleep(.25)
            if 'Recording started' in (OUT / 'scrcpy.txt').read_text(errors='replace'):
                break
        else:
            sys.exit('scrcpy does not record')
        time.sleep(1)
        before, most = recorder_volume()
        recorder_volume(most)
        play('many')
        time.sleep(4)
        settings('--ez on true')
        time.sleep(3)
        play('many')
        time.sleep(4)
    finally:
        settings('--ez own false --ez everywhere false --ez on false')
        if before is not None:
            recorder_volume(before)
        adb('shell', f'am force-stop {PLAYER}')
        cap.wait(timeout=40)
    judge_app()


bad = []


def judge(ok, text):
    print(('  ok    ' if ok else '  WRONG ') + text)
    if not ok:
        bad.append(text)


def done():
    print(f'\n{"ALL RIGHT" if not bad else str(len(bad)) + " WRONG"}   {rec}')
    sys.exit(bool(bad))


def recorded(count):
    """The recording, and where in it each of the [count] signals begins."""
    with wave.open(str(rec)) as w:
        assert w.getframerate() == RATE and w.getsampwidth() == 2, w.getparams()
        y = np.frombuffer(w.readframes(w.getnframes()), '<i2').reshape(-1, w.getnchannels())[:, 0] / 32768
    n = 1 << int(np.ceil(np.log2(len(y) + len(chirp))))
    hits = np.abs(np.fft.irfft(np.fft.rfft(y, n) * np.conj(np.fft.rfft(chirp, n)), n))[:len(y)]
    found = []
    for i in np.argsort(hits)[::-1][:400_000]:
        if hits[i] < .2 * hits.max() or len(found) == count:
            break
        if all(abs(i - j) > RATE for j in found):
            found.append(int(i))
    if len(found) != count:
        sys.exit(f'{len(found)} of {count} signals are in the recording ({rec})')
    return np.concatenate([y, quiet(4)]), sorted(found)


def peaks(x):
    z = np.abs(np.fft.rfft(x[s(.3):s(2.3)] * np.hanning(s(2))))
    return np.array([db(z[int(f * 2) - 2:int(f * 2) + 3].max()) for f in marks])


if a.car:
    rec = OUT / f'{re.sub("[^A-Za-z0-9]", "_", a.serial)}-android-auto.wav'
    judge_app() if a.read else android_auto()
if a.app:
    whole_app()
if not a.read:
    record()

# ---- what came out

y, found = recorded(len(runs) + 2)
print(f'\n{adb("shell", "getprop ro.product.model; getprop ro.build.version.release").replace(chr(10), ", Android ")}; engine {a.engine}, step {a.step}')
c0 = found[0] + len(chirp) + s(.3)
level = lambda u, v: float(db(np.sqrt(np.mean(y[c0 + s(u):c0 + s(v)] ** 2))))
low = min(level(k / 10, k / 10 + .2) for k in range(5, 38))
dip = low - level(.2, .7)
want = -18 if a.engine != 'simple' else -10
judge(dip < -10 if a.engine == 'simple' else abs(dip + 18) < 1, f'the recording holds the effect: Check is {dip:.1f} dB quieter')

cut = {name: {k: y[found[i + 1] + v:found[i + 1] + v + s(3)] for k, v in at.items()} for i, (name, _) in enumerate(runs)}


base = peaks(cut['off']['many'])
for name, c in (('flat', chain(FLAT, 0)), ('guard', chain(FLAT, a.step))):
    got = peaks(cut[name]['many']) - base
    if a.engine == 'simple':
        print(f'  {name}: ' + ' '.join(f'{int(f)}:{g:+.1f}' for f, g in zip(marks, got) if f in marks[::4]))
        continue
    off = got - response(c, marks)
    steep = marks < 80
    judge(np.abs(off[~steep]).max() < 1.5 and np.abs(off[steep]).max() < 3,
          f'{name}: the curve is right within {np.abs(off[~steep]).max():.1f} dB from 80 Hz up, {np.abs(off[steep]).max():.1f} dB below')

print('  Roughness of bass tones, dB below the tone:' + ''.join(f'{f:6} Hz' for f in TONES))
clean = {}
for name, _ in runs:
    clean[name] = [dirt(cut[name][f'tone {f}'][s(.2):s(1.0)], f) for f in TONES]
    print(f'    {name:39}' + ''.join(f'{d:9.0f}' for d in clean[name]))
judge(max(clean['guard']) < -40 and max(clean['flat']) < -40, f'bass tones stay clean (worst {max(clean["flat"] + clean["guard"]):.0f} dB, to be below -40)')

if a.engine == 'precise':
    calm, _ = run(heavy, chain(FLAT, a.step))
    for lo, hi in ((30, 70), (70, 129)):
        part = slice(s(.5), s(2.7))
        got = band(cut['guard']['heavy'][part], lo, hi) - band(cut['off']['heavy'][part], lo, hi)
        should = band(calm[part], lo, hi) - band(heavy[part], lo, hi)
        still = band(run(heavy, {**chain(FLAT, a.step), 'hold': 40.})[0][part], lo, hi) - band(heavy[part], lo, hi)
        judge(abs(got - should) < 1.5, f'a heavy song, {lo}-{hi} Hz: {got:+.1f} dB, calculated {should:+.1f} ({should - still:+.1f} of it held back)')
top = float(np.abs(cut['guard']['loud'][:len(loud)]).max())
judge(top < .99, f'a very loud song does not clip: loudest {db(top):.1f} dBFS')

g0 = found[-1] + len(chirp) + s(.3)
g = y[g0 + s(.3):g0 + s(3.9)]
sharp = np.abs(np.diff(g, 4))
fine = sharp[: len(sharp) // 240 * 240].reshape(-1, 240).max(axis=1)
usual = np.median(fine)
clicks = np.flatnonzero(fine > max(6 * usual, 2e-3))
clicks = 0 if not len(clicks) else 1 + int(np.sum(np.diff(clicks) > 4))  # 20 ms apart
judge(clicks <= (a.engine == 'simple'), f'clicks while the sound changes: {clicks}' + (' (one is the least this engine can do)' if a.engine == 'simple' else ''))
done()
