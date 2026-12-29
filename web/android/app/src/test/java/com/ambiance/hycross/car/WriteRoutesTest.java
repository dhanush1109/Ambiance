package com.ambiance.hycross.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.stream.Collectors;

/** The order Ambiance tries to write to the controller in: what it offers first, then the rest. */
public class WriteRoutesTest {
    // BluetoothGattCharacteristic's: PROPERTY_WRITE_NO_RESPONSE 4, PROPERTY_WRITE 8, NOTIFY 16, READ 2
    private static String order(int ffe2, int ffe1) {
        return WriteRoutes.order(ffe2, ffe1).stream()
                .map(w -> w.channel.substring(4, 8) + (w.type == 1 ? "-" : "+")).collect(Collectors.joining(" "));
    }

    @Test
    public void writesTheVendorAppsWayWhereOffered() {
        assertEquals("ffe2-", order(4, 18).split(" ")[0]);
        assertEquals("both: without answers, as the vendor's app", "ffe2- ffe2+", order(12, -1));
        assertEquals("ffe2+", order(8, 18).split(" ")[0]);
    }

    @Test
    public void triesEveryWayBeforeGivingUp() {
        assertEquals("ffe2- ffe2+ ffe1- ffe1+", order(4, 18));
        assertEquals("a controller that says nothing", "ffe2- ffe2+ ffe1- ffe1+", order(0, 0));
        assertEquals("one that writes on the other channel", "ffe1- ffe2- ffe2+ ffe1+", order(16, 4));
        assertEquals("not a controller", "", order(-1, -1));
    }

    private static WriteRoutes routes(String remembered) {
        return new WriteRoutes(null, WriteRoutes.remembering(WriteRoutes.order(4, 18), remembered));
    }

    @Test
    public void startsWithTheWayThatWorkedBefore() {
        assertEquals("ffe2+", routes("ffe2+").way());
        assertEquals("nothing remembered", "ffe2-", routes(null).way());
        assertEquals("a way this controller does not have", "ffe2-", routes("ffe9+").way());
    }

    @Test
    public void goesRoundEveryWayOnce() {
        WriteRoutes r = routes(null);
        assertTrue(r.refused());
        assertEquals("ffe2+", r.way());
        assertTrue(r.refused());
        assertTrue(r.refused());
        assertFalse("refused every way", r.refused());
        assertEquals("ffe1+", r.way());
        assertTrue("and starts again with the next command", r.refused());
        assertEquals("ffe2-", r.way());
    }

    @Test
    public void staysWithAWayTheControllerAnswered() {
        WriteRoutes r = routes("ffe2+");
        r.taken();
        assertFalse("one bad command is not a bad way", r.refused());
        assertEquals("ffe2+", r.way());
        r.next();
        assertEquals("but someone who sees dark lights can move on", "ffe2-", r.way());
        r.taken();
        assertTrue("sent without an answer proves nothing", r.refused());
    }

    @Test
    public void silenceMovesOnlyToAWayThatIsOffered() {
        WriteRoutes one = new WriteRoutes(null, WriteRoutes.order(8, 18)); // FFE2 with answers, nothing else
        assertFalse(one.silent());
        assertEquals("ffe2+", one.way());
        WriteRoutes two = new WriteRoutes(null, WriteRoutes.order(12, 18));
        assertTrue(two.silent());
        assertEquals("ffe2+", two.way());
        assertTrue("and back", two.silent());
        assertEquals("ffe2-", two.way());
    }
}
