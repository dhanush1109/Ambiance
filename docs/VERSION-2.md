# Ambiance 2

One app for the cabin of an Innova Hycross: its lights and its sound. Native Kotlin, drawn with Jetpack Compose.
Branch `ambiance-2`. Decided with the owner on 31 Dec 2026: everything in one app, a new look in which the light
fills the screen, and every other choice left to whoever builds it.

## The idea

**The light fills the screen.** The phone is a dark room, the car stands in it, and the only light is the car's own.
Whatever is chosen is done to that light: nothing on the screen has a colour of its own.

**It travels from the finger.** A new colour spreads as a wave from where it was touched, through the car and over the
whole screen, and the glass controls catch it as it passes. That is the one bold thing. Everything else is quiet.

For someone who is not technical: few controls, plain words, nothing to learn. It has to work at a glance.

## The screens

| Screen | What is on it |
|---|---|
| Home | The car, large and lit. Touch it to colour it. Below, in glass: colour, brightness, power |
| Moods | Ready-made looks and the owner's own, each a small picture of the cabin in that light |
| Effects | Moving light, by how it feels: calm, flowing, party, music. Speed. Stop |
| Music | The song now. Lights follow the music, Afterglow, and the sound for each song |
| Settings | A sheet. What the lights do by themselves, voice, sound, help. The dash cam and today's look open from here |

The car stays on every screen: it moves up and grows small, and shows at once what is chosen. The microphone and
Settings are at the top.

## How it is built

```
ui/AmbianceActivity        what the icon opens: permissions, the front and the back of the app
ui/stage/Stage             the whole screen: the light, the car, the four screens, the bars, what comes up over them
ui/light/                  the light. LightEngine moves it (pure), LightField draws it, Shaders has the sums, CabinPicture the maps,
                           CabinView the small pictures, CabinPainter the same without shaders (Android 12 and older)
ui/glass/Glass             the panes: the screen behind them, blurred and bent
ui/home, moods, effects, music, settings, voice, parts
cabin/CabinCore            the rules of the lights for the screens, free of Android (tests: CabinCoreTest); Cabin is it on this phone
voice/                     Understanding (what was meant), Act (doing it), VoiceSession (the conversation), Ears (the microphone)
sound/                     CarSound is all a screen needs; SoundCore brings the parts together; engine/ and brain/ came from AutoEQ
```

- `ui/AmbianceActivity` is what the icon opens. The page of version 1 (`ClassicActivity`) stays inside as "Classic": it still
  draws the car's screen (Android Auto), and the dash cam. It holds the lights as `CLASSIC`, the new screens as `PHONE`.
- The icon keeps version 1's name for its screen, `.MainActivity`, as an alias: icons already on a home screen point to it.
- Same application id and signing key as version 1, so looks, settings and permissions stay. The number of a build is the time it
  was made, in both versions. So **going back is an update too**: build version 1 again (`npm run android:apk` in its web folder)
  and install it over version 2; its number is then the higher one, and all that is saved stays. Never uninstall: that wipes the
  looks. `tools/phone-backup.ps1` saves them as well, but only from a debug build, as version 1 on the phones is.
- `cabin/` is the one source of truth for the screens. It sends through `lights/LightsLink`, and saves in the page's own store
  (`PageStore`) in the page's own formats, so the car's screen and the phone stay one app. What someone chooses by hand is
  kept; what the app does by itself is not.
- The lights are told how bright the cabin **is** (`CabinState.lit`), not how bright the look was chosen (`scene`): after dark,
  light that comes by itself is held below that, and "dimmer", off and on again, going back and the end of the music all start
  from what is there. A brightness chosen by hand, or a look with its own, is the only thing that raises it. What the car's
  screen and the greeting send is listened to (`CabinCore.told`), so both numbers stay true.
- The start of a drive is welcomed once. With the app in front it does that itself; out of sight it is `smart/CarArrival`, except
  for "Follow the time of day", which only `CabinCore` knows.
- `assets/ambiance.json` (moods, effects by the names people use, colours) is written by `web/scripts/native-data.mjs` from the
  page's own lists; `assets/car-catalog.json` has the commands.
- `assets/cabin/` holds the picture of the car: not a photograph but maps of light, one for each group of lamps, rendered with
  Blender by `tools/cabin-render`. The app adds them up in the colours of the moment.
- A new look spreads as a wave from the last touch (`LightState.touched`). A dragged colour, brightness and the music's light
  follow without one. At rest nothing is drawn; an effect alone is drawn 60 times a second, 30 once nobody touches the phone.
- The first time something is drawn the phone has to prepare for it, which shows as a jolt. So a moment after the car stands still
  each page is drawn once, tiny and behind the light (`Stage`, `Rehearsal`), and all small pictures share one shader.
- `sound/`: the order of the steps, the 84 ms frame and "only the player's own stream" were measured on a phone. See the comments
  there before changing any.

## Building and trying it

```
cd web
npm run android:sync                       the page, its lists and the native lists into the app
cd android
./gradlew testDebugUnitTest                the rules, without a phone
./gradlew assembleRelease                  what goes on the phones: shrunk, and signed with this PC's key
```

`tools/release.ps1` makes the release, puts it in `Desktop\Ambient Light` and keeps its map: only with that can a crash of the shrunk
code be read back to its line.

Use a release build to judge how it moves: a debug one stutters. On a phone, `cmd package compile -m speed -f com.ambiance.hycross`
makes it start and move at its best at once. Every install undoes that, also the one after "Show Ambiance in the car".

The car's screen without a car: `CarPageTest` puts the page on the surface Android Auto would give it, touches it and listens to
what the lights are told, against the shrunk build too:

```
./gradlew assembleRelease assembleReleaseAndroidTest -Pdesk -PtestRelease        "Ambiance test", beside the real one
adb install both, then: adb shell am instrument -w -e class com.ambiance.hycross.car.CarPageTest com.ambiance.hycross.desk.test/androidx.test.runner.AndroidJUnitRunner
```

On the emulator, with the pretend lights of `tools/car-sim` (`python box.py real`): `python screens.py` uses every screen as a
person would and looks at what the cabin shows. It finds the controls by the words a screen reader says.

`tools/film` slows the app down, films it, and shows a movement step by step.

## Rules for the code

- Kotlin for everything new. Pure logic apart from Android types, with tests on a plain JVM.
- Comments say why, in plain words, and only where the code cannot. No comment repeats the code.
- Words on the screen: short, everyday, sentence case. Say what happens, never how it is built. No jargon
  ("controller", "zone", "MAC", "BLE", "EQ" do not appear in the main screens).
- Everything can be reached with TalkBack, targets are 48 dp or more, text grows with the phone's setting, and the
  phone's "remove animations" is respected.
- Nothing is drawn while nothing changes. No timer runs for a screen nobody sees.
- Nothing private leaves the phone. Only the song's title and artist, for lyrics and its kind of music, as before.
