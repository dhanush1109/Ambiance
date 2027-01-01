package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Part

/** What to do. */
internal enum class Verb { OFF, ON, UP, DOWN, MAX, MIN, UNDO, STOP, FASTER, SLOWER, HELP }

/** Something to switch. */
internal enum class Thing { MUSIC, AFTERGLOW, LISTEN, DRIFT, BRIGHTNESS, LIGHTS, THEME, DESIGN, SPEED }

/** A whole sentence that means something its words do not say. */
internal enum class Saying { DIMMER, BRIGHTER, MUSIC_ON, SURPRISE }

/**
 * The words Ambiance understands, in English, Hindi script and Hinglish (Hindi in Latin letters): web/src/voice/words.js,
 * table for table. The page has that one and still draws the car's screen, so a word added to one goes into the other too
 * (UnderstandingTest compares them).
 *
 * The phone's recogniser writes Hindi in Hindi script, with English words in it too, and what is typed is mostly Hinglish.
 * So every idea lists all three. Entries may be several words; the longest match wins. Hindi is written here as
 * [Understanding.normalise] leaves it: no nukta, chandrabindu as anusvara, no punctuation.
 */
internal object Words {
    class Colour(val hex: String, val words: String)

    /** What a word looks like as light: the front, the handles and feet, and how bright each is. */
    class Idea(val front: String, val feet: String, val frontLevel: Int, val feetLevel: Int, val words: String)

    class Effect(val family: String, val index: Int, val words: String)

    /** A ready-made look: its name, and the colours of the front and of the feet. */
    data class Mood(val name: String, val front: String, val feet: String)

    val COLOURS = mapOf(
        "red" to Colour("#ff1a2e", "red | rad | crimson | scarlet | लाल | रेड | रैड | laal | lal"),
        "orange" to Colour("#ff5a0a", "orange | नारंगी | ऑरेंज | संतरी | naarangi | narangi | santri"),
        "amber" to Colour("#ff8a3d", "amber | एम्बर | अंबर"),
        "saffron" to Colour("#ff7a12", "saffron | bhagwa | kesari | kesariya | भगवा | केसरी | केसरिया"),
        "gold" to Colour("#d8a02a", "gold | golden | sona | sunehra | sunahra | सुनहरा | सुनहरी | गोल्ड | गोल्डन | सोना"),
        "yellow" to Colour("#ffc814", "yellow | peela | pila | peeli | pili | पीला | पीली | पीले | येलो"),
        "green" to Colour("#12e060", "green | hara | hari | hare | हरा | हरी | हरे | ग्रीन | lime | lime green | neon green"),
        "mint" to Colour("#63e6a4", "mint | mint green | मिंट | pista | पिस्ता"),
        "teal" to Colour("#16d9c4", "teal | turquoise | firozi | फिरोजी | टील | sea green"),
        "cyan" to Colour("#1fc8ff", "cyan | aqua | सियान"),
        "sky" to Colour("#5cc8ff", "sky blue | light blue | ice blue | aasmani | asmani | आसमानी | हल्का नीला | स्काई ब्लू | halka neela | baby blue"),
        "blue" to Colour("#1c55ff", "blue | blew | bloo | neela | nila | neeli | nili | neele | नीला | नीली | नीले | ब्लू | ब्लु | royal blue | ocean blue | electric blue"),
        "navy" to Colour("#1230a8", "navy | navy blue | dark blue | deep blue | gehra neela | गहरा नीला | नेवी | नेवी ब्लू"),
        "indigo" to Colour("#3a22d8", "indigo | jamuni neela | इंडिगो"),
        "purple" to Colour("#8a2bff", "purple | violet | baingani | baigani | jamuni | jaamuni | बैंगनी | बैगनी | जामुनी | पर्पल | वायलेट"),
        "lavender" to Colour("#a98bff", "lavender | lilac | लैवेंडर | लवेंडर"),
        "magenta" to Colour("#ff1fb0", "magenta | rani | rani colour | मैजेंटा | रानी"),
        "pink" to Colour("#ff4fa5", "pink | gulabi | गुलाबी | पिंक | hot pink | is hot pink | its hot pink | baby pink | neon pink"),
        "rose" to Colour("#ff6fa5", "rose | रोज"),
        "maroon" to Colour("#a00f28", "maroon | wine | wine red | maroon colour | मैरून"),
        "white" to Colour("#ffffff", "white | safed | safeda | सफेद | वाइट | व्हाइट | cool white"),
        "warmwhite" to Colour("#fff0d8", "warm white | वार्म वाइट | वार्म व्हाइट | off white | ऑफ वाइट | ऑफ व्हाइट"),
        "peach" to Colour("#ffa07a", "peach | aadu | पीच | rose gold"),
    )

