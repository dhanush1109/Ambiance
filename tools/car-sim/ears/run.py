"""python run.py <serial> say | can | hear <state>   Speech test (Check A): see README.md"""
import subprocess, sys, time, os
ADB = os.path.join(os.environ['LOCALAPPDATA'], 'Android', 'Sdk', 'platform-tools', 'adb.exe')
serial, what = sys.argv[1], sys.argv[2]
P = [('e1', 'en-IN', 'make it blue'), ('e2', 'en-IN', 'front red and handles green'), ('e3', 'en-IN', 'something romantic please'), ('e4', 'en-IN', 'a little dimmer'),
     ('h1', 'hi-IN', 'लाइट नीली कर दो'), ('h2', 'hi-IN', 'आगे लाल और पीछे नीला'), ('h3', 'hi-IN', 'थोड़ा कम करो'), ('h4', 'hi-IN', 'गाने के साथ चलाओ'),
     ('x1', 'hi-IN', 'लाइट्स को ब्लू कर दो'), ('x2', 'hi-IN', 'ब्राइटनेस थोड़ी बढ़ा दो'), ('x3', 'hi-IN', 'पार्टी मोड लगाओ'), ('x4', 'hi-IN', 'पहले जैसा कर दो')]
def sh(cmd):
    return subprocess.run([ADB, '-s', serial, 'shell', cmd.encode('utf-8').decode('utf-8')], capture_output=True).stdout.decode('utf-8', 'replace')
def go(**k):
    sh('am broadcast -f 0x10000000 -n t.ears/.Go ' + ' '.join(f"--es {a} '{b}'" for a, b in k.items()))
def log():
    return [l.split('EARS', 1)[1].split(':', 1)[1].strip() for l in sh('logcat -d -s EARS:I').splitlines() if 'EARS' in l and ':' in l.split('EARS', 1)[1]]
def until(mark, s):
    t = time.time()
    while time.time() - t < s:
        l = log()
        if any(m in x for x in l for m in mark): return l
        time.sleep(.3)
    return log()
sys.stdout.reconfigure(encoding='utf-8')
if what == 'say':
    for i, lang, text in [x for x in P if len(sys.argv) < 4 or x[0][0] in sys.argv[3]]:
        sh('logcat -c'); go(do='say', id=i, lang=lang, text=text); print(*until([i + ' said', 'error', 'FAILED'], 12), sep='\n')
elif what == 'can':
    for e in ('ondevice', 'tts'):
        sh('logcat -c'); go(do='can', id='c', engine=e, lang='en-IN'); print(*until(['can'], 8), sep='\n')
else:
    only = sys.argv[4].split(',') if len(sys.argv) > 4 else ['ondevice', 'tts']
    for e in only:
        for i, lang, text in [x for x in P if len(sys.argv) < 6 or x[0][0] in sys.argv[5]]:
            sh('logcat -c'); go(do='hear', id=i, lang=lang, engine=e)
            l = until(['ERROR', 'RESULT', 'end of session', 'gave nothing', 'FAILED'], 12)
            keep = [x for x in l if any(k in x for k in ('ERROR', 'RESULT', 'SEGMENT', 'nothing', 'FAILED'))] or l[-1:]
            last = [x for x in l if 'partial' in x][-1:]
            print(f"{what[:4]} {sys.argv[3]:10} {e:8} {text!r:32} -> {' | '.join(keep)}" + ('' if any('[' in k for k in keep) else '   last ' + str(last)))
