import { describe, it, expect } from 'vitest'
import { understand, normalise, distance, remember, SURE } from '../voice/understand'
import { COLOURS } from '../voice/words'

/**
 * What people say to the lights, and what the lights should do. Hindi appears as the phone's own
 * recogniser wrote it (Galaxy A73, offline, 2026-12-28), mishearings included.
 */

const ctx = {
  look: { zones: { 1: { hex: '#12e060', brightness: 5 }, 2: { hex: '#1c55ff', brightness: 3 } } },
  saved: ['Papa ka mood', 'Red', 'Goa trip'].map((name, i) => ({ id: `f${i + 1}`, name, z1: { hex: `#0A0B${i}0`, brightness: 6 }, z2: { hex: `#0c0d${i}0`, brightness: 3 } })),
}

const nameOf = (hex) => Object.entries(COLOURS).find(([, v]) => v[0] === hex)?.[0]
/** The actions in a few letters: "1:red 2:green", "all:blue@9", "dim2", "music". */
function short(did) {
  return did
    .map((d) => {
      const z = d.zone === 3 ? 'all' : d.zone
      switch (d.do) {
        case 'colour': return `${z}:${d.of ?? nameOf(d.hex) ?? 'other'}${d.brightness != null && COLOURS[d.of] ? `@${d.brightness}` : ''}`
        case 'bright': return d.to != null ? `${z === 'all' ? '' : z}=${d.to}` : `${z === 'all' ? '' : z}${d.by > 0 ? '+' : ''}${d.by}`
        case 'power': return d.on ? 'on' : 'off'
        case 'music': return d.on ? 'music' : 'nomusic'
        case 'mood': case 'saved': case 'design': case 'theme': case 'cabin': return `${d.do}:${d.id}${d.zone && d.zone !== 3 ? `/${d.zone}` : ''}`
        case 'effect': return `effect:${d.family}${d.index}`
        case 'leave': return `leave:${d.colours.join()}`
        case 'surprise': return `surprise${z === 'all' ? '' : `/${z}`}`
        case 'speed': return `speed${d.by > 0 ? '+' : ''}${d.by}`
        case 'drift': return d.on ? 'drift' : 'nodrift'
        default: return d.do
      }
    })
    .join(' ')
}

