package com.ambiance.hycross.car;

import android.graphics.Color;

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
 */
final class CarWebScreen extends Screen {

    private final CarWebHost host;

    CarWebScreen(@NonNull CarContext carContext) {
        super(carContext);
        host = new CarWebHost(carContext);
        // the surface callback goes in before the first template is sent
        host.start();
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
                host.stop();
            }
        });
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        Action hidden = new Action.Builder()
                .setIcon(new CarIcon.Builder(
                        IconCompat.createWithResource(getCarContext(), R.drawable.ic_car_blank)).build())
                .setBackgroundColor(CarColor.createCustom(Color.TRANSPARENT, Color.TRANSPARENT))
                .setFlags(Action.FLAG_PRIMARY)
                .setOnClickListener(() -> { })
                .build();
        return new NavigationTemplate.Builder()
                .setActionStrip(new ActionStrip.Builder().addAction(hidden).build())
                .build();
    }
}
