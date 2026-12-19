package com.mira.tester.app;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

import com.mira.tester.core.ReportChart;

/**
 * One chart on the report screen.
 *
 * Its height comes from the width it is actually given, so it lays out on a 360dp phone and on a
 * tablet without a second set of measurements. If drawing ever fails, the chart is replaced by the
 * plain line that says the same thing: a report never fails to show because a chart could not be
 * drawn.
 */
public final class ChartView extends View {

    private final String kind;
    private final ReportChart data;
    private final ChartDraw.Style style;

    private ChartView(Context c, String kind, ReportChart data, ChartDraw.Style style) {
        super(c);
        this.kind = kind;
        this.data = data;
        this.style = style;
    }

    /** A view for a chart marker line, or null when the line cannot be read. */
    public static ChartView make(Context c, String marker) {
        ReportChart data = ReportChart.decode(marker);
        if (data == null) return null;
        String kind = ReportChart.kindOf(marker);
        if (kind.length() == 0) return null;
        return new ChartView(c, kind, data, ChartDraw.Style.of(c));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || w <= 0) {
            w = getResources().getDisplayMetrics().widthPixels - UiKit.dp(getContext(), UiKit.S5 * 2);
        }
        int h = (int) Math.ceil(ChartDraw.height(kind, data, w, style));
        if (h <= 0) h = UiKit.dp(getContext(), 1);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        try {
            ChartDraw.draw(c, kind, data, 0, 0, getWidth(), style);
        } catch (Throwable t) {
            // a chart is a convenience: the words are the report
            android.graphics.Paint p = style.text(11.5f, false, style.ink);
            float maxW = getWidth() - style.dp(8);
            if (maxW <= 0) return;
            float y = style.dp(18);
            String line = data.plainLines(kind);
            while (line.length() > 0 && y < getHeight()) {
                int fit = p.breakText(line, true, maxW, null);
                if (fit <= 0) fit = 1;
                int cut = line.lastIndexOf(' ', fit);
                if (cut <= 0 || cut > fit) cut = fit;
                c.drawText(line.substring(0, cut), style.dp(4), y, p);
                line = line.substring(cut).trim();
                y += style.dp(16);
            }
        }
    }
}
