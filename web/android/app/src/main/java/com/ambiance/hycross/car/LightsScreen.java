package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;

import java.util.ArrayList;
import java.util.List;

/**
 * Moods on the car screen: all fourteen of the phone's, one touch each.
 *
 * A mood carries its colour and brightness decisions for both parts of the
 * cabin (front, and handles & feet), so picking one in the car puts the cabin
 * in exactly the state the same mood does on the phone. The values come from
 * moods.js by way of car-catalog.json.
 */
final class LightsScreen extends PagedListScreen {

    LightsScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    @Override
    String title() {
        return "Moods";
    }

    @Override
    List<Item> items() {
        CarCatalog catalog = CarCatalog.get(getCarContext());
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < catalog.moods.size(); i++) {
            Moods.Mood mood = catalog.moods.get(i);
            out.add(new Item(mood.name, catalog.moodText.get(i), () -> apply(mood)));
        }
        return out;
    }

    @Override
    ActionStrip actions() {
        return new ActionStrip.Builder()
                .addAction(new Action.Builder()
                        .setTitle("Off")
                        .setOnClickListener(() -> CarLights.off(getCarContext()))
                        .build())
                .build();
    }

    private void apply(Moods.Mood mood) {
        List<byte[]> frames = new ArrayList<>();
        CarLights.addZone(frames, mood.z1Hex, mood.z1Brightness, CardiFrames.ZONE_FRONT);
        CarLights.addZone(frames, mood.z2Hex, mood.z2Brightness, CardiFrames.ZONE_REAR);
        CarLights.apply(getCarContext(), frames, mood.name);
    }
}
