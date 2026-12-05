package com.mylivetv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** The row of half-hour times above the guide, with the red "now" marker. */
public final class TimeHeaderView extends View {
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint();
    private final Paint now = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final float dp;
    private final float left;

    public TimeHeaderView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        left = getResources().getDimension(R.dimen.channel_col) + getResources().getDimension(R.dimen.col_gap);
        text.setColor(0xFF9A9DA3);
        text.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        tick.setColor(0xFF3A3D44);
        tick.setStrokeWidth(dp);
        now.setColor(0xFFFF4D5E);
        now.setStrokeWidth(2 * dp);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth() - left, h = getHeight();
        if (w <= 0) return;
        long start = Timeline.start();
        for (int i = 0; i < 6; i++) {
            float x = left + w * i / 6f;
            c.drawText(fmt.format(new Date(start + i * Timeline.HALF_HOUR)), x + 6 * dp, h - 12 * dp, text);
            c.drawLine(x, h - 6 * dp, x, h, tick);
        }
        float nx = left + w * (System.currentTimeMillis() - start) / (float) Timeline.WINDOW;
        c.drawCircle(nx, h - 5 * dp, 5 * dp, now);
        c.drawLine(nx, h - 5 * dp, nx, h, now);
    }
}
