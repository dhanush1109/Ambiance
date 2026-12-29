import { lightsPlugin } from './lightsPlugin'
import { isNative, isIOS } from './platform'

/** Android's share sheet for a piece of text; the clipboard where there is none. */
export async function shareText(text) {
  if (isNative() && !isIOS()) {
    await lightsPlugin().share({ text })
    return
  }
  if (navigator.share) {
    await navigator.share({ text })
    return
  }
  await navigator.clipboard.writeText(text)
}
