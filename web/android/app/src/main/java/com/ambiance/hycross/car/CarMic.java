package com.ambiance.hycross.car;

import android.annotation.SuppressLint;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.media.CarAudioRecord;

import com.ambiance.hycross.voice.Ears;

/**
 * The car's microphone, handed over by Android Auto (16 kHz, one channel, as {@link Ears} wants it).
 * The phone's own is never opened, so it may be locked or in a pocket. While it records, Android Auto
 * shows a listening sign of its own over the screen; a touch there ends the recording.
 */
final class CarMic implements Ears.Source {
    private final CarContext car;
    private volatile CarAudioRecord rec; // closed from another thread when the car sends nothing

    CarMic(@NonNull CarContext car) {
        this.car = car;
    }

    @Override
    @SuppressLint("MissingPermission") // Ears has checked it
    public boolean open() {
        rec = CarAudioRecord.create(car);
        rec.startRecording();
        return true; // a car that refuses says so by ending the sound before it began
    }

    @Override
    public int read(@NonNull byte[] buf) {
        CarAudioRecord r = rec;
        return r == null ? -1 : r.read(buf, 0, Math.min(buf.length, CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE));
    }

    @Override
    public void close() {
        CarAudioRecord r = rec;
        rec = null;
        if (r != null) r.stopRecording();
    }
}