    val ZONES = mapOf(
        Part.FRONT to "front | dash | dashboard | front cabin | aage | age | aagey | samne | saamne | आगे | सामने | फ्रंट | डैश | डैशबोर्ड | upar | ऊपर | top | doors | door | darwaza | दरवाजे | दरवाजा",
        Part.FEET to "handles | handle | handles and feet | handle and feet | feet | foot | footwell | footwells | floor | back | rear | behind | peeche | piche | pichhe | peechhe | neeche | niche | pair | pairon | पीछे | पिछे | नीचे | निचे | पैर | पैरों | हैंडल | हैंडल्स | रियर | बैक | bottom | below | door handles | door handle | darwaze ke handle | दरवाजे के हैंडल",
        Part.ALL to "all | everything | whole | whole cabin | everywhere | full cabin | entire | cabin | poora | pura | poori | puri | sab | sabhi | saari | sari | सब | सभी | पूरा | पूरी | पूरे | सारी | सारे | केबिन | कैबिन | ऑल",
    )

    val ACTS = mapOf(
        Verb.OFF to "off | turn off | switch off | shut off | lights out | band | bandh | bund | bujha | bujhao | bujha do | बंद | बन्द | बुझा | बुझाओ | ऑफ | ऑफ़",
        Verb.ON to "on | turn on | switch on | light up | chalu | chaalu | jala | jalao | jala do | चालू | जला | जलाओ | ऑन",
        Verb.UP to "brighter | bright | more bright | brighten | brightness up | increase | raise | up | more light | tez | tej | badha | badhao | badhado | badha do | zyada | jyada | roshni badhao | तेज | बढा | बढाओ | बढ़ा | बढ़ाओ | बढ़ा दो | बड़ा दो | बडा दो | ज्यादा | ब्राइट | ब्राइटर | रोशन",
        Verb.DOWN to "dimmer | dim | darker | dark | less bright | softer | reduce | lower | decrease | down | halka | halki | kam | kum | dheema | dheemi | dhima | ghata | ghatao | ghata do | andhera | हल्का | हल्की | कम | धीमा | धीमी | घटा | घटाओ | डिम | अंधेरा | डार्क | deep | gehra | gehri | gahra | गहरा | गहरी | गहरे",
        Verb.MAX to "full | maximum | max | full brightness | brightest | poori roshni | puri roshni | फुल | पूरी रोशनी | मैक्सिमम | सबसे तेज | sabse tez | sabse zyada | sabse jyada | सबसे ज्यादा",
        Verb.MIN to "minimum | lowest | very dim | dimmest | sabse kam | सबसे कम | मिनिमम | bilkul kam | बिल्कुल कम",
        Verb.UNDO to "undo | go back | back to before | like before | previous | last one | last look | as before | the last one | put it back | change it back | pehle jaisa | pehle jaisi | pahle jaisa | pehle wala | pehle wali | wapas | vapas | wapis | पहले जैसा | पहले जैसी | पहली जैसा | पहले वाला | पहले वाली | वापस | वापिस | अनडू",
        Verb.STOP to "stop | freeze | hold still | stand still | still | steady | ruk | ruko | rok | roko | रुको | रुक | रोको | रोक | स्टॉप",
        Verb.FASTER to "faster | fast | speed up | quicker | jaldi | tezi se | तेजी से | जल्दी | फास्ट",
        Verb.SLOWER to "slower | slow | slow down | aaram se | aahista | ahista | dheere | dhire | आराम से | आहिस्ता | धीरे | स्लो",
        Verb.HELP to "help | what can i say | what can you do | kya bol sakta hun | kya bolun | madad | मदद | हेल्प | क्या बोल सकता हूं | क्या बोलूं",
    )

