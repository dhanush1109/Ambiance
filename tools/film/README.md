# Looking at how it moves

An emulator on this laptop cannot film the app at full speed. Slowed down three times it can: everything in Ambiance follows
Android's own speed setting for animations, the light too.

```
adb shell settings put global animator_duration_scale 3
adb shell "screenrecord --size 540x1200 --bit-rate 7000000 /sdcard/a.mp4 & sleep 1.5; sh /data/local/tmp/take-a.sh; kill -2 $(pidof screenrecord)"
adb shell settings put global animator_duration_scale 1

python strip.py a.mp4 strip.png 56.6 0.2 28     a movement, step by step
python join.py film.mp4 a:3:1.75 b:3:0.6 c:1    a film at normal speed (needs opencv-python, on Windows)
powershell -File shrink.ps1 -In <film.mp4> -Out <small.mp4> -Mbit 3.2
```

`take-a.sh` to `take-c.sh` are the hand: taps and drags for a screen of 1080 x 2400, a and b three times slowed, c (the lights
following a song, `../car-sim/player`) at normal speed.

`python frames.py <x> <y> <name>` taps there and tells how long each picture took after it: the longest standstill is what a
person notices. Measure from a fresh start too, when everything is prepared for the first time.
