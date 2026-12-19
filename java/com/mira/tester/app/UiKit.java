package com.mira.tester.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.mira.tester.R;
import com.mira.tester.core.Brand;

/**
 * The design system, built in code: one light palette, one type scale, one spacing scale, and the
 * handful of components every screen is made of. Screens never pick their own colours or sizes.
 *
 * The look is a quiet page of paper: a warm grey page, white cards with a hairline, one royal blue
 * carrying every accent, and a hand-written script used only on display lines.
 */
public final class UiKit {

    // ---------- palette ----------
    /** Page background. */
    public static final int BG = Color.parseColor("#E7E6E3");
    /** Raised surface: cards, sheets. */
    public static final int SURFACE = Color.parseColor("#FFFFFF");
    /** A step down from the surface: inputs and quiet fills. */
    public static final int SURFACE2 = Color.parseColor("#F4F3F0");
    public static final int SURFACE3 = Color.parseColor("#EFEEEA");
    /** Hairline separators and outlines. */
    public static final int HAIR = Color.parseColor("#E3E2DE");
    public static final int TEXT = Color.parseColor("#16171D");
    public static final int TEXT2 = Color.parseColor("#60616A");
    public static final int TEXT3 = Color.parseColor("#63646D");
    /** The one accent: buttons, focus, headings. */
    public static final int BRAND = Color.parseColor("#2A3AA5");
    public static final int BRAND_DEEP = Color.parseColor("#1E2A80");
    /** Quiet positive state. */
    public static final int SUCCESS = Color.parseColor("#1E6B45");
    public static final int WARN = Color.parseColor("#8A5A00");
    /** The one red, kept aside for failures only: a failed run, a denied permission, an API error. */
    public static final int DANGER = Color.parseColor("#A02A22");
    /** Text drawn on a bright fill. */
    public static final int INK = Color.parseColor("#FFFFFF");

    // older names, kept so every screen keeps compiling against the same palette
    public static final int CARD = SURFACE;
    public static final int CARD2 = SURFACE2;
    public static final int LINE = HAIR;
    public static final int MUTED = TEXT2;
    public static final int BLUE = BRAND;
    public static final int GREEN = SUCCESS;
    public static final int RED = DANGER;
    public static final int AMBER = WARN;

    // ---------- spacing ----------
    public static final int S1 = 4;
    public static final int S2 = 8;
    public static final int S3 = 12;
    public static final int S4 = 16;
    public static final int S5 = 20;
    public static final int S6 = 28;

    private static Typeface regular, medium, semibold, bold, script;

    private UiKit() {
    }

    // ---------- type ----------

    private static Typeface font(Context c, int id, Typeface fallback) {
        try {
            Typeface t = c.getResources().getFont(id);
            return t == null ? fallback : t;
        } catch (Throwable e) {
            return fallback;
        }
    }

    /** Inter Regular: every line of running text. */
    public static Typeface regular(Context c) {
        if (regular == null) regular = font(c, R.font.inter_regular, Typeface.SANS_SERIF);
        return regular;
    }

    public static Typeface medium(Context c) {
        if (medium == null) medium = font(c, R.font.inter_medium, Typeface.SANS_SERIF);
        return medium;
    }

    /** Inter SemiBold: headings, buttons, anything that has to hold its own line. */
    public static Typeface semibold(Context c) {
        if (semibold == null) semibold = font(c, R.font.inter_semibold, Typeface.DEFAULT_BOLD);
        return semibold;
    }

    public static Typeface bold(Context c) {
        if (bold == null) bold = font(c, R.font.inter_bold, Typeface.DEFAULT_BOLD);
        return bold;
    }

    /** Caveat Brush: display lines only. Never body copy. */
    public static Typeface script(Context c) {
        if (script == null) script = font(c, R.font.caveat_brush, Typeface.create("cursive", Typeface.NORMAL));
        return script;
    }

    // ---------- geometry ----------

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(Context c, int color, float radiusDp, int stroke) {
        GradientDrawable d = round(c, color, radiusDp);
        d.setStroke(Math.max(1, dp(c, 1)), stroke);
        return d;
    }