    /** How much: steps of the 0–9 brightness. */
    val AMOUNTS = mapOf(
        1 to "a bit | a little | little | slightly | bit | tad | thoda | thodi | thoda sa | zara | jara | थोडा | थोडी | थोड़ा | थोड़ी | थोड़े | थोडे | जरा | थोड़ा सा",
        4 to "a lot | much | way | lot | very | too | bahut | bohot | kaafi | kafi | बहुत | काफी | ज्यादा ही",
    )

    val THINGS = mapOf(
        Thing.MUSIC to "music sync | music | song | songs | gaana | gana | gaane | gane | gaano | beat | beats | the beat | rhythm | म्यूजिक | म्यूजिक सिंक | संगीत | गाना | गाने | गने | गानों | बीट | बीट्स | सॉन्ग",
        Thing.AFTERGLOW to "afterglow | after glow | lyrics | lyrics screen | आफ्टरग्लो | लिरिक्स | बोल",
        Thing.LISTEN to "listen | listening | hear | microphone | mic | suno | sunao | सुनो | माइक",
        Thing.DRIFT to "drift | wander | wandering | ड्रिफ्ट",
        Thing.BRIGHTNESS to "brightness | light level | roshni | ब्राइटनेस | रोशनी | चमक",
        Thing.LIGHTS to "lights | light | lite | lamps | batti | battiyan | लाइट | लाइट्स | लाइटें | लाइटों | लाइफ | लाइक | बत्ती | बत्तियां",
        Thing.THEME to "theme | थीम",
        Thing.DESIGN to "design | डिजाइन",
        Thing.SPEED to "speed | raftaar | स्पीड | रफ्तार",
    )

    /** Afterglow's designs by what one calls them (afterglow/AfterglowDesigns.kt). */
    val DESIGNS = mapOf(
        "all" to "full mix | everything design",
        "glow" to "glow | stage lights | ग्लो",
        "words" to "big words | words design | big lyrics | वर्ड्स",
        "aurora" to "aurora | northern lights | ऑरोरा",
        "waves" to "waves design | sound waves | वेव्स",
        "galaxy" to "galaxy | space | stars | taare | sitare | गैलेक्सी | तारे | सितारे",
    )

    /** Afterglow's themes. */
    val THEMES = mapOf(
        "speed" to "speed | speedometer | raftaar | स्पीड | रफ्तार",
        "trip" to "trip | safar | ट्रिप | सफर",
        "mix" to "lyrics and speed | mix",
    )

    const val NOT =
        "not | no | dont | do not | without | except | never | anything but | less | nahi | nahin | nai | na | mat | bina | naa | ke alawa | नहीं | नही | ना | मत | बिना | के अलावा | छोड़कर"

    /** Joins two wishes ("front red and handles green"). */
    const val AND = "and | then | plus | with | aur | or | phir | fir | और | फिर | एंड"

