package com.ambiance.hycross.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The streams of players that never announce theirs, read from the lists Android keeps for developers. */
class StreamDumpTest {
    // Each line in the form Android's own source writes it
    @Test
    fun `streams are found in the list of Android 12`() = assertEquals(
        listOf(OpenStream(10181, 4177, true)),
        StreamDump.fromAudio("  AudioPlaybackConfiguration piid:151 deviceId:3 type:android.media.AudioTrack u/pid:10181/840 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x800 tags= bundle=null sessionId:4177\n"),
    )

    @Test
    fun `and of Android 16 and 17, without sounds of the system`() {
        val text = """
            players:
              AudioPlaybackConfiguration piid:143 deviceIds:[] type:android.media.SoundPool u/pid:1000/598 state:idle attr:AudioAttributes: usage=USAGE_ASSISTANCE_SONIFICATION content=CONTENT_TYPE_SONIFICATION flags=0x800 tags= bundle=null sessionId:0 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x0, sampleRate=0}
              AudioPlaybackConfiguration piid:271 deviceIds:[2, 7] type:android.media.AudioTrack u/pid:10290/9120 state:paused attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x0 tags= bundle=null sessionId:881 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=44100}
              AudioPlaybackConfiguration piid:279 deviceIds:[2] type:OpenSL ES AudioPlayer (Buffer Queue) u/pid:10290/9120 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_UNKNOWN flags=0x0 tags= bundle=null sessionId:889 mutedState:streamVolume  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=44100}
        """
        val open = StreamDump.fromAudio(text)
        assertEquals(listOf(OpenStream(10290, 881, false), OpenStream(10290, 889, true)), open)
        assertEquals(889, StreamDump.choose(10290, open))
        assertEquals(889, StreamDump.choose(10290, open, known = 881)) // 881 has stopped
        assertEquals(7, StreamDump.choose(1, listOf(OpenStream(1, 7, true), OpenStream(1, 9, true)), known = 7)) // no jumping between two
        assertNull(StreamDump.choose(10999, open))
    }

    @Test
    fun `and in the longer list of Android 10 to 12`() {
        val text = """
          - AudioTrack clients (2):
           Client 1:
            - Port Id: 21 Session Id: 337 UID: 10120
            - Format: 00000001 Sampling rate: 44100 Channels: 00000003
            - Attributes: { Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: AUDIO_USAGE_MEDIA Source: AUDIO_SOURCE_DEFAULT Flags: 0x0 Tags:  }
            - Preferred Device Id: 00000000
            - State: Active
            - Stream: 3 flags: 00000000
           Client 2:
            - Port Id: 22 Session Id: 345 UID: 10120
            - Attributes: { Content type: AUDIO_CONTENT_TYPE_SPEECH Usage: AUDIO_USAGE_ASSISTANT Source: AUDIO_SOURCE_DEFAULT Flags: 0x0 Tags:  }
            - State: Active
        """
        assertEquals(listOf(OpenStream(10120, 337, true)), StreamDump.fromPolicy(text))
    }

    @Test
    fun `and in that of Android 13 and later`() {
        val text = """
             1. Port ID: 88; Session ID: 1209; uid 10311; State: Inactive
                AUDIO_FORMAT_PCM_FLOAT; 48000; Channel mask: 0x3
                Attributes: { Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: AUDIO_USAGE_MEDIA Source: AUDIO_SOURCE_DEFAULT Flags: 0x0 Tags:  }
                Stream: 3; Flags: 00000000; Refcount: 0
             2. Port ID: 91; Session ID: 1217; uid 10311; State: Active
                Attributes: { Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: AUDIO_USAGE_MEDIA Source: AUDIO_SOURCE_DEFAULT Flags: 0x0 Tags:  }
        """
        assertEquals(listOf(OpenStream(10311, 1209, false), OpenStream(10311, 1217, true)), StreamDump.fromPolicy(text))
        assertTrue(StreamDump.fromPolicy("Permission Denial: can't dump").isEmpty() && StreamDump.fromAudio("").isEmpty())
    }
}
