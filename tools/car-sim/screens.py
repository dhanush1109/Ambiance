"""Uses version 2's own screens as a person would, on the emulator, and looks at what the pretend lights show.

    python screens.py [name ...]      all of them, or those whose name contains one of the words

Needs the emulator with the app installed, and box.py running beside it (README.md). Every step finds its control by the
words a screen reader would say, so it also proves that they are there. It never touches a phone: only emulator-5554.
"""
import json, os, random, re, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
ADB = os.path.expandvars(r'%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe')
APP = 'com.ambiance.hycross'


def adb(*a, wait=30):
    return subprocess.run([ADB, '-s', 'emulator-5554', *a], capture_output=True, timeout=wait).stdout.decode('utf-8', 'replace')


def sh(cmd):
    return adb('shell', cmd)


def nodes():
    for _ in range(4):
        sh('uiautomator dump /sdcard/u.xml')
        x = sh('cat /sdcard/u.xml')
        if '<node' in x:
            break
        time.sleep(0.5)
    out = []
    chosen = []
    for m in re.finditer(r'<node [^>]*>', x):
        t = m.group(0)
        g = lambda k: (re.search(k + r'="([^"]*)"', t) or [0, ''])[1].replace('&#10;', ' ').replace('&amp;', '&').replace('&quot;', '"')
        b = [int(v) for v in re.findall(r'\d+', g('bounds'))]
        if len(b) != 4:
            continue
        if g('selected') == 'true' or g('checked') == 'true':
            chosen.append(b)
        if g('text') or g('content-desc'):
            out.append(dict(name=(g('content-desc') or g('text')).strip(), text=g('text'), box=b))
    # a control says that it is chosen, and the words are inside it
    for n in out:
        x0, y0, x1, y1 = n['box']
        n['on'] = any(c[0] <= x0 and c[1] <= y0 and c[2] >= x1 and c[3] >= y1 for c in chosen)
    return out


def find(name, ns=None, exact=True):
    for n in ns or nodes():
        if (n['name'] == name or n['text'] == name) if exact else name.lower() in (n['name'] + ' ' + n['text']).lower():
            return n
    return None


def middle(n):
    x0, y0, x1, y1 = n['box']
    return (x0 + x1) // 2, (y0 + y1) // 2


def tap_still(name):
    """Something that has just moved: only once it stands."""
    was = None
    for _ in range(6):
        n = find(name)
        if n and was and n['box'] == was:
            sh('input tap %d %d' % middle(n))
            return
        was = n and n['box']
    raise AssertionError(f'"{name}" is not there, or never stands still')


def tap(name, exact=True, scroll=0):
    for i in range(scroll + 1):
        # on a busy laptop a look may come back empty: look again before saying that it is not there
        n = next((n for n in (find(name, exact=exact) for _ in range(1 if scroll else 3)) if n), None)
        if n and middle(n)[1] < 2090 or n and not scroll:
            x, y = middle(n)
            sh(f'input tap {x} {y}')
            return n
        sh('input swipe 540 1700 540 1000 250')
        time.sleep(0.7)
    raise AssertionError(f'no "{name}" on the screen: {[n["name"] for n in nodes()][:40]}')


def slide(name, part):
    """Drag a slider's fill from where it is to [part] of its width."""
    x0, y0, x1, y1 = find(name)['box']
    y = (y0 + y1) // 2
    sh(f'input swipe {x0 + 30} {y} {x0 + 60} {y} 80')  # wakes it; then to the place itself with a tap
    x = int(x0 + (x1 - x0) * part)
    sh(f'input tap {min(x1 - 6, max(x0 + 6, x))} {y}')


def lights():
    for _ in range(20):
        try:
            return json.load(open(os.path.join(HERE, 'lights.json')))
        except (OSError, ValueError):
            time.sleep(0.05)
    raise AssertionError('no lights.json: is box.py running?')


def shows(why, wait=7.0, **want):
    end = time.time() + wait
    while True:
        l = lights()
        got = {k: l.get(k) for k in want}
        if got == want:
            return
        if time.time() > end:
            raise AssertionError(f'{why}: the cabin shows {got}, not {want}')
        time.sleep(0.15)


def box(line):
    with open(os.path.join(HERE, 'ctl.txt'), 'a') as f:
        f.write(line + '\n')


def sees(name, exact=False, wait=6.0):
    end = time.time() + wait
    while not find(name, exact=exact):
        if time.time() > end:
            raise AssertionError(f'the screen never said "{name}": {[n["name"] for n in nodes()][:30]}')


def home():
    sh(f'am start -n {APP}/.ui.AmbianceActivity')
    for _ in range(6):
        ns = nodes()
        if find('Home', ns) and not find('Close', ns):
            break
        sh('input keyevent 4')
        time.sleep(0.6)
    tap('Home')
    if find('Done'):
        tap('Done')
    time.sleep(0.6)