    /** Said, and of no weight. */
    const val FILLER =
        "a | an | the | anything | any | effect | effects | pattern | animation | raha | rahi | rahe | use | pick | choose | apply | have | but | par | it | its | is | this | that | to | of | in | on the | my | me | i | im | am | we | us | you | can | could | would | will | please | plz | pls | make | set | put | paint | car | cars | gaadi | gadi | गाडी | पेंट | turn | change | switch | give | show | want | need | feel | feels | feeling | like | something | some | kind | sort | for | be | do | go | get | let | lets | now | just | bro | yaar | bhai | hey | ok | okay | ambiance | ambience | colour | color | colours | colors | mood | mode | look | vibe | vibes | lagao | laga | lagado | karo | kar | kardo | karna | karke | do | de | dena | dedo | dijiye | kijiye | chahiye | chaiye | wala | wali | wale | jaisa | jaisi | jaise | sa | si | se | ka | ki | ke | ko | ho | hai | hain | hona | mein | me | main | mai | par | pe | bana | banao | badal | badlo | rakho | rakh | mujhe | kuch | koi | ek | rang | thats | too much | at | by | really | so | bit of | time | tone | and | actually | maybe | i want | i need | one | lights | light | sath | saath | chalao | chala | chalado | follow | play | start | dance | move | sync | match | with | along | एक | कुछ | कोई | मुझे | रंग | कलर | कर | करो | करदो | करना | कीजिए | दो | दे | दीजिए | देना | लगाओ | लगा | लगादो | बनाओ | बना | वाला | वाली | वाले | जैसा | जैसी | जैसे | सा | सी | से | का | की | के | को | हो | है | हैं | में | पर | मूड | मोड | मोद | मॉड | मोर | चाहिए | प्लीज | यार | भाई | बदलो | बदल | रखो | रख | साथ | चलाओ | चला | चलो | अब | ये | यह | वो | इसे | इसको | जी | हां | ओके | माहौल | mahaul | mahol | maahaul | aa | lag | आ | लग | रहा | रही | रहे | both | dono | दोनों | ekdum | bilkul | एकदम | बिल्कुल | hisaab | hisab | हिसाब | bajao | baja | बजाओ | बजा | in here | andar | अंदर | place | chalo | इफेक्ट | एनिमेशन"

    /** One letter from a word here, and never taken for it: "turn right" is not "bright", nor is "bhook" "bhoot". */
    const val OTHER = "right | later | ready | wondering | clean | class | store | story | train | driver | heart | kaise | paise | ghanta | aadmi | bhagwan | bhool | bhook | bhookh | pyaas | pyas | खाना | बोलो | बुरा | सुंदर | घंटा | भगवान | होगी | सपना | प्यास"

