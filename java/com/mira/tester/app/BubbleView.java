package com.mira.tester.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

/** The floating dot: a progress ring that fills turn by turn, with the turn count inside. */
public class BubbleView extends View {
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();

    private float progress = 0f;
    private String label = "M";
    private int accent = 0xFFF59E0B;
    private boolean running = false;

    public BubbleView(Context c) {
        super(c);
        disc.setColor(Color.WHITE);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(dp(c, 3f));
        track.setColor(Color.parseColor("#EFEEEA"));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(c, 3.4f));
        ring.setStrokeCap(Paint.Cap.ROUND);
        ring.setColor(accent);
        text.setColor(UiKit.TEXT);
        text.setTypeface(UiKit.semibold(c));
        text.setTextAlign(Paint.Align.CENTER);
    }

    private static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public void setState(float progress, String label, int accent, boolean running) {
        this.progress = Math.max(0f, Math.min(1f, progress));
        this.label = label == null || label.length() == 0 ? "M" : label;
        this.accent = accent;
        this.running = running;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float stroke = dp(getContext(), 3.4f);
        float r = Math.min(cx, cy) - stroke / 2f - dp(getContext(), 1f);

        canvas.drawCircle(cx, cy, r - stroke / 2f, disc);
        canvas.drawCircle(cx, cy, r - stroke / 2f, track);

        ring.setColor(accent);
        if (progress > 0f) {
            arc.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawArc(arc, -90f, 360f * progress, false, ring);
        } else if (!running) {
            Paint p = new Paint(ring);
            p.setAlpha(90);
            arc.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawArc(arc, -90f, 360f, false, p);
        }

        boolean count = label.matches("[0-9]+/[0-9]+");
        text.setTextSize(dp(getContext(), count ? 11f : 21f));
        float ty = cy - (text.descent() + text.ascent()) / 2f;
        canvas.drawText(label, cx, ty, text);
    }
}
