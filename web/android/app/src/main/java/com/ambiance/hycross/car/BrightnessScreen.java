package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Brightness in five steps, for the part of the cabin chosen on the colour
 * screen. Steps, not a slider: a tap, never a drag, while driving.
 */
final class BrightnessScreen extends PagedListScreen {

    private static final String[] NAMES = {"Full", "Bright", "Medium", "Low", "Faint"};
    private static final int[] LEVELS = {9, 7, 5, 3, 1}; // the controller's 0–9 scale

    BrightnessScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    @Override
    String title() {
        return "Brightness · " + CarPrefs.zoneName(CarPrefs.zone(getCarContext()));
    }

    @Override
    List<Item> items() {
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < NAMES.length; i++) {
            String name = NAMES[i];
            int level = LEVELS[i];
            out.add(new Item(name, "Level " + level + " of 9", () -> {
                int zone = CarPrefs.zone(getCarContext());
                List<byte[]> frames = new ArrayList<>();
                frames.add(CardiFrames.brightness(level, zone));
                CarLights.apply(getCarContext(), frames, name + " · " + CarPrefs.zoneName(zone));
            }));
        }
        return out;
    }
}
