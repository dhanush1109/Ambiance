package com.ambiance.hycross.car

import org.junit.Assert.assertEquals
import org.junit.Test

class CarHostsKeyTest {
    /** The car library compares text: 64 small letters and digits, nothing between. */
    @Test fun aKeyIsWrittenAsTheLibrarysListHasIt() =
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", CarHosts.digest("abc".toByteArray()))
}
