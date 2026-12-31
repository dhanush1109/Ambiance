package com.ambiance.hycross.ui.voice

import android.content.Context
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.cabin.CabinHands
import com.ambiance.hycross.ui.parts.unhurried
import com.ambiance.hycross.voice.Buzz
import com.ambiance.hycross.voice.PhoneEars
import com.ambiance.hycross.voice.Phrases
import com.ambiance.hycross.voice.VoiceSession
import kotlinx.coroutines.MainScope

/** The one conversation with the lights on this phone. Main thread. */
object Speaking {
    private var made: VoiceSession? = null
    lateinit var ears: PhoneEars
        private set
    lateinit var phrases: Phrases
        private set
    /** What the finger feels of it, while a screen is there. */
    var buzz: (Buzz) -> Unit = {}

    fun of(ctx: Context): VoiceSession = made ?: run {
        val app = ctx.applicationContext
        ears = PhoneEars(app)
        phrases = Phrases.of(app)
        VoiceSession(
            MainScope(), ears, CabinHands(app, Cabin.core), phrases, { Cabin.state.value.looks }, { Cabin.state.value.settings.voiceLanguage }, { buzz(it) },
            stay = { unhurried(app, it, toPress = true) },
        ).also {
            made = it
            Cabin.core.onHand = it::chosenByHand
            it.start()
        }
    }
}