const DOES = {
  // ---------------------------------------------------------- colours
  'all:blue': ['blue', 'make it blue', 'blue please', 'turn the lights blue', 'change the colour to blue', 'can you make it blue', 'i want blue', 'neela', 'neela kar do', 'neeli light lagao', 'light neeli kar do', 'नीला', 'लाइट नीली कर दो', 'लाइक नीली कर दो', 'लाइट्स को ब्लू कर दो', 'लाइफ को ब्लू कर दो', 'नीला रंग लगाओ', 'make it blew', 'poori cabin neeli kar do', 'पूरी केबिन नीली कर दो', 'everything blue', 'make both blue', 'ekdum neela', 'royal blue', 'गाड़ी के अंदर नीली लाइट', 'surprise me with something blue'],
  'all:red': ['make everything red', 'laal kar do', 'laal light jalao', 'लाल कर दो', 'रेड कर दो'],
  'all:green': ['hara rang karo', 'हरा रंग कर दो', 'go green'],
  'all:pink': ['gulabi kar do yaar', 'गुलाबी कर दो', 'pink lights', 'hot pink', 'baby pink', 'the light is hot pink'],
  'all:purple': ['baingani kar do', 'बैंगनी कर दो', 'purple please bro'],
  'all:white': ['safed light chalu karo', 'सफेद लाइट जलाओ', 'white light'],
  'all:warmwhite': ['warm white', 'off white'],
  'all:peach': ['rose gold'],
  'all:teal': ['sea green'],
  'all:mint': ['mint green'],
  'all:navy': ['dark blue', 'gehra neela', 'गहरा नीला', 'navy blue', 'navy blue kar do'],
  'all:sky': ['light blue', 'halka neela kar do', 'आसमानी कर दो'],
  'all:gold': ['sunehra kar do', 'golden light', 'सुनहरा कर दो'],
  'all:red@9': ['bright red', 'full red'],
  'all:red@3': ['deep red', 'gehra laal', 'gehra laal karo', 'गहरा लाल', 'गहरी लाल लाइट'],
  'all:blue@3': ['dim blue', 'halki neeli light'],
  'all:blue@5': ['blue at 50 percent', 'blue half brightness'],
  // ------------------------------------------------------------ zones
  '1:red': ['front red', 'red in front', 'dashboard red', 'aage laal karo', 'laal aage', 'आगे लाल करो', 'सामने लाल'],
  '2:blue': ['door handles blue', 'make the door handles blue', 'darwaze ke handle neele karo', 'दरवाजे के हैंडल नीले'],
  '2:green': ['handles green', 'make the footwells green', 'peeche hara', 'neeche hara kar do', 'पीछे हरा कर दो', 'green feet'],
  '1:red 2:green': ['front red and handles green', 'red front green handles', 'red in the front and green at the back', 'aage laal aur peeche hara', 'aage laal, peeche hara', 'आगे लाल और पीछे हरा', 'red in front and green'],
  '1:red 2:blue': ['red and blue', 'laal aur neela', 'लाल और नीला', 'aage laal peeche neela', 'आगे लाल पीछे नीला', 'upar laal neeche neela', 'both red and blue', 'Aage laal, neeche neela'],
  '1:white@9 2:blue@9': ['bright white and blue'],
  '1:white@9': ['bright white in front'],
  'all:white@9': ['super bright white', 'tez safed'],
  '1:navy 2:gold': ['navy blue and gold'],
  // ------------------------------------------------------- brightness
  '+2': ['brighter', 'make it brighter', 'more light', 'roshni badhao', 'tez karo', 'light tez karo', 'रोशनी बढ़ाओ', 'ब्राइटनेस बढ़ा दो', 'increase brightness', 'light kam hai', 'roshni kam lag rahi hai', 'लाइट कम है', 'it is dark in here', 'the light is dim', 'andhera ho raha hai', 'अंधेरा हो रहा है'],
  '+4': ['its very dark', 'रोशनी बहुत कम है'],
  '+1': ['a bit brighter', 'a little brighter please', 'thoda badhao', 'थोड़ा बढ़ा दो', 'ब्राइटनेस थोड़ी बढ़ा दो', 'ब्राइटनेस थोड़ी बड़ा दो', 'zara tez karo'],
  '-2': ['dimmer', 'dim the lights', 'kam karo', 'roshni kam karo', 'कम करो', 'रोशनी कम करो', 'less bright', 'lower the brightness', 'light zyada hai', 'roshni zyada hai kam karo', 'light tez hai', 'लाइट ज्यादा है', 'its so bright'],
  '-1': ['a little dimmer', 'slightly dimmer', 'thoda kam karo', 'thodi kam kar do', 'थोड़ा कम करो', 'halka sa kam karo zara'],
  '-4': ['much dimmer', 'bahut kam karo', 'बहुत कम करो'],
  '-3': ['too bright', 'its too bright', 'it hurts my eyes', 'aankhon mein chubh raha hai', 'bahut tez hai', 'आंखों में चुभ रही है', 'बहुत तेज है', 'the light is too bright yaar', 'light aankhon mein lag rahi hai', 'not so bright', 'itna tez nahi'],
  '+3': ['too dark', 'its too dim', 'bahut andhera hai', 'बहुत अंधेरा है', 'not so dark'],
  '=9': ['full brightness', 'maximum', 'full brightness kar do', 'poori roshni', 'पूरी रोशनी', 'brightness 9', 'brightness 100 percent', 'brightness 10', 'brightness ten', 'level 10', '10 kar do', 'das kar do', '10 कर दो', 'दस कर दो', 'set it to 10', 'sabse zyada roshni'],
  '=5': ['brightness 5', 'half brightness', 'aadhi roshni', 'आधी रोशनी', 'brightness 50%', 'level 5', '5 kar do', '5 pe karo', 'make it 5', 'brightness 50', '50 kar do'],
  '=1': ['minimum brightness', 'lowest', 'sabse kam karo', 'सबसे कम करो', 'brightness 10 percent', '10 percent', '10% kar do', 'brightness level 10 percent', 'dim it to 10', 'brightness 12'],
  '1=5 2=3': ['aage 5 peeche 3 karo'],
  '1-2': ['dim the front', 'aage kam karo', 'आगे कम करो'],
  '2+2': ['brighter at the back', 'peeche badhao'],
  '2=0': ['turn off the back lights', 'handles off', 'peeche ki light band karo', 'पीछे की लाइट बंद करो'],
  // ------------------------------------------------------------ power
  off: ['off', 'lights off', 'turn off the lights', 'switch off', 'turn it off please', 'band karo', 'lights band karo', 'light bujha do', 'लाइट बंद करो', 'बंद कर दो', 'सब लाइट बंद कर दो', 'लाइटें बंद करो', 'dono band karo', 'bilkul band kar do', 'turn off the blue light', 'neeli light band karo', 'party lights off'],
  on: ['on', 'lights on', 'turn on the lights', 'light jalao', 'lights chalu karo', 'लाइट जलाओ', 'लाइट चालू करो'],
  // ------------------------------------------------------------ music
  music: ['follow the music', 'music sync', 'music sync on', 'dance to the music', 'gaane ke saath chalao', 'gaane ke saath', 'music chalu karo', 'गाने के साथ चलाओ', 'गने के साथ चलाओ', 'म्यूजिक के साथ चलाओ', 'move with the beat', 'sync with the song', 'play some music', 'follow the music, not blue', 'gaane ke hisaab se chalao', 'गाना बजाओ'],
  nomusic: ['music sync off', 'stop the music sync', 'music band karo', 'gaana band karo', 'म्यूजिक बंद करो', 'stop following the music', 'no music', 'don\'t follow the music', 'do not dance to the music', 'bina music ke', 'music nahi', 'गाने के साथ मत चलाओ', 'म्यूजिक नहीं', 'mat chalao music'],
  'all:blue nomusic': ['blue and no music'],
  // ------------------------------------------------------------ ideas
  '1:romantic 2:romantic': ['romantic', 'something romantic', 'make it romantic', 'something romantic please', 'romantic mood banao', 'रोमांटिक मूड', 'pyaar wala mahaul', 'date night', 'romantik'],
  '1:party 2:party': ['party', 'party wala mahaul', 'पार्टी मोद लगाओ', 'पार्टी मॉड लगाओ', 'lets party'],
  '1:party 2:party -3': ['party but not too bright'],
  // the whole cabin: its light, Afterglow and the sound
  'cabin:party': ['party mode', 'party mode lagao', 'party mode on', 'please put on party mode', 'पार्टी मोड लगाओ', 'पार्टी मोड'],
  'cabin:relax': ['relax mode', 'chill mode', 'relax mode on karo', 'रिलैक्स मोड लगाओ'],
  'cabin:energise': ['energy mode', 'energise mode', 'energize mode', 'sports mode'],
  'cabin:drive': ['long drive mode', 'drive mode', 'driving mode please', 'highway mode'],
  // with more said of it, or of a part, it is the light alone
  '1:party': ['party mode in front'],
  '1:romantic 2:romantic music': ['romantic mode and music'],
  '1:sunset 2:sea': ['sunset by the sea', 'make it feel like a sunset by the sea', 'sunset and ocean', 'shaam aur samundar'],
  '1:relax 2:relax': ['relax', 'calm', 'something calming', 'i want to relax', 'sukoon wala mood', 'शांत माहौल', 'chill vibes', 'aaram wala'],
  '1:rain 2:rain': ['something for the rain', 'rainy mood', 'baarish wala mood', 'बारिश का मूड'],
  '1:diwali 2:diwali': ['diwali', 'diwali lights', 'diwali wala look', 'दिवाली की लाइट'],
  '1:sleep 2:sleep': ['i am sleepy', 'sleep mode', 'neend wala', 'नींद', 'नींद आ रही है', 'neend aa rahi hai', 'मुझे नींद आ रही है'],
  '1:warm 2:warm': ['warm', 'thand lag rahi hai', 'ठंड लग रही है', 'i am cold', 'it is cold', 'its cold in here', 'its a bit cold', 'its freezing', 'bahut thand hai', 'ठंड है', 'बहुत ठंड हो रही है', 'light thandi hai'],
  '1:snow 2:snow': ['garmi lag rahi hai', 'गर्मी लग रही है', 'i am hot', 'its hot in here', 'bahut garam hai', 'गर्मी है', 'cold', 'something cold'],
  '1:night 2:night': ['night mode', 'raat wala', 'रात वाला मूड'],
  '1:india 2:india': ['tiranga', 'indian flag', 'तिरंगा लगाओ'],
  '1:read 2:read': ['i cant see anything', 'i dropped something', 'kuch dikhai nahi de raha'],
  '1:sea': ['ocean in front', 'aage samundar'],
  // ----------------------------------------------------- moods, looks
  'mood:velvet-hour': ['velvet hour', 'put on velvet hour', 'velvet'],
  'mood:ember-drift': ['ember drift', 'ember drift please'],
  'mood:midnight-ink': ['midnight ink'],
  'mood:clear-cabin': ['bright white', 'make it bright white', 'put on bright white', 'bright white light please', 'clear cabin', 'clear cabin please'],
  'mood:kinetic-red/1': ['kinetic red in front'],
  'saved:f1': ['papa ka mood', 'papa ka mood lagao'],
  'saved:f2': ['red'], // the owner's own name for a look comes first
  'saved:f3': ['goa trip', 'put on goa trip'],
  // ---------------------------------------------------------- effects
  'effect:rgb1': ['rainbow', 'rainbow effect', 'rang birangi lights', 'रंग बिरंगी लाइट', 'indradhanush'],
  'effect:rgb25': ['breathing', 'make it breathe', 'saans'],
  still: ['stop', 'ruko', 'hold still', 'रुको', 'stop the rainbow', 'don\'t listen', 'effect band karo', 'turn off the animation', 'stop listening', 'stand still'],
  'speed+1': ['faster', 'speed up', 'thoda faster', 'तेजी से', 'speed badhao', 'increase the speed'],
  'speed-1': ['slower', 'dheere', 'धीरे', 'speed kam karo', 'स्पीड कम करो'],
  drift: ['drift', 'start drift', 'wandering', 'start wandering'],
  nodrift: ['no drift please', 'stop the drift', 'stop wandering', 'wandering off'],
  listen: ['listen', 'use the microphone', 'माइक चालू करो', 'listening', 'let the lights listen'],
  // ------------------------------------------------------ and the rest
  undo: ['go back', 'undo', 'pehle jaisa kar do', 'pehle wala', 'wapas karo', 'पहले जैसा कर दो', 'पहली जैसा कर दो', 'वापस करो', 'put it back'],
  'leave:#ff1fb0,#2b3cff': ['party mode off', 'party mode band karo'],
  'leave:#a341ff,#2b1e9c': ['velvet hour off'],
  'leave:#0a0b20,#0c0d20': ['goa trip off'],
  surprise: ['surprise me', 'Surprise me!', 'please surprise me bro', 'suprise me', 'सरप्राइज मी', 'सरप्राइज करो', 'kuch naya karo', 'kuch naya dikhao', 'कुछ नया दिखाओ', 'something new', 'something different please', 'change the colour', 'colour change karo', 'rang badlo', 'रंग बदल दो'],
  'surprise/1': ['surprise me in front'],
  'design:galaxy': ['galaxy design', 'afterglow galaxy', 'गैलेक्सी डिजाइन'],
  'design:aurora': ['aurora design', 'change the design to aurora'],
  'theme:speed': ['speed theme'],
  afterglow: ['afterglow', 'show afterglow', 'show the lyrics', 'आफ्टरग्लो'],
  nothing: ['no afterglow', 'afterglow off', 'afterglow band karo', 'stop afterglow', 'आफ्टरग्लो बंद करो', 'dont stop the music', 'don\'t surprise me', 'dont change the colour'],
  help: ['help', 'what can i say', 'madad'],
}

