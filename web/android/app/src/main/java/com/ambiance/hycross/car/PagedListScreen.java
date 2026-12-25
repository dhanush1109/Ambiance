package com.ambiance.hycross.car;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.List;

/**
 * A list longer than the head unit shows at once (moods, 63 animations, saved
 * looks), a page at a time.
 *
 * Hosts advertise how many rows they will draw and refuse a longer list, so
 * the limit is asked for, never assumed. When everything fits, it is one list;
 * otherwise the last row turns the page, in place, so paging never stacks
 * screens toward the host's five-screen limit.
 */
abstract class PagedListScreen extends Screen {

    private static final String TAG = "AmbianceCarList";

    /** One row: what it says, and what a tap does. */
    static final class Item {
        final String title;
        final String text;
        final Runnable onTap;

        Item(String title, @Nullable String text, Runnable onTap) {
            this.title = title;
            this.text = text;
            this.onTap = onTap;
        }
    }

    private int page;

    PagedListScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    abstract String title();

    abstract List<Item> items();

    /** Optional buttons at the top (two at most). */
    @Nullable
    ActionStrip actions() {
        return null;
    }

    /** Shown instead of a list when there is nothing in it. */
    String emptyText() {
        return "Nothing here yet";
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        List<Item> all = items();
        int limit = rowLimit();
        ItemList.Builder list = new ItemList.Builder();
        if (all.isEmpty()) {
            list.setNoItemsMessage(emptyText());
        } else if (all.size() <= limit) {
            for (Item it : all) list.addItem(row(it));
        } else {
            int per = Math.max(1, limit - 1); // the last row turns the page
            int pages = (all.size() + per - 1) / per;
            if (page >= pages) page = 0;
            int from = page * per;
            int to = Math.min(all.size(), from + per);
            for (int i = from; i < to; i++) list.addItem(row(all.get(i)));
            boolean last = page == pages - 1;
            list.addItem(new Row.Builder()
                    .setTitle(last ? "Back to the start" : "More")
                    .addText(last ? "1 to " + Math.min(per, all.size()) + " of " + all.size()
                            : (to + 1) + " to " + Math.min(all.size(), to + per) + " of " + all.size())
                    .setOnClickListener(() -> {
                        page = last ? 0 : page + 1;
                        invalidate();
                    })
                    .build());
        }
        ListTemplate.Builder t = new ListTemplate.Builder()
                .setTitle(title())
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build());
        ActionStrip strip = actions();
        if (strip != null) t.setActionStrip(strip);
        return t.build();
    }

    private static Row row(Item it) {
        Row.Builder r = new Row.Builder().setTitle(it.title).setOnClickListener(it.onTap::run);
        if (it.text != null && !it.text.isEmpty()) r.addText(it.text);
        return r.build();
    }

    /** How many rows this head unit draws in a list. */
    int rowLimit() {
        int limit = 6;
        try {
            ConstraintManager cm = getCarContext().getCarService(ConstraintManager.class);
            int host = cm.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
            if (host > 0) limit = host;
            Log.d(TAG, "this head unit draws " + host + " rows in a list");
        } catch (Exception e) {
            Log.i(TAG, "no row limit from this host, using " + limit);
        }
        return limit;
    }
}