def everything(front='#ff0000', level=None):
    """A known beginning: the lights on, both parts white."""
    home()
    tap('Colour')
    time.sleep(0.5)
    tap('All')
    tap('Warm white')
    shows('white to begin with', power=True, front='fff4e6', rear='fff4e6', effect=None)


# ------------------------------------------------------------------------------- the scenarios

def colour_for_each_part():
    everything()
    tap('Front'); tap('Blue')
    shows('front blue', front='2e6bff', rear='fff4e6')
    tap('Feet'); tap('Red')
    shows('feet red', front='2e6bff', rear='ff2436')
    tap('All'); tap('Green')
    shows('all green', front='63e6a4', rear='63e6a4')
    tap('Done')


def lamp(name):
    """Where a lamp of the car stands on Home (ui/stage/Stage.kt, place())."""
    d = json.load(open(os.path.join(HERE, '../../web/android/app/src/main/assets/cabin/cabin.json')))
    path = next(p for p in d['pieces'] if p['id'] == name)['path']
    u, v = sum(p[0] for p in path) / len(path), sum(p[1] for p in path) / len(path)
    w, h = 1080, 2400
    px = max(w / d['width'], h / d['height'] * 0.97)
    return int(w / 2 + (u - 0.5) * d['width'] * px), int(h / 2 - 22 * 2.625 + (v - 0.5) * d['height'] * px)


def touch_the_car():
    everything()
    tap('Done'); time.sleep(0.6)
    sh('input tap %d %d' % lamp('foot-row2'))
    sees('All', exact=True)
    assert find('All')['on'], 'the first touch is for all of it'
    time.sleep(0.8)
    sh('input tap %d %d' % lamp('dash-l'))  # beside the open wheel
    time.sleep(0.8)
    assert find('Front')['on'], 'touching the dash beside the wheel chooses the front'
    sh('input tap 800 1000')  # somewhere on the wheel
    end = time.time() + 6
    while lights()['front'] == 'fff4e6' and time.time() < end:
        time.sleep(0.2)
    l = lights()
    assert l['front'] != 'fff4e6' and l['rear'] == 'fff4e6', f'the wheel colours the front only: {l}'
    tap('Done')


def brightness():
    everything()
    slide('Brightness', 0.99)
    shows('everything at its brightest', bright=[9, 9])
    tap('Feet'); slide('Brightness', 0.34)
    end = time.time() + 6
    while lights()['bright'] not in ([9, 3], [9, 4]) and time.time() < end:
        time.sleep(0.2)
    assert lights()['bright'] in ([9, 3], [9, 4]), f'only the feet are dimmed: {lights()["bright"]}'
    tap('Done'); time.sleep(0.6)
    slide('Brightness', 0.01)
    shows('as dim as it goes, but not out', bright=[1, 1], power=True)
    tap('Lights'); shows('off', power=False)
    slide('Brightness', 0.99)
    shows('brighter turns them on', bright=[9, 9], power=True)


def a_mood_and_its_balance():
    everything()
    tap('Done'); tap('Moods'); time.sleep(0.8)
    tap('Cobalt Cruise', scroll=6)
    shows('Cobalt Cruise', front='2e6bff', rear='0b2b8a', bright=[6, 3], power=True)
    tap('Home'); time.sleep(0.8)
    sees('Cobalt Cruise')
    slide('Brightness', 0.99)
    shows('brighter keeps the balance', bright=[9, 5])


def off_and_on():
    everything()
    tap('Done'); time.sleep(0.5)
    tap('Lights'); shows('off', power=False)
    sees('The lights are off')
    tap('Lights'); shows('on', power=True, front='fff4e6', rear='fff4e6')
    tap('Lights'); shows('off', power=False)
    tap('Colour'); time.sleep(0.5); tap('Pink')
    shows('a colour turns them on', power=True, front='ff3fb4')
    tap('Done')


def an_effect_its_speed_and_its_end():
    everything()
    tap('Done'); tap('Effects'); time.sleep(0.8)
    tap('Flowing'); time.sleep(0.6)
    tap('Rainbow flow', scroll=3)
    end = time.time() + 6
    while not lights()['effect'] and time.time() < end:
        time.sleep(0.2)
    assert lights()['effect'], 'an effect runs'
    slide('Speed', 0.99); time.sleep(0.8)
    assert '<3e0a>' in open(os.path.join(HERE, 'box.log')).read()[-900:], 'the quickest speed went out'
    tap('Stop the effect')
    shows('still again, in the colours of before', effect=None, front='fff4e6', rear='fff4e6')


def lights_listen():
    everything()
    tap('Done'); tap('Effects'); tap_still('Listening')
    tap('Let the lights listen')
    shows('listening', listening=True)
    # off and on again: a whole look, with the "on" among it
    tap('Home'); tap('Lights'); shows('off', power=False)
    tap('Lights'); shows('and listening again', power=True, listening=True)
    tap('Effects'); tap_still('Let the lights listen')
    shows('not any more', listening=False, front='fff4e6')


