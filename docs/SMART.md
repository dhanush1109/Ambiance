# The smart parts of Ambiance 2

What the cabin does and says by itself, added on 1 January 2027 by the owner's plan. Read `VERSION-2.md` first.

## What was left out on purpose

The light box has two parts (the front; the handles and feet), no left and right, and never answers. The car's screen shares
nothing of the car. The lights lose their power with the car, at once. So there is no goodbye light, no nap, no turn signal.
Nothing goes by the speed yet: whether the phone tells it while Maps fills the car's screen is what the drive report is to show.

## A light that is lent (`lights/Loan.kt`)

A `Cue` lies over the handles and feet for a moment, whoever has the cabin: a screen, the music, the greeting. It sits in the
link, the one place all light goes through. What is meant for that part meanwhile is kept there, and the newest of it comes back.

- Nobody hears of it: not `Shown`, not `CabinCore.told`, not the watchers; it is no hand on the lights.
- It is not lent where it could not be given back: lights off, an effect running, or nothing known yet of what is there.
- A hand on any screen has it back at once (`LightsLink.handsOn`), and not that cue again for the same occasion.
- It ends by itself after `Cue.longestMs`; whoever wants it longer asks again. A link that drops ends it.
- Should Android end Ambiance in the middle of it, the next beginning paints the owner's look (`giveBackLate`).
- One fade there, one back. Never a pulse: it is for someone who drives.

`smart/Signs.kt` asks for it: white while Ambiance listens, on either screen; green while the phone rings or someone is on it, in
the car only. A call is known by the sound's mode, which needs no permission and tells neither who nor in which app. When nobody
has the lights a call may open the link for it, but only where nothing else would change by that (`Signs.mayReach`, `Loan.would`):
a link that opens is told everything afresh, and may welcome a new drive.

## Why the light is as it is (`cabin/Reason.kt`, `ui/home/Why.kt`)

One line under the light's name on the phone when Ambiance changed it by itself, and the way back beside it. Nothing is recorded
for it: it is read off the state. The car's screen says nothing of the kind.

## The whole cabin (`cabin/MoodCore.kt`)

Relax, Energise, Long drive, Party: a light, a design of Afterglow's, and a sound. The light is a choice and is kept; the design
and the sound are lent until other colours are chosen or the drive is over. The sound is a layer of its own in `SoundCore`
(`forNow`), made only of the styles that were measured. Nothing of it is written down, and where the owner has bars of their own
the screen goes on showing those.

By voice, "party mode" is all of it and "party" only the light (`CABIN` in both lists of words). The colours are those of the word,
so "party mode off" finds its way out of both.

## Special days (`smart/DayRules.kt`, `DayTable.kt`, `Days.kt`)

At the first drive of such a day its light stands in the place of the chosen look, marked with `day`, and the look that was there is
laid aside until the day is over, whatever is done with the light on that day. All of it happens only as a new drive begins: not at
midnight on the way, nor at a fuel stop. So every screen and the greeting follow without knowing. The moon's dates are written out up
to 2031 and were checked twice by calendars and once by the moon itself: **carry the table on before 2032.**

## Is everything ready, and the drive report

`ui/settings/Ready.kt` only reads, and has a button for what it can put right. `drive/DriveLog.kt` writes down what a question from
the car is usually about, for the last three drives: the car connecting and going, all the link says of itself, a line a minute
with who was on the car's screen and how many speeds the phone told, and how warm the phone was. Never a place, a song, a word or an
address, whoever calls `note`. It leaves the phone only when the owner shares it, and is left out of backups.

To have more in it, call `DriveLog.note("...")` from any thread. It costs nothing while no car is there.

## Trying it

```
./gradlew testDebugUnitTest        LoanTest, LoanDrivesTest (thousands of made-up drives, with signs and without), CallRulesTest, ReasonTest, DriveTest, MoodCoreTest, DayRulesTest, PhotoLightTest, LooksFileTest
npx vitest run                     signs.test.jsx, cabinMoods.test.jsx
python tools/car-sim/smart.py      on the emulator, beside box.py (a debug build, and its androidTest installed)
```

Only the real car can show how the glow at the feet looks at night, whether a call is noticed by it, and whether WhatsApp shows one
before it is taken.
