/**
 * The words Ambiance understands, in English, Hindi script and Hinglish (Hindi in Latin letters).
 *
 * The phone's recogniser writes Hindi in Hindi script, with English words in it too ("लाइट्स को ब्लू कर
 * दो"), and what is typed is mostly Hinglish. So every idea lists all three. Entries may be several
 * words; the longest match wins. Hindi is written here as normalise() leaves it (understand.js):
 * without nukta (ज़ → ज), chandrabindu as anusvara, no punctuation.
 */

/** name → [hex, what it is called] */
export const COLOURS = {
  red: ['#ff1a2e', 'red | rad | crimson | scarlet | लाल | रेड | रैड | laal | lal'],
  orange: ['#ff5a0a', 'orange | नारंगी | ऑरेंज | संतरी | naarangi | narangi | santri'],
  amber: ['#ff8a3d', 'amber | एम्बर | अंबर'],
  saffron: ['#ff7a12', 'saffron | bhagwa | kesari | kesariya | भगवा | केसरी | केसरिया'],
  gold: ['#d8a02a', 'gold | golden | sona | sunehra | sunahra | सुनहरा | सुनहरी | गोल्ड | गोल्डन | सोना'],
  yellow: ['#ffc814', 'yellow | peela | pila | peeli | pili | पीला | पीली | पीले | येलो'],
  green: ['#12e060', 'green | hara | hari | hare | हरा | हरी | हरे | ग्रीन | lime | lime green | neon green'],
  mint: ['#63e6a4', 'mint | mint green | मिंट | pista | पिस्ता'],
  teal: ['#16d9c4', 'teal | turquoise | firozi | फिरोजी | टील | sea green'],
  cyan: ['#1fc8ff', 'cyan | aqua | सियान'],
  sky: ['#5cc8ff', 'sky blue | light blue | ice blue | aasmani | asmani | आसमानी | हल्का नीला | स्काई ब्लू | halka neela | baby blue'],
  blue: ['#1c55ff', 'blue | blew | bloo | neela | nila | neeli | nili | neele | नीला | नीली | नीले | ब्लू | ब्लु | royal blue | ocean blue | electric blue'],
  navy: ['#1230a8', 'navy | navy blue | dark blue | deep blue | gehra neela | गहरा नीला | नेवी | नेवी ब्लू'],
  indigo: ['#3a22d8', 'indigo | jamuni neela | इंडिगो'],
  purple: ['#8a2bff', 'purple | violet | baingani | baigani | jamuni | jaamuni | बैंगनी | बैगनी | जामुनी | पर्पल | वायलेट'],
  lavender: ['#a98bff', 'lavender | lilac | लैवेंडर | लवेंडर'],
  magenta: ['#ff1fb0', 'magenta | rani | rani colour | मैजेंटा | रानी'],
  pink: ['#ff4fa5', 'pink | gulabi | गुलाबी | पिंक | hot pink | is hot pink | its hot pink | baby pink | neon pink'],
  rose: ['#ff6fa5', 'rose | रोज'],
  maroon: ['#a00f28', 'maroon | wine | wine red | maroon colour | मैरून'],
  white: ['#ffffff', 'white | safed | safeda | सफेद | वाइट | व्हाइट | cool white'],
  warmwhite: ['#fff0d8', 'warm white | वार्म वाइट | वार्म व्हाइट | off white | ऑफ वाइट | ऑफ व्हाइट'],
  peach: ['#ffa07a', 'peach | aadu | पीच | rose gold'],
}

/** zone → words. 1 the front cabin, 2 the handles and feet, 3 all of it (protocol/catalog.js ZONES). */
export const ZONES = {
  1: 'front | dash | dashboard | front cabin | aage | age | aagey | samne | saamne | आगे | सामने | फ्रंट | डैश | डैशबोर्ड | upar | ऊपर | top | doors | door | darwaza | दरवाजे | दरवाजा',
  2: 'handles | handle | handles and feet | handle and feet | feet | foot | footwell | footwells | floor | back | rear | behind | peeche | piche | pichhe | peechhe | neeche | niche | pair | pairon | पीछे | पिछे | नीचे | निचे | पैर | पैरों | हैंडल | हैंडल्स | रियर | बैक | bottom | below | door handles | door handle | darwaze ke handle | दरवाजे के हैंडल',
  3: 'all | everything | whole | whole cabin | everywhere | full cabin | entire | cabin | poora | pura | poori | puri | sab | sabhi | saari | sari | सब | सभी | पूरा | पूरी | पूरे | सारी | सारे | केबिन | कैबिन | ऑल',
}

