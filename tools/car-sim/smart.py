"""The smart parts of version 2 on the emulator, by what the pretend lights show: moods of the whole cabin, the sign at the
feet, special days, why the light is as it is, a light from a photo.

    python smart.py [name ...]      as screens.py, whose ways it uses; a debug build (it sets the phone's own notes back)

BOX names the folder of the box.py that runs, when that is another one.

The sign at the feet is asked for by SmartTest (androidTest), which lives inside the app, and a call by the emulator itself.
"""
import json, os, re, subprocess, sys, threading, time

import screens as s
from screens import ADB, APP, HERE, find, lights, nodes, sees, sh, shows, tap, tap_still

# the folder whose box.py is running, when it is not this one
s.HERE = os.environ.get('BOX', s.HERE)


def home():
    """Ambiance from its beginning: a test inside the app ends it, and the phone's own first page has a "Home" too."""
    sh(f'am force-stop {APP}'); time.sleep(0.4)
    sh(f'am start -n {APP}/.ui.AmbianceActivity')
    sees('Speak to the lights', exact=True, wait=40)
    sees('Colour', exact=True, wait=15)
    time.sleep(1.2)


def all_in(colour, hex):
    """Both parts in one colour to begin with, and the wheel put away."""
    home(); tap('Colour'); time.sleep(0.6)
    tap('Warm white'); shows('white', power=True, front='fff4e6', rear='fff4e6', effect=None)
    if hex != 'fff4e6':
        tap(colour); shows(colour, front=hex, rear=hex)
    tap('Done'); time.sleep(0.6)


def prefs(name, change):
    """One of the app's own notes, changed while it is not running."""
    path = f'shared_prefs/{name}.xml'
    was = sh(f'run-as {APP} cat {path} 2>/dev/null')
    now = change(was if '<map' in was else "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>\n")
    subprocess.run([ADB, '-s', 'emulator-5554', 'shell', f"run-as {APP} sh -c 'mkdir -p shared_prefs; cat > {path}'"], input=now.encode(), timeout=30)


def another_drive(more=lambda: None):
    """The lights have not been reached for hours; then Ambiance is opened."""
    sh('input keyevent 3'); time.sleep(0.5)
    sh(f'am force-stop {APP}'); time.sleep(0.5)
    prefs('ambiance_lights', lambda x: re.sub(r'<long name="linkedAt"[^>]*/>\s*', '', x))
    # chosen hours ago as well: what is tapped as one gets in is never swept aside (smart/DayRules)
    prefs('CapacitorStorage', lambda x: re.sub(r'(name="ambiance\.chosen">.*?&quot;at&quot;:)(\d+)', lambda m: m[1] + str(int(m[2]) - 3 * 3_600_000), x))
    more()
    s.box('blink'); time.sleep(1.5)
    home()


def watched(what, secs):
    """What the cabin showed while [what] was done: [(seconds, front, rear, levels)], each once."""
    out, stop = [], threading.Event()

    def look():
        t = time.time()
        while not stop.is_set():
            l = lights()
            row = (l['front'], l['rear'], tuple(l['bright']), l['effect'])
            if not out or out[-1][1:] != row:
                out.append((round(time.time() - t, 2), *row))
            time.sleep(0.02)
    th = threading.Thread(target=look); th.start()
    try:
        what(); time.sleep(secs)
    finally:
        stop.set(); th.join()
    return out


def inside(test, **args):
    """A test that runs inside the app, which goes on meanwhile."""
    a = ' '.join(f'-e {k} {v}' for k, v in args.items())
    return subprocess.Popen([ADB, '-s', 'emulator-5554', 'shell', f'am instrument -w -e class com.ambiance.hycross.smart.SignsTest#{test} {a} {APP}.test/androidx.test.runner.AndroidJUnitRunner'],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)


def one_fade(seen, there, back):
    """Once to [there] and once back, never to and fro, and the front untouched. Gives the seconds each way took."""
    fronts = {r[1] for r in seen}
    assert len(fronts) == 1, f'the front changed: {fronts}'
    rears = [(r[0], r[2]) for k, r in enumerate(seen) if not k or seen[k - 1][2] != r[2]]
    names = [c for _, c in rears]
    assert names[0] == back and names[-1] == back, f'begins and ends with {back}: {names}'
    assert names.count(there) == 1 and names.count(back) == 2, f'once there and once back: {names}'
    assert len(names) <= 2 + 4 + 1 + 7, f'more steps than two fades have: {names}'
    i = names.index(there)
    return round(rears[i][0] - rears[1][0], 2), round(rears[-1][0] - rears[i + 1][0], 2)


# ------------------------------------------------------------------------------- the scenarios

def the_whole_cabin_and_back():
    all_in('Warm white', 'fff4e6')
    tap('Moods'); time.sleep(0.8)
    tap('Relax')
    shows('Relax', front='4f7dff', rear='5b2f8a', power=True)
    assert find('Relax')['on'], 'the tile says that it is on'
    tap('Home'); time.sleep(0.6); sees('Relax', exact=True)
    tap('Moods'); time.sleep(0.8)
    tap('Long drive')
    shows('Long drive', front='dfe9ff', rear='5f86c2')
    tap('Long drive')
    shows('all as it was before the first', front='fff4e6', rear='fff4e6')
    tap('Energise'); shows('Energise', front='ff2436', rear='ffb300')
    tap('Home'); tap('Colour'); time.sleep(0.5); tap('Blue'); shows('blue', front='2e6bff'); tap('Done')
    tap('Moods'); time.sleep(0.8)
    assert not find('Energise')['on'], 'another colour ends the mood'


