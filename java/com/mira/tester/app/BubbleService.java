package com.mira.tester.app;

import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The floating controller: a progress dot over the app under test that expands into
 * Start / Stop / Continue, Settings, Persona, Get report, Read check and the debug log.
 */
public class BubbleService extends Service {

    private static BubbleService instance;

    /**
     * Why the bubble did not start, in words a person can act on, or "".
     *
     * "The app will not open" and "the bubble died" used to look identical from the outside: the launcher shows
     * nothing either way. The start screen now says which one it was.
     */
    public static volatile String startFailure = "";

    /** The bubble and its panel, so the input lookup can get the panel out of the way. */
    public static boolean collapseIfExpanded() {
        BubbleService s = instance;
        if (s == null || !s.expanded) return false;
        s.collapse();
        return true;
    }

    /**
     * Puts the panel back if it was collapsed and the read did not recover. Collapsing is only ever done to
     * clear the view; when it leaves Mira reading an empty tree, the panel goes back and stays.
     */
    public static boolean restorePanel() {
        BubbleService s = instance;
        if (s == null || s.expanded) return false;
        s.expand();
        return true;
    }

    public static boolean panelExpanded() {
        BubbleService s = instance;
        return s != null && s.expanded;
    }

    private WindowManager wm;
    private BubbleView bubble;
    private LinearLayout card;
    private WindowManager.LayoutParams bp, cp;
    private TextView statusText;
    /** The last three actions, shown when a run stops or pauses, so a person sees what led to it. */
    private TextView actionsText;
    /** Skips the scripted step Mira is stuck on. Only shown when there is such a step. */
    private Button skipBtn;
    private Button primary, reportBtn, pauseBtn;
    private View stateDot, progressTrack, progressFill, progressRest;
    private int primaryStyle = -1;