    public static GradientDrawable gradient(Context c, int from, int to, float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** A soft tint of a colour, for chips and status pills. */
    public static int tint(int color, float alpha) {
        return Color.argb((int) (255 * alpha), Color.red(color), Color.green(color), Color.blue(color));
    }

    /** A colour laid over the page, so a tint keeps the same weight on any surface. */
    public static int wash(int color, int surface, float alpha) {
        int r = (int) (Color.red(color) * alpha + Color.red(surface) * (1 - alpha));
        int g = (int) (Color.green(color) * alpha + Color.green(surface) * (1 - alpha));
        int b = (int) (Color.blue(color) * alpha + Color.blue(surface) * (1 - alpha));
        return Color.rgb(r, g, b);
    }

    public static Drawable ripple(Drawable base, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(tint(rippleColor, 0.22f)), base, null);
    }

    // ---------- layout ----------

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static View spacer(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    public static View gap(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, dp)));
        return v;
    }

    public static LinearLayout.LayoutParams full(Context c, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        return lp;
    }

    public static LinearLayout.LayoutParams weighted(int weight) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(HAIR);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, dp(c, 1))));
        return v;
    }

    // ---------- type ----------

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? semibold(c) : regular(c));
        return t;
    }

    /** Screen title. */
    public static TextView title(Context c, String s) {
        TextView t = text(c, s, 21, TEXT, true);
        t.setLetterSpacing(-0.01f);
        t.setLineSpacing(dp(c, 2), 1.15f);
        return t;
    }

    /** Card title. */
    public static TextView heading(Context c, String s) {
        return text(c, s, 14.5f, TEXT, true);
    }

    /** Small uppercase label above a title or a field. */
    public static TextView eyebrow(Context c, String s) {
        TextView t = text(c, s.toUpperCase(java.util.Locale.US), 10, TEXT2, true);
        t.setLetterSpacing(0.09f);
        return t;
    }

    /** The hand-written line: display only, two to five words, never body copy. */
    public static TextView script(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(24);
        t.setTextColor(BRAND);
        t.setTypeface(script(c));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.05f);
        return t;
    }

    public static TextView label(Context c, String s) {
        TextView t = text(c, s.toUpperCase(java.util.Locale.US), 10, TEXT3, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, dp(c, S3), 0, dp(c, S1));
        return t;
    }

    public static TextView hint(Context c, String s) {
        TextView t = text(c, s, 11.5f, TEXT3, false);
        t.setPadding(0, dp(c, S2), 0, 0);
        t.setLineSpacing(dp(c, 3), 1.05f);
        return t;
    }

    public static TextView body(Context c, String s) {
        TextView t = text(c, s, 14, TEXT2, false);
        t.setLineSpacing(dp(c, 4), 1.05f);
        return t;
    }

    /** A status pill: tinted background, coloured text, one line. */
    public static TextView chip(Context c, String s, int tone) {
        TextView t = text(c, s, 11.5f, tone, true);
        t.setBackground(round(c, wash(tone, SURFACE, 0.10f), 999));
        t.setPadding(dp(c, S3), dp(c, 5), dp(c, S3), dp(c, 5));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    public static View dot(Context c, int color, float sizeDp) {
        View v = new View(c);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        v.setBackground(d);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** The mark: a speech bubble with a magnifier on a blue disc. The only drawing in the app. */
    public static ImageView badge(Context c, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageResource(R.drawable.mira_badge);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    // ---------- containers ----------

    /** A padded card with a hairline outline. */
    public static LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setBackground(roundStroke(c, SURFACE, 16, HAIR));
        int p = dp(c, S4);
        l.setPadding(p, dp(c, 14), p, dp(c, 14));
        return l;
    }

    /** A card with a numbered step badge and a title, ready for its content. */
    public static LinearLayout stepCard(Context c, String number, String titleText, String sub) {
        LinearLayout l = card(c);
        LinearLayout head = row(c);
        TextView n = numberBadge(c, number);
        head.addView(n);
        LinearLayout titles = column(c);
        titles.setPadding(dp(c, S2 + 2), 0, 0, 0);
        titles.addView(heading(c, titleText));
        if (sub != null && sub.length() > 0) titles.addView(text(c, sub, 11.5f, TEXT3, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        l.addView(head);
        return l;
    }

    static TextView numberBadge(Context c, String number) {
        TextView n = text(c, number, 10.5f, INK, true);
        n.setBackground(round(c, BRAND, 999));
        n.setGravity(Gravity.CENTER);
        n.setMinWidth(dp(c, 19));
        n.setMinHeight(dp(c, 19));
        n.setPadding(dp(c, S1), dp(c, 1), dp(c, S1), dp(c, 1));
        return n;
    }

    /** A metric: big number over a small caption. */
    public static LinearLayout metric(Context c, String value, String caption) {
        LinearLayout col = column(c);
        col.addView(text(c, value, 22, TEXT, true));
        col.addView(text(c, caption, 11, TEXT3, false));
        return col;
    }

    // ---------- inputs ----------

    public static EditText field(Context c, String value, int lines, boolean secret, boolean numeric) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setTextSize(14);
        e.setTextColor(TEXT);
        e.setTypeface(regular(c));
        e.setHintTextColor(TEXT3);
        e.setBackground(roundStroke(c, SURFACE2, 10, HAIR));
        e.setPadding(dp(c, S3), dp(c, S3 - 2), dp(c, S3), dp(c, S3 - 2));
        e.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER
                : secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (lines > 1) {
            e.setMinLines(lines);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    // ---------- buttons ----------

    public static final int PRIMARY = 0;
    public static final int SUCCESS_STYLE = 1;
    public static final int TONAL = 2;
    public static final int OUTLINE = 3;
    public static final int DANGER_STYLE = 4;
    /** A filled destructive action, for the one control that stops a run. */
    public static final int DANGER_SOLID = 5;

    /** Re-paints an existing button in another style, without rebuilding it. */
    public static void applyStyle(Context c, Button b, int style) {
        int fg = TEXT;
        Drawable bg;
        if (style == PRIMARY || style == SUCCESS_STYLE) {
            // one accent, so the one thing that moves the app forward is the one blue fill
            bg = ripple(round(c, BRAND, 999), Color.WHITE);
            fg = INK;
        } else if (style == DANGER_STYLE) {
            bg = ripple(round(c, wash(DANGER, SURFACE, 0.10f), 999), DANGER);
            fg = DANGER;
        } else if (style == DANGER_SOLID) {
            bg = ripple(round(c, DANGER, 999), Color.WHITE);
            fg = INK;
        } else if (style == TONAL) {
            bg = ripple(roundStroke(c, SURFACE, 999, HAIR), TEXT);
            fg = TEXT;
        } else {
            bg = ripple(roundStroke(c, Color.TRANSPARENT, 999, HAIR), TEXT);
            fg = TEXT2;
        }
        b.setBackground(bg);
        b.setTextColor(fg);
    }

    public static Button button(Context c, String s, int style) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14.5f);
        b.setTypeface(semibold(c));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, S4), dp(c, S2 + 2), dp(c, S4), dp(c, S2 + 2));
        applyStyle(c, b, style);
        return b;
    }

    public static Button primary(Context c, String s) {
        return button(c, s, PRIMARY);
    }

    public static Button ghost(Context c, String s) {
        return button(c, s, TONAL);
    }

    /** A compact button for toolbars and card rows. */
    public static Button small(Context c, String s, int style) {
        Button b = button(c, s, style);
        b.setTextSize(12.5f);
        b.setMinHeight(dp(c, 40));
        b.setPadding(dp(c, S3), dp(c, S1 + 2), dp(c, S3), dp(c, S1 + 2));
        return b;
    }

    /** A button that sits inside the floating panel: still a full 44dp tap target. */
    public static Button panelButton(Context c, String s, int style) {
        Button b = button(c, s, style);
        b.setTextSize(13.5f);
        b.setMinHeight(dp(c, 44));
        b.setMinWidth(dp(c, 96));
        b.setPadding(dp(c, S4), dp(c, S2), dp(c, S4), dp(c, S2));
        return b;
    }

    // ---------- the page ----------

    /** The page: a warm grey sheet, very slightly lit from the top. */
    public static Drawable sky(Context c) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#ECEBE8"), BG});
    }

    // ---------- the signature ----------

    /**
     * "Mira", in the hand-written face, hard against the left edge. The view spans the width and
     * the text starts at the left, so no parent layout can drift it to the right.
     */
    public static TextView brandMark(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(21);
        t.setTextColor(BRAND);
        t.setTypeface(script(c));
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        t.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return t;
    }

    /** The app's mark, bottom left of the setup screen. */
    public static TextView appMark(Context c) {
        return brandMark(c, Brand.MARK);
    }

    /** The panel's mark, bottom left of the floating card. */
    public static TextView panelMark(Context c) {
        return brandMark(c, Brand.MARK);
    }

    // ---------- foldable sections ----------

    /** Told when a section folds or unfolds, so the screen can remember the state. */
    public interface OnFold {
        void onFold(String id, boolean open);
    }

    /** A card that folds its body away, with the number, the title and a chevron on the right. */
    public static final class Section {
        public final LinearLayout card;
        /** The header row. A screen may add its own control to the right of it. */
        public final LinearLayout head;
        /** The slot before the chevron, for a screen's own header control. */
        public final LinearLayout extra;
        /** Everything that folds away goes in here. */
        public final LinearLayout body;
        private final Chevron chevron;
        private final String id;
        private boolean open;
        private OnFold onFold;

        Section(Context c, String id, String number, String titleText, String sub, boolean open) {
            this.id = id;
            this.open = open;
            card = column(c);
            card.setBackground(roundStroke(c, SURFACE, 15, HAIR));
            int p = dp(c, S3 + 2);
            card.setPadding(p, dp(c, S2), p, dp(c, S2));

            head = row(c);
            head.setPadding(0, dp(c, S1 + 2), 0, dp(c, S1 + 2));
            head.setMinimumHeight(dp(c, 40));
            if (number != null && number.length() > 0) {
                TextView n = numberBadge(c, number);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                nlp.gravity = Gravity.CENTER_VERTICAL;
                head.addView(n, nlp);
            }

            LinearLayout titles = column(c);
            titles.setPadding(dp(c, S2 + 1), 0, 0, 0);
            TextView titleView = heading(c, titleText);
            titleView.setMaxLines(2);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titles.addView(titleView);
            if (sub != null && sub.length() > 0) {
                TextView subView = text(c, sub, 11.5f, TEXT3, false);
                subView.setLineSpacing(dp(c, 2), 1.05f);
                titles.addView(subView);
            }
            head.addView(titles, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            extra = row(c);
            head.addView(extra);

            chevron = new Chevron(c);
            LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(dp(c, 18), dp(c, 18));
            chp.gravity = Gravity.CENTER_VERTICAL;
            chp.leftMargin = dp(c, S1);
            head.addView(chevron, chp);

            head.setBackground(ripple(round(c, Color.TRANSPARENT, 12), TEXT));
            head.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    toggle();
                }
            });
            card.addView(head);

            body = column(c);
            body.setPadding(0, dp(c, S1), 0, dp(c, S2));
            card.addView(body);

            apply(open, false);
        }

        public Section onFold(OnFold listener) {
            this.onFold = listener;
            return this;
        }

        public boolean isOpen() {
            return open;
        }

        public void toggle() {
            apply(!open, true);
            if (onFold != null) onFold.onFold(id, open);
        }

        void apply(boolean nowOpen, boolean animate) {
            open = nowOpen;
            chevron.setOpen(nowOpen, animate);
            body.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
        }
    }

    public static Section section(Context c, String id, String number, String titleText, String sub,
                                  boolean open) {
        return new Section(c, id, number, titleText, sub, open);
    }

    /** A small chevron: points down while its section is open, right while it is folded. */
    static final class Chevron extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Chevron(Context c) {
            super(c);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(c, 1.7f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(BRAND);
        }

        void setOpen(boolean open, boolean animate) {
            float to = open ? 0f : -90f;
            if (animate) {
                animate().rotation(to).setDuration(160).start();
            } else {
                animate().cancel();
                setRotation(to);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float half = Math.min(w, h) * 0.26f;
            float drop = half * 0.62f;
            path.reset();
            path.moveTo(cx - half, cy - drop / 2f);
            path.lineTo(cx, cy + drop / 2f);
            path.lineTo(cx + half, cy - drop / 2f);
            canvas.drawPath(path, paint);
        }
    }
}
