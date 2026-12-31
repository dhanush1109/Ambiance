"""How the buzz guard treats heavy and thin songs, step by step, without a phone.   python tools/sound/simulate.py"""
import numpy as np

from sound_model import RATE, STEPS, band, chain, dirt, lin, loudness, run, songs

FLAT = np.zeros(10)
made = songs()
for name, lufs in (('As loud as Spotify plays (-14 LUFS)', -14), ('Without loudness control (-9 LUFS)', -9)):
    print(f'\n{name}: change at the same volume, 30-70 Hz / 70-150 Hz (dB)\n{"":28}' + ''.join(f'step {i + 1:<9}' for i in range(5)))
    for n, x in made.items():
        x = x * lin(lufs - loudness(x))
        row = ''
        for step in range(1, len(STEPS) + 1):
            c = chain(FLAT, step)
            y, _ = run(x, c)
            row += '{:5.1f}/{:+4.1f}   '.format(*(band(y, *b) - band(x, *b) + c['headroom'] for b in ((30, 70), (70, 150))))
        print(f'{n:28}{row}')

tones = (40, 45, 50, 55, 60, 70, 80, 90, 100, 115, 125, 135)
t = np.arange(RATE * 2) / RATE
print('\nRoughness the effect adds to a loud tone (dB below it)\n' + ' ' * 28 + ''.join(f'{f:5}' for f in tones) + ' Hz')
for name, block, step in (('Android as it comes, 10 ms', 512, 3), ('84 ms, step 1', 4096, 1), ('84 ms, step 3', 4096, 3), ('84 ms, step 5', 4096, 5)):
    print(f'{name:28}' + ''.join(f'{dirt(run(.5 * np.sin(2 * np.pi * f * t), chain(FLAT, step), block)[0][RATE // 2:-RATE // 4], f):5.0f}' for f in tones))