    private static android.graphics.drawable.GradientDrawable oval(int color) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }
    private boolean expanded = false;
    private boolean dragging = false;
    private int downRawX, downRawY, downX, downY;
    private final Handler h = new Handler(Looper.getMainLooper());
    private MiraRun.State lastState = MiraRun.State.IDLE;

    private final Runnable uiRefresh = new Runnable() {
        public void run() {
            // MiraRun fires from the engine thread, so hop to the UI thread before touching views
            h.post(new Runnable() {
                public void run() {
                    // A view can be gone by the time this runs - Stop removes the card - and a throw on the UI
                    // thread is a crash. Refreshing the panel is never worth crashing the app for.
                    try {
                        refreshUi();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
    };

    private final Runnable tick = new Runnable() {
        public void run() {
            try {
                refreshUi();
            } catch (Throwable ignored) {
                // the card can be gone while a tick is in flight; a clock is not worth a crash
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        // The bubble is a convenience, and it is a foreground service: a failure here must not crash the app,
        // and it must not leave a sticky service restarting into the same failure. Stop cleanly instead.
        try {
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (!Settings.canDrawOverlays(this)) {
                stopSelf();
                return;
            }
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(Notify.ONGOING, Notify.ongoing(this, "Tap the dot to start a test."),
                            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } else {
                    startForeground(Notify.ONGOING, Notify.ongoing(this, "Tap the dot to start a test."));
                }
            } catch (Exception ignored) {
            }
            buildBubble();
            buildCard();
            showBubble();
            MiraRun.I.addListener(uiRefresh);
        } catch (Throwable t) {
            CrashLog.write(this, t);
            startFailure = "The bubble did not start (" + t.getClass().getSimpleName()
                    + "). The app still works: open it and press Start from here.";
            try {
                stopSelf();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Not sticky: a service that crashes on restart would loop forever, and a crash loop looks to the person
        // holding the phone like an app that will not open at all. Better a bubble that does not come back than
        // a launcher that cannot start.
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        MiraRun.I.removeListener(uiRefresh);
        h.removeCallbacks(tick);
        try {
            if (bubble != null) wm.removeView(bubble);
        } catch (Exception ignored) {
        }
        try {
            if (card != null) wm.removeView(card);
        } catch (Exception ignored) {
        }
        bubble = null;
        card = null;
        super.onDestroy();
    }

    // ---------- views ----------

    /** True on a small phone or at a large font scale: side-by-side controls stop fitting. */
    private boolean narrow() {
        float fontScale = getResources().getConfiguration().fontScale;
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        return fontScale >= 1.2f || widthDp < 340;
    }

    private int savedX() {
        int x = Store.prefs(this).getInt("bubbleX", -1);
        if (x < 0) x = getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 72);
        return x;
    }

    private int savedY() {
        int y = Store.prefs(this).getInt("bubbleY", -1);
        if (y < 0) y = getResources().getDisplayMetrics().heightPixels / 2;
        return y;
    }

    private void buildBubble() {
        bubble = new BubbleView(this);
        bubble.setElevation(UiKit.dp(this, 8));
        bubble.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                return drag(v, e, true);
            }
        });
        bp = new WindowManager.LayoutParams(UiKit.dp(this, 60), UiKit.dp(this, 60),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = savedX();
        bp.y = savedY();
    }

    private void buildCard() {
        card = UiKit.column(this);
        card.setBackground(UiKit.roundStroke(this, UiKit.SURFACE, 18, UiKit.HAIR));
        int p = UiKit.dp(this, UiKit.S4);
        card.setPadding(p, UiKit.dp(this, UiKit.S3 + 1), p, UiKit.dp(this, UiKit.S3));
        card.setElevation(UiKit.dp(this, 14));

        // header: the mark, the name in the hand-written face, the state dot and the collapse
        LinearLayout head = UiKit.row(this);
        head.addView(UiKit.badge(this, 22));
        LinearLayout nameCol = UiKit.column(this);
        nameCol.setPadding(UiKit.dp(this, UiKit.S2), 0, 0, 0);
        TextView panelName = UiKit.script(this, "Mira");
        panelName.setTextSize(19);
        panelName.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        nameCol.addView(panelName);
        head.addView(nameCol);
        head.addView(UiKit.spacer(this));
        stateDot = UiKit.dot(this, UiKit.BRAND, 8);
        head.addView(stateDot);
        Button collapse = UiKit.small(this, "–", UiKit.TONAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40));
        clp.leftMargin = UiKit.dp(this, UiKit.S2);
        collapse.setTextSize(16);
        collapse.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                collapse();
            }
        });
        head.addView(collapse, clp);
        head.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                return drag(card, e, false);
            }
        });
        card.addView(head);

        // status
        statusText = UiKit.text(this, "Ready", 14, UiKit.TEXT, false);
        statusText.setLineSpacing(UiKit.dp(this, 2), 1.05f);
        statusText.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        card.addView(statusText);

        actionsText = UiKit.text(this, "", 12.5f, UiKit.TEXT2, false);
        actionsText.setLineSpacing(UiKit.dp(this, 2), 1.05f);
        actionsText.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        actionsText.setVisibility(View.GONE);
        card.addView(actionsText);

        // progress track
        LinearLayout track = UiKit.row(this);
        track.setBackground(UiKit.round(this, UiKit.SURFACE3, 999));
        progressTrack = track;
        progressFill = new View(this);
        progressFill.setBackground(UiKit.round(this, UiKit.BRAND, 999));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 4), 0.001f);
        track.addView(progressFill, flp);
        progressRest = new View(this);
        track.addView(progressRest, new LinearLayout.LayoutParams(0, UiKit.dp(this, 4), 0.999f));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this, 4));
        tlp.topMargin = UiKit.dp(this, UiKit.S3);
        card.addView(track, tlp);

        primary = UiKit.panelButton(this, "Start test", UiKit.PRIMARY);
        primary.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                onPrimary();
            }
        });
        card.addView(primary, UiKit.full(this, UiKit.S3));

        // One job: skip the step Mira is stuck on. It only exists when a scripted run has a step in front of it.
        skipBtn = UiKit.panelButton(this, "Skip this step", UiKit.TONAL);
        skipBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                MiraRun.I.skipStep();
                refreshUi();
            }
        });
        skipBtn.setVisibility(View.GONE);
        card.addView(skipBtn, UiKit.full(this, UiKit.S2));

        // Pause only means something while a run is going, so it appears then and disappears after.
        pauseBtn = UiKit.panelButton(this, "Pause", UiKit.TONAL);
        pauseBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (MiraRun.I.paused()) MiraRun.I.unpause();
                else MiraRun.I.pause();
                refreshUi();
            }
        });
        card.addView(pauseBtn, UiKit.full(this, UiKit.S2));

        reportBtn = UiKit.panelButton(this, "Get report", UiKit.TONAL);
        reportBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openReport();
            }
        });
        Button settings = UiKit.button(this, "Settings", UiKit.TONAL);
        settings.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openSetup(null);
            }
        });
        // In the chatbot tester this opens the persona. In the app tester there is no persona, so it is the
        // steps he wrote, which live on the same settings screen.
        final boolean lensApp = Flavor.isLens(this);
        Button personaBtn = UiKit.button(this, lensApp ? "Steps" : "Persona", UiKit.OUTLINE);
        personaBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openSetup(lensApp ? null : "persona");
            }
        });
        Button readCheck = UiKit.button(this, "Read check", UiKit.OUTLINE);
        readCheck.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                readCheck();
            }
        });
        Button logBtn = UiKit.button(this, "Debug log", UiKit.OUTLINE);
        logBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(BubbleService.this, LogActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                collapse();
            }
        });
        Button newTest = UiKit.button(this, "New test", UiKit.OUTLINE);
        newTest.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                MiraRun.I.reset();
                refreshUi();
                Toast.makeText(BubbleService.this, "chat".equals(MiraRun.I.mode())
                                ? "Cleared. Open your chatbot app and press Start."
                                : "Cleared. Open the app you want tested and press Start.",
                        Toast.LENGTH_SHORT).show();
            }
        });

        // Two to a row on a normal phone. At a large font scale the panel goes one per row, so no
        // label is squeezed into a half-width button.
        if (narrow()) {
            card.addView(reportBtn, UiKit.full(this, UiKit.S2));
            card.addView(settings, UiKit.full(this, UiKit.S2));
            card.addView(personaBtn, UiKit.full(this, UiKit.S2));
            card.addView(readCheck, UiKit.full(this, UiKit.S2));
            card.addView(logBtn, UiKit.full(this, UiKit.S2));
            card.addView(newTest, UiKit.full(this, UiKit.S2));
        } else {
            LinearLayout row1 = UiKit.row(this);
            row1.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
            row1.addView(reportBtn, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams sm = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            sm.leftMargin = UiKit.dp(this, UiKit.S2);
            row1.addView(settings, sm);
            card.addView(row1);

            LinearLayout row2 = UiKit.row(this);
            row2.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
            row2.addView(personaBtn, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rm = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            rm.leftMargin = UiKit.dp(this, UiKit.S2);
            row2.addView(readCheck, rm);
            card.addView(row2);

            LinearLayout row3 = UiKit.row(this);
            row3.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
            row3.addView(logBtn, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams nm = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            nm.leftMargin = UiKit.dp(this, UiKit.S2);
            row3.addView(newTest, nm);
            card.addView(row3);
        }

        Button close = UiKit.button(this, "Hide bubble", UiKit.OUTLINE);
        close.setTextSize(12);
        close.setMinHeight(UiKit.dp(this, 34));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                stopSelf();
            }
        });
        card.addView(close, UiKit.full(this, UiKit.S3));

        // the signature, hard left at the bottom of the panel
        TextView foot = UiKit.panelMark(this);
        foot.setPadding(UiKit.dp(this, 2), UiKit.dp(this, UiKit.S2), 0, 0);
        card.addView(foot);

        cp = new WindowManager.LayoutParams(UiKit.dp(this, 300), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        cp.gravity = Gravity.TOP | Gravity.START;
    }

    // ---------- show / hide ----------

    private void showBubble() {
        expanded = false;
        try {
            if (card != null && card.getParent() != null) wm.removeView(card);
        } catch (Exception ignored) {
        }
        try {
            if (bubble.getParent() == null) wm.addView(bubble, bp);
        } catch (Exception e) {
            Toast.makeText(this, "Could not show the bubble: " + e.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    private void expand() {
        expanded = true;
        try {
            if (bubble.getParent() != null) wm.removeView(bubble);
        } catch (Exception ignored) {
        }
        cp.x = clampX(bp.x);
        cp.y = clampY(bp.y);
        refreshUi();
        try {
            if (card.getParent() == null) wm.addView(card, cp);
        } catch (Exception ignored) {
        }
    }

    private void collapse() {
        expanded = false;
        try {
            if (card != null && card.getParent() != null) wm.removeView(card);
        } catch (Exception ignored) {
        }
        try {
            if (bubble.getParent() == null) wm.addView(bubble, bp);
        } catch (Exception ignored) {
        }
    }

    private int clampX(int x) {
        int w = getResources().getDisplayMetrics().widthPixels;
        int cardW = UiKit.dp(this, 252);
        int max = Math.max(0, w - cardW - UiKit.dp(this, 4));
        return Math.max(UiKit.dp(this, 4), Math.min(max, x));
    }

    private int clampY(int y) {
        int h = getResources().getDisplayMetrics().heightPixels;
        return Math.max(UiKit.dp(this, 30), Math.min(h - UiKit.dp(this, 400), y));
    }

    // ---------- dragging ----------

    private boolean drag(View v, MotionEvent e, boolean tapToExpand) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = false;
                downRawX = (int) e.getRawX();
                downRawY = (int) e.getRawY();
                downX = expanded ? cp.x : bp.x;
                downY = expanded ? cp.y : bp.y;
                return true;
            case MotionEvent.ACTION_MOVE: {
                int dx = (int) e.getRawX() - downRawX;
                int dy = (int) e.getRawY() - downRawY;
                if (Math.abs(dx) > UiKit.dp(this, 6) || Math.abs(dy) > UiKit.dp(this, 6)) dragging = true;
                if (dragging) {
                    if (expanded) {
                        cp.x = Math.max(0, downX + dx);
                        cp.y = Math.max(0, downY + dy);
                        try {
                            wm.updateViewLayout(card, cp);
                        } catch (Exception ignored) {
                        }
                    } else {
                        bp.x = Math.max(0, downX + dx);
                        bp.y = Math.max(0, downY + dy);
                        try {
                            wm.updateViewLayout(bubble, bp);
                        } catch (Exception ignored) {
                        }
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (!dragging && tapToExpand) {
                    expand();
                } else if (dragging) {
                    snap();
                }
                return true;
        }
        return false;
    }

    private void snap() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int margin = UiKit.dp(this, 6);
        if (expanded) {
            cp.x = cp.x + UiKit.dp(this, 252) / 2 > w / 2
                    ? Math.max(margin, w - UiKit.dp(this, 252) - margin) : margin;
            try {
                wm.updateViewLayout(card, cp);
            } catch (Exception ignored) {
            }
            Store.prefs(this).edit().putInt("bubbleX", cp.x).putInt("bubbleY", cp.y).apply();
        } else {
            bp.x = bp.x + UiKit.dp(this, 30) > w / 2 ? Math.max(margin, w - UiKit.dp(this, 60) - margin) : margin;
            try {
                wm.updateViewLayout(bubble, bp);
            } catch (Exception ignored) {
            }
            Store.prefs(this).edit().putInt("bubbleX", bp.x).putInt("bubbleY", bp.y).apply();
        }
    }

    // ---------- actions ----------

    private void onPrimary() {
        MiraRun.State s = MiraRun.I.state();
        if (s == MiraRun.State.RUNNING && MiraRun.I.paused()) {
            // The run is waiting for the person to take the app somewhere it could not reach.
            MiraRun.I.unpause();
            refreshUi();
            return;
        }
        if (s == MiraRun.State.RUNNING) {
            MiraRun.I.stop();
            refreshUi();
            return;
        }
        // "Continue" and "Try again" carry on with the map; a run that saw nothing starts fresh instead.
        boolean cont = (s == MiraRun.State.DONE && MiraRun.I.canContinue()) || s == MiraRun.State.ERROR;
        MiraRun.I.start(this, cont);
        refreshUi();
        if (MiraRun.I.state() == MiraRun.State.RUNNING) {
            h.postDelayed(new Runnable() {
                public void run() {
                    if (expanded) collapse();
                }
            }, 900);
        } else if (MiraRun.I.lastError().length() > 0) {
            Toast.makeText(this, MiraRun.I.lastError(), Toast.LENGTH_LONG).show();
        }
    }

    private void openReport() {
        String r = MiraRun.I.report();
        if (r == null || r.length() == 0) {
            Toast.makeText(this, "No report yet. Run a test first.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, ReportActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        collapse();
    }

    private void openSetup(String focus) {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (focus != null) i.putExtra("focus", focus);
        startActivity(i);
    }

    /** Shows what Mira can actually read on the screen behind the bubble. */
    private void readCheck() {
        MiraService svc = MiraService.get();
        if (svc == null) {
            Toast.makeText(this, "Accessibility service is off.", Toast.LENGTH_LONG).show();
            return;
        }
        String fg = svc.foregroundPackage();
        if (fg == null || fg.equals(getPackageName())) {
            Toast.makeText(this, Flavor.isLens(this)
                    ? "Open the app you want tested first, then tap Read check."
                    : "Open your chatbot app first, then tap Read check.", Toast.LENGTH_LONG).show();
            return;
        }
        svc.setTargetPackage(fg);
        try {
            java.util.List<String> lines = com.mira.tester.core.ScreenModel.lines(svc.screenRoot());
            StringBuilder b = new StringBuilder();
            b.append("App: ").append(fg).append("\n\n");
            b.append("Message box: ").append(com.mira.tester.core.ScreenModel.input(svc.screenRoot()) != null
                    ? "found" : "NOT found").append("\n");
            b.append("Options: ").append(com.mira.tester.core.ScreenModel.options(svc.screenRoot(),
                    svc.screenHeight())).append("\n\n");
            // the exact controls and their nodes: this is what settles a screen whose buttons are missed
            java.util.List<com.mira.tester.core.UiNode> controls =
                    new java.util.ArrayList<com.mira.tester.core.UiNode>();
            com.mira.tester.core.ScreenModel.collectControls(svc.screenRoot(), controls);
            b.append("Tappable controls (").append(controls.size()).append("):\n");
            for (int i = 0; i < Math.min(20, controls.size()); i++) {
                com.mira.tester.core.UiNode n = controls.get(i);
                int[] bo = n.bounds();
                b.append("· ").append(n.cls())
                        .append(" text=\"").append(com.mira.tester.core.ScreenModel.label(n)).append("\"")
                        .append(" desc=\"").append(n.desc() == null ? "" : n.desc().trim()).append("\"")
                        .append(" visible=").append(n.visible())
                        .append(" bounds=[").append(bo[0]).append(",").append(bo[1]).append(",")
                        .append(bo[2]).append(",").append(bo[3]).append("]\n");
            }
            b.append("\n");
            b.append("Text Mira can read (").append(lines.size()).append(" lines):\n\n");
            for (int i = 0; i < Math.min(80, lines.size()); i++) {
                b.append("· ").append(lines.get(i)).append("\n");
            }
            if (lines.isEmpty()) {
                b.append("Nothing readable. This app may not expose its screen text to accessibility, which means "
                        + "Mira can't test it.");
            }
            ReportActivity.showText(this, "What Mira can read", b.toString());
            collapse();
        } catch (Exception e) {
            Toast.makeText(this, "Read check failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------- ui state ----------

    /**
     * Stop must be the safest action in the app, never the most dangerous one.
     *
     * It runs on the UI thread and only sets flags and a status line, but the status line is read by the panel
     * and the report writer at the same moment, so nothing in it is allowed to throw: a stop that crashes is
     * worse than a stop that takes a moment.
     */
    private void refreshUi() {
        if (statusText == null) return;
        MiraRun.State s = MiraRun.I.state();
        String status = MiraRun.I.status();
        if (s == MiraRun.State.ERROR && MiraRun.I.lastError().length() > 0) status = MiraRun.I.lastError();
        statusText.setText(status);

        boolean settled = s == MiraRun.State.DONE || s == MiraRun.State.ERROR || MiraRun.I.paused();
        java.util.List<String> recent = MiraRun.I.recentActions();
        if (settled && !recent.isEmpty()) {
            StringBuilder trail = new StringBuilder("Last three things Mira did:");
            for (String line : recent) trail.append("\n\u00b7 ").append(line);
            actionsText.setText(trail.toString());
            actionsText.setVisibility(View.VISIBLE);
        } else {
            actionsText.setVisibility(View.GONE);
        }
        if (skipBtn != null) skipBtn.setVisibility(MiraRun.I.canSkip() ? View.VISIBLE : View.GONE);

        String mode = s == MiraRun.State.IDLE ? Store.mode(this) : MiraRun.I.mode();
        String startLabel = "chat".equals(mode) ? "Start test"
                : "script".equals(mode) ? "Run my steps" : "Start exploring";
        if (s == MiraRun.State.RUNNING) primary.setText(MiraRun.I.paused() ? "Continue" : "Stop");
        else if (s == MiraRun.State.DONE) primary.setText(MiraRun.I.canContinue() ? "Continue" : "New test");
        else if (s == MiraRun.State.ERROR) primary.setText("Try again");
        else primary.setText(startLabel);
        if (pauseBtn != null) {
            boolean running = s == MiraRun.State.RUNNING;
            // One button does one job: while the run waits for a person the primary button is Continue, so a
            // second "Resume" beside it was two names for the same thing.
            pauseBtn.setVisibility(running && !MiraRun.I.paused() ? View.VISIBLE : View.GONE);
            pauseBtn.setText("Pause");
        }
        int style = s == MiraRun.State.RUNNING ? UiKit.DANGER_SOLID
                : s == MiraRun.State.DONE ? UiKit.PRIMARY
                : s == MiraRun.State.ERROR ? UiKit.PRIMARY : UiKit.SUCCESS_STYLE;
        if (style != primaryStyle) {
            UiKit.applyStyle(this, primary, style);
            primaryStyle = style;
        }

        int tone = s == MiraRun.State.RUNNING ? UiKit.BRAND : s == MiraRun.State.DONE ? UiKit.SUCCESS
                : s == MiraRun.State.ERROR ? UiKit.WARN : UiKit.SUCCESS;
        if (stateDot != null) stateDot.setBackground(oval(tone));

        float prog = s == MiraRun.State.RUNNING ? MiraRun.I.progress()
                : s == MiraRun.State.DONE ? 1f : 0f;
        if (progressTrack != null) {
            progressTrack.setVisibility(prog > 0f ? View.VISIBLE : View.GONE);
            if (prog > 0f) {
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 4),
                        Math.max(0.001f, prog));
                progressFill.setLayoutParams(flp);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 4),
                        Math.max(0.001f, 1f - prog));
                progressRest.setLayoutParams(rlp);
                progressFill.setBackground(UiKit.round(this, tone, 999));
            }
        }

        boolean hasReport = MiraRun.I.report() != null && MiraRun.I.report().length() > 0;
        reportBtn.setEnabled(hasReport);
        reportBtn.setAlpha(hasReport ? 1f : 0.45f);

        if (bubble != null) {
            boolean running = s == MiraRun.State.RUNNING;
            String label = running ? MiraRun.I.turnLabel() : "M";
            int accent = running ? UiKit.BLUE : s == MiraRun.State.DONE ? UiKit.GREEN
                    : s == MiraRun.State.ERROR ? UiKit.RED : UiKit.AMBER;
            bubble.setState(running ? MiraRun.I.progress() : 0f, label, accent, running);
        }

        if ((s == MiraRun.State.DONE || s == MiraRun.State.ERROR) && lastState == MiraRun.State.RUNNING) {
            if (!expanded) expand();
        }
        lastState = s;

        h.removeCallbacks(tick);
        if (s == MiraRun.State.RUNNING) h.postDelayed(tick, 1000);
    }
}