const NOTHING = [
  'call my brother about the red car', 'what is the weather today', 'set an alarm for seven', 'navigate to the airport', 'how far is mysore from here',
  'did you see the cricket match last evening', 'mummy ko phone lagao', 'petrol pump kahan hai', 'aaj mausam kaisa hai', 'मम्मी को फोन लगाओ', 'पेट्रोल पंप कहां है', 'आज मौसम कैसा है',
  'okay so then she told him', 'haan bhai bol', 'hmm', '', '   ', 'ek do teen', 'the price of tomatoes went up again', 'order biryani for two',
  'i was wondering', 'turn right', 'bhook lag rahi hai', 'pyaas lag rahi hai', 'प्यास लग रही है', 'kaise ho', 'chalo', 'खाना लगा दो', 'make it two colours', 'set the mood for two', 'speed 5 karo', 'my brother has a surprise party tomorrow evening',
]

describe('what people say to the lights', () => {
  for (const [does, phrases] of Object.entries(DOES)) {
    it.each(phrases)(`"%s" → ${does}`, (phrase) => {
      const own = does.startsWith('saved') ? ctx : { ...ctx, saved: ctx.saved.filter((s) => s.name !== 'Red') }
      const r = understand(phrase, own)
      expect(short(r.did)).toBe(does)
      expect(r.sure).toBeGreaterThanOrEqual(SURE)
    })
  }

  it('is a table of more than 200', () => {
    expect(Object.values(DOES).flat().length + NOTHING.length).toBeGreaterThan(200)
  })

  it.each(NOTHING)('"%s" does nothing', (phrase) => {
    const r = understand(phrase, ctx)
    expect(r.sure < SURE || r.did.length === 0).toBe(true)
  })
})