    /** Two ideas in one wish light the two parts ("sunset by the sea"). */
    val IDEAS = mapOf(
        "sunset" to Idea("#ff7a2a", "#c2185b", 6, 4, "sunset | dusk | golden hour | shaam | suryast | सनसेट | शाम | सूर्यास्त"),
        "sunrise" to Idea("#ffb14d", "#ff6f61", 6, 4, "sunrise | dawn | morning | subah | savera | सुबह | सवेरा | सनराइज"),
        "sea" to Idea("#12b5d6", "#0b3fa8", 6, 3, "sea | ocean | beach | water | wave | waves | samundar | samudra | paani | pani | समुंदर | समंदर | समुद्र | पानी | बीच | ओशन"),
        "forest" to Idea("#2fd573", "#0b6b3a", 5, 3, "forest | jungle | trees | nature | garden | leaves | जंगल | पेड़ | बगीचा | नेचर"),
        "rain" to Idea("#4f86c6", "#1f3f7a", 4, 2, "rain | rainy | monsoon | baarish | barish | barsaat | बारिश | बरसात | मानसून | रेन"),
        "storm" to Idea("#5a4bff", "#141a6b", 6, 2, "storm | thunder | toofan | तूफान"),
        "snow" to Idea("#dff1ff", "#6fb4ff", 7, 4, "snow | ice | icy | winter | cold | thanda | thandi | barf | sardi | बर्फ | ठंडा | ठंडी | सर्दी | cool | कूल | too warm | too hot | i am hot | im hot | feeling hot | garmi lag rahi hai | bahut garmi hai | गर्मी लग रही है | बहुत गर्मी है | is hot | its hot | is so hot | its so hot | is very hot | its very hot | is really hot | its really hot | is a bit hot | its a bit hot | is a little hot | its a little hot | hot in here | garmi hai | garam hai | garmi ho rahi hai | गर्मी है | गरम है | गर्मी हो रही है"),
        "fire" to Idea("#ff4a0f", "#c21807", 7, 5, "fire | flame | bonfire | campfire | hot | aag | garam | आग | गरम | फायर"),
        "warm" to Idea("#ff9a4a", "#b5471a", 5, 3, "warm | cosy | cozy | homely | sukoon wali garmi | वार्म | too cold | i am cold | im cold | feeling cold | thand lag rahi hai | sardi lag rahi hai | ठंड लग रही है | सर्दी लग रही है | is cold | its cold | is so cold | its so cold | is very cold | its very cold | is really cold | its really cold | is a bit cold | its a bit cold | is a little cold | its a little cold | cold in here | is freezing | its freezing | thand hai | thanda hai | thandi hai | sardi hai | thand ho rahi hai | ठंड है | ठंडा है | ठंडी है | सर्दी है | ठंड हो रही है"),
        "candle" to Idea("#ffa040", "#7a3410", 3, 1, "candle | candlelight | lamp | diya | diye | deepak | दीया | दिया जलाओ | दीये | दीपक | मोमबत्ती | mombatti"),
        "romantic" to Idea("#ff3f7f", "#7a1250", 4, 2, "romantic | romance | love | date | date night | pyaar | pyar | ishq | rumani | रोमांटिक | रोमेंटिक | प्यार | इश्क | रूमानी | anniversary | valentine"),
        "party" to Idea("#ff1fb0", "#2b3cff", 9, 7, "party | dance floor | club | disco | dj | celebration | jashn | dhamaal | masti | पार्टी | डिस्को | क्लब | जश्न | धमाल | मस्ती"),
        "relax" to Idea("#4f7dff", "#5b2f8a", 4, 2, "relax | relaxing | relaxed | calm | calming | peaceful | peace | chill | quiet | soothing | meditation | zen | shaant | shant | shanti | sukoon | aaram | शांत | शांति | सुकून | आराम | रिलैक्स | चिल"),
        "sleep" to Idea("#b5501a", "#3a1530", 2, 1, "sleep | sleepy | sleeping | bedtime | nap | neend | nind | sona hai | sone | नींद | सोना है | सोने | स्लीप | kids are asleep | bachche so rahe"),
        "night" to Idea("#1e40a8", "#2a1466", 2, 1, "night | midnight | late night | raat | रात | नाइट | moon | moonlight | chaand | chand | चांद | चांदनी"),
        "focus" to Idea("#dfe9ff", "#5f86c2", 6, 3, "focus | drive | driving | concentrate | alert | awake | highway | long drive | dhyan | ध्यान | फोकस | ड्राइव | हाईवे"),
        "read" to Idea("#fff0d8", "#ffe0b0", 9, 7, "read | reading | find | search | looking for | dropped | cannot see | cant see | see anything | dikhai nahi | dikh nahi | dhundna | padhna | पढना | पढ़ना | दिखाई नहीं | दिख नहीं | ढूंढना | clear"),
        "happy" to Idea("#ffc814", "#ff5fa2", 8, 5, "happy | cheerful | fun | joy | joyful | khush | khushi | mazedaar | खुश | खुशी | हैप्पी"),
        "sad" to Idea("#3b5fd0", "#1a1f5a", 3, 2, "sad | lonely | melancholy | udaas | udas | dukhi | उदास | दुखी | सैड"),
        "angry" to Idea("#ff1020", "#5a0010", 7, 3, "angry | rage | aggressive | gussa | गुस्सा"),
        "energy" to Idea("#ff2436", "#ffb300", 9, 7, "energy | energetic | energise | energize | power | pump | pumped | gym | workout | josh | jhakaas | जोश | एनर्जी | sport | sporty | sports | racing | race | स्पोर्ट"),
        "luxury" to Idea("#d8b34a", "#6b2f8a", 5, 3, "luxury | luxurious | royal | rich | premium | classy | elegant | lounge | hotel | shaandaar | shandar | raja | maharaja | शानदार | रॉयल | राजा"),
        "india" to Idea("#ff8a1f", "#12b84a", 7, 6, "india | indian | tiranga | tricolour | tricolor | flag | bharat | independence day | republic day | तिरंगा | भारत | इंडिया"),
        "diwali" to Idea("#ffb01f", "#c2185b", 8, 6, "diwali | deepavali | dipawali | festival | tyohar | दिवाली | दीवाली | दीपावली | त्योहार"),
        "holi" to Idea("#ff2fa0", "#1fd0a0", 8, 7, "holi | होली"),
        "eid" to Idea("#1fd070", "#e8e0b0", 6, 5, "eid | ईद"),
        "christmas" to Idea("#ff1a2e", "#12b84a", 7, 6, "christmas | xmas | क्रिसमस"),
        "temple" to Idea("#ff8a1f", "#ffc04a", 5, 4, "temple | mandir | pooja | puja | bhakti | bhajan | prayer | मंदिर | पूजा | भक्ति | भजन"),
        "halloween" to Idea("#ff6a00", "#6a1fd0", 6, 4, "halloween | spooky | horror | ghost | bhoot | bhootiya | डरावना | भूत"),
        "retro" to Idea("#ff4fd8", "#22e0e8", 7, 6, "retro | neon | synthwave | cyberpunk | eighties | नियॉन | रेट्रो"),
        "galaxy" to Idea("#5b2fd0", "#1230a8", 4, 2, "universe | cosmic | nebula | milky way | antariksh | अंतरिक्ष"),
        "coffee" to Idea("#c98a4b", "#5a2e12", 4, 2, "coffee | chai | chocolate | cafe | चाय | कॉफी"),
        "desert" to Idea("#e0a050", "#a8480a", 6, 4, "desert | sand | registan | रेगिस्तान"),
        "spring" to Idea("#ff9ac0", "#7fe08a", 6, 4, "spring | flowers | phool | basant | फूल | बसंत"),
        "gentle" to Idea("#e8b9a6", "#8c5568", 4, 2, "gentle | soft | subtle | pleasant | सॉफ्ट | मधुर"),
        "movie" to Idea("#24308a", "#101030", 2, 1, "movie | cinema | film | theatre | मूवी | फिल्म | सिनेमा"),
        "baby" to Idea("#ffc4d6", "#c9b8ff", 3, 2, "baby | child | kids | bachcha | bachche | बच्चा | बच्चे"),
    )

