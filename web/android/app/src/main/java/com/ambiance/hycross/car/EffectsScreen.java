package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;

import java.util.ArrayList;
import java.util.List;

/**
 * The controller's built-in animations, in the phone's four families, with the
 * speed buttons at the top. Each family opens its animations
 * ({@link EffectModesScreen}).
 */
final class EffectsScreen extends PagedListScreen {

    EffectsScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    @Override
    String title() {
        return "Effects · speed " + CarPrefs.speed(getCarContext()) + " of 6";
    }

    @Override
    List<Item> items() {
        List<Item> out = new ArrayList<>();
        for (CarCatalog.Family f : CarCatalog.get(getCarContext()).families) {
            out.add(new Item(f.title, f.modes.size() + " · " + f.text,
                    () -> getScreenManager().push(new EffectModesScreen(getCarContext(), f.key))));
        }
        return out;
    }

    @Override
    ActionStrip actions() {
        return speedButtons(this, getCarContext());
    }

    /** Slower (−) and faster (+), shared with the animation list. Pictures: a car screen allows one worded button. */
    static ActionStrip speedButtons(androidx.car.app.Screen screen, CarContext ctx) {
        return new ActionStrip.Builder()
                .addAction(new Action.Builder().setIcon(CarIcons.minus()).setOnClickListener(() -> step(screen, ctx, -1)).build())
                .addAction(new Action.Builder().setIcon(CarIcons.plus()).setOnClickListener(() -> step(screen, ctx, +1)).build())
                .build();
    }

    private static void step(androidx.car.app.Screen screen, CarContext ctx, int by) {
        int was = CarPrefs.speed(ctx);
        int now = CarPrefs.setSpeed(ctx, was + by);
        if (now == was) {
            CarToast.makeText(ctx, now == 6 ? "Already the fastest" : "Already the slowest", CarToast.LENGTH_SHORT).show();
            return;
        }
        // the running animation takes the new speed, as on the phone
        List<byte[]> frames = new ArrayList<>();
        for (byte[] f : CarCatalog.get(ctx).speed(now)) frames.add(f);
        CarLights.apply(ctx, frames, "Speed " + now + " of 6");
        screen.invalidate();
    }
}