describe('no and less', () => {
  it('moves only what is that colour, far enough to be another', () => {
    const r = understand('not green', ctx)
    expect(r.did).toHaveLength(1)
    expect(r.did[0].zone).toBe(1) // the front is green, the handles blue
    expect(short(understand('less blue', ctx).did)).toBe('2:other')
    expect(short(understand('हरा नहीं', ctx).did)).toBe('1:other')
    expect(short(understand('hara nahi neela', { ...ctx, saved: [] }).did)).toBe('all:blue')
    expect(understand('not pink', ctx).did).toEqual([{ do: 'nothing' }])
    expect(short(understand('its too blue', ctx).did)).toBe('2:other')
    expect(short(understand('bahut neela hai', ctx).did)).toBe('2:other')
  })

  it('keeps an idea clear of a colour', () => {
    const [front, rear] = understand('calm but not purple', ctx).did
    expect(front.hex).toBe('#4f7dff')
    expect(rear.hex).not.toBe('#5b2f8a')
  })

  it('leaves the lights alone when told not to', () => {
    for (const p of ['dont turn off the lights', 'do not switch it off', 'band mat karo', 'बंद मत करो']) {
      expect(understand(p, ctx).did, p).toEqual([{ do: 'nothing' }])
    }
  })

  it('leaves a dark car dark when a look is to end', () => {
    const dark = { ...ctx, look: { ...ctx.look, power: false } }
    for (const p of ['party mode off', 'velvet hour off', 'goa trip off']) expect(understand(p, dark).did, p).toEqual([{ do: 'nothing' }])
  })

  it('never flashes', () => {
    for (const p of ['flash', 'strobe lights', 'make it blink red', 'party with flashing', 'फ्लैश करो']) {
      const did = understand(p, ctx).did
      expect(did.some((d) => d.do === 'effect'), p).toBe(false)
    }
  })
})

