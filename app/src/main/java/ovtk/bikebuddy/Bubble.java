package ovtk.bikebuddy;

import android.Manifest;
import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The floating button. Tap: quick panel (readings that double as buttons, the quick actions and
 * a swipe away the app shortcuts, the Ki charging switches, the payment QR). Hold: Circle to Search. Drag: move; it snaps to the nearer screen edge.
 * Main-thread only.
 */
final class Bubble {
    private final Context c;
    private final WindowManager wm;
    // The button's window is larger than the button by `pad` on every side: room for its shadow.
    private final int pad;
    private int size;
    // Left alone for a few seconds the button fades to the transparency chosen in settings.
    private boolean dim;
    private final Runnable dimLater = () -> {
        dim = true;
        setGhost(this.ghost);
    };

    private FrameLayout bub;
    private Ring ring;
    private TextView t1, t2;
    private WindowManager.LayoutParams lp;
    private View panel;
    // The panel's three readings (RAM, battery, GPS): the figure, its gauge, the line under it.
    private TextView[] statVal, statSub;
    private Meter[] meter;
    private boolean cleaning;
    // The panel's Ki charging switches; each is null when the kernel lacks that switch.
    private Tog togBypass, togFast;
    // The quick actions on show (null where turned off), and the one whose view is open (or -1):
    // the calculator or the help. That view takes the place of the sections in `below`.
    private QaCell[] qa;
    private int tool = -1;
    private FrameLayout toolHost;
    private List<View> below;
    private WindowManager.LayoutParams plp;
    // The brightness asked for while root is still setting it; null when nothing is pending.
    private Boolean brightWant;
    private boolean shown, screenOn = true;
    private long closedAt;

