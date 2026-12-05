package com.mylivetv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

import java.util.List;

/** One guide row: a block per programme across the three-hour window, plus the "now" line. */
public final class ProgramsView extends View {
    private final Paint block = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint now = new Paint();
    private final RectF r = new RectF();
    private final float dp;
    private List<Channel.Program> programs;
    private String fallback = "";
    private boolean active;

    public ProgramsView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        text.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
        now.setColor(0xFFFF4D5E);
        now.setStrokeWidth(2 * dp);
    }

    void bind(Channel ch, boolean isActive) {
        programs = ch.programs;
        fallback = ch.name;
        active = isActive;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        long start = Timeline.start(), end = start + Timeline.WINDOW, t = System.currentTimeMillis();
        float radius = 10 * dp, gap = 4 * dp;
        boolean drew = false;
        if (programs != null) {
            for (Channel.Program p : programs) {
                if (p.end <= start || p.start >= end) continue;
                float x0 = Math.max(0, w * (p.start - start) / Timeline.WINDOW);
                float x1 = Math.min(w, w * (p.end - start) / Timeline.WINDOW) - gap;
                if (x1 - x0 < 2 * dp) continue;
                drawBlock(c, x0, x1, h, p.title, active && p.start <= t && t < p.end);
                drew = true;
            }
        }
        if (!drew) drawBlock(c, 0, w, h, fallback, active);
        float nx = w * (t - start) / Timeline.WINDOW;
        c.drawLine(nx, 0, nx, h, now);
    }

    private void drawBlock(Canvas c, float x0, float x1, float h, String title, boolean highlight) {
        block.setColor(highlight ? 0xFF8FD3FF : (active ? 0xFF24272D : 0xFF17191D));
        r.set(x0, 0, x1, h);
        c.drawRoundRect(r, 10 * dp, 10 * dp, block);
        float pad = 14 * dp, room = x1 - x0 - 2 * pad;
        if (room < 12 * dp || title == null) return;
        text.setColor(highlight ? 0xFF0A0B0E : (active ? 0xFFFFFFFF : 0xFF9A9DA3));
        text.setFakeBoldText(highlight);
        CharSequence s = TextUtils.ellipsize(title, text, room, TextUtils.TruncateAt.END);
        float y = h / 2f - (text.descent() + text.ascent()) / 2f;
        c.drawText(s, 0, s.length(), x0 + pad, y, text);
    }
}
