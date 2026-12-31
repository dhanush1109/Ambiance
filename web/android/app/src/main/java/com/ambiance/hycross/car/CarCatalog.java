package com.ambiance.hycross.car;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Everything the car screen offers: all the phone's moods, its one-tap colours,
 * every animation and the speed steps.
 *
 * Read from assets/car-catalog.json, which web/scripts/car-catalog.mjs builds
 * from the phone app's own moods.js and frame builders, so an animation picked
 * in the car sends exactly the bytes the phone sends (src/test/carCatalog.test.js
 * checks them against the golden vectors). Nothing here builds a frame.
 */
public final class CarCatalog {

    private static final String TAG = "AmbianceCarCatalog";

    static final class Colour {
        final String name;
        final String hex;

        Colour(String name, String hex) {
            this.name = name;
            this.hex = hex;
        }
    }

    static final class Animation {
        final int index;
        final String name;
        final byte[] frame;

        Animation(int index, String name, byte[] frame) {
            this.index = index;
            this.name = name;
            this.frame = frame;
        }
    }

    static final class Family {
        final String key;
        final String title;
        final String text;
        final List<Animation> modes;

        Family(String key, String title, String text, List<Animation> modes) {
            this.key = key;
            this.title = title;
            this.text = text;
            this.modes = modes;
        }

        Animation mode(int index) {
            for (Animation a : modes) if (a.index == index) return a;
            return null;
        }
    }

    final List<Moods.Mood> moods;
    final List<String> moodText;
    final List<Colour> colours;
    final List<Family> families;
    /** Index 0 is speed 1 (slowest): {rgb page frame, symphony page frame}. */
    final List<byte[][]> speeds;

    private static CarCatalog loaded;

    static synchronized CarCatalog get(Context ctx) {
        if (loaded == null) loaded = read(ctx.getApplicationContext());
        return loaded;
    }

    private CarCatalog(List<Moods.Mood> moods, List<String> moodText, List<Colour> colours,
                       List<Family> families, List<byte[][]> speeds) {
        this.moods = moods;
        this.moodText = moodText;
        this.colours = colours;
        this.families = families;
        this.speeds = speeds;
    }

    Family family(String key) {
        for (Family f : families) if (f.key.equals(key)) return f;
        return null;
    }

    /** The two speed frames for the phone's step {@code ui} (1–6). */
    byte[][] speed(int ui) {
        if (speeds.isEmpty()) return new byte[0][];
        int i = Math.max(0, Math.min(speeds.size() - 1, ui - 1));
        return speeds.get(i);
    }

    /** The commands for one animation and its speed; empty when there is no such one. */
    public static List<byte[]> animation(Context ctx, String family, int index, int speed) {
        CarCatalog c = get(ctx);
        Family f = c.family(family);
        Animation a = f == null ? null : f.mode(index);
        List<byte[]> out = new ArrayList<>();
        if (a == null) return out;
        out.add(a.frame);
        Collections.addAll(out, c.speed(speed));
        return out;
    }

    /** The commands for a speed alone, 1 (slowest) to 6: one for each of the controller's two kinds of animation. */
    public static List<byte[]> speedFrames(Context ctx, int speed) {
        List<byte[]> out = new ArrayList<>();
        Collections.addAll(out, get(ctx).speed(speed));
        return out;
    }

    private static CarCatalog read(Context ctx) {
        List<Moods.Mood> moods = new ArrayList<>();
        List<String> moodText = new ArrayList<>();
        List<Colour> colours = new ArrayList<>();
        List<Family> families = new ArrayList<>();
        List<byte[][]> speeds = new ArrayList<>();
        try (InputStream in = ctx.getAssets().open("car-catalog.json")) {
            JSONObject root = new JSONObject(readAll(in));

            JSONArray ms = root.getJSONArray("moods");
            for (int i = 0; i < ms.length(); i++) {
                JSONObject m = ms.getJSONObject(i);
                JSONObject z1 = m.getJSONObject("z1");
                JSONObject z2 = m.getJSONObject("z2");
                moods.add(new Moods.Mood(m.getString("id"), m.getString("name"),
                        z1.getString("hex"), z1.getInt("brightness"),
                        z2.getString("hex"), z2.getInt("brightness")));
                moodText.add(m.optString("subtitle", ""));
            }

            JSONArray cs = root.getJSONArray("colors");
            for (int i = 0; i < cs.length(); i++) {
                JSONObject c = cs.getJSONObject(i);
                colours.add(new Colour(c.getString("name"), c.getString("hex")));
            }

            JSONArray fs = root.getJSONArray("families");
            for (int i = 0; i < fs.length(); i++) {
                JSONObject f = fs.getJSONObject(i);
                List<Animation> modes = new ArrayList<>();
                JSONArray as = f.getJSONArray("modes");
                for (int j = 0; j < as.length(); j++) {
                    JSONObject a = as.getJSONObject(j);
                    modes.add(new Animation(a.getInt("index"), a.getString("name"), bytes(a.getString("frame"))));
                }
                families.add(new Family(f.getString("key"), f.getString("title"), f.optString("text", ""),
                        Collections.unmodifiableList(modes)));
            }

            JSONArray ss = root.getJSONArray("speeds");
            for (int i = 0; i < ss.length(); i++) {
                JSONObject s = ss.getJSONObject(i);
                speeds.add(new byte[][]{bytes(s.getString("rgb")), bytes(s.getString("symphony"))});
            }
        } catch (Exception e) {
            // A broken catalogue leaves the car with the six built-in moods rather than nothing
            Log.e(TAG, "car-catalog.json could not be read", e);
            moods.clear();
            moodText.clear();
            Collections.addAll(moods, Moods.CAR_MOODS);
            for (int i = 0; i < moods.size(); i++) moodText.add("");
        }
        return new CarCatalog(Collections.unmodifiableList(moods), Collections.unmodifiableList(moodText),
                Collections.unmodifiableList(colours), Collections.unmodifiableList(families),
                Collections.unmodifiableList(speeds));
    }

    /** "3C3034…3E" to bytes. */
    public static byte[] bytes(String hex) {
        String h = hex.replace(" ", "");
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
