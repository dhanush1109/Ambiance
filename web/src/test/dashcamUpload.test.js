// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * A page that is closed with a clip on its way leaves it in the phone's list as it stood (Back from the dash cam ends the
 * page). The next page takes it up again.
 */

const net = vi.hoisted(() => ({ online: true, sent: [], camera: null }))

vi.mock('@capacitor/network', () => ({ Network: { getStatus: async () => ({ connected: true }) } }))
vi.mock('@capacitor/filesystem', () => ({
  Directory: { Data: 'DATA' },
  Filesystem: { readFile: async () => ({ data: btoa('a clip') }), deleteFile: async () => {} },
}))
vi.mock('../services/dashcamApi', () => ({ getPairCode: async () => '1234' }))
vi.mock('../services/dashcamClips', () => ({
  findCameraHost: async () => net.camera,
  listCameraClips: async () => [],
  downloadClip: async ({ name }) => { net.sent.push(`fetched ${name}`); return { path: `dashcam/${name}`, size: 6, directory: 'DATA' } },
  deleteLocalClip: async () => {},
}))

const KEY = 'ambiance.dashcam.clipQueue'
let queueKey = KEY
const clip = (name, more) => ({ name, size: 6, url: `http://camera/${name}`, locked: false, updatedAt: 1, ...more })
const here = (name) => ({ localPath: `dashcam/${name}`, localDirectory: 'DATA' })
const left = (...clips) => localStorage.setItem(queueKey, JSON.stringify(clips))
const kept = () => JSON.parse(localStorage.getItem(queueKey)).map((q) => `${q.name} ${q.state}`)

/** A page: what it has in memory is gone when the next one opens. */
async function page() {
  vi.resetModules()
  queueKey = (await import('../config/dashcam')).CLIP_QUEUE_KEY
  const { syncOnce } = await import('../services/dashcamUpload')
  return syncOnce
}

const answer = (body, ok = true) => ({ ok, status: ok ? 200 : 500, json: async () => body })

beforeEach(async () => {
  localStorage.clear()
  Object.assign(net, { online: true, sent: [], camera: null })
  await page()
  globalThis.fetch = vi.fn(async (url, opts) => {
    if (!net.online) throw new Error('offline')
    if (String(url).includes('sendDocument')) { net.sent.push(`sent ${opts.body.get('document').name}`); return answer({ ok: true, result: { message_id: 7, document: { file_id: 'x' } } }) }
    if (opts?.method === 'POST') return answer({ clip: {} })
    return answer({ clips: [], configured: true, botToken: 't', chatId: '1' })
  })
})

describe('what an earlier page had under way', () => {
  it('is sent, or fetched again', async () => {
    left(clip('A.MP4', { state: 'uploading', ...here('A.MP4') }), clip('B.MP4', { state: 'downloading' }))
    const sync = await page()
    await sync()
    expect(net.sent).toEqual(['sent A.MP4'])
    expect(kept()).toEqual(['B.MP4 queued'])
    net.camera = '192.168.1.254'
    await sync()
    expect(net.sent).toEqual(['sent A.MP4', 'fetched B.MP4'])
  })

  it('is taken up even if the first round finds no internet', async () => {
    net.online = false
    left(clip('A.MP4', { state: 'uploading', ...here('A.MP4') }))
    const sync = await page()
    await sync()
    expect(kept()).toEqual(['A.MP4 ready'])
    net.online = true
    await sync()
    expect(net.sent).toEqual(['sent A.MP4'])
  })

  it('is fetched again when it was only in the old page’s memory', async () => {
    left(clip('A.MP4', { state: 'uploading', localPath: 'dashcam/A.MP4', localDirectory: 'MEMORY', blob: {} }))
    const sync = await page()
    await sync()
    expect(net.sent).toEqual([])
    expect(kept()).toEqual(['A.MP4 queued'])
  })

  it('is taken up once a page: what this one has under way is its own', async () => {
    const sync = await page()
    await sync()
    left(clip('A.MP4', { state: 'uploading', ...here('A.MP4') }))
    await Promise.all([sync(), sync()])
    expect(net.sent).toEqual([])
    expect(kept()).toEqual(['A.MP4 uploading'])
  })
})
