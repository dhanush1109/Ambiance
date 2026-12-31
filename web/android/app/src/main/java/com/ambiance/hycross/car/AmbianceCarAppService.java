package com.ambiance.hycross.car;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;

import androidx.annotation.NonNull;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Session;
import androidx.car.app.validation.HostValidator;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.ambiance.hycross.smart.CarArrival;
import com.ambiance.hycross.smart.Daylight;

/**
 * The app's entry point on an Android Auto head unit.
 *
 * Android Auto never mirrors the phone. It binds to this service, and the
 * session shows the phone app's own page on the car screen ({@link CarWebScreen},
 * so the car looks like the phone app), or, where the car cannot show it, the
 * template screens of this package ({@link HomeScreen}).
 *
 * Declared in AndroidManifest.xml under the NAVIGATION category, for the drawing
 * surface the page needs.
 */
public final class AmbianceCarAppService extends CarAppService {

    @NonNull
    @Override
    public HostValidator createHostValidator() {
        // A car app is bound by whatever process claims to be a car host, so
        // the host has to be checked. Debug builds accept any host because
        // that is what makes the Desktop Head Unit and a sideloaded test on a
        // real car work; release builds accept only Google's signed hosts.
        boolean debuggable =
                (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;

        if (debuggable) {
            return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
        }
        return new HostValidator.Builder(getApplicationContext())
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build();
    }

    @NonNull
    @Override
    public Session onCreateSession() {
        CarArrival.watch(getApplicationContext()); // tells an app someone opens from one Android Auto puts back as it starts
        return new Session() {
            private CarWebScreen page;

            @NonNull
            @Override
            public androidx.car.app.Screen onCreateScreen(@NonNull Intent intent) {
                CarContext car = getCarContext();
                Daylight.carSays(car.isDarkMode());
                getLifecycle().addObserver(new DefaultLifecycleObserver() {
                    @Override
                    public void onDestroy(@NonNull LifecycleOwner owner) {
                        Daylight.carSays(null);
                    }
                });
                if (!CarWebHost.canShow(car)) return new HomeScreen(car);
                page = new CarWebScreen(car);
                return page;
            }

            @Override
            public void onNewIntent(@NonNull Intent intent) {
                if (page != null) page.openedAgain();
            }

            /** The car went over to its night screen, or back: with its headlights, on most. */
            @Override
            public void onCarConfigurationChanged(@NonNull Configuration newConfiguration) {
                Daylight.carSays(getCarContext().isDarkMode());
            }
        };
    }
}