    private final BroadcastReceiver scr = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent i) {
            screenOn = Intent.ACTION_SCREEN_ON.equals(i.getAction());
            App.ui.removeCallbacks(tick);
            if (screenOn) App.ui.post(tick);
            else closePanel();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!shown || !screenOn) return;
            refresh();
            App.ui.postDelayed(this, panel != null ? 1500 : 5000);
        }
    };

    private final Runnable unghost = () -> setGhost(false);

    Bubble(Context c) {
        this.c = c;
        this.wm = c.getSystemService(WindowManager.class);
        this.pad = Ui.dp(c, 8);
    }

    /** Applies a changed size or transparency to the button on screen, if there is one. */
    static void restyleLive() {
        if (live != null) live.restyle();
    }

    private void wake() {
        App.ui.removeCallbacks(dimLater);
        if (dim) {
            dim = false;
            setGhost(ghost);
        }
    }

    private void restLater() {
        App.ui.removeCallbacks(dimLater);
        if (panel == null) App.ui.postDelayed(dimLater, 3000);
    }

    /** Rebuilds the button after a light/dark switch so it picks up the other scheme. */
    void restyle() {
        if (!shown) return;
        hide();
        show();
    }

    private Rect screen() {
        return wm.getCurrentWindowMetrics().getBounds();
    }

    void show() {
        if (shown) return;
        // A round floating action button: primary container, fully rounded, level-3 shadow (it
        // sits on other apps' content, where tone alone would not separate it). The ring along
        // its edge is a gauge of the RAM in use.
        final int dia = Cfg.BUBBLE_DP[Cfg.bubbleSize()];
        final float k = dia / 56f; // the text is drawn for the 56dp button and scaled with it
        size = Ui.dp(c, dia) + 2 * pad;
        bub = new FrameLayout(c);
        bub.setPadding(pad, pad, pad, pad);
        bub.setClipToPadding(false);
        bub.setContentDescription("Nút ảo Bike Buddy");
        FrameLayout fab = new FrameLayout(c);
        fab.setBackground(Ui.shape(c, Dyn.col(c, R.color.primary_container), Ui.R_FULL));
        fab.setElevation(Ui.dp(c, 6));
        int fabInk = Dyn.col(c, R.color.on_primary_container);
        ring = new Ring(c, fabInk);
        fab.addView(ring, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        // Sized in dp, not sp: the circle does not grow with the system font size.
        t1 = Ui.text(c, "", Ui.LABEL_L, fabInk);
        t2 = Ui.text(c, "", Ui.LABEL_S, fabInk);
        fixed(t1, 14 * k, 16 * k);
        fixed(t2, 10 * k, 12 * k);
        LinearLayout lines = Ui.column(c);
        lines.setGravity(Gravity.CENTER);
        lines.addView(t1);
        lines.addView(t2);
        fab.addView(lines, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        bub.addView(fab, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        lp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        Rect s = screen();
        lp.x = Cfg.cfg().getInt("bx", s.width() - size);
        lp.y = Cfg.cfg().getInt("by", s.height() / 3);
        // Back onto its edge: the saved position was for whatever size the button had then.
        lp.x = lp.x + size / 2 < s.width() / 2 ? 0 : s.width() - size;
        clamp();
        bub.setOnTouchListener(new Drag());
        try {
            wm.addView(bub, lp);
        } catch (Throwable t) {
            bub = null;
            return;
        }
        shown = true;
        live = this;
        dim = false;
        ghost = false;
        if (covered) setGhost(false);
        restLater();

        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(scr, f, Context.RECEIVER_NOT_EXPORTED);
        else c.registerReceiver(scr, f);
        App.ui.post(tick);
    }

    void hide() {
        if (!shown) return;
        shown = false;
        if (live == this) live = null;
        App.ui.removeCallbacks(dimLater);
        App.ui.removeCallbacks(tick);
        App.ui.removeCallbacks(unghost);
        App.ui.removeCallbacks(ctsWatch);
        closePanel();
        try {
            c.unregisterReceiver(scr);
        } catch (Throwable ignored) { }
        try {
            wm.removeView(bub);
        } catch (Throwable ignored) { }
        bub = null;
    }

    private void fixed(TextView t, float sizeDp, float lineDp) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        t.setLineHeight(Ui.dp(c, lineDp));
        t.setLetterSpacing(0);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(1);
    }

    /** The gauge on the button: a track just inside its edge, filled clockwise from the top. */
    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final int color;
        private final float stroke, inset;
        private float level;

        Ring(Context c, int color) {
            super(c);
            this.color = color;
            stroke = Ui.dp(c, 3);
            inset = Ui.dp(c, 3.5f) + stroke / 2;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void setLevel(float v) {
            v = Math.max(0, Math.min(1, v));
            if (v == level) return;
            level = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            box.set(inset, inset, getWidth() - inset, getHeight() - inset);
            paint.setColor(Ui.alpha(color, 0.16f));
            cv.drawOval(box, paint);
            paint.setColor(color);
            if (level > 0) cv.drawArc(box, -90, 360 * level, false, paint);
        }
    }

    /**
     * A 4dp gauge on a reading: one continuous bar, or a row of steps (signal-strength style)
     * when {@code steps} is set.
     */
    private static final class Meter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int steps, track;
        private final float gap;
        private float level;
        private int color;

        Meter(Context c, int steps) {
            super(c);
            this.steps = steps;
            track = Ui.alpha(Dyn.col(c, R.color.on_surface), 0.12f);
            gap = Ui.dp(c, 3);
        }

        void set(float v, int color) {
            v = Math.max(0, Math.min(1, v));
            if (v == level && color == this.color) return;
            level = v;
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            if (steps == 0) {
                paint.setColor(track);
                cv.drawRoundRect(0, 0, w, h, r, r, paint);
                if (level > 0) {
                    paint.setColor(color);
                    cv.drawRoundRect(0, 0, Math.max(h, w * level), h, r, r, paint);
                }
                return;
            }
            float sw = (w - gap * (steps - 1)) / steps;
            int lit = Math.round(level * steps);
            for (int i = 0; i < steps; i++) {
                float x = i * (sw + gap);
                paint.setColor(i < lit ? color : track);
                cv.drawRoundRect(x, 0, x + sw, h, r, r, paint);
            }
        }
    }

    private void clamp() {
        Rect s = screen();
        lp.x = Math.max(0, Math.min(lp.x, s.width() - size));
        lp.y = Math.max(Ui.dp(c, 28), Math.min(lp.y, s.height() - size - Ui.dp(c, 28)));
    }

    private final class Drag implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(c).getScaledTouchSlop();
        private float downX, downY;
        private int startX, startY;
        private boolean moved, longFired;
        private final Runnable longPress = () -> {
            if (moved || !shown) return;
            longFired = true;
            bub.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            circle();
        };

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    moved = false;
                    longFired = false;
                    wake();
                    if (Cfg.holdCts()) App.ui.postDelayed(longPress, 450);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moved && Math.hypot(dx, dy) > slop) {
                        moved = true;
                        App.ui.removeCallbacks(longPress);
                        closePanel();
                    }
                    if (moved && !longFired) {
                        lp.x = startX + (int) dx;
                        lp.y = startY + (int) dy;
                        clamp();
                        wm.updateViewLayout(bub, lp);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    App.ui.removeCallbacks(longPress);
                    restLater();
                    if (longFired) return true;
                    if (moved) {
                        Rect s = screen();
                        lp.x = lp.x + size / 2 < s.width() / 2 ? 0 : s.width() - size;
                        clamp();
                        wm.updateViewLayout(bub, lp);
                        Cfg.cfg().edit().putInt("bx", lp.x).putInt("by", lp.y).apply();
                    } else if (panel != null) {
                        closePanel();
                    } else if (SystemClock.uptimeMillis() - closedAt > 300) {
                        // (An outside-tap on the button itself just closed the panel: stay closed.)
                        openPanel();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    App.ui.removeCallbacks(longPress);
                    restLater();
                    return true;
                default:
                    return false;
            }
        }
    }

    /** The button that is on screen now, if any; and whether a full-screen view wants it gone. */
    private static Bubble live;
    private static boolean covered;
    private boolean ghost;

    /** A screen that must be seen whole (the QR view) hides the button while it is in front. */
    static void cover(boolean on) {
        covered = on;
        if (live != null) {
            if (on) live.closePanel();
            live.setGhost(live.ghost);
        }
    }

    /** Invisible and click-through, so Circle to Search captures the screen without the button. */
    private void setGhost(boolean on) {
        if (!shown) return;
        ghost = on;
        boolean hide = on || covered;
        lp.alpha = hide ? 0f : 1f;
        // The idle fade is on the view, not the window: the system stops delivering touches
        // to an overlay window that is mostly transparent, and the button must stay tappable.
        bub.animate().alpha(dim ? Cfg.BUBBLE_IDLE[Cfg.bubbleIdle()] : 1f).setDuration(Ui.M_SHORT)
                .setInterpolator(Ui.EASE).start();
        if (hide) lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try {
            wm.updateViewLayout(bub, lp);
        } catch (Throwable ignored) { }
    }

    private void circle() {
        closePanel();
        setGhost(true);
        App.ui.removeCallbacks(unghost);
        App.ui.removeCallbacks(ctsWatch);
        ctsSince = System.currentTimeMillis();
        ctsSeen = false;
        App.ui.postDelayed(ctsWatch, 800);
        new Thread(() -> App.toast(Cts.trigger(c))).start();
    }

    // The button stays hidden for as long as Circle to Search is on screen, so it is neither in
    // the captured picture nor in the way of the finger; it comes back when that screen closes.
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";
    private long ctsSince;
    private boolean ctsSeen;
    private final Runnable ctsWatch = new Runnable() {
        @Override
        public void run() {
            if (!shown) return;
            long waited = System.currentTimeMillis() - ctsSince;
            String top = lastResumed(ctsSince - 500);
            if (GOOGLE.equals(top)) ctsSeen = true;
            boolean closed = ctsSeen && top != null && !GOOGLE.equals(top);
            boolean neverCame = !ctsSeen && waited > 5000;
            if (closed || neverCame || waited > 120_000) setGhost(false);
            else App.ui.postDelayed(this, 700);
        }
    };

    /** Package of the activity most recently brought to the front since {@code from}. */
    private String lastResumed(long from) {
        try {
            UsageEvents ev = c.getSystemService(UsageStatsManager.class)
                    .queryEvents(from, System.currentTimeMillis() + 1000);
            UsageEvents.Event e = new UsageEvents.Event();
            String top = null;
            while (ev != null && ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) top = e.getPackageName();
            }
            return top;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- quick panel ----------------------------------------------------------------------

    private void openPanel() {
        if (panel != null || !shown) return;
        wake();
        Rect s = screen();
        final int edge = Ui.dp(c, 12); // shadow room around the card
        final int cardW = Math.min(Ui.dp(c, 360), s.width() - Ui.dp(c, 32));
        final int in = Ui.dp(c, 16);
        final int ink = Dyn.col(c, R.color.on_surface);
        final int soft = Dyn.col(c, R.color.on_surface_variant);

        FrameLayout win = new FrameLayout(c);
        win.setPadding(edge, edge, edge, edge);
        win.setClipToPadding(false);
        LinearLayout p = Ui.column(c);
        p.setPadding(in, in, in, in);
        p.setBackground(Ui.shape(c, Dyn.col(c, R.color.surface_container_low), Ui.R_XL));
        p.setElevation(Ui.dp(c, 6));
        p.setClickable(true); // swallows touches, so only the margin around it counts as outside
        win.addView(p, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        // 1. Readings. RAM and GPS are buttons too: clean the RAM, reload the A-GPS data.
        statVal = new TextView[3];
        statSub = new TextView[3];
        meter = new Meter[3];
        final LinearLayout ram = stat(0, R.drawable.ic_memory, "RAM", R.drawable.ic_clean, 0);
        ram.setOnClickListener(v -> {
            cleaning = true;
            ram.setEnabled(false);
            statSub[0].setText("Đang dọn…");
            App.io.execute(() -> {
                final DriveMode.Res r = DriveMode.cleanRam();
                App.toast(r.msg);
                App.ui.post(() -> {
                    cleaning = false;
                    ram.setEnabled(true);
                    refresh();
                });
            });
        });
        clickLabel(ram, "dọn RAM");
        LinearLayout gps = stat(2, R.drawable.ic_gps, "GPS", R.drawable.ic_refresh, 4);
        gps.setOnClickListener(v -> App.toast(Gps.agps(false)));
        clickLabel(gps, "nạp lại A-GPS");
        LinearLayout tiles = Ui.row(c);
        tiles.setBaselineAligned(false);
        tiles.addView(ram, cellLp(0));
        tiles.addView(stat(1, R.drawable.ic_battery, "Pin", 0, 0), cellLp(8));
        tiles.addView(gps, cellLp(8));
        p.addView(tiles, Ui.lp(Ui.MATCH, Ui.WRAP, 0));

        // 2. One box of pages, five to a page: the quick actions and the app shortcuts in the
        // driver's order, flowing on to the next page a swipe away.
        final int pageW = cardW - 2 * in;
        final int cell = pageW / Cfg.PER_PAGE;
        qa = new QaCell[Cfg.QA_N];
        List<View> cells = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        for (String token : Cfg.order()) {
            int i = Cfg.qaOf(token);
            if (i >= 0) {
                if (!Cfg.qa(i) || (i == Cfg.QA_PERF && !Ki.has(Ki.PROFILE))) continue;
                qa[i] = new QaCell(i);
                cells.add(qa[i].v);
                continue;
            }
            ApplicationInfo ai;
            try {
                ai = pm.getApplicationInfo(token.substring(Cfg.APP.length()), 0);
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            cells.add(appCell(ai, pm));
        }
        LinearLayout pages = Ui.row(c);
        pages.setBaselineAligned(false);
        for (int k = 0; k < cells.size(); k += Cfg.PER_PAGE) {
            LinearLayout pg = Ui.row(c);
            pg.setBaselineAligned(false);
            pg.setGravity(Gravity.TOP | Gravity.START);
            for (int j = k; j < Math.min(cells.size(), k + Cfg.PER_PAGE); j++) {
                pg.addView(cells.get(j), Ui.lp(cell, Ui.WRAP, 0));
            }
            pages.addView(pg, Ui.lp(pageW, Ui.MATCH, 0));
        }
        if (pages.getChildCount() > 0) {
            final Pager box = new Pager(c);
            box.setBackground(Ui.shape(c, Dyn.col(c, R.color.surface_container_highest), Ui.R_MD));
            box.setClipToOutline(true);
            box.addView(pages, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            p.addView(box, sectionLp());
            if (pages.getChildCount() > 1) {
                // A dot per page under the box: how many there are, and which one is showing.
                final LinearLayout dots = Ui.row(c);
                dots.setGravity(Gravity.CENTER);
                dots.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                for (int k = 0; k < pages.getChildCount(); k++) {
                    LinearLayout.LayoutParams dl = Ui.lp(Ui.dp(c, 6), Ui.dp(c, 6), 0);
                    dl.setMargins(Ui.dp(c, 3), 0, Ui.dp(c, 3), 0);
                    dots.addView(new View(c), dl);
                }
                paintDots(dots, 0);
                box.setOnScrollChangeListener((v, x, y, ox, oy) -> paintDots(dots, box.page()));
                LinearLayout.LayoutParams dp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
                dp.topMargin = Ui.dp(c, 6);
                p.addView(dots, dp);
            }
        }

        // The calculator, the help or the notes open here, in place of what follows.
        toolHost = new FrameLayout(c);
        toolHost.setVisibility(View.GONE);
        p.addView(toolHost, sectionLp());
        below = new ArrayList<>();

        // 3. Ki kernel: the two charging switches as tiles (the profile is a quick action now).
        // What is on takes the full primary colour.
        LinearLayout togs = Ui.row(c);
        togs.setBaselineAligned(false);
        if (Ki.has(Ki.BYPASS)) {
            togBypass = new Tog(R.drawable.ic_plug, "Sạc thẳng");
            togBypass.v.setOnClickListener(v -> kiSet(Ki.BYPASS, togBypass.on ? 0 : 1));
            togs.addView(togBypass.v, cellLp(0));
        }
        if (Ki.has(Ki.FAST)) {
            togFast = new Tog(R.drawable.ic_bolt, "Ép sạc nhanh");
            togFast.v.setOnClickListener(v -> kiSet(Ki.FAST, togFast.on ? 0 : 1));
            togs.addView(togFast.v, cellLp(togs.getChildCount() > 0 ? 8 : 0));
        }
        if (togs.getChildCount() > 0) {
            p.addView(togs, sectionLp());
            below.add(togs);
        }

        // 4. The payment QR, full screen (the one light block of the panel, dark in light mode),
        // beside a button that brings Grab Driver to the front.
        LinearLayout qr = Ui.row(c);
        qr.setBaselineAligned(false);
        qr.addView(qrTile(), cellLp(0));
        View grab = grabTile();
        if (grab != null) qr.addView(grab, cellLp(8));
        p.addView(qr, sectionLp());
        below.add(qr);

        final int w = cardW + 2 * edge;
        final WindowManager.LayoutParams pl = new WindowManager.LayoutParams(w, Ui.WRAP,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        pl.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        win.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        pl.y = yFor(win.getMeasuredHeight());
        win.setOnTouchListener((v, e) -> {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_OUTSIDE || act == MotionEvent.ACTION_DOWN) {
                closePanel();
                return true;
            }
            return false;
        });
        try {
            wm.addView(win, pl);
        } catch (Throwable t) {
            forgetPanel();
            return;
        }
        panel = win;
        plp = pl;
        // The card grows out of the button's side of the screen as it fades in.
        p.setAlpha(0f);
        p.setScaleX(0.92f);
        p.setScaleY(0.92f);
        p.setPivotX(lp.x + size / 2f < s.width() / 2f ? 0f : p.getMeasuredWidth());
        p.setPivotY(pl.y >= lp.y ? 0f : p.getMeasuredHeight());
        p.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Ui.M_ENTER)
                .setInterpolator(Ui.EASE_IN).start();
        refresh();
        paintKi();
        if (qa[Cfg.QA_PERF] != null || togBypass != null || togFast != null) {
            // What is on screen is the last known state: ask the kernel for the current one.
            App.io.execute(() -> {
                Ki.poll();
                App.ui.post(this::paintKi);
            });
        }
        App.ui.removeCallbacks(tick);
        App.ui.postDelayed(tick, 1500);
        App.ui.removeCallbacks(recTick);
        if (qa[Cfg.QA_REC] != null) App.ui.postDelayed(recTick, 1000);
    }

    /** Once a second while the panel is open: the emergency video's timer and state. */
    private final Runnable recTick = new Runnable() {
        @Override
        public void run() {
            if (panel == null || qa == null || qa[Cfg.QA_REC] == null) return;
            paintQa();
            App.ui.postDelayed(this, 1000);
        }
    };

    private void closePanel() {
        if (panel == null) return;
        App.ui.removeCallbacks(recTick);
        try {
            wm.removeView(panel);
        } catch (Throwable ignored) { }
        panel = null;
        forgetPanel();
        if (shown) restLater();
        closedAt = SystemClock.uptimeMillis();
    }

    private void forgetPanel() {
        statVal = statSub = null;
        meter = null;
        togBypass = togFast = null;
        qa = null;
        tool = -1;
        toolHost = null;
        below = null;
        plp = null;
    }

    /**
     * Where the panel goes for its height: 8dp under the button when there is room, otherwise
     * 8dp above it, otherwise as low as it fits.
     */
    private int yFor(int h) {
        Rect s = screen();
        int edge = Ui.dp(c, 12), gap = Ui.dp(c, 8);
        int top = Ui.dp(c, 24), bottom = s.height() - Ui.dp(c, 16);
        int under = lp.y + size - pad + gap - edge;
        if (under + h < bottom) return under;
        int over = lp.y + pad - gap + edge - h;
        if (over >= top) return over;
        return Math.max(top, bottom - h);
    }

    /** After the panel changed height: move it so it still fits on screen. */
    private void reposition() {
        if (panel == null || plp == null) return;
        panel.measure(View.MeasureSpec.makeMeasureSpec(plp.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int y = yFor(panel.getMeasuredHeight());
        if (y == plp.y) return;
        plp.y = y;
        try {
            wm.updateViewLayout(panel, plp);
        } catch (Throwable ignored) { }
    }

    private void paintDots(LinearLayout dots, int page) {
        for (int k = 0; k < dots.getChildCount(); k++) {
            View d = dots.getChildAt(k);
            boolean on = k == page;
            if (Boolean.valueOf(on).equals(d.getTag())) continue;
            d.setTag(on);
            d.setBackground(Ui.shape(c,
                    Dyn.col(c, on ? R.color.primary : R.color.outline_variant), Ui.R_FULL));
        }
    }

    // ---- quick actions --------------------------------------------------------------------

    private static final String[] PROFILE_NAME = {"Tiết kiệm", "Cân bằng", "Hiệu năng"};
    private static final int[] PROFILE_ICON = {
            R.drawable.ic_eco, R.drawable.ic_balance, R.drawable.ic_speed};

    private void qaTap(int id) {
        switch (id) {
            case Cfg.QA_CALC:
            case Cfg.QA_HELP:
            case Cfg.QA_NOTE:
                openTool(tool == id ? -1 : id);
                break;
            case Cfg.QA_REC:
                if (RecService.on) {
                    RecService.stop();
                    recShownOn = 0;
                } else {
                    startRec();
                }
                paintQa();
                break;
            case Cfg.QA_CAM:
                closePanel();
                try {
                    c.startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable t) {
                    App.toast("Không mở được máy ảnh");
                }
                break;
            case Cfg.QA_BRIGHT: {
                final boolean to = !(brightWant != null ? brightWant : Bright.auto(c));
                brightWant = to;
                paintQa();
                App.io.execute(() -> {
                    final boolean ok = Bright.set(to);
                    App.ui.post(() -> {
                        brightWant = null;
                        if (!ok) App.toast("Không đổi được độ sáng: chưa có quyền root");
                        paintQa();
                    });
                });
                break;
            }
            case Cfg.QA_PERF: {
                int k = Ki.cur[Ki.PROFILE];
                kiSet(Ki.PROFILE, k < 0 || k > 2 ? 1 : (k + 1) % 3);
                break;
            }
        }
    }

    /**
     * Emergency video. The camera and microphone permissions come from root when they are
     * missing; failing that, the settings screen asks for them.
     */
    private void startRec() {
        if (RecService.permitted(c) && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            recNow();
            return;
        }
        App.io.execute(() -> {
            Root.run("pm grant " + Cfg.PKG + " android.permission.CAMERA; pm grant " + Cfg.PKG
                    + " android.permission.RECORD_AUDIO", 15);
            App.ui.post(() -> {
                if (RecService.permitted(c)) {
                    recNow();
                    return;
                }
                closePanel();
                try {
                    c.startActivity(new Intent(c, SettingsActivity.class)
                            .putExtra(SettingsActivity.EX_PAGE, SettingsActivity.P_PANEL)
                            .putExtra(SettingsActivity.EX_ASK_REC, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) { }
            });
        });
    }

    private void recNow() {
        RecService.start(c);
        // It takes a moment to start: show it as on at once, then follow its real state.
        RecService.since = SystemClock.elapsedRealtime();
        if (panel != null) panel.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        recShownOn = SystemClock.uptimeMillis();
        paintQa();
    }

    // Set when recording was asked for: the button shows it on until the service catches up.
    private long recShownOn;

    private boolean recOn() {
        return RecService.on || SystemClock.uptimeMillis() - recShownOn < 1500;
    }

    /** Opens the calculator, the help or the notes under the actions (or closes it, for -1). */
    private void openTool(int id) {
        if (toolHost == null) return;
        tool = id;
        toolHost.removeAllViews();
        if (id == Cfg.QA_CALC) toolHost.addView(new CalcView(c, this::reposition));
        else if (id == Cfg.QA_HELP) toolHost.addView(new HelpView(c, this::reposition));
        else if (id == Cfg.QA_NOTE) toolHost.addView(new NoteView(c, this::editNotes));
        toolHost.setVisibility(id < 0 ? View.GONE : View.VISIBLE);
        for (View v : below) v.setVisibility(id < 0 ? View.VISIBLE : View.GONE);
        if (id >= 0) {
            toolHost.setAlpha(0f);
            toolHost.animate().alpha(1f).setDuration(Ui.M_SHORT).setInterpolator(Ui.EASE).start();
        }
        paintQa();
        reposition();
    }

    private void editNotes() {
        closePanel();
        try {
            c.startActivity(new Intent(c, SettingsActivity.class)
                    .putExtra(SettingsActivity.EX_PAGE, SettingsActivity.P_NOTE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) { }
    }

    /** Shows each quick action's state: open, on, the profile in use. */
    private void paintQa() {
        if (qa == null) return;
        if (qa[Cfg.QA_REC] != null) {
            boolean rec = recOn();
            String t = !rec ? "Khẩn cấp" : RecService.waiting ? "Chờ cam" : clock(
                    (SystemClock.elapsedRealtime() - RecService.since) / 1000);
            qa[Cfg.QA_REC].set(rec ? R.drawable.ic_stop : R.drawable.ic_videocam, t, rec,
                    rec ? "Đang quay khẩn cấp, chạm để dừng và lưu" : "Quay video khẩn cấp");
            qa[Cfg.QA_REC].alert(rec);
        }
        if (qa[Cfg.QA_NOTE] != null) {
            qa[Cfg.QA_NOTE].set(R.drawable.ic_badge, "Ghi chú", tool == Cfg.QA_NOTE,
                    "Ghi chú tài xế");
        }
        if (qa[Cfg.QA_CALC] != null) {
            qa[Cfg.QA_CALC].set(R.drawable.ic_calculate, "Máy tính", tool == Cfg.QA_CALC,
                    "Máy tính");
        }
        if (qa[Cfg.QA_CAM] != null) {
            qa[Cfg.QA_CAM].set(R.drawable.ic_camera, "Máy ảnh", false, "Mở máy ảnh");
        }
        if (qa[Cfg.QA_BRIGHT] != null) {
            boolean auto = brightWant != null ? brightWant : Bright.auto(c);
            int lvl = Cfg.brightMax();
            String manual = lvl >= 100 ? "Tối đa" : lvl + "%";
            qa[Cfg.QA_BRIGHT].set(auto ? R.drawable.ic_brightness_auto : R.drawable.ic_brightness_high,
                    auto ? "Tự động" : manual, auto,
                    auto ? "Độ sáng tự động, đang bật"
                            : "Độ sáng " + manual.toLowerCase(Locale.ROOT) + ", tự động đang tắt");
        }
        if (qa[Cfg.QA_HELP] != null) {
            qa[Cfg.QA_HELP].set(R.drawable.ic_support, "Hỗ trợ", tool == Cfg.QA_HELP,
                    "Hỗ trợ Grab");
        }
        if (qa[Cfg.QA_PERF] != null) {
            int k = Ki.cur[Ki.PROFILE];
            boolean known = k >= 0 && k <= 2;
            qa[Cfg.QA_PERF].set(known ? PROFILE_ICON[k] : R.drawable.ic_speed,
                    known ? PROFILE_NAME[k] : "Hiệu năng", false,
                    "Hiệu năng" + (known ? ": " + PROFILE_NAME[k] : "") + ", chạm để đổi");
        }
    }

    private static String clock(long sec) {
        sec = Math.max(0, sec);
        return sec >= 3600
                ? String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
                : String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60);
    }

    /** One quick action: a round icon with its name, or its state, under it. */
    private final class QaCell {
        final LinearLayout v;
        private final GradientDrawable round;
        private final ImageView icon;
        private final TextView name;
        private int iconRes;

        QaCell(final int id) {
            v = Ui.column(c);
            v.setGravity(Gravity.CENTER_HORIZONTAL);
            v.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 8));
            v.setBackground(Ui.stateLayer(c, Dyn.col(c, R.color.on_surface), Ui.R_MD));
            FrameLayout disc = new FrameLayout(c);
            round = Ui.shape(c, Dyn.col(c, R.color.secondary_container), Ui.R_FULL);
            disc.setBackground(round);
            icon = new ImageView(c);
            disc.addView(icon, new FrameLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24), Gravity.CENTER));
            v.addView(disc, Ui.lp(Ui.dp(c, 48), Ui.dp(c, 48), 0));
            name = Ui.text(c, "", Ui.LABEL_S, Dyn.col(c, R.color.on_surface_variant));
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams np = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
            np.topMargin = Ui.dp(c, 4);
            np.setMarginStart(Ui.dp(c, 2));
            np.setMarginEnd(Ui.dp(c, 2));
            v.addView(name, np);
            v.setClickable(true);
            v.setFocusable(true);
            v.setOnClickListener(x -> qaTap(id));
        }

        void set(int res, String label, boolean on, String spoken) {
            int ink = Dyn.col(c, on ? R.color.on_primary : R.color.on_secondary_container);
            round.setColor(Dyn.col(c, on ? R.color.primary : R.color.secondary_container));
            if (res != iconRes) {
                iconRes = res;
                icon.setImageResource(res);
            }
            icon.setImageTintList(ColorStateList.valueOf(ink));
            name.setText(label);
            name.setTextColor(Dyn.col(c, on ? R.color.primary : R.color.on_surface_variant));
            v.setContentDescription(spoken);
        }

        /** The error colours, for something running that the driver must not forget (recording). */
        void alert(boolean on) {
            if (!on) return;
            round.setColor(Dyn.col(c, R.color.error));
            icon.setImageTintList(ColorStateList.valueOf(Dyn.col(c, R.color.on_error)));
            name.setTextColor(Dyn.col(c, R.color.error));
        }
    }

    /** An app shortcut, laid out like a quick action: its icon, its name under it. */
    private View appCell(ApplicationInfo ai, PackageManager pm) {
        final String pkg = ai.packageName;
        LinearLayout item = Ui.column(c);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 8));
        item.setBackground(Ui.stateLayer(c, Dyn.col(c, R.color.on_surface), Ui.R_MD));
        CharSequence label = ai.loadLabel(pm);
        item.setContentDescription(label);
        ImageView iv = new ImageView(c);
        iv.setImageDrawable(ai.loadIcon(pm));
        item.addView(iv, Ui.lp(Ui.dp(c, 48), Ui.dp(c, 48), 0));
        TextView name = Ui.text(c, label, Ui.LABEL_S, Dyn.col(c, R.color.on_surface_variant));
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams np = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        np.topMargin = Ui.dp(c, 4);
        np.setMarginStart(Ui.dp(c, 2));
        np.setMarginEnd(Ui.dp(c, 2));
        item.addView(name, np);
        item.setOnClickListener(v -> launch(pkg, true));
        return item;
    }

    /** Sideways pages as wide as the box; a swipe always comes to rest on a whole page. */
    private static final class Pager extends HorizontalScrollView {
        private boolean flung;

        Pager(Context c) {
            super(c);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
        }

        int page() {
            return getWidth() == 0 ? 0 : Math.round((float) getScrollX() / getWidth());
        }

        private void settle(int p) {
            View row = getChildAt(0);
            int w = getWidth();
            if (row == null || w == 0) return;
            int n = Math.max(1, Math.round((float) row.getWidth() / w));
            smoothScrollTo(Math.max(0, Math.min(n - 1, p)) * w, 0);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) flung = false;
            return super.dispatchTouchEvent(e);
        }

        @Override
        public void fling(int vx) {
            // A quick swipe turns the page in its direction, however short it was.
            flung = true;
            float at = getWidth() == 0 ? 0 : (float) getScrollX() / getWidth();
            settle(vx > 0 ? (int) Math.floor(at) + 1 : (int) Math.ceil(at) - 1);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            boolean r = super.onTouchEvent(e);
            int a = e.getActionMasked();
            // A slow drag settles on the page that shows most.
            if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && !flung) settle(page());
            return r;
        }
    }

    /** Layout for a block that starts a new section of the panel. */
    private LinearLayout.LayoutParams sectionLp() {
        LinearLayout.LayoutParams p = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        p.topMargin = Ui.dp(c, 8);
        return p;
    }

    /** Layout for one of several equal cells in a row. */
    private LinearLayout.LayoutParams cellLp(int startDp) {
        LinearLayout.LayoutParams p = Ui.lp(0, Ui.MATCH, 1);
        p.setMarginStart(Ui.dp(c, startDp));
        return p;
    }

    /**
     * One reading: icon and name, the figure, its gauge, and a line of detail. With an action
     * icon the whole tile is a button, and that icon in its corner says what a tap does.
     */
    private LinearLayout stat(int i, int iconRes, String name, int actionRes, int steps) {
        final int soft = Dyn.col(c, R.color.on_surface_variant);
        final int ink = Dyn.col(c, R.color.on_surface);
        LinearLayout t = Ui.column(c);
        int pd = Ui.dp(c, 12);
        t.setPadding(pd, pd, pd, pd);
        GradientDrawable fill = Ui.shape(c, Dyn.col(c, R.color.surface_container_highest), Ui.R_MD);
        t.setBackground(actionRes != 0 ? Ui.pressable(fill, ink) : fill);
        LinearLayout h = Ui.row(c);
        h.addView(Ui.icon(c, iconRes, soft), Ui.lp(Ui.dp(c, 18), Ui.dp(c, 18), 0));
        TextView n = Ui.text(c, name, Ui.LABEL_M, soft);
        n.setPadding(Ui.dp(c, 6), 0, 0, 0);
        h.addView(n, Ui.lp(0, Ui.WRAP, 1));
        if (actionRes != 0) {
            h.addView(Ui.icon(c, actionRes, Dyn.col(c, R.color.primary)),
                    Ui.lp(Ui.dp(c, 18), Ui.dp(c, 18), 0));
        }
        t.addView(h);
        statVal[i] = Ui.text(c, "", Ui.TITLE_M, ink);
        statSub[i] = Ui.text(c, "", Ui.BODY_S, soft);
        for (TextView v : new TextView[]{statVal[i], statSub[i]}) {
            v.setMaxLines(1);
            v.setEllipsize(TextUtils.TruncateAt.END);
        }
        LinearLayout.LayoutParams vp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        vp.topMargin = Ui.dp(c, 6);
        t.addView(statVal[i], vp);
        meter[i] = new Meter(c, steps);
        LinearLayout.LayoutParams mp = Ui.lp(Ui.MATCH, Ui.dp(c, 4), 0);
        mp.topMargin = Ui.dp(c, 6);
        mp.bottomMargin = Ui.dp(c, 6);
        t.addView(meter[i], mp);
        t.addView(statSub[i]);
        return t;
    }

    /** Tells a screen reader what a tap on the view does ("chạm hai lần để …"). */
    private static void clickLabel(View v, final String what) {
        v.setFocusable(true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_CLICK, what));
            }
        });
    }

    /** An on/off tile for one kernel switch: icon, name, and the state in words and in colour. */
    private final class Tog {
        final LinearLayout v;
        private final GradientDrawable fill;
        private final ImageView icon;
        private final TextView name, state;
        boolean on;

        Tog(int iconRes, String label) {
            int ink = Dyn.col(c, R.color.on_secondary_container);
            v = Ui.row(c);
            v.setMinimumHeight(Ui.dp(c, 56));
            v.setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8));
            fill = Ui.shape(c, Dyn.col(c, R.color.secondary_container), Ui.R_MD);
            v.setBackground(Ui.pressable(fill, ink));
            icon = Ui.icon(c, iconRes, ink);
            LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24), 0);
            ip.setMarginEnd(Ui.dp(c, 10));
            v.addView(icon, ip);
            LinearLayout col = Ui.column(c);
            name = Ui.text(c, label, Ui.LABEL_L, ink);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            state = Ui.text(c, "Tắt", Ui.BODY_S, ink);
            col.addView(name);
            col.addView(state);
            v.addView(col, Ui.lp(0, Ui.WRAP, 1));
            v.setClickable(true);
            v.setFocusable(true);
            v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.Switch");
                    info.setCheckable(true);
                    info.setChecked(on);
                }
            });
        }

        void set(boolean on) {
            this.on = on;
            int ink = Dyn.col(c, on ? R.color.on_primary : R.color.on_secondary_container);
            fill.setColor(Dyn.col(c, on ? R.color.primary : R.color.secondary_container));
            icon.setImageTintList(ColorStateList.valueOf(ink));
            name.setTextColor(ink);
            state.setTextColor(ink);
            state.setText(on ? "Đang bật" : "Tắt");
        }
    }

    /** The button that puts a payment QR on the whole screen (or leads to adding the first). */
    private LinearLayout qrTile() {
        final int n = Qr.list().size();
        int ink = Dyn.col(c, R.color.inverse_on_surface);
        LinearLayout v = Ui.row(c);
        v.setMinimumHeight(Ui.dp(c, 56));
        v.setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8));
        v.setBackground(Ui.pressable(
                Ui.shape(c, Dyn.col(c, R.color.inverse_surface), Ui.R_MD), ink));
        LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24), 0);
        ip.setMarginEnd(Ui.dp(c, 10));
        v.addView(Ui.icon(c, R.drawable.ic_qr, ink), ip);
        LinearLayout col = Ui.column(c);
        TextView head = Ui.text(c, "Mã QR", Ui.LABEL_L, ink);
        TextView sub = Ui.text(c, n == 0 ? "Chạm để thêm" : "Toàn màn hình", Ui.BODY_S, ink);
        for (TextView x : new TextView[]{head, sub}) {
            x.setMaxLines(1);
            x.setEllipsize(TextUtils.TruncateAt.END);
        }
        col.addView(head);
        col.addView(sub);
        v.addView(col, Ui.lp(0, Ui.WRAP, 1));
        v.setContentDescription(n == 0 ? "Mã QR thanh toán, chưa có mã, chạm để thêm"
                : "Mã QR thanh toán, " + n + " mã, chạm để hiện toàn màn hình");
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(x -> {
            closePanel();
            try {
                c.startActivity(new Intent(c, n == 0 ? QrListActivity.class : QrShowActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable t) {
                App.toast("Không mở được màn hình mã QR");
            }
        });
        return v;
    }

    /** Brings Grab Driver to the front, full screen; null when it is not installed. */
    private View grabTile() {
        PackageManager pm = c.getPackageManager();
        ApplicationInfo ai;
        try {
            ai = pm.getApplicationInfo(Cfg.GRAB, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
        int ink = Dyn.col(c, R.color.on_secondary_container);
        LinearLayout v = Ui.row(c);
        v.setMinimumHeight(Ui.dp(c, 56));
        v.setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8));
        v.setBackground(Ui.pressable(
                Ui.shape(c, Dyn.col(c, R.color.secondary_container), Ui.R_MD), ink));
        ImageView icon = new ImageView(c);
        icon.setImageDrawable(ai.loadIcon(pm));
        LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(c, 28), Ui.dp(c, 28), 0);
        ip.setMarginEnd(Ui.dp(c, 10));
        v.addView(icon, ip);
        LinearLayout col = Ui.column(c);
        TextView t = Ui.text(c, ai.loadLabel(pm), Ui.LABEL_L, ink);
        TextView sub = Ui.text(c, "Mở ứng dụng", Ui.BODY_S, ink);
        for (TextView x : new TextView[]{t, sub}) {
            x.setMaxLines(1);
            x.setEllipsize(TextUtils.TruncateAt.END);
        }
        col.addView(t);
        col.addView(sub);
        v.addView(col, Ui.lp(0, Ui.WRAP, 1));
        v.setClickable(true);
        v.setFocusable(true);
        v.setContentDescription("Mở " + ai.loadLabel(pm));
        v.setOnClickListener(x -> launch(Cfg.GRAB, false));
        return v;
    }

    /** Shows the kernel switches as last read. */
    private void paintKi() {
        if (panel == null) return;
        int[] k = Ki.cur;
        if (togBypass != null) togBypass.set(k[Ki.BYPASS] == 1);
        if (togFast != null) togFast.set(k[Ki.FAST] == 1);
        paintQa();
    }

    /** A tap on a kernel control: show the new state at once, then let the kernel confirm it. */
    private void kiSet(final int what, final int v) {
        int[] k = Ki.cur.clone();
        k[what] = v;
        Ki.cur = k;
        paintKi();
        App.io.execute(() -> {
            final boolean ok = Ki.choose(what, v);
            App.ui.post(() -> {
                if (!ok) App.toast("Kernel không nhận thay đổi này");
                paintKi();
            });
        });
    }

    /**
     * Opens an app. A shortcut ({@code shortcut}) opens in a floating window when the driver chose
     * that for it; that is a windowing mode the system keeps from ordinary apps, so root asks for it.
     */
    private void launch(String pkg, boolean shortcut) {
        closePanel();
        final Intent i;
        try {
            i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        } catch (Throwable t) {
            App.toast("Không mở được " + pkg);
            return;
        }
        if (i == null) {
            App.toast("Không mở được " + pkg);
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final ComponentName cn = i.getComponent();
        if (shortcut && Cfg.appWindow(pkg) && cn != null) {
            final String apk = c.getApplicationInfo().sourceDir;
            final android.graphics.Rect scr = c.getSystemService(android.view.WindowManager.class)
                    .getMaximumWindowMetrics().getBounds();
            App.io.execute(() -> {
                // HyperOS small window laid out at the phone's width and drawn scaled down, as the
                // system's own floating windows are. Apps may not pass that scale, so RootMain
                // asks for the window as root.
                Root.R r = Root.run("CLASSPATH='" + apk + "' app_process /system/bin "
                        + "ovtk.bikebuddy.RootMain window '" + cn.flattenToShortString() + "' "
                        + scr.width() + " " + scr.height() + " 2>&1", 15);
                if (r.out.contains("OK window")) return;
                Log.w("BBWin", "HyperOS window: " + r.out.trim());
                // Plain Android floating window: the app gets a small screen, so its UI looks big.
                r = Root.run("am start --windowingMode " + FREEFORM + " -n '"
                        + cn.flattenToShortString() + "'", 10);
                boolean ok = r.code == 0 && !r.out.contains("Error");
                if (!ok) App.ui.post(() -> start(i, pkg));
            });
            return;
        }
        start(i, pkg);
    }

    /** The system's floating-window mode (WindowConfiguration.WINDOWING_MODE_FREEFORM). */
    private static final int FREEFORM = 5;

    private void start(Intent i, String pkg) {
        try {
            c.startActivity(i);
        } catch (Throwable t) {
            App.toast("Không mở được " + pkg);
        }
    }

    // ---- numbers --------------------------------------------------------------------------

    void refresh() {
        if (!shown) return;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(mi);
        int usedPct = (int) Math.round(100.0 * (mi.totalMem - mi.availMem) / mi.totalMem);

        float temp = 0;
        int level = -1;
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            int sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            level = sc > 0 ? b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / sc : -1;
        }

        t1.setText(usedPct + "%");
        // Always the battery temperature: GPS accuracy has its own tile in the panel.
        t2.setText(String.format(Locale.US, "%.0f°", temp));

        ring.setLevel(usedPct / 100f);

        if (statVal != null) {
            final int good = Dyn.col(c, R.color.primary), bad = Dyn.col(c, R.color.error);
            double gb = 1024.0 * 1024 * 1024;
            statVal[0].setText(usedPct + "%");
            if (!cleaning) {
                statSub[0].setText(String.format(Locale.US, "Còn %.1f GB", mi.availMem / gb));
            }
            meter[0].set(usedPct / 100f, usedPct >= 90 ? bad : good);
            statVal[1].setText(level < 0 ? "—" : level + "%");
            statSub[1].setText(String.format(Locale.US, "%.1f°C", temp));
            meter[1].set(Math.max(0, level) / 100f, level <= 15 ? bad : good);
            boolean fix = Gps.hasFix();
            statVal[2].setText(fix ? String.format(Locale.US, "±%.0f m", Gps.acc)
                    : Gps.running ? "Đang dò" : "Nghỉ");
            statSub[2].setText(Gps.running ? Gps.used + "/" + Gps.inView + " vệ tinh"
                    : "Giữ nóng tắt");
            // Four steps of position quality: the tighter the fix, the more of them light up.
            int q = !fix ? 0 : Gps.acc <= 5 ? 4 : Gps.acc <= 10 ? 3 : Gps.acc <= 20 ? 2 : 1;
            meter[2].set(q / 4f, good);
            paintQa(); // brightness may have been changed from the Control Center
        }
    }
}
