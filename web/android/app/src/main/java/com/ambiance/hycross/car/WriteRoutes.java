package com.ambiance.hycross.car;

import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * How to get a command into the controller: which of its two channels, and whether it answers.
 *
 * The controller says little about itself, so this does what the clients that work on the real one
 * do. The vendor's app writes FFE2 without asking for an answer wherever the channel offers that;
 * the phone page (nativeBleTransport.js) and cardi_ble.py try each way until one is taken. A write
 * that asks for an answer from a channel that gives none is refused, every time: the lights then
 * never change, though the link is up. So: a list of ways, best first, and {@link #refused} moves on.
 *
 * A write that asks for no answer cannot fail in a way the phone sees, so "taken" proves nothing
 * there. Only someone looking at the car can tell: Test my lights asks, moves on with
 * {@link #next}, and the way that worked is remembered and tried first from then on.
 */
public final class WriteRoutes {
    /** One way to write: a channel, and BluetoothGattCharacteristic's write type. */
    static final class Way {
        final String channel;
        final int type;
        /** The channel itself says it takes writes this way. */
        final boolean offered;

        Way(String channel, int type, boolean offered) {
            this.channel = channel;
            this.type = type;
            this.offered = offered;
        }

        /** As it is remembered: "ffe2-" without answers, "ffe2+" with. */
        @NonNull
        @Override
        public String toString() {
            return channel.substring(4, 8) + (type == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE ? "-" : "+");
        }
    }

    static final String FFE2 = CardiFrames.CHAR_FFE2;
    static final String FFE1 = "0000ffe1-0000-1000-8000-00805f9b34fb";

    @Nullable private final BluetoothGattService service;
    private final List<Way> ways;
    private int at;
    private int refusals;
    private boolean answered;

    WriteRoutes(@Nullable BluetoothGattService service, List<Way> ways) {
        this.service = service;
        this.ways = ways;
    }

    /** The ways into this controller, the {@code remembered} one first; or null when it is not one. */
    @Nullable
    public static WriteRoutes of(@Nullable BluetoothGattService service, @Nullable String remembered) {
        if (service == null) return null;
        List<Way> ways = remembering(order(properties(service, FFE2), properties(service, FFE1)), remembered);
        return ways.isEmpty() ? null : new WriteRoutes(service, ways);
    }

    private static int properties(BluetoothGattService s, String uuid) {
        BluetoothGattCharacteristic c = s.getCharacteristic(UUID.fromString(uuid));
        return c == null ? -1 : c.getProperties();
    }

    /** What the channels say they take, for the report. */
    @NonNull
    public static String describe(@Nullable BluetoothGattService s) {
        if (s == null) return "no light service";
        StringBuilder out = new StringBuilder();
        for (String uuid : new String[] {FFE2, FFE1}) {
            int p = properties(s, uuid);
            out.append(out.length() > 0 ? ", " : "").append(uuid, 4, 8).append(':');
            if (p < 0) {
                out.append(" missing");
                continue;
            }
            if ((p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) out.append(" write-no-answer");
            if ((p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) out.append(" write");
            if ((p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) out.append(" notify");
            if ((p & BluetoothGattCharacteristic.PROPERTY_READ) != 0) out.append(" read");
        }
        return out.toString();
    }

    /**
     * The ways to try, given what each channel says it takes (its properties; -1: not there). FFE2
     * before FFE1; what a channel offers before what it does not, since some say nothing or wrong.
     */
    @NonNull
    static List<Way> order(int ffe2, int ffe1) {
        List<Way> out = new ArrayList<>();
        for (boolean offered : new boolean[] {true, false}) {
            for (int i = 0; i < 2; i++) {
                int props = i == 0 ? ffe2 : ffe1;
                if (props < 0) continue;
                String channel = i == 0 ? FFE2 : FFE1;
                if (((props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) == offered) {
                    out.add(new Way(channel, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE, offered));
                }
                if (((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) == offered) {
                    out.add(new Way(channel, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT, offered));
                }
            }
        }
        return out;
    }

    /** The same ways with the one that worked before in front. */
    @NonNull
    static List<Way> remembering(@NonNull List<Way> ways, @Nullable String remembered) {
        List<Way> out = new ArrayList<>(ways);
        for (Way w : ways) {
            if (w.toString().equals(remembered)) {
                out.remove(w);
                out.add(0, w);
            }
        }
        return out;
    }

    @NonNull
    public BluetoothGattCharacteristic channel() {
        return service.getCharacteristic(UUID.fromString(ways.get(at).channel));
    }

    public int type() {
        return ways.get(at).type;
    }

    /** Whether a write this way is answered by the controller itself, so that "taken" means it arrived. */
    public boolean answers() {
        return type() == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
    }

    /** A write went this way: the refusals before it were another way's. */
    public void taken() {
        refusals = 0;
        if (answers()) answered = true;
    }

    /**
     * It was refused: go on to the next way, round to the first again after the last. False when the
     * same command has now been refused every way there is, or when this way has worked before (then
     * it was only this one command).
     */
    public boolean refused() {
        if (answered || ++refusals >= ways.size()) {
            refusals = 0;
            return false;
        }
        next();
        return true;
    }

    /** The next way, whatever became of this one (someone looked at the car: it did nothing). */
    public void next() {
        at = (at + 1) % ways.size();
        answered = false;
    }

    /**
     * Commands went unanswered this way, several in a row. Another way the controller offers, if there
     * is one; never one it does not offer: nobody would hear of those going nowhere. True if it changed.
     */
    public boolean silent() {
        for (int i = 1; i < ways.size(); i++) {
            int n = (at + i) % ways.size();
            if (!ways.get(n).offered) continue;
            at = n;
            answered = false;
            return true;
        }
        return false;
    }

    /** How this way is remembered ({@link #of}). */
    @NonNull
    public String way() {
        return ways.get(at).toString();
    }

    @NonNull
    @Override
    public String toString() {
        Way w = ways.get(at);
        return w.channel.substring(4, 8) + (answers() ? ", answered" : ", no answers");
    }
}
