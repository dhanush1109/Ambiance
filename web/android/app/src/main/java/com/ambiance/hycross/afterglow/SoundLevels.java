package com.ambiance.hycross.afterglow;

import android.media.audiofx.Visualizer;
import android.util.Log;

/**
 * The sound the phone is playing, as three levels (bass, mid, treble, 0–1 each), for Afterglow's
 * no-lyrics view and for the beats of the cabin's lights ({@link AfterglowMusic}).
 *
 * It reads the music through Android's Visualizer: the player's own stream ({@link PlayerSounds}), or
 * the phone's output mix (audio session 0) when that is not known. Never the microphone. Android still files that under the microphone permission, so it
 * runs only once the owner allows it, and only while music plays and something moves with it.
 *
 * Each band is measured against its own recent peak, so quiet and loud songs both move, and the
 * phone's volume makes no difference (SCALING_MODE_NORMALIZED).
 *
 * It also gives the spectrum in 16 bands, from the deep bass (60 Hz) to the treble (12 kHz), spaced
 * as the ear hears them, for the sound horizon's spikes.
 */
final class SoundLevels {
    private static final String TAG = "PSSound";

    private Visualizer viz;
    private volatile float bass;
    private volatile float mid;
    private volatile float high;
    /** When the last analysis came in (ms): stale levels read as nothing. */
    private volatile long at;
    /** When listening began, and when anything but silence was last heard (ms). */
    private volatile long startedAt;
    private volatile long soundAt;
    /** Counts the analyses, so the page can tell a new one from one it has already read. */
    private volatile int seq;
    /** Each band's recent peak, decaying over several seconds. Written only by the capture thread. */
    private final float[] peak = {1f, 1f, 1f};
    /** The spectrum: 16 bands from 60 Hz to 12 kHz, each against its own recent peak. */
    static final int SPEC = 16;
    private final float[] spec = new float[SPEC];
    private final float[] specPeak = new float[SPEC];
    private long loggedAt;
    /** What the log sums up every 5 s: analyses, their levels, and how many had a strong bass. */
    private int logN;
    private int logLoud;
    private final float[] logSum = new float[3];

