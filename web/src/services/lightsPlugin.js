import { registerPlugin } from '@capacitor/core'

/** The native side of the lights on the Android phone (android/.../lights/LightsPlugin.java). */
let plugin = null

export function lightsPlugin() {
  if (!plugin) plugin = registerPlugin('Lights')
  return plugin
}
