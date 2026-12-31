import { readFileSync } from 'node:fs'
import { expect, it } from 'vitest'
import { FIXTURE_PATH, fixture } from '../../scripts/voice-fixture.mjs'

/**
 * The phone reads wishes in Kotlin and the car's screen in JavaScript, and both must take the same words the same way.
 * After a change to src/voice/ or the moods, `node scripts/voice-fixture.mjs`; then the phone's own tests
 * (android/.../voice/UnderstandingTest.kt) say what is to be changed there.
 */
it('has told the phone what the page makes of some thousands of wishes', () => {
  expect(readFileSync(FIXTURE_PATH, 'utf8').replace(/\r\n/g, '\n') === fixture(), 'run: node scripts/voice-fixture.mjs').toBe(true)
}, 120_000)
