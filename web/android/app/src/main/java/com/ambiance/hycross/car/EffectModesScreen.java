package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.model.ActionStrip;

import java.util.ArrayList;
import java.util.List;

/** One family's animations, a page at a time; a tap starts one at the chosen speed. */
final class EffectModesScreen extends PagedListScreen {

    private final String familyKey;

    EffectModesScreen(@NonNull CarContext carContext, String familyKey) {
        super(carContext);
        this.familyKey = familyKey;
    }

    private CarCatalog.Family family() {
        return CarCatalog.get(getCarContext()).family(familyKey);
    }

    @Override
    String title() {
        CarCatalog.Family f = family();
        return (f == null ? "Effects" : f.title) + " · speed " + CarPrefs.speed(getCarContext());
    }

    @Override
    List<Item> items() {
        List<Item> out = new ArrayList<>();
        CarCatalog.Family f = family();
        if (f == null) return out;
        CarCatalog catalog = CarCatalog.get(getCarContext());
        for (CarCatalog.Animation a : f.modes) {
            out.add(new Item(a.name, null, () -> {
                List<byte[]> frames = new ArrayList<>();
                CarLights.addAnimation(frames, catalog, a.frame, CarPrefs.speed(getCarContext()));
                CarLights.apply(getCarContext(), frames, a.name);
            }));
        }
        return out;
    }

    @Override
    ActionStrip actions() {
        return EffectsScreen.speedButtons(this, getCarContext());
    }
}
