package com.ambiance.hycross.car;

import android.graphics.Color;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.ambiance.hycross.R;

/**
 * The car screen: the phone app's own page, full screen ({@link CarWebHost}).
 *
 * The navigation template is here only for the drawing surface it brings.
 * Android Auto requires it to carry at least one button. Over the page that one is out of sight, a clear
 * icon on a see-through background; over an idle Afterglow it is the microphone. (Android Auto's own bar, beside the screen, no app can hide.)
 *
 * While Afterglow shows over the page (Show Afterglow) and someone is touching it, the buttons
 * are: back to Ambiance, the next theme, the next design and, with the lyrics, the glass capsule on
 * the sung word.
 * Left alone, Afterglow goes idle and so do they, back to the microphone. The car's back button
 * closes Afterglow too.
 */
final class CarWebScreen extends Screen {

    private final CarWebHost host;

    CarWebScreen(@NonNull CarContext carContext) {
        super(carContext);
        host = new CarWebHost(carContext);
        // the surface callback goes in before the first template is sent
        host.start();

        OnBackPressedCallback back = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                host.closeAfterglow("the car's back");
            }
        };
        carContext.getOnBackPressedDispatcher().addCallback(this, back);
        host.setListener(() -> {
            back.setEnabled(host.afterglowShowing());
            invalidate();
        });

        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onStart(@NonNull LifecycleOwner owner) {
                host.resume();
            }

            @Override
            public void onStop(@NonNull LifecycleOwner owner) {
                host.pause();
            }

            @Override
            public void onDestroy(@NonNull LifecycleOwner owner) {
                host.setListener(null);
                host.stop();
            }
        });
    }

    /** Asked for while it was in front already ("open Ambiance"). */
    void openedAgain() {
        host.opened();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ActionStrip.Builder strip = new ActionStrip.Builder();
        if (host.afterglowShowing() && host.afterglowAwake()) {
            strip.addAction(button(R.drawable.ic_car_back, () -> host.closeAfterglow("the back button")));
            strip.addAction(button(R.drawable.ic_car_theme, host::nextTheme));
            strip.addAction(button(R.drawable.ic_car_design, host::nextDesign));
            String theme = host.savedTheme();
            if ("music".equals(theme) || "mix".equals(theme)) {
                strip.addAction(button(
                        host.afterglowCapsule() ? R.drawable.ic_car_capsule_on : R.drawable.ic_car_capsule_off,
                        host::toggleCapsule));
            }
        } else {
            // the page has a microphone of its own; Afterglow left alone has none
            strip.addAction(host.afterglowShowing() ? microphone() : hidden());
        }
        NavigationTemplate.Builder t = new NavigationTemplate.Builder().setActionStrip(strip.build());
        if (host.afterglowShowing() && host.afterglowAwake()) {
            // the row above is full (four at most): the microphone goes in the column beside the map's place
            t.setMapActionStrip(new ActionStrip.Builder().addAction(microphone(false)).build());
        }
        return t.build();
    }

    private Action button(int icon, Runnable run) {
        return new Action.Builder()
                .setIcon(new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), icon)).build())
                .setOnClickListener(() -> {
                    run.run();
                    host.wakeAfterglow();
                })
                .build();
    }

    /** Tell the lights: the page has a button for it, and these are for when Afterglow covers the page. */
    private Action microphone() {
        return microphone(true);
    }

    private Action microphone(boolean primary) {
        Action.Builder b = new Action.Builder()
                .setIcon(new CarIcon.Builder(
                        IconCompat.createWithResource(getCarContext(), R.drawable.ic_car_mic)).build())
                .setOnClickListener(host::talk);
        if (primary) {
            b.setFlags(Action.FLAG_PRIMARY).setBackgroundColor(CarColor.createCustom(0xFF2A2A2E, 0xFF2A2A2E));
        }
        return b.build();
    }

    /** The one button Android Auto requires, out of sight. */
    private Action hidden() {
        return new Action.Builder()
                .setIcon(new CarIcon.Builder(
                        IconCompat.createWithResource(getCarContext(), R.drawable.ic_car_blank)).build())
                .setBackgroundColor(CarColor.createCustom(Color.TRANSPARENT, Color.TRANSPARENT))
                .setFlags(Action.FLAG_PRIMARY)
                .setOnClickListener(host::wakeAfterglow)
                .build();
    }
}
