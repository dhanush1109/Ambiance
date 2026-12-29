"""Car check: what the real light controller does, step by step, in the parked car.

Started by "Car check.bat". Plain questions, answered with y or n. Works without internet and writes
"Car check report.txt" next to the .bat, for Claude to read. It sends only everyday light commands,
never the installer's.

    python tools/car-check.py [--pretend]      --pretend: no car, to try the questions out
"""
import asyncio, datetime, os, subprocess, sys, threading, time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)
REPORT = os.path.join(ROOT, 'Car check report.txt')
ADB = os.path.join(os.environ.get('LOCALAPPDATA', ''), 'Android', 'Sdk', 'platform-tools', 'adb.exe')
MAC = '7B:F7:38:62:BA:8A'
FFE1, FFE2 = (f'0000{n}-0000-1000-8000-00805f9b34fb' for n in ('ffe1', 'ffe2'))
PRETEND = '--pretend' in sys.argv
lines = []


def note(*a):
    lines.append(f"{time.strftime('%H:%M:%S')}  {' '.join(map(str, a))}")
    with open(REPORT, 'w', encoding='utf-8') as f:
        f.write('\n'.join(lines) + '\n')


def say(text=''):
    print(text, flush=True)


async def ask(question):
    """True, False, or None (skip)."""
    while True:
        a = 'y' if PRETEND else (await asyncio.to_thread(input, f'\n  {question}  [y = yes, n = no, s = skip] ')).strip().lower()
        if a[:1] in ('y', 'n', 's'):
            r = {'y': True, 'n': False, 's': None}[a[:1]]
            note(f"{'YES ' if r else 'no  ' if r is False else 'skip'} {question}")
            return r


async def ready(text):
    if PRETEND:
        return
    await asyncio.to_thread(input, f'\n  {text}  [press Enter] ')


def frame(s):
    return f'<{s}>'.encode('ascii')


def colour(front, rear=None, level=9):
    return [frame('10' + front), frame('09' + (rear or front)), frame(f'01010{level}'), frame(f'01020{level}')]


class Pretend:
    """Stands in for the controller when there is no car."""
    mtu_size = 185

    async def write_gatt_char(self, *a, **k): pass
    async def start_notify(self, *a, **k): pass
    async def disconnect(self): pass


class Box:
    def __init__(self, client):
        self.c = client
        self.way = (FFE2, False)

    async def send(self, *frames, gap=0.05):
        for f in frames:
            await self.c.write_gatt_char(self.way[0], f, response=self.way[1])
            await asyncio.sleep(gap)


async def find():
    if PRETEND:
        return 'pretend'
    from bleak import BleakScanner
    found = {}
    def heard(d, adv):
        if d.address.upper() == MAC or any(t in (d.name or adv.local_name or '') for t in ('ATW-', 'VE-CD', 'CD-AMB')):
            found[d.address] = (d, adv)
    async with BleakScanner(heard):
        for _ in range(40):
            await asyncio.sleep(0.5)
            if found:
                break
    if not found:
        return None
    d, adv = next(iter(found.values()))
    note('heard', d.name or adv.local_name, 'signal', adv.rssi, 'the usual address' if d.address.upper() == MAC else 'ANOTHER ADDRESS', 'services', adv.service_uuids)
    return d