describe('what is said of it', () => {
  it.each([
    ['red and blue', 'Front red · feet blue'],
    ['front red and handles green', 'Red, front · Green, feet'],
    ['handles off', 'Off, feet'],
    ['the back too', 'Feet too'],
    ['drift', 'Wandering'],
    ['stop the drift', 'Still again'],
    ['follow the music', 'The lights follow the music'],
    ['no music', 'The lights are yours again'],
    ['clear cabin', 'Bright White'],
  ])('"%s" → %s', (phrase, say) => {
    expect(understand(phrase, { ...ctx, last: remember([{ do: 'colour', zone: 1, hex: '#ff1a2e' }]) }).say).toBe(say)
  })

  it('gives a look the owner called "Bright White" before the one that is', () => {
    expect(short(understand('bright white', { ...ctx, saved: [{ ...ctx.saved[0], id: 'f9', name: 'Bright White' }] }).did)).toBe('saved:f9')
  })
})

describe('one thing after another', () => {
  const after = (first, then) => short(understand(then, { ...ctx, saved: [], last: remember(understand(first, { ...ctx, saved: [] }).did) }).did)

  it('knows what "a bit more" is about', () => {
    expect(after('dim the lights', 'a bit more')).toBe('-1')
    expect(after('dim the lights', 'thoda aur')).toBe('-1')
    expect(after('brighter', 'थोड़ा और')).toBe('+1')
    expect(after('dim the front', 'more')).toBe('1-2')
  })

  it('and "the back too"', () => {
    expect(after('front red', 'the back too')).toBe('2:red')
    expect(after('aage laal', 'peeche bhi')).toBe('2:red')
    expect(after('आगे लाल', 'पीछे भी')).toBe('2:red')
  })

  it('brings back the part that was turned off', () => {
    const { 1: front, 2: handles } = ctx.look.zones
    const dark = { ...ctx, look: { zones: { 1: front, 2: { ...handles, brightness: 0 } } } }
    expect(short(understand('turn on the back lights', dark).did)).toBe('on 2=5')
    expect(short(understand('पीछे की लाइट जलाओ', dark).did)).toBe('on 2=5')
    expect(short(understand('lights on', dark).did)).toBe('on') // the back is off because someone wanted that
    expect(short(understand('turn on the back lights', ctx).did)).toBe('on')
  })

  it('has nothing to add to nothing', () => {
    expect(understand('a bit more', { ...ctx, last: remember([]) }).did).toEqual([])
  })
})