def how_afterglow_looks():
    home()
    tap('Music'); tap('How Afterglow looks'); tap_still('Galaxy'); tap('Trip')
    tap('Close'); sees('Galaxy. In the car: Trip.')
    tap('How Afterglow looks'); tap_still('Full mix'); tap_still('Music. The words of the song.')
    tap('Close'); sees('Full mix. In the car: Music.')


def keep_rename_and_remove():
    everything()
    # a pair that is not kept yet
    hexes = {'Amber': 'ff8a3d', 'Red': 'ff2436', 'Pink': 'ff3fb4', 'Purple': 'a341ff', 'Blue': '2e6bff', 'Sky blue': '1fc8ff', 'Green': '63e6a4'}
    front, feet = random.sample(list(hexes), 2)
    tap('Front'); tap(front); shows(front, front=hexes[front])
    tap('Feet'); tap(feet); shows(feet, rear=hexes[feet])
    tap('Done')
    tap_still('Keep this light')
    tap('Rename'); time.sleep(1)  # said for a few seconds: "Kept as ...", Rename
    name = f'Ride {random.randint(100, 999)}'
    sh('input keycombination 113 29'); sh('input text ' + name.replace(' ', '%s')); time.sleep(0.4)
    tap('Done'); time.sleep(0.6)
    tap('Moods'); time.sleep(0.8)
    sees(name)
    tap('Kinetic Red', scroll=5); shows('red', front='ff2436', rear='ff5a0a')
    for _ in range(3):
        sh('input swipe 540 900 540 2000 200')
    time.sleep(0.6)
    tap(name); shows('the kept one', front=hexes[front], rear=hexes[feet])
    tap('Rename or remove ' + name); time.sleep(0.8)
    tap('Remove'); tap('Undo'); time.sleep(0.8); sees(name)
    tap('Rename or remove ' + name); time.sleep(0.8); tap('Remove'); time.sleep(1.2)
    assert not find(name), 'it is gone'


def chosen_out_of_reach_arrives_later():
    everything()
    box('off'); time.sleep(3)
    tap('Blue'); time.sleep(1)
    assert lights()['front'] == 'fff4e6'
    box('on')
    shows('what was chosen meanwhile', wait=45, front='2e6bff', rear='2e6bff')
    tap('Done')


def forgets_all_and_is_told_again():
    everything()
    tap('Sky blue'); shows('sky blue', front='1fc8ff')
    box('blink'); time.sleep(3)
    shows('told again after its power was lost', wait=45, power=True, front='1fc8ff', rear='1fc8ff')
    tap('Done')


def spoken_by_typing():
    everything()
    tap('Done'); time.sleep(0.4)
    tap('Speak to the lights'); time.sleep(1.2)
    tap('Type instead'); time.sleep(1)
    tap('Type what the lights should do')
    sh('input text aage%slaal,%speeche%sneela'); sh('input keyevent 66')
    end = time.time() + 9
    while time.time() < end:
        f, r = ([int(lights()[k][i:i + 2], 16) for i in (0, 2, 4)] for k in ('front', 'rear'))
        if f[0] > 200 > 90 > max(f[1:]) and r[2] > 200 > 120 > max(r[:2]):
            return
        time.sleep(0.3)
    raise AssertionError(f'front red and feet blue, asked for in Hindi, gave {lights()}')


def left_and_opened_again():
    everything()
    tap('Green'); shows('green', front='63e6a4'); time.sleep(0.6)
    tap('Done')
    sh('input keyevent 3'); time.sleep(1)
    sh(f'am force-stop {APP}'); time.sleep(1)
    home()
    sees('On', exact=True, wait=25)
    shows('as it was left', front='63e6a4', rear='63e6a4', power=True)
    sees('Green')


ALL = [colour_for_each_part, touch_the_car, brightness, a_mood_and_its_balance, off_and_on, an_effect_its_speed_and_its_end, lights_listen,
       how_afterglow_looks, keep_rename_and_remove, chosen_out_of_reach_arrives_later, forgets_all_and_is_told_again, spoken_by_typing, left_and_opened_again]

if __name__ == '__main__':
    words = sys.argv[1:]
    todo = [f for f in ALL if not words or any(w in f.__name__ for w in words)]
    bad = 0
    for f in todo:
        t = time.time()
        try:
            f()
            print(f'ok    {f.__name__}  ({time.time() - t:.0f} s)', flush=True)
        except Exception as e:  # each is on its own: the next begins from a known state
            bad += 1
            print(f'FAIL  {f.__name__}: {e}', flush=True)
            open(os.path.join(HERE, f'fail-{f.__name__}.png'), 'wb').write(subprocess.run([ADB, '-s', 'emulator-5554', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
    print(f'{len(todo) - bad} of {len(todo)} right')
    sys.exit(bad > 0)
