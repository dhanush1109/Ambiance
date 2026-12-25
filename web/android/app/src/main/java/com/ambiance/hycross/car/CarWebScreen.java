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
 * Android Auto requires it to carry at least one button; this one is out of
 * sight, a clear icon on a see-through background, as in Phone Server's
 * Afterglow. (Android Auto's own bar, beside the screen, no app can hide.)
 *
 * While Afterglow shows over the page (Show Afterglow) and someone is touching it, the buttons
 * are: back to Ambiance, the next theme and, with the lyrics, the glass capsule on the sung word.
 * Left alone, Afterglow goes idle and so do they, back to the clear one. The car's back button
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

    @NonNull
    @Override
    public Template onGetTemplate() {
        ActionStrip.Builder strip = new ActionStrip.Builder();
        if (host.afterglowShowing() && host.afterglowAwake()) {
            strip.addAction(button(R.drawable.ic_car_back, () -> host.closeAfterglow("the back button")));
            strip.addAction(button(R.drawable.ic_car_theme, host::nextTheme));
            String theme = host.savedTheme();
            if ("music".equals(theme) || "mix".equals(theme)) {
                strip.addAction(button(
                        host.afterglowCapsule() ? R.drawable.ic_car_capsule_on : R.drawable.ic_car_capsule_off,
                        host::toggleCapsule));
            }
        } else {
            strip.addAction(hidden());
        }
        return new NavigationTemplate.Builder()
                .setActionStrip(strip.build())
                .build();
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

    /** The one button Android Auto requires, out of sight; tapped over Afterglow, it wakes the controls. */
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