    /**
     * "Party mode", "relax mode": a mood of the whole cabin ([com.ambiance.hycross.cabin.CabinMood]), by the idea whose
     * light it has: its id, and its name. Without "mode" it is only that light.
     */
    val CABIN = mapOf("relax" to ("relax" to "Relax"), "energy" to ("energise" to "Energise"), "focus" to ("drive" to "Long drive"), "party" to ("party" to "Party"))

    val SAYINGS = mapOf(
        Saying.DIMMER to
            "too bright | hurts my eyes | hurting my eyes | in my eyes | blinding | aankhon mein chubh raha hai | aankhon mein chubh rahi hai | aankh mein lag rahi hai | aankhon mein lag raha hai | bahut tez hai | zyada tez hai | jyada tez hai | आंखों में चुभ रहा है | आंखों में चुभ रही है | आंख में लग रही है | आंखों में लग रहा है | बहुत तेज है | ज्यादा तेज है | aankhon mein lag rahi hai | आंखों में लग रही है | not so bright | not too bright | not that bright | itna tez nahi | itni tez nahi | zyada tez nahi | jyada tez nahi | इतना तेज नहीं | इतनी तेज नहीं | ज्यादा तेज नहीं",
        Saying.BRIGHTER to
            "too dark | too dim | not bright enough | bahut andhera hai | andhera hai | kam roshni hai | बहुत अंधेरा है | अंधेरा है | कम रोशनी है | andhera ho gaya | andhera ho gaya hai | अंधेरा हो गया | अंधेरा हो गया है | not so dark | not too dark | not that dark | not so dim | not too dim | not that dim",
        Saying.MUSIC_ON to
            "follow the music | dance to the music | dance with the music | move with the music | sync with the music | sync to the music | gaane ke saath chalao | gaane ke sath chalao | gane ke sath chalao | gaane ke saath nachao | music ke saath chalao | music ke sath chalao | गाने के साथ चलाओ | गने के साथ चलाओ | म्यूजिक के साथ चलाओ | गाने के साथ | म्यूजिक के साथ | music chalao | music chalu karo",
        // any ready-made look will do
        Saying.SURPRISE to
            "surprise | surprise me | suprise | suprise me | surprize | surprize me | something new | something different | something else | random | change colour | change color | change the colour | change the color | colour change | color change | kuch naya | kuch naya dikhao | kuch alag | rang badlo | rang badal do | सरप्राइज | सरप्राइज मी | कुछ नया | कुछ नया दिखाओ | कुछ अलग | रंग बदलो | रंग बदल दो | कलर बदलो | कलर बदल दो | कलर चेंज",
    )

