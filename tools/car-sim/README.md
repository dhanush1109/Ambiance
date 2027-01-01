# Testing Ambiance without the car

| File | What it is |
|---|---|
| `box.py` | A virtual controller for the Android **emulator** (same address, service and channels). Can misbehave: refuse one way of writing, ignore it politely, never answer, lose its power, be stuck in microphone mode, lose commands sent too fast |
| `laptop-box.py`, `laptop-box.sh` | **This laptop** as the controller, over real Bluetooth, for real phones |
| `lights_model.py` | What the cabin would show. Both write it to `lights.json`; `box.log` has every command |
| `drive.mjs`, `run.sh` | Taps through the app and checks what the *lights* show, not what was sent |
| `screens.py` | Uses **version 2's** screens on the emulator as a person would, finding each control by what a screen reader says, and checks what the lights show |
| `smart.py` | The same for what the cabin does by itself: moods of the whole cabin, the sign at the feet, a call, a birthday, a light from a photo (push a picture of an orange sky over a blue sea first). Needs a debug build and its androidTest |
| `gps.sh`, `nospeed.ini` | The emulator's GPS at 60 km/h under `TripMeterTest`; a head unit that shares no speed, as many added ones |
| `gemini.mjs` | What the real Gemini makes of a phrase said to the car's voice button, with pictures of the car screen |
| `browser.mjs` | The built web page in Chrome on the emulator, over real Web Bluetooth (what Bluefy uses on an iPhone) |
| `head-unit.py`, `car.ini`, `moco.ini` | Android Auto's Desktop Head Unit; lines added to `cmd.txt` are typed into it (`tap x y`, `night`, `day`, `screenshot file.png`, `quit`) |
| `watch.mjs` | How much the lights move for some seconds |
| `player/` | A music player with a test beat and a cover in two colours of your choice |
| `ears/` | Whether a phone's own recogniser takes piped sound from an app in the background |
| `say.sh` | What the desk test app "hears" next, from a file |
| `tap.py`, `quiet.ps1` | Tap a phone by what the screen says; mute the laptop |

**On the emulator** (`-gpu host`; its software graphics crash on Ambiance's page):

    pip install bumble            # once, in a Python of its own; BUMBLE_PYTHON points to it
    sh run.sh                     # every scenario, about 4 minutes
    sh run.sh engineStart music   # only these

**On a real phone, beside the real Ambiance** (its own app id, so nothing of the owner's is touched):

    cd web/android && gradlew assembleDebug -Pdesk
    adb install app/build/outputs/apk/debug/app-debug.apk        # "Ambiance test"
    sh laptop-box.sh nr
    PKG=com.ambiance.hycross.desk SERIAL=<phone> node drive.mjs tap fragile

    ... node drive.mjs arrive tapFirst musicWaits     # with the car screen simulator, which it starts itself (minimised)
    sh say.sh <a wish>.wav; ... node drive.mjs speak  # with player/ installed: the song waits, and goes on

These four run only when named. Do not touch the phone or the simulator's window meanwhile.

For the car screen: start the head unit server in Android Auto's developer menu on the phone,
`adb forward tcp:5277 tcp:5277`, then `python head-unit.py car.ini`.

Take the test apps off again: `com.ambiance.hycross.desk`, `t.player`, `t.ears`.

In the real car: `Car check.bat` in the project folder.