/** What to do. */
export const ACTS = {
  off: 'off | turn off | switch off | shut off | lights out | band | bandh | bund | bujha | bujhao | bujha do | बंद | बन्द | बुझा | बुझाओ | ऑफ | ऑफ़',
  on: 'on | turn on | switch on | light up | chalu | chaalu | jala | jalao | jala do | चालू | जला | जलाओ | ऑन',
  up: 'brighter | bright | more bright | brighten | brightness up | increase | raise | up | more light | tez | tej | badha | badhao | badhado | badha do | zyada | jyada | roshni badhao | तेज | बढा | बढाओ | बढ़ा | बढ़ाओ | बढ़ा दो | बड़ा दो | बडा दो | ज्यादा | ब्राइट | ब्राइटर | रोशन',
  down: 'dimmer | dim | darker | dark | less bright | softer | reduce | lower | decrease | down | halka | halki | kam | kum | dheema | dheemi | dhima | ghata | ghatao | ghata do | andhera | हल्का | हल्की | कम | धीमा | धीमी | घटा | घटाओ | डिम | अंधेरा | डार्क | deep | gehra | gehri | gahra | गहरा | गहरी | गहरे',
  max: 'full | maximum | max | full brightness | brightest | poori roshni | puri roshni | फुल | पूरी रोशनी | मैक्सिमम | सबसे तेज | sabse tez | sabse zyada | sabse jyada | सबसे ज्यादा',
  min: 'minimum | lowest | very dim | dimmest | sabse kam | सबसे कम | मिनिमम | bilkul kam | बिल्कुल कम',
  undo: 'undo | go back | back to before | like before | previous | last one | last look | as before | the last one | put it back | change it back | pehle jaisa | pehle jaisi | pahle jaisa | pehle wala | pehle wali | wapas | vapas | wapis | पहले जैसा | पहले जैसी | पहली जैसा | पहले वाला | पहले वाली | वापस | वापिस | अनडू',
  stop: 'stop | freeze | hold still | stand still | still | steady | ruk | ruko | rok | roko | रुको | रुक | रोको | रोक | स्टॉप',
  faster: 'faster | fast | speed up | quicker | jaldi | tezi se | तेजी से | जल्दी | फास्ट',
  slower: 'slower | slow | slow down | aaram se | aahista | ahista | dheere | dhire | आराम से | आहिस्ता | धीरे | स्लो',
  help: 'help | what can i say | what can you do | kya bol sakta hun | kya bolun | madad | मदद | हेल्प | क्या बोल सकता हूं | क्या बोलूं',
}

/** How much. steps of the 0–9 brightness */
export const AMOUNTS = {
  1: 'a bit | a little | little | slightly | bit | tad | thoda | thodi | thoda sa | zara | jara | थोडा | थोडी | थोड़ा | थोड़ी | थोड़े | थोडे | जरा | थोड़ा सा',
  4: 'a lot | much | way | lot | very | too | bahut | bohot | kaafi | kafi | बहुत | काफी | ज्यादा ही',
}

