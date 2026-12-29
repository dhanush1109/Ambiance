import { carCall, onCarEvent } from './carShell'
import { linkTransport } from './linkTransport'

/**
 * The controller, from the car screen.
 *
 * The car's WebView has no Capacitor, so its calls go through window.AmbianceCar
 * (android/.../car/CarWebHost.java) to the same native link the phone page uses.
 */

let shown = true
onCarEvent('screen', (ev) => {
  shown = !!ev?.shown
})

export const carTransport = linkTransport('car', {
  on: (cb) => onCarEvent('lights', cb),
  connect: () => carCall('lightsConnect'),
  disconnect: () => carCall('lightsDisconnect'),
  write: (hex) => carCall('lightsWrite', hex),
  welcome: () => carCall('lightsWelcome'),
  anotherWay: () => carCall('lightsAnotherWay'),
  rememberWay: () => carCall('lightsRememberWay'),
  report: () => carCall('lightsReport'),
  hidden: () => !shown,
})
