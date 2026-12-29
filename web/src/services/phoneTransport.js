import { linkTransport } from './linkTransport'
import { lightsPlugin } from './lightsPlugin'

/**
 * The controller, from the Android phone (android/.../lights/LightsPlugin.java). An iPhone still uses
 * the Bluetooth plugin directly (nativeBleTransport.js); here it only looks for nearby devices, for
 * Settings.
 */
export function phoneTransport() {
  const Lights = lightsPlugin()
  return linkTransport('native', {
    on: (cb) => void Lights.addListener('lights', cb)?.catch?.(() => {}),
    connect: () => Lights.connect(),
    disconnect: () => Lights.disconnect(),
    write: (hex) => Lights.write({ hex }),
    welcome: async () => (await Lights.welcome())?.first,
    anotherWay: () => Lights.anotherWay(),
    rememberWay: () => Lights.rememberWay(),
    report: async () => (await Lights.report())?.text,
    scan: async (...args) => (await import('./nativeBleTransport')).nativeBleTransport.scan(...args),
    hidden: () => typeof document !== 'undefined' && document.visibilityState === 'hidden',
  })
}