/** Things to switch. */
export const THINGS = {
  music: 'music sync | music | song | songs | gaana | gana | gaane | gane | gaano | beat | beats | the beat | rhythm | म्यूजिक | म्यूजिक सिंक | संगीत | गाना | गाने | गने | गानों | बीट | बीट्स | सॉन्ग',
  afterglow: 'afterglow | after glow | lyrics | lyrics screen | आफ्टरग्लो | लिरिक्स | बोल',
  listen: 'listen | listening | hear | microphone | mic | suno | sunao | सुनो | माइक',
  drift: 'drift | wander | wandering | ड्रिफ्ट',
  brightness: 'brightness | light level | roshni | ब्राइटनेस | रोशनी | चमक',
  lights: 'lights | light | lite | lamps | batti | battiyan | लाइट | लाइट्स | लाइटें | लाइटों | लाइफ | लाइक | बत्ती | बत्तियां',
  theme: 'theme | थीम',
  design: 'design | डिजाइन',
  speed: 'speed | raftaar | स्पीड | रफ्तार',
}

/** Afterglow's designs (state/afterglowDesignStore.js) by what one calls them. */
export const DESIGNS = {
  all: 'full mix | everything design',
  glow: 'glow | stage lights | ग्लो',
  words: 'big words | words design | big lyrics | वर्ड्स',
  aurora: 'aurora | northern lights | ऑरोरा',
  waves: 'waves design | sound waves | वेव्स',
  galaxy: 'galaxy | space | stars | taare | sitare | गैलेक्सी | तारे | सितारे',
}

/** Afterglow's themes (state/afterglowThemeStore.js). */
export const THEMES = {
  speed: 'speed | speedometer | raftaar | स्पीड | रफ्तार',
  trip: 'trip | safar | ट्रिप | सफर',
  mix: 'lyrics and speed | mix',
}

export const NOT =
  'not | no | dont | do not | without | except | never | anything but | less | nahi | nahin | nai | na | mat | bina | naa | ke alawa | नहीं | नही | ना | मत | बिना | के अलावा | छोड़कर'

/** Joins two wishes ("front red and handles green"). */
export const AND = 'and | then | plus | with | aur | or | phir | fir | और | फिर | एंड'

/** Said, and of no weight. */
export const FILLER =
  'a | an | the | anything | any | effect | effects | pattern | animation | raha | rahi | rahe | use | pick | choose | apply | have | but | par | it | its | is | this | that | to | of | in | on the | my | me | i | im | am | we | us | you | can | could | would | will | please | plz | pls | make | set | put | paint | car | cars | gaadi | gadi | गाडी | पेंट | turn | change | switch | give | show | want | need | feel | feels | feeling | like | something | some | kind | sort | for | be | do | go | get | let | lets | now | just | bro | yaar | bhai | hey | ok | okay | ambiance | ambience | colour | color | colours | colors | mood | mode | look | vibe | vibes | lagao | laga | lagado | karo | kar | kardo | karna | karke | do | de | dena | dedo | dijiye | kijiye | chahiye | chaiye | wala | wali | wale | jaisa | jaisi | jaise | sa | si | se | ka | ki | ke | ko | ho | hai | hain | hona | mein | me | main | mai | par | pe | bana | banao | badal | badlo | rakho | rakh | mujhe | kuch | koi | ek | rang | thats | too much | at | by | really | so | bit of | time | tone | and | actually | maybe | i want | i need | one | lights | light | sath | saath | chalao | chala | chalado | follow | play | start | dance | move | sync | match | with | along | एक | कुछ | कोई | मुझे | रंग | कलर | कर | करो | करदो | करना | कीजिए | दो | दे | दीजिए | देना | लगाओ | लगा | लगादो | बनाओ | बना | वाला | वाली | वाले | जैसा | जैसी | जैसे | सा | सी | से | का | की | के | को | हो | है | हैं | में | पर | मूड | मोड | मोद | मॉड | मोर | चाहिए | प्लीज | यार | भाई | बदलो | बदल | रखो | रख | साथ | चलाओ | चला | चलो | अब | ये | यह | वो | इसे | इसको | जी | हां | ओके | माहौल | mahaul | mahol | maahaul | aa | lag | आ | लग | रहा | रही | रहे | both | dono | दोनों | ekdum | bilkul | एकदम | बिल्कुल | hisaab | hisab | हिसाब | bajao | baja | बजाओ | बजा | in here | andar | अंदर | place | chalo | इफेक्ट | एनिमेशन'