async def controller():
    say('\nPART 1. This laptop talks to the lights directly.\n')
    say('  - Switch the car on, and keep this laptop in it.')
    say('  - Switch Bluetooth OFF on every phone that has Ambiance or Cardi Magic: the lights listen to one at a time.')
    await ready('When that is done')
    say('\n  Looking for the lights...')
    device = await find()
    if device is None:
        note('not heard at all')
        say('  I cannot hear them. Another phone may still have them, or they have no power.')
        return
    if PRETEND:
        client = Pretend()
    else:
        from bleak import BleakClient
        client = BleakClient(device, timeout=20)
        await client.connect()
        for s in client.services:
            for ch in s.characteristics:
                note('channel', ch.uuid[4:8], ','.join(ch.properties))
    note('longest command it takes at once:', client.mtu_size - 3)
    came = []
    try:
        await client.start_notify(FFE1, lambda _, d: (came.append(bytes(d)), note('the controller said', bytes(d))))
    except Exception as e:
        note('cannot listen to it:', type(e).__name__)
    box = Box(client)
    say('  Connected. Look at the cabin and answer.')

    # which way of sending works: one colour each
    works = []
    for way, name, hex_ in (((FFE2, False), 'RED', 'ff0000'), ((FFE2, True), 'BLUE', '0000ff'), ((FFE1, False), 'GREEN', '00ff00'), ((FFE1, True), 'WHITE', 'ffffff')):
        box.way = way
        label = f"{way[0][4:8]} {'with' if way[1] else 'without'} answers"
        try:
            await box.send(frame('0701'), frame('040500'), *colour(hex_))
        except Exception as e:
            note(f'way {label}: refused ({type(e).__name__}: {str(e)[:80]})')
            continue
        r = await ask(f'Is the whole cabin {name} now?')
        note(f'way {label}:', 'works' if r else 'does nothing' if r is False else 'skipped')
        if r:
            works.append((way, label))
    if not works:
        say('\n  None of the four ways moved the lights. That is important to know; the report says so.')
        note('NOTHING WORKED')
        await client.disconnect()
        return
    box.way = works[0][0]
    note('using', works[0][1])

    await box.send(*colour('0000ff', '00ff00'))
    await ask('Front BLUE, handles and feet GREEN?')
    await box.send(frame('020001'))
    await asyncio.sleep(1)
    await box.send(frame('010109'), frame('010209'))
    await ask('They went dim for a second. Are they fully BRIGHT again?')  # no: the whole-cabin level is a master

    say('\n  Now its own microphone.')
    await box.send(frame('040501'))
    listens = await ask('Clap a few times. Do the lights react?')
    if listens:
        await ask('Is it the WHOLE cabin that reacts (y), or only a part (n)?')
        await box.send(*colour('ff0000'))
        await ask('Clap again. Are they RED and still (y), or still reacting (n)?')  # does a colour end it by itself?
        await box.send(frame('040501'))
        await asyncio.sleep(1)
        await box.send(frame('040500'))
        await ask('Clap once more. Have they stopped reacting?')
        await ask('Are they lit at all now?')
        if client.mtu_size - 3 >= 56:
            palette = 'ff0000' * 4 + '0000ff' * 4
            await box.send(frame('5101'))
            await box.send(frame('370a01' + palette))
            await ask('Clap again. Do any lights react in RED and BLUE only?')
            await box.send(frame('040500'))
    await box.send(*colour('ff0000'))

    say('\n  Effects, and speed.')
    await box.send(frame('040000'), frame('3e05'))
    await ask('Do the colours run through a rainbow?')
    await box.send(frame('3e00'))
    await ask('Do they still move, slowly (y), or did they freeze (n)?')
    await box.send(*colour('ff7a00'))
    await ask('Is everything plain ORANGE now, and still?')

    for gap in (0.02, 0.04, 0.1):
        for i in range(24):
            await box.send(*colour(('ff0000', '00ff00', '0000ff')[i % 3], level=9 if i % 2 else 5), gap=gap)
        await box.send(*colour('ffffff'), gap=gap)
        await asyncio.sleep(0.6)
        await ask(f'(Speed test {int(gap * 1000)}) Did it flicker through colours and end on plain WHITE?')

    await box.send(frame('0700'))
    await asyncio.sleep(1)
    await box.send(frame('10ff0000'))
    await ask('The lights were switched off and then told RED. Are they still OFF?')
    await box.send(frame('0701'), *colour('8a2bff', level=6))
    await ask('Are they PURPLE?')
    if not PRETEND:
        await client.disconnect()

    say('\n  Last one here: what it remembers.')
    await ready('Switch the car OFF, wait until it is quiet')
    await ask('Are the cabin lights off?')
    if not PRETEND:
        from bleak import BleakScanner
        heard = await BleakScanner.find_device_by_address(MAC, timeout=12)
        note('with the car off the controller is', 'STILL ON THE AIR' if heard else 'silent')
    await ready('Switch the car ON again')
    await ask('Did the lights come back by themselves in the same PURPLE?')
    note('said by the controller in all:', len(came), 'messages')


