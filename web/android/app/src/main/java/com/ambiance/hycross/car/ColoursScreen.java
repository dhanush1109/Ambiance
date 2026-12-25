package com.ambiance.hycross.car;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * One-tap colours, for the whole cabin or one part of it.
 *
 * The phone's colour pad cannot be drawn on a car screen, so the car offers
 * the pad's presets (and a few plain colours) as swatches. The top buttons
 * choose where a colour goes (all, front, or handles & feet) and open the
 * brightness steps.
 */
final class ColoursScreen extends Screen {

    private int page;

    ColoursScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        CarCatalog catalog = CarCatalog.get(getCarContext());
        List<CarCatalog.Colour> all = catalog.colours;
        int limit = gridLimit();
        ItemList.Builder grid = new ItemList.Builder();
        if (all.size() <= limit) {
            for (CarCatalog.Colour c : all) grid.addItem(swatch(c));
        } else {
            int per = Math.max(1, limit - 1);
            int pages = (all.size() + per - 1) / per;
            if (page >= pages) page = 0;
            for (int i = page * per; i < Math.min(all.size(), page * per + per); i++) grid.addItem(swatch(all.get(i)));
            grid.addItem(new GridItem.Builder()
                    .setTitle(page == pages - 1 ? "Back" : "More")
                    .setImage(circle(0xff3a3a44), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener(() -> {
                        page = (page + 1) % pages;
                        invalidate();
                    })
                    .build());
        }
        int zone = CarPrefs.zone(getCarContext());
        return new GridTemplate.Builder()
                .setTitle("Colours · " + CarPrefs.zoneName(zone))
                .setHeaderAction(Action.BACK)
                .setSingleList(grid.build())
                .setActionStrip(new ActionStrip.Builder()
                        .addAction(new Action.Builder()
                                .setTitle("To: " + shortZone(zone))
                                .setOnClickListener(() -> {
                                    int next = CarPrefs.nextZone(getCarContext());
                                    CarToast.makeText(getCarContext(), "Colours go to: " + CarPrefs.zoneName(next),
                                            CarToast.LENGTH_SHORT).show();
                                    invalidate();
                                })
                                .build())
                        .addAction(new Action.Builder()
                                .setIcon(CarIcons.sun()) // brightness (a picture: one worded button per screen)
                                .setOnClickListener(() -> getScreenManager().push(new BrightnessScreen(getCarContext())))
                                .build())
                        .build())
                .build();
    }

    private GridItem swatch(CarCatalog.Colour c) {
        return new GridItem.Builder()
                .setTitle(c.name)
                .setImage(circle(Color.parseColor(c.hex)), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> {
                    int zone = CarPrefs.zone(getCarContext());
                    List<byte[]> frames = new ArrayList<>();
                    CarLights.addZone(frames, c.hex, -1, zone);
                    CarLights.apply(getCarContext(), frames,
                            c.name + (zone == CardiFrames.ZONE_ALL ? "" : " · " + CarPrefs.zoneName(zone)));
                })
                .build();
    }

    private static String shortZone(int zone) {
        switch (zone) {
            case CardiFrames.ZONE_FRONT: return "Front";
            case CardiFrames.ZONE_REAR: return "Handles";
            default: return "All";
        }
    }

    /** A filled disc of the colour: what a swatch is. */
    private static CarIcon circle(int argb) {
        int n = 96;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(argb | 0xff000000);
        new Canvas(b).drawCircle(n / 2f, n / 2f, n / 2f - 2, p);
        return new CarIcon.Builder(IconCompat.createWithBitmap(b)).build();
    }

    private int gridLimit() {
        int limit = 6;
        try {
            ConstraintManager cm = getCarContext().getCarService(ConstraintManager.class);
            int host = cm.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID);
            if (host > 0) limit = host;
        } catch (Exception ignored) {
            // keep six
        }
        return limit;
    }
}