    /** Effects by what one calls them: the lights' own, none that flashes. */
    val EFFECTS = mapOf(
        "rainbow" to Effect("rgb", 1, "rainbow | all colours | all colors | seven colours | multicolour | multicolor | colourful | colorful | indradhanush | rang birange | rang birangi | इंद्रधनुष | रंग बिरंगे | रंग बिरंगी | रेनबो"),
        "breathing" to Effect("rgb", 25, "breathing | breathe | breath | saans | सांस | ब्रीदिंग"),
        "gradient" to Effect("rgb", 11, "gradient | fade | fading | ग्रेडिएंट"),
    )

    /** Asked for, and never started by voice: a cabin someone drives in is no place for them. */
    const val FLASHING = "flash | flashing | strobe | blink | blinking | jhilmil | फ्लैश | फ्लैशिंग | स्ट्रोब | ब्लिंक | झिलमिल"

    /** Names the ready-made looks had before, and still answer to. */
    val LOOKS = mapOf("clear-cabin" to "clear cabin")

    /** The ready-made looks, by id (web/src/data/moods.js). */
    val MOODS = mapOf(
        "ember-drift" to Mood("Ember Drift", "#ff8a3d", "#c22f06"),
        "copper-lounge" to Mood("Copper Lounge", "#ffb64a", "#a8480a"),
        "nocturne-gold" to Mood("Nocturne Gold", "#d8b34a", "#7a4a0f"),
        "kinetic-red" to Mood("Kinetic Red", "#ff2436", "#ff5a0a"),
        "blush-drive" to Mood("Blush Drive", "#ff6fa5", "#7a1250"),
        "velvet-hour" to Mood("Velvet Hour", "#a341ff", "#2b1e9c"),
        "aurora-split" to Mood("Aurora Split", "#4ff0c0", "#7a2bff"),
        "cobalt-cruise" to Mood("Cobalt Cruise", "#2e6bff", "#0b2b8a"),
        "arctic-rail" to Mood("Arctic Rail", "#9fe4ff", "#0e5a9c"),
        "teal-tide" to Mood("Teal Tide", "#16d9c4", "#06537a"),
        "verdant-calm" to Mood("Verdant Calm", "#63e6a4", "#0d7a4f"),
        "ash-rose" to Mood("Ash Rose", "#e8b9a6", "#8c5568"),
        "clear-cabin" to Mood("Bright White", "#fff4e6", "#ffe9cc"),
        "midnight-ink" to Mood("Midnight Ink", "#1e40a8", "#2a1466"),
    )
}