describe('the recogniser guesses', () => {
  it('takes the guess that makes sense', () => {
    expect(short(understand(['a little dema', 'a little demer', 'a little dimmer'], ctx).did)).toBe('-1')
    expect(short(understand([' front red and handle screen', ' front Red and handles Green', ' front red and handles clean'], ctx).did)).toBe('1:red 2:green')
    expect(short(understand(['लाइक नीली कर दो', 'लाइट नीली कर दो'], ctx).did)).toBe('all:blue')
  })

  it('offers choices when it is not sure, and none for other talk', () => {
    const r = understand('something purpel ish for tonight', ctx)
    expect(r.sure).toBeLessThan(1)
    expect(understand('what is the weather today', ctx).choices).toEqual([])
    expect(understand('navigate to the airport', ctx).choices).toEqual([])
  })

  it('does what it was taught', () => {
    const look = { power: true, zones: { 1: { hex: '#010203', brightness: 4 }, 2: { hex: '#040506', brightness: 2 } } }
    const r = understand('Nani’s house!', { ...ctx, taught: { [normalise('nanis house')]: { look } } })
    expect(r.sure).toBe(1)
    expect(r.did).toEqual([{ do: 'look', look }])
  })
})

describe('the small print', () => {
  it('writes each Hindi letter one way', () => {
    expect(normalise('ज़्यादा, बढ़ा दो!')).toBe('ज्यादा बढा दो')
    expect(normalise('५०%')).toBe('50 percent')
    expect(normalise('पाँच')).toBe('पांच')
  })

  it('counts letters', () => {
    expect(distance('blue', 'bleu')).toBe(1)
    expect(distance('romantic', 'romantik')).toBe(1)
    expect(distance('red', 'romantic')).toBe(3)
  })
})
