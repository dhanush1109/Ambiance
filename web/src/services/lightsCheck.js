import { controller } from './controller'
import { getTransport } from './transport'
import { whenLinked } from './cabin'
import { reachForLights } from './reconnect'
import { stopMusicSync } from './musicSync'
import { storage } from './storage'
import { BUILD } from './build'
import { ambient } from '../engine/ambientEngine'
import { useSettingsStore } from '../state/settingsStore'

/**
 * Test my lights: the app does something plain to see, and asks whether it happened.
 *
 * The controller never says whether it obeyed. A command can leave the phone, and even be answered,
 * while the cabin stays as it was. Only someone looking at it knows. So each step shows one thing
 * and asks. When the first is a No, the next way of sending is tried (car/WriteRoutes.java), and the
 * one that worked is remembered for the whole app.
 */

const BARE = { manual: false, show: false }
const wait = (ms) => new Promise((r) => setTimeout(r, ms))

/** One colour for each way of sending, so "is it blue now?" can only be about the last one. */
const WAYS = [
  { name: 'red', hex: '#ff0000' },
  { name: 'blue', hex: '#0000ff' },
  { name: 'green', hex: '#00ff00' },
  { name: 'white', hex: '#ffffff' },
]

function paint(front, rear, level = 9) {
  controller.setColor(1, front, BARE)
  controller.setColor(2, rear, BARE)
  controller.setBrightness(1, level, BARE)
  controller.setBrightness(2, level, BARE)
}

export const canCheckLights = () => !!getTransport().selfHealing

/** The steps after the colours: what is shown, and the question. */
const STEPS = [
  {
    id: 'zones',
    ask: 'Is the front blue, and are the handles and feet green?',
    show: async () => paint('#0000ff', '#00ff00'),
  },
  {
    id: 'dim',
    ask: 'Did they go dim, and then bright again?',
    show: async () => {
      paint('#ff7a00', '#ff7a00', 1)
      await wait(2200)
      paint('#ff7a00', '#ff7a00', 9)
    },
  },
  {
    id: 'pulse',
    ask: 'Did they pulse evenly, about twice a second, while the colours changed?',
    show: async (alive) => {
      const hues = ['#ff0055', '#7a00ff', '#0077ff', '#00c896']
      for (let beat = 0; beat < 14 && alive(); beat += 1) {
        if (beat % 4 === 0) {
          controller.setColor(1, hues[(beat / 4) % 4], BARE)
          controller.setColor(2, hues[(beat / 4 + 1) % 4], BARE)
        }
        for (const level of [9, 7, 5, 4]) {
          controller.setBrightness(1, level, BARE)
          controller.setBrightness(2, Math.max(1, level - 1), BARE)
          await wait(125)
        }
      }
    },
  },
  {
    id: 'clap',
    ask: 'Clap your hands a few times. Do the lights react?',
    show: async () => controller.setListening({ manual: false }),
  },
  {
    id: 'still',
    ask: 'Clap again. Are they red now, and still?',
    show: async () => paint('#ff0000', '#ff0000'),
  },
]

export const STEP_COUNT = STEPS.length + 1

/**
 * Run the test. [tell] is given each question as {step, ask, working} and must resolve to true (yes),
 * false (no) or null (stop). Resolves to {result: 'ok'|'partly'|'dark'|'unlinked'|'stopped', answers, report}.
 */
export async function checkLights(tell) {
  const answers = []
  let live = true
  const alive = () => live

  const ask = async (step, question, show) => {
    tell({ step, ask: question, working: true })
    const done = show()
    const answer = await tell({ step, ask: question, working: false })
    if (answer === null) live = false
    await done
    answers.push([question, answer === null ? 'stopped' : answer ? 'yes' : 'no'])
    return answer
  }

  const finish = async (result) => {
    live = false
    if (result !== 'unlinked') {
      await controller.restoreLastState()
    }
    const report = await writeReport(result, answers)
    return { result, answers, report }
  }

  ambient.stop('lights-check')
  if (useSettingsStore.getState().musicSync) await stopMusicSync({ touched: true })
  tell({ step: 0, ask: 'Connecting to your lights…', working: true })
  try {
    reachForLights()
    await whenLinked(25_000)
  } catch {
    return finish('unlinked')
  }
  await wait(400) // whatever the link paints as it opens goes first

  controller.setPower(true, { manual: false })
  let obeyed = false
  for (const [i, way] of WAYS.entries()) {
    if (i > 0) await getTransport().anotherWay()
    const answer = await ask(1, i === 0 ? `Is the whole cabin ${way.name}?` : `Is it ${way.name} now?`, async () => {
      controller.setPower(true, { manual: false })
      paint(way.hex, way.hex)
    })
    if (answer === null) return finish('stopped')
    if (answer) {
      await getTransport().rememberWay()
      obeyed = true
      break
    }
  }
  if (!obeyed) return finish('dark')
  const tried = answers.length

  for (const [i, step] of STEPS.entries()) {
    const answer = await ask(i + 2, step.ask, () => step.show(alive))
    if (answer === null) return finish('stopped')
  }
  // not reacting to a clap is no fault: not every controller has a microphone
  const faults = answers.slice(tried).filter(([q, a]) => a === 'no' && !q.startsWith('Clap your hands'))
  return finish(faults.length ? 'partly' : 'ok')
}

const REPORT_KEY = 'ambiance.lightsReport'

async function writeReport(result, answers) {
  let link = ''
  try {
    link = await getTransport().report()
  } catch {
    /* the rest still helps */
  }
  const text = [
    `Ambiance lights test: ${result}`,
    `${new Date().toString().slice(0, 24)} · build ${BUILD}`,
    navigator.userAgent.replace(/^.*?\(|\).*$/g, ''),
    '',
    ...answers.map(([q, a]) => `${a.toUpperCase().padEnd(8)}${q}`),
    '',
    link,
  ].join('\n')
  await storage.setItem(REPORT_KEY, text)
  return text
}
