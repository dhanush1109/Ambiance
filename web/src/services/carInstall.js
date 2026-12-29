import { registerPlugin } from '@capacitor/core'
import { transportKind } from './transport'
import { isIOS } from './platform'

/**
 * Whether Android Auto shows Ambiance in a real car, and putting it right from the phone
 * (android/.../CarInstallPlugin.java, which says why it is needed). On the Android phone only.
 */
const CarInstall = registerPlugin('CarInstall')

export function carInstallSupported() {
  return transportKind() === 'native' && !isIOS()
}

/** {ready, failed}, or null when the phone did not say. */
export async function carInstallState() {
  try {
    return await CarInstall.state()
  } catch {
    return null
  }
}

/** Opens the phone's installer; 'allow' if Android first asks to let Ambiance do that. */
export async function installForCar() {
  return (await CarInstall.install())?.step
}
