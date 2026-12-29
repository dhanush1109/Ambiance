"""python tap.py <serial> <text or description> ...   Taps things on a phone's screen by what they say, one after another."""
import os, re, subprocess, sys, time
ADB = os.path.join(os.environ['LOCALAPPDATA'], 'Android', 'Sdk', 'platform-tools', 'adb.exe')
serial = sys.argv[1]
def sh(c): return subprocess.run([ADB, '-s', serial, 'shell', c], capture_output=True).stdout.decode('utf-8', 'replace')
def screen():
    x = sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml; rm -f /sdcard/u.xml')
    return [(m.group(1), m.group(2), [int(v) for v in re.findall(r'\d+', m.group(3))]) for m in re.finditer(r'text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="([^"]+)"', x)]
sys.stdout.reconfigure(encoding='utf-8')
if len(sys.argv) == 2:
    print(sorted({t or d for t, d, b in screen() if t or d}))
for want in sys.argv[2:]:
    for _ in range(6):
        hit = [b for t, d, b in screen() if re.fullmatch(want, t, re.I) or re.fullmatch(want, d, re.I)]
        if hit: break
        time.sleep(.7)
    if not hit: sys.exit(f'not on the screen: {want}')
    a, b, c, d = hit[0]
    sh(f'input tap {(a + c) // 2} {(b + d) // 2}'); print('tapped', want); time.sleep(1)