def the_sign_at_the_feet():
    all_in('Blue', '2e6bff'); time.sleep(1)
    there, back = one_fade(watched(lambda: inside('listens').wait(60), 1), 'fff4e6', '2e6bff')
    print(f'      there in {there} s, back in {back} s')


def a_hand_ends_the_sign_at_once():
    all_in('Blue', '2e6bff')
    p = inside('listensLong')
    shows('the sign', wait=30, rear='fff4e6')
    tap('Colour'); time.sleep(0.5); tap('Green'); shows('green at once', wait=2.5, front='63e6a4', rear='63e6a4')
    time.sleep(2); shows('and it does not come back', front='63e6a4', rear='63e6a4')
    p.wait(60)


def a_call_in_the_car():
    all_in('Blue', '2e6bff')
    p = inside('inTheCar')
    time.sleep(13)  # it opens, links, and waits until nothing is said any more
    try:
        subprocess.run([ADB, '-s', 'emulator-5554', 'emu', 'gsm', 'call', '5551234'], capture_output=True)
        shows('the phone rings', wait=12, front='2e6bff', rear='1fd18a')
    finally:
        subprocess.run([ADB, '-s', 'emulator-5554', 'emu', 'gsm', 'cancel', '5551234'], capture_output=True)
    shows('and no more', wait=12, front='2e6bff', rear='2e6bff')
    p.wait(60)


def a_day_of_ones_own():
    """A birthday today: its light greets, Home says so, and "Not today" is for all of today."""
    all_in('Blue', '2e6bff')
    day = sh('date +%m-%d').strip().split('-')
    own = json.dumps([dict(id='own-1', name='Asha', month=int(day[0]), day=int(day[1]), front=dict(hex='#ff4fa5', brightness=7), feet=dict(hex='#ffb300', brightness=5))]).replace('"', '&quot;')
    def birthday(): prefs('ambiance_days', lambda x: f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"own\">{own}</string>\n</map>\n")
    another_drive(birthday)
    shows('the light of the day', wait=40, front='ff4fa5', rear='ffb300', power=True)
    sees('Asha light today', wait=15)
    tap('Not today')
    shows('their own', front='2e6bff', rear='2e6bff')
    another_drive()
    time.sleep(6); shows('not once more today', wait=40, front='2e6bff', rear='2e6bff', power=True)
    sh(f'am force-stop {APP}'); prefs('ambiance_days', lambda x: "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map />\n")


def a_light_from_a_photo():
    """The phone's newest picture is an orange sky over a blue sea (pushed by hand: see README.md)."""
    all_in('Warm white', 'fff4e6')
    tap('Moods'); time.sleep(0.8)
    tap('A light from a photo', scroll=4); time.sleep(3.5)
    ns = [n for n in nodes() if 'photo' in n['name'].lower() and 'taken' in n['name'].lower()]
    assert ns, f'the phone shows its photos: {[n["name"] for n in nodes()][:25]}'
    x, y = s.middle(ns[0]); sh(f'input tap {x} {y}')
    sees('Use this light', exact=True, wait=12)
    sees('at the feet')
    tap('Use this light')
    end = time.time() + 7
    def rgb(h): return [int(h[i:i + 2], 16) for i in (0, 2, 4)]
    while time.time() < end:
        f, r = rgb(lights()['front']), rgb(lights()['rear'])
        if f[0] > 200 > 160 > f[2] and r[2] > 120 > 90 > r[0]:
            return
        time.sleep(0.2)
    raise AssertionError(f'an orange front and blue feet: {lights()}')


def the_pages_open():
    home(); tap('Settings'); time.sleep(0.8)
    tap('Is everything ready?', scroll=8); sees('Your lights', exact=True); sees('Music', exact=True); sees('Speaking to the lights', exact=True)
    tap('Close'); time.sleep(0.6)
    tap('Settings'); time.sleep(0.8); tap('Which days', scroll=8); sees('Your own days'); sees('Republic Day'); sees('Holi')
    tap('Close'); time.sleep(0.6)
    tap('Settings'); time.sleep(0.8); tap('My moods on another phone', scroll=8); sees('Add from a file')
    tap('Close')


ALL = [the_whole_cabin_and_back, the_sign_at_the_feet, a_hand_ends_the_sign_at_once, a_call_in_the_car, a_day_of_ones_own, a_light_from_a_photo, the_pages_open]

if __name__ == '__main__':
    words = sys.argv[1:]
    todo = [f for f in ALL if not words or any(w in f.__name__ for w in words)]
    bad = 0
    for f in todo:
        t = time.time()
        try:
            f(); print(f'ok    {f.__name__}  ({time.time() - t:.0f} s)', flush=True)
        except Exception as e:
            bad += 1
            print(f'FAIL  {f.__name__}: {type(e).__name__} {e}', flush=True)
            open(os.path.join(HERE, f'fail-{f.__name__}.png'), 'wb').write(subprocess.run([ADB, '-s', 'emulator-5554', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
    print(f'{len(todo) - bad} of {len(todo)} right')
    sys.exit(bad > 0)
