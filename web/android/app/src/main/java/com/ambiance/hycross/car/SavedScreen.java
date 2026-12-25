package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;

import java.util.ArrayList;
import java.util.List;

/**
 * The looks saved on the phone, one touch each: both parts of the cabin, and
 * the animation if one was running when it was saved (controller.js applyFavorite).
 */
final class SavedScreen extends PagedListScreen {

    SavedScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    @Override
    String title() {
        return "Saved looks";
    }

    @Override
    String emptyText() {
        return "No saved looks yet. Save one on your phone.";
    }

    @Override
    List<Item> items() {
        List<Item> out = new ArrayList<>();
        CarCatalog catalog = CarCatalog.get(getCarContext());
        for (SavedLooks.Look look : SavedLooks.read(getCarContext())) {
            CarCatalog.Family family = look.family == null ? null : catalog.family(look.family);
            CarCatalog.Animation anim = family == null ? null : family.mode(look.index);
            String text = anim != null ? anim.name : "Front " + look.z1Hex + " · handles & feet " + look.z2Hex;
            out.add(new Item(look.name, text, () -> {
                List<byte[]> frames = new ArrayList<>();
                CarLights.addZone(frames, look.z1Hex, look.z1Brightness, CardiFrames.ZONE_FRONT);
                CarLights.addZone(frames, look.z2Hex, look.z2Brightness, CardiFrames.ZONE_REAR);
                if (anim != null) CarLights.addAnimation(frames, catalog, anim.frame, CarPrefs.speed(getCarContext()));
                CarLights.apply(getCarContext(), frames, look.name);
            }));
        }
        return out;
    }
}
