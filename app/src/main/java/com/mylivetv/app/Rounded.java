package com.mylivetv.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;

/** Rounded solid backgrounds, made in code so the rows need no extra drawables. */
final class Rounded {
    private Rounded() {}

    static GradientDrawable of(Context c, int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(10 * c.getResources().getDisplayMetrics().density);
        return d;
    }
}
