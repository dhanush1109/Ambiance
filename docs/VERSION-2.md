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

- `com.ambiance.hycross.ui.AmbianceActivity` is what the icon opens. The page of today (`MainActivity`) stays inside
  as "Classic": it still draws the car's screen (Android Auto), and the dash cam.
- Same application id and signing key as today's app, so looks, settings and permissions stay. The version code is
  higher, and going back would mean uninstalling, which wipes the looks: back up `shared_prefs` before the first install.
- `cabin/` is the one source of truth for the screens. It sends through `lights/LightsLink` as `PHONE`, and saves in
  the page's own store (`PageStore`) in the page's own formats, so the car's screen and the phone stay one app.
- `sound/` and `brain/` come from Hycross AutoEQ. Their rules (order of the steps, 84 ms frame, the player's own
  stream) were measured on a phone: see the comments there before changing any.
- `voice/` hears and understands on the phone. Nothing spoken leaves it.
- `assets/cabin/` holds the picture of the car: one map of light for each group of lamps, rendered with Blender by
  `tools/cabin-render`. The app adds them up in the colours of the moment (`ui/light`).

## Rules for the code

- Kotlin for everything new. Pure logic apart from Android types, with tests on a plain JVM.
- Comments say why, in plain words, and only where the code cannot. No comment repeats the code.
- Words on the screen: short, everyday, sentence case. Say what happens, never how it is built. No jargon
  ("controller", "zone", "MAC", "BLE", "EQ" do not appear in the main screens).
- Everything can be reached with TalkBack, targets are 48 dp or more, text grows with the phone's setting, and the
  phone's "remove animations" is respected.
- Nothing is drawn while nothing changes. No timer runs for a screen nobody sees.
- Nothing private leaves the phone. Only the song's title and artist, for lyrics and its kind of music, as before.