/** One letter from a word here, and never taken for it: "turn right" is not "bright", nor is "bhook" "bhoot". */
export const OTHER = 'right | later | ready | wondering | clean | class | store | story | train | driver | heart | kaise | paise | ghanta | aadmi | bhagwan | bhool | bhook | bhookh | pyaas | pyas | खाना | बोलो | बुरा | सुंदर | घंटा | भगवान | होगी | सपना | प्यास'

/**
 * Ideas: what a word looks like as light. [front, handles and feet, brightness front, brightness
 * handles, words]. Two ideas in one wish light the two zones ("sunset by the sea").
 */
export const IDEAS = {
  sunset: ['#ff7a2a', '#c2185b', 6, 4, 'sunset | dusk | golden hour | shaam | suryast | सनसेट | शाम | सूर्यास्त'],
  sunrise: ['#ffb14d', '#ff6f61', 6, 4, 'sunrise | dawn | morning | subah | savera | सुबह | सवेरा | सनराइज'],
  sea: ['#12b5d6', '#0b3fa8', 6, 3, 'sea | ocean | beach | water | wave | waves | samundar | samudra | paani | pani | समुंदर | समंदर | समुद्र | पानी | बीच | ओशन'],
  forest: ['#2fd573', '#0b6b3a', 5, 3, 'forest | jungle | trees | nature | garden | leaves | जंगल | पेड़ | बगीचा | नेचर'],
  rain: ['#4f86c6', '#1f3f7a', 4, 2, 'rain | rainy | monsoon | baarish | barish | barsaat | बारिश | बरसात | मानसून | रेन'],
  storm: ['#5a4bff', '#141a6b', 6, 2, 'storm | thunder | toofan | तूफान'],
  snow: ['#dff1ff', '#6fb4ff', 7, 4, 'snow | ice | icy | winter | cold | thanda | thandi | barf | sardi | बर्फ | ठंडा | ठंडी | सर्दी | cool | कूल | too warm | too hot | i am hot | im hot | feeling hot | garmi lag rahi hai | bahut garmi hai | गर्मी लग रही है | बहुत गर्मी है | is hot | its hot | is so hot | its so hot | is very hot | its very hot | is really hot | its really hot | is a bit hot | its a bit hot | is a little hot | its a little hot | hot in here | garmi hai | garam hai | garmi ho rahi hai | गर्मी है | गरम है | गर्मी हो रही है'],
  fire: ['#ff4a0f', '#c21807', 7, 5, 'fire | flame | bonfire | campfire | hot | aag | garam | आग | गरम | फायर'],
  warm: ['#ff9a4a', '#b5471a', 5, 3, 'warm | cosy | cozy | homely | sukoon wali garmi | वार्म | too cold | i am cold | im cold | feeling cold | thand lag rahi hai | sardi lag rahi hai | ठंड लग रही है | सर्दी लग रही है | is cold | its cold | is so cold | its so cold | is very cold | its very cold | is really cold | its really cold | is a bit cold | its a bit cold | is a little cold | its a little cold | cold in here | is freezing | its freezing | thand hai | thanda hai | thandi hai | sardi hai | thand ho rahi hai | ठंड है | ठंडा है | ठंडी है | सर्दी है | ठंड हो रही है'],
  candle: ['#ffa040', '#7a3410', 3, 1, 'candle | candlelight | lamp | diya | diye | deepak | दीया | दिया जलाओ | दीये | दीपक | मोमबत्ती | mombatti'],
  romantic: ['#ff3f7f', '#7a1250', 4, 2, 'romantic | romance | love | date | date night | pyaar | pyar | ishq | rumani | रोमांटिक | रोमेंटिक | प्यार | इश्क | रूमानी | anniversary | valentine'],
  party: ['#ff1fb0', '#2b3cff', 9, 7, 'party | dance floor | club | disco | dj | celebration | jashn | dhamaal | masti | पार्टी | डिस्को | क्लब | जश्न | धमाल | मस्ती'],
  relax: ['#4f7dff', '#5b2f8a', 4, 2, 'relax | relaxing | relaxed | calm | calming | peaceful | peace | chill | quiet | soothing | meditation | zen | shaant | shant | shanti | sukoon | aaram | शांत | शांति | सुकून | आराम | रिलैक्स | चिल'],
  sleep: ['#b5501a', '#3a1530', 2, 1, 'sleep | sleepy | sleeping | bedtime | nap | neend | nind | sona hai | sone | नींद | सोना है | सोने | स्लीप | kids are asleep | bachche so rahe'],
  night: ['#1e40a8', '#2a1466', 2, 1, 'night | midnight | late night | raat | रात | नाइट | moon | moonlight | chaand | chand | चांद | चांदनी'],
  focus: ['#dfe9ff', '#5f86c2', 6, 3, 'focus | drive | driving | concentrate | alert | awake | highway | long drive | dhyan | ध्यान | फोकस | ड्राइव | हाईवे'],
  read: ['#fff0d8', '#ffe0b0', 9, 7, 'read | reading | find | search | looking for | dropped | cannot see | cant see | see anything | dikhai nahi | dikh nahi | dhundna | padhna | पढना | पढ़ना | दिखाई नहीं | दिख नहीं | ढूंढना | clear'],
  happy: ['#ffc814', '#ff5fa2', 8, 5, 'happy | cheerful | fun | joy | joyful | khush | khushi | mazedaar | खुश | खुशी | हैप्पी'],
  sad: ['#3b5fd0', '#1a1f5a', 3, 2, 'sad | lonely | melancholy | udaas | udas | dukhi | उदास | दुखी | सैड'],
  angry: ['#ff1020', '#5a0010', 7, 3, 'angry | rage | aggressive | gussa | गुस्सा'],
  energy: ['#ff2436', '#ffb300', 9, 7, 'energy | energetic | energise | energize | power | pump | pumped | gym | workout | josh | jhakaas | जोश | एनर्जी | sport | sporty | sports | racing | race | स्पोर्ट'],
  luxury: ['#d8b34a', '#6b2f8a', 5, 3, 'luxury | luxurious | royal | rich | premium | classy | elegant | lounge | hotel | shaandaar | shandar | raja | maharaja | शानदार | रॉयल | राजा'],
  india: ['#ff8a1f', '#12b84a', 7, 6, 'india | indian | tiranga | tricolour | tricolor | flag | bharat | independence day | republic day | तिरंगा | भारत | इंडिया'],
  diwali: ['#ffb01f', '#c2185b', 8, 6, 'diwali | deepavali | dipawali | festival | tyohar | दिवाली | दीवाली | दीपावली | त्योहार'],
  holi: ['#ff2fa0', '#1fd0a0', 8, 7, 'holi | होली'],
  eid: ['#1fd070', '#e8e0b0', 6, 5, 'eid | ईद'],
  christmas: ['#ff1a2e', '#12b84a', 7, 6, 'christmas | xmas | क्रिसमस'],
  temple: ['#ff8a1f', '#ffc04a', 5, 4, 'temple | mandir | pooja | puja | bhakti | bhajan | prayer | मंदिर | पूजा | भक्ति | भजन'],
  halloween: ['#ff6a00', '#6a1fd0', 6, 4, 'halloween | spooky | horror | ghost | bhoot | bhootiya | डरावना | भूत'],
  retro: ['#ff4fd8', '#22e0e8', 7, 6, 'retro | neon | synthwave | cyberpunk | eighties | नियॉन | रेट्रो'],
  galaxy: ['#5b2fd0', '#1230a8', 4, 2, 'universe | cosmic | nebula | milky way | antariksh | अंतरिक्ष'],
  coffee: ['#c98a4b', '#5a2e12', 4, 2, 'coffee | chai | chocolate | cafe | चाय | कॉफी'],
  desert: ['#e0a050', '#a8480a', 6, 4, 'desert | sand | registan | रेगिस्तान'],
  spring: ['#ff9ac0', '#7fe08a', 6, 4, 'spring | flowers | phool | basant | फूल | बसंत'],
  gentle: ['#e8b9a6', '#8c5568', 4, 2, 'gentle | soft | subtle | pleasant | सॉफ्ट | मधुर'],
  movie: ['#24308a', '#101030', 2, 1, 'movie | cinema | film | theatre | मूवी | फिल्म | सिनेमा'],
  baby: ['#ffc4d6', '#c9b8ff', 3, 2, 'baby | child | kids | bachcha | bachche | बच्चा | बच्चे'],
}

