package ovtk.bikebuddy;

import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
import android.text.TextUtils;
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

import java.util.Locale;

/**
 * The floating button. Tap: quick panel (readings that double as buttons, shortcuts, the Ki
 * kernel switches, the payment QR). Hold: Circle to Search. Drag: move; it snaps to the nearer screen edge.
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
    // The panel's Ki kernel controls; each is null when the kernel lacks that switch.
    private Seg kiSeg;
    private Tog togBypass, togFast;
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

        // 2. The shortcuts the driver picked, in a box of their own.
        PackageManager pm = c.getPackageManager();
        // Icons only, five across; more than five scroll sideways.
        LinearLayout grid = Ui.row(c);
        final int cell = (cardW - 2 * in) / 5;
        for (final String pkg : Cfg.shortcuts()) {
            ApplicationInfo ai;
            try {
                ai = pm.getApplicationInfo(pkg, 0);
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            LinearLayout item = Ui.column(c);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 12));
            item.setBackground(Ui.stateLayer(c, ink, Ui.R_MD));
            item.setContentDescription(ai.loadLabel(pm));
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(ai.loadIcon(pm));
            item.addView(iv, Ui.lp(Ui.dp(c, 48), Ui.dp(c, 48), 0));
            item.setOnClickListener(v -> launch(pkg));
            grid.addView(item, Ui.lp(cell, Ui.WRAP, 0));
        }
        if (grid.getChildCount() > 0) {
            HorizontalScrollView box = new HorizontalScrollView(c);
            box.setHorizontalScrollBarEnabled(false);
            box.setOverScrollMode(View.OVER_SCROLL_NEVER);
            box.setHorizontalFadingEdgeEnabled(grid.getChildCount() > 5);
            box.setFadingEdgeLength(Ui.dp(c, 24));
            box.setBackground(Ui.shape(c, Dyn.col(c, R.color.surface_container_highest), Ui.R_MD));
            box.setClipToOutline(true);
            box.addView(grid, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            p.addView(box, sectionLp());
        }

        // 3. Ki kernel: the profile as one connected group, the two charging switches as tiles.
        // This section is the green one; what is on takes the full primary colour.
        if (Ki.has(Ki.PROFILE)) {
            kiSeg = new Seg(c,
                    new int[]{R.drawable.ic_eco, R.drawable.ic_balance, R.drawable.ic_speed},
                    new String[]{"Tiết kiệm", "Cân bằng", "Hiệu năng"}, Ui.R_MD);
            kiSeg.setOnPick(i -> kiSet(Ki.PROFILE, i));
            p.addView(kiSeg, sectionLp());
        }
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
        if (togs.getChildCount() > 0) p.addView(togs, sectionLp());

        // 4. The payment QR, full screen. The one light block of the panel (dark in light mode).
        p.addView(qrTile(), sectionLp());

        final int w = cardW + 2 * edge;
        WindowManager.LayoutParams pl = new WindowManager.LayoutParams(w, Ui.WRAP,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        pl.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        // Open 8dp under the button when there is room, otherwise 8dp above it.
        win.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        final int h = win.getMeasuredHeight(), gap = Ui.dp(c, 8);
        int below = lp.y + size - pad + gap - edge;
        pl.y = below + h < s.height() - Ui.dp(c, 16) ? below
                : Math.max(Ui.dp(c, 24), lp.y + pad - gap + edge - h);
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
        if (kiSeg != null || togBypass != null || togFast != null) {
            // What is on screen is the last known state: ask the kernel for the current one.
            App.io.execute(() -> {
                Ki.poll();
                App.ui.post(this::paintKi);
            });
        }
        App.ui.removeCallbacks(tick);
        App.ui.postDelayed(tick, 1500);
    }

    private void closePanel() {
        if (panel == null) return;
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
        kiSeg = null;
        togBypass = togFast = null;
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
        col.addView(Ui.text(c, "Mã QR thanh toán", Ui.LABEL_L, ink));
        col.addView(Ui.text(c, n == 0 ? "Chưa có mã · chạm để thêm"
                : n + " mã · hiện toàn màn hình, sáng tối đa", Ui.BODY_S, ink));
        v.addView(col, Ui.lp(0, Ui.WRAP, 1));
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

    /** Shows the kernel switches as last read. */
    private void paintKi() {
        if (panel == null) return;
        int[] k = Ki.cur;
        if (kiSeg != null) kiSeg.select(k[Ki.PROFILE]);
        if (togBypass != null) togBypass.set(k[Ki.BYPASS] == 1);
        if (togFast != null) togFast.set(k[Ki.FAST] == 1);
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

    private void launch(String pkg) {
        closePanel();
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) {
                App.toast("Không mở được " + pkg);
                return;
            }
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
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
        }
    }
}
