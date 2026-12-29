"""What the cabin shows, given what the controller is told. Shared by box.py (emulator) and laptop-box.py (real phones)."""
import json, os, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
LOG = open(os.path.join(HERE, 'box.log'), 'w', buffering=1)
opts = set(sys.argv[1:]) or {'any'}


def say(*a):
    t = time.time()
    LOG.write(f"{time.strftime('%H:%M:%S', time.localtime(t))}.{int(t * 1000) % 1000:03d} {' '.join(map(str, a))}\n")


class Lights:
    """What someone in the car sees."""

    def __init__(self):
        self.count = {'obeyed': 0, 'ignored': 0, 'lost': 0, 'refused': 0}
        self.last = 0.0
        self.forget()

    def forget(self):
        self.power, self.front, self.rear = False, 'ffffff', 'ffffff'
        self.bright = [5, 5]
        self.effect = None
        self.listening = 'mic' in opts
        self.save()

    def save(self):
        with open(os.path.join(HERE, 'lights.json.new'), 'w') as f:
            json.dump({**{k: v for k, v in vars(self).items() if k != 'last'}, 'dark': not self.power}, f)
        os.replace(os.path.join(HERE, 'lights.json.new'), os.path.join(HERE, 'lights.json'))

    def got(self, value, how):
        s = bytes(value).decode('ascii', 'replace')
        now = time.time()
        gap, self.last = now - self.last, now
        what = self.obey(s, gap, how)
        self.count[what] += 1
        say(what.upper().ljust(8), s, how)
        self.save()

    def obey(self, s, gap, how):
        if how == 'unanswered' and 'deaf-nr' in opts:
            return 'ignored'
        if 'fragile' in opts and gap < 0.025:
            return 'lost'
        if not (s.startswith('<') and s.endswith('>')):
            return 'ignored'
        b = s[1:-1]
        if b in ('0701', '0700'):
            self.power = b == '0701'
        elif b in ('040501', '040500'):
            self.listening = b == '040501'
        elif len(b) == 8 and b[:2] in ('06', '09', '10'):
            if self.listening and 'mic' in opts:
                return 'ignored'
            self.effect, self.listening = None, False
            if b[:2] != '09':
                self.front = b[2:]
            if b[:2] != '10':
                self.rear = b[2:]
        elif b[:5] in ('02000', '01010', '01020') and len(b) == 6:
            n = int(b[5])
            if b[:5] != '01020':
                self.bright[0] = n
            if b[:5] != '01010':
                self.bright[1] = n
        elif b[:2] in ('04', '28'):
            if self.listening and 'mic' in opts:
                return 'ignored'
            self.effect = b
        elif b[:3] in ('3e0', '0b0'):
            pass
        else:
            say('NOT A COMMAND AMBIANCE MAY SEND', s)
            return 'ignored'
        return 'obeyed'
