package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.ambiance.hycross.MusicSyncBridge;
import com.ambiance.hycross.lights.LightsLink;

import java.util.ArrayList;

/**
 * The first thing the driver sees: everything the phone app does, one tap away.
 *
 * Music Sync (the cabin following the music, with Afterglow), moods,
 * colours and brightness, the animations, the looks saved on the phone, and
 * the dash cam, with the lights' on and off at the top. Six rows: what a head
 * unit shows in one list.
 */
final class HomeScreen extends Screen implements DefaultLifecycleObserver {

    private static final String NEEDS_ACCESS = "When parked, open Ambiance on your phone to allow it to see your music";

    /** The phone changed Music Sync: show it. */
    private final MusicSyncBridge.Listener onMusicSync = (on, by) -> invalidate();

    HomeScreen(@NonNull CarContext carContext) {
        super(carContext);
        getLifecycle().addObserver(this);
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        MusicSyncBridge.addListener(onMusicSync);
        CarLights.show(getCarContext());
        invalidate(); // saved looks and Music Sync may have changed on the phone
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        MusicSyncBridge.removeListener(onMusicSync);
    }

    @Override
    public void onDestroy(@NonNull LifecycleOwner owner) {
        CarLights.leave(getCarContext()); // the car app is closing
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        CarContext ctx = getCarContext();
        boolean access = MusicSyncBridge.hasAccess(ctx);
        boolean syncing = MusicSyncBridge.isOn(ctx);
        int saved = SavedLooks.read(ctx).size();
        CarCatalog catalog = CarCatalog.get(ctx);
        int animations = 0;
        for (CarCatalog.Family f : catalog.families) animations += f.modes.size();

        Row musicSync = new Row.Builder()
                .setTitle("Music Sync")
                .addText(syncing ? "On: the cabin takes each song's colours and moves with its beats"
                        : access ? "Let the cabin follow the music"
                        : NEEDS_ACCESS)
                .setToggle(new Toggle.Builder(this::musicSync).setChecked(syncing).build())
                .build();

        boolean lit = CarPrefs.power(ctx);
        Row lights = new Row.Builder()
                .setTitle("Lights")
                .addText(lit ? "On" : "Off")
                .setToggle(new Toggle.Builder(on -> {
                    if (on) CarLights.apply(ctx, new ArrayList<>(), "Lights on");
                    else CarLights.off(ctx);
                    invalidate();
                }).setChecked(lit).build())
                .build();

        ItemList list = new ItemList.Builder()
                .addItem(musicSync)
                .addItem(lights)
                .addItem(door("Moods", catalog.moods.size() + " looks for the front and the handles & feet",
                        () -> new LightsScreen(ctx)))
                .addItem(door("Colours", "One-tap colours and brightness, for all or part of the cabin",
                        () -> new ColoursScreen(ctx)))
                .addItem(door("Effects", animations + " animations and their speed",
                        () -> new EffectsScreen(ctx)))
                .addItem(door("Saved looks", saved == 0 ? "Looks you save on your phone" :
                        saved + (saved == 1 ? " look" : " looks") + " saved on your phone", () -> new SavedScreen(ctx)))
                .build();

        // Android Auto allows one worded button at the top: the dash cam (the lights have their switch above)
        return new ListTemplate.Builder()
                .setTitle("Ambiance")
                .setHeaderAction(Action.APP_ICON)
                .setSingleList(list)
                .setActionStrip(new ActionStrip.Builder()
                        .addAction(new Action.Builder()
                                .setTitle("Dash Cam")
                                .setOnClickListener(() -> getScreenManager().push(new DashcamScreen(ctx)))
                                .build())
                        .build())
                .build();
    }

    private interface Opens {
        Screen screen();
    }

    private Row door(String title, String text, Opens opens) {
        return new Row.Builder()
                .setTitle(title)
                .addText(text)
                .setBrowsable(true)
                .setOnClickListener(() -> getScreenManager().push(opens.screen()))
                .build();
    }

    private void musicSync(boolean on) {
        CarContext ctx = getCarContext();
        if (on) {
            if (!MusicSyncBridge.hasAccess(ctx)) {
                CarToast.makeText(ctx, NEEDS_ACCESS, CarToast.LENGTH_LONG).show();
                invalidate();
                return;
            }
            MusicSyncBridge.start(ctx, MusicSyncBridge.BY_CAR);
            CarToast.makeText(ctx, "Music Sync on · the cabin follows the music", CarToast.LENGTH_SHORT).show();
        } else {
            MusicSyncBridge.stop(ctx, MusicSyncBridge.BY_CAR);
            LightsLink.showAgain(); // the look from before the music
            CarToast.makeText(ctx, "Music Sync off · the lights are yours", CarToast.LENGTH_SHORT).show();
        }
        invalidate();
    }
}
