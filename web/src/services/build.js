/* global __BUILD__ */
/** When this version was built (vite.config.js), so it is plain which one a phone has. */
export const BUILD = typeof __BUILD__ === 'string' ? __BUILD__ : 'dev'