/** Names the ready-made looks (data/moods.js) had before, and still answer to. */
export const LOOKS = {
  'clear-cabin': 'clear cabin',
}

/**
 * "Party mode", "relax mode": a mood of the whole cabin, its light, Afterglow and the sound together
 * (android/.../cabin/MoodCore.kt). By the idea whose light it has: [id, name]. Without "mode" it is only that light.
 */
export const CABIN = {
  relax: ['relax', 'Relax'],
  energy: ['energise', 'Energise'],
  focus: ['drive', 'Long drive'],
  party: ['party', 'Party'],
}

/** Whole sentences that mean something their words do not say. */
export const SAYINGS = {
  dimmer:
    'too bright | hurts my eyes | hurting my eyes | in my eyes | blinding | aankhon mein chubh raha hai | aankhon mein chubh rahi hai | aankh mein lag rahi hai | aankhon mein lag raha hai | bahut tez hai | zyada tez hai | jyada tez hai | आंखों में चुभ रहा है | आंखों में चुभ रही है | आंख में लग रही है | आंखों में लग रहा है | बहुत तेज है | ज्यादा तेज है | aankhon mein lag rahi hai | आंखों में लग रही है | not so bright | not too bright | not that bright | itna tez nahi | itni tez nahi | zyada tez nahi | jyada tez nahi | इतना तेज नहीं | इतनी तेज नहीं | ज्यादा तेज नहीं',
  brighter:
    'too dark | too dim | not bright enough | bahut andhera hai | andhera hai | kam roshni hai | बहुत अंधेरा है | अंधेरा है | कम रोशनी है | andhera ho gaya | andhera ho gaya hai | अंधेरा हो गया | अंधेरा हो गया है | not so dark | not too dark | not that dark | not so dim | not too dim | not that dim',
  musicOn:
    'follow the music | dance to the music | dance with the music | move with the music | sync with the music | sync to the music | gaane ke saath chalao | gaane ke sath chalao | gane ke sath chalao | gaane ke saath nachao | music ke saath chalao | music ke sath chalao | गाने के साथ चलाओ | गने के साथ चलाओ | म्यूजिक के साथ चलाओ | गाने के साथ | म्यूजिक के साथ | music chalao | music chalu karo',
  /** Any ready-made look will do. */
  surprise:
    'surprise | surprise me | suprise | suprise me | surprize | surprize me | something new | something different | something else | random | change colour | change color | change the colour | change the color | colour change | color change | kuch naya | kuch naya dikhao | kuch alag | rang badlo | rang badal do | सरप्राइज | सरप्राइज मी | कुछ नया | कुछ नया दिखाओ | कुछ अलग | रंग बदलो | रंग बदल दो | कलर बदलो | कलर बदल दो | कलर चेंज',
}

/** Effects by what one calls them: the controller's own, none that flashes (data/effectGradients.js). */
export const EFFECTS = {
  rainbow: ['rgb', 1, 'rainbow | all colours | all colors | seven colours | multicolour | multicolor | colourful | colorful | indradhanush | rang birange | rang birangi | इंद्रधनुष | रंग बिरंगे | रंग बिरंगी | रेनबो'],
  breathing: ['rgb', 25, 'breathing | breathe | breath | saans | सांस | ब्रीदिंग'],
  gradient: ['rgb', 11, 'gradient | fade | fading | ग्रेडिएंट'],
}

/** Asked for, and never started by voice: a cabin someone drives in is no place for them. */
export const FLASHING = 'flash | flashing | strobe | blink | blinking | jhilmil | फ्लैश | फ्लैशिंग | स्ट्रोब | ब्लिंक | झिलमिल'