    /** Starts reading; true when it runs. Needs RECORD_AUDIO (the caller checks it). */
    public synchronized boolean start(int session) {
        if (viz != null) return true;
        startedAt = System.currentTimeMillis();
        soundAt = 0;
        try {
            Visualizer v = new Visualizer(session);
            v.setEnabled(false);
            int[] range = Visualizer.getCaptureSizeRange();
            v.setCaptureSize(Math.max(range[0], Math.min(1024, range[1])));
            try {
                v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            } catch (Throwable ignored) { }
            int rate = Math.min(Visualizer.getMaxCaptureRate(), 30000); // in mHz: up to 30 a second
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer x, byte[] wave, int samplingRate) { }

                @Override
                public void onFftDataCapture(Visualizer x, byte[] fft, int samplingRate) {
                    analyse(fft, samplingRate);
                }
            }, rate, false, true);
            v.setEnabled(true);
            viz = v;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "visualizer unavailable: " + t);
            viz = null;
            return false;
        }
    }

    public synchronized void stop() {
        if (viz == null) return;
        try {
            viz.setEnabled(false);
        } catch (Throwable ignored) { }
        try {
            viz.release();
        } catch (Throwable ignored) { }
        viz = null;
        at = 0;
    }

    /** How long this stream has given nothing but silence, ms: the wrong one, if the music plays. */
    public long silentFor() {
        return System.currentTimeMillis() - Math.max(startedAt, soundAt);
    }

    public boolean heardAny() {
        return soundAt > 0;
    }

    /** "bass,mid,high,n,s0,…,s15" (levels 0–1, n counts the analyses, then the spectrum from the
     *  deep bass to the treble), or "" when it isn't running or nothing came in for a second. */
    public String read() {
        if (viz == null || System.currentTimeMillis() - at > 1000) return "";
        StringBuilder out = new StringBuilder(120);
        out.append(round(bass)).append(',').append(round(mid)).append(',').append(round(high)).append(',').append(seq);
        synchronized (spec) {
            for (float v : spec) out.append(',').append(Math.round(v * 100f) / 100f);
        }
        return out.toString();
    }

    private static String round(float v) {
        return String.valueOf(Math.round(v * 1000f) / 1000f);
    }

    /** The 16 bands, each the mean of its bins (or, where a band is narrower than a bin, the
     *  magnitude at its centre, between the two nearest bins). */
    private void spectrum(byte[] fft, int n, float hzPerBin) {
        double lo = Math.log(60);
        double span = Math.log(12000) - lo;
        double[] sum = new double[SPEC];
        int[] count = new int[SPEC];
        for (int k = 1; k < n / 2; k++) {
            float hz = k * hzPerBin;
            if (hz < 60 || hz >= 12000) continue;
            int b = (int) ((Math.log(hz) - lo) / span * SPEC);
            if (b < 0 || b >= SPEC) continue;
            sum[b] += mag(fft, k);
            count[b]++;
        }
        synchronized (spec) {
            for (int b = 0; b < SPEC; b++) {
                float v;
                if (count[b] > 0) {
                    v = (float) (sum[b] / count[b]);
                } else {
                    double fc = Math.exp(lo + span * (b + 0.5) / SPEC) / hzPerBin;
                    int k = Math.max(1, Math.min(n / 2 - 2, (int) fc));
                    double t = Math.max(0, Math.min(1, fc - k));
                    v = (float) (mag(fft, k) * (1 - t) + mag(fft, k + 1) * t);
                }
                specPeak[b] = Math.max(v, specPeak[b] * 0.997f);
                spec[b] = specPeak[b] > 0.5f ? Math.min(1f, v / specPeak[b]) : 0f;
            }
        }
    }

    private static double mag(byte[] fft, int k) {
        int re = fft[2 * k];
        int im = fft[2 * k + 1];
        return Math.sqrt(re * re + im * im);
    }

    /** fft holds the DC and Nyquist terms, then (re, im) for bins k = 1 … n/2-1 at k·rate/n Hz. */
    private void analyse(byte[] fft, int samplingRateMilliHz) {
        int n = fft.length;
        if (n < 8 || samplingRateMilliHz <= 0) return;
        float hzPerBin = samplingRateMilliHz / 1000f / n;
        double[] sum = new double[3];
        int[] count = new int[3];
        for (int k = 1; k < n / 2; k++) {
            float hz = k * hzPerBin;
            int band = hz < 30 ? -1 : hz < 160 ? 0 : hz < 2000 ? 1 : hz < 9000 ? 2 : -1;
            if (band < 0) continue;
            int re = fft[2 * k];
            int im = fft[2 * k + 1];
            sum[band] += Math.sqrt(re * re + im * im);
            count[band]++;
        }
        float[] out = new float[3];
        for (int b = 0; b < 3; b++) {
            float v = count[b] > 0 ? (float) (sum[b] / count[b]) : 0f;
            if (v > 0.5f) soundAt = System.currentTimeMillis();
            // the recent peak forgets a loud part over about ten seconds
            peak[b] = Math.max(v, peak[b] * 0.997f);
            out[b] = peak[b] > 0.5f ? Math.min(1f, v / peak[b]) : 0f;
        }
        bass = out[0];
        mid = out[1];
        high = out[2];
        spectrum(fft, n, hzPerBin);
        at = System.currentTimeMillis();
        seq++;
        logN++;
        for (int b = 0; b < 3; b++) logSum[b] += out[b];
        if (out[0] > 0.6f) logLoud++;
        if (at - loggedAt > 5000) {
            loggedAt = at;
            Log.i(TAG, String.format(java.util.Locale.US,
                    "%d analyses: mean bass %.2f mid %.2f high %.2f, strong bass in %d (peaks %.0f %.0f %.0f)",
                    logN, logSum[0] / logN, logSum[1] / logN, logSum[2] / logN, logLoud, peak[0], peak[1], peak[2]));
            logN = 0;
            logLoud = 0;
            logSum[0] = logSum[1] = logSum[2] = 0f;
        }
    }
}