def phone():
    try:
        out = subprocess.run([ADB, 'devices'], capture_output=True, text=True, timeout=20).stdout
    except (OSError, subprocess.TimeoutExpired):
        return None
    ids = [l.split('\t')[0] for l in out.splitlines() if l.endswith('\tdevice') and not l.startswith('emulator')]
    return ids[0] if ids else None


class PhoneLog:
    """What the app notes about the lights, the music and voice while you use it. No names of songs."""
    TAGS = ['AmbianceLights', 'AfterglowLights', 'AfterglowMusic', 'PSSound', 'PlayerSounds', 'AmbianceArrival', 'AmbianceEars', 'AmbianceCarWeb', 'AndroidRuntime']

    def __init__(self, serial):
        self.p = subprocess.Popen([ADB, '-s', serial, 'logcat', '-v', 'time', '-T', '1', '-s', *[t + ':I' for t in self.TAGS]], stdout=subprocess.PIPE, text=True, encoding='utf-8', errors='replace')
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for l in self.p.stdout:
            if 'song colours' not in l:
                note('   phone |', l.strip()[:220])


async def app():
    say('\n\nPART 2. The app.\n')
    say('  - Switch Bluetooth back ON on the phone you drive with.')
    say('  - Plug that phone into THIS LAPTOP with its cable (USB debugging allowed). If your Android Auto needs the cable')
    say('    for the car, just leave the phone in the car instead; the questions work without the log.')
    await ready('When that is done')
    serial = None if PRETEND else phone()
    log = PhoneLog(serial) if serial else None
    if serial:
        v = subprocess.run([ADB, '-s', serial, 'shell', 'getprop ro.product.model; getprop ro.build.version.release; dumpsys package com.ambiance.hycross | grep versionName'], capture_output=True, text=True).stdout
        note('phone:', ' / '.join(x.strip() for x in v.splitlines() if x.strip()))
    say('  The phone is ' + ('connected: its log is recorded too.' if serial else 'not connected here: I only write down your answers.'))
    steps = [
        ('Open Ambiance on the PHONE and tap a look.', 'Did the cabin change to it?'),
        ('Now on the CAR screen: open Ambiance and tap another look.', 'Did the cabin change?'),
        ('On the car screen, change the brightness.', 'Did it follow?'),
        ('Play a song with a strong beat and switch Music Sync on.', 'Does the cabin take the song’s colours?'),
        ('Watch it for half a minute.', 'Do the lights move with the BEAT?'),
        ('Tap a look while the music plays.', 'Did the cabin change to it at once, and stay?'),
        ('Tap the microphone and say: "aage laal, peeche neela".', 'Front red, handles blue?'),
        ('Say: "something romantic".', 'Did the cabin follow?'),
        ('Open Google Maps on the car screen for half a minute, then go back to Ambiance.', 'Did the lights stay just as they were?'),
        ('Switch the car off and on again. Touch nothing.', 'Did the lights come back by themselves?'),
    ]
    for do, q in steps:
        note('---', do)
        await ready(do)
        await ask(q)
    if log:
        log.p.terminate()


async def main():
    say('=' * 64 + '\n  CAR CHECK\n  Only when parked. Takes about 15 minutes. Ctrl+C stops it;\n  what you answered so far is kept.\n' + '=' * 64)
    note('Car check', datetime.datetime.now().strftime('%d %b %Y'), '(pretend)' if PRETEND else '')
    try:
        await controller()
    except Exception as e:
        note('PART 1 STOPPED:', type(e).__name__, str(e)[:200])
        say(f'\n  That part stopped: {type(e).__name__}. Never mind, it is in the report.')
    await app()
    say(f'\nDone. Thank you! The report is here:\n  {REPORT}\n')


try:
    asyncio.run(main())
except KeyboardInterrupt:
    note('stopped by hand')
    say('\nStopped. The report has what you answered so far.')
