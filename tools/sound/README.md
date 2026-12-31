# Measuring the car sound

| File | What it is |
|---|---|
| `simulate.py` | What the guard does to heavy and thin songs, step by step, without a phone |
| `measure.py` | What a real phone does to the sound, by recording its own digital output with [scrcpy](https://github.com/Genymobile/scrcpy). The phone is silent meanwhile, and nothing starts during a call |
| `sound_model.py` | The effect in numpy, for both. It reads the steps from `BuzzGuard.kt` itself |
| `player/` | The music player it uses: exact signals under any song's name |

Needs numpy, and `SCRCPY` as the path to scrcpy.exe. Build what goes on the phone, beside the real Ambiance:

    cd web/android
    gradlew assembleDebug -Pdesk -Psound        # "Ambiance test" and the player

    python simulate.py
    python measure.py SERIAL --step 3           # one engine: about a minute and a half
    python measure.py SERIAL --app              # the whole app: does it find the player, and put a curve on it?
    python measure.py SERIAL --car              # the same through Android Auto (../car-sim)
    python measure.py SERIAL --clean            # takes both test apps off again

`--engine short` shows Android's own 10 ms, `--engine simple` the fallback. Switch the car sound off in the real
Ambiance, and in AutoEQ, before `--app` and `--car`: only one of them can have the player's sound.

`-Pdesk` matters. Without it the debug build has the real app's id, and `measure.py` refuses it.

## Players that never say on which stream they play

YouTube for one. Ambiance finds them once a computer has given it this, a single time for each phone:

    adb shell pm grant com.ambiance.hycross android.permission.DUMP
