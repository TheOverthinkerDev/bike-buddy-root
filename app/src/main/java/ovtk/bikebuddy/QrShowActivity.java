package ovtk.bikebuddy;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * A payment QR for the customer to scan: the square picture as large as the screen allows, the
 * screen at full brightness, nothing else but the pills that pick which code. Swipe sideways to
 * turn the background black or white; go back to leave.
 */
public class QrShowActivity extends Activity {
    private FrameLayout root;
    private ImageView picture;
    private LinearLayout pills;
    private HorizontalScrollView strip;
    private List<Qr.Item> items;
    private int current;
    private boolean dark;
    private ValueAnimator fade;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        items = Qr.list();
        if (items.isEmpty()) {
            App.toast("Chưa có mã QR nào, hãy thêm mã trước");
            startActivity(new Intent(this, QrListActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        dark = Qr.dark();
        String last = Qr.last();
        for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(last)) current = i;

        // Full brightness for as long as this window is in front; the system setting is untouched.
        WindowManager.LayoutParams wl = getWindow().getAttributes();
        if (Cfg.qrBright()) {
            wl.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
            getWindow().setAttributes(wl);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setDecorFitsSystemWindows(false);

        root = new FrameLayout(this);
        // The background is the one place this app sets a colour outright: a scanner wants
        // pure white or pure black around the code, whatever the theme.
        root.setBackgroundColor(dark ? Color.BLACK : Color.WHITE);

        picture = new ImageView(this) {
            @Override
            protected void onMeasure(int wSpec, int hSpec) {
                int side = Math.min(MeasureSpec.getSize(wSpec), MeasureSpec.getSize(hSpec));
                setMeasuredDimension(side, side);
            }
        };
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(picture, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));

        strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setFillViewport(true);
        strip.setClipToPadding(false);
        strip.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        pills = Ui.row(this);
        pills.setGravity(Gravity.CENTER);
        strip.addView(pills, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        final FrameLayout.LayoutParams sp =
                new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM);
        root.addView(strip, sp);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            // Bars are hidden, but keep clear of where the gesture bar comes back.
            int bottom = in.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
            sp.bottomMargin = bottom + Ui.dp(this, 24);
            strip.setLayoutParams(sp);
            return in;
        });

        final GestureDetector swipe = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onFling(MotionEvent a, MotionEvent z, float vx, float vy) {
                        if (a == null || z == null) return false;
                        float dx = z.getX() - a.getX(), dy = z.getY() - a.getY();
                        if (Math.abs(dx) < Ui.dp(QrShowActivity.this, 56)
                                || Math.abs(dx) < 1.5f * Math.abs(dy)) {
                            return false;
                        }
                        setDark(!dark);
                        return true;
                    }
                });
        root.setOnTouchListener((v, e) -> swipe.onTouchEvent(e));

        setContentView(root);
        WindowInsetsController wc = getWindow().getInsetsController();
        if (wc != null) {
            wc.hide(WindowInsets.Type.systemBars());
            wc.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }

        show(current);
        int seen = Cfg.cfg().getInt("qr_hint", 0);
        if (seen < 2) {
            App.toast("Vuốt ngang để đổi nền đen / trắng");
            Cfg.cfg().edit().putInt("qr_hint", seen + 1).apply();
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        // Opened again while still alive: the list may have changed since.
        recreate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Bubble.cover(true); // the floating button must not sit on the code
    }

    @Override
    protected void onPause() {
        super.onPause();
        Bubble.cover(false);
    }

    private void show(int i) {
        current = i;
        Qr.Item it = items.get(i);
        picture.setImageBitmap(Qr.load(it.id));
        picture.setContentDescription("Mã QR " + it.name);
        Qr.setLast(it.id);
        buildPills();
    }

    private void setDark(boolean on) {
        if (on == dark) return;
        dark = on;
        Qr.setDark(on);
        if (fade != null) fade.cancel();
        fade = ValueAnimator.ofArgb(on ? Color.WHITE : Color.BLACK, on ? Color.BLACK : Color.WHITE);
        fade.setDuration(Ui.M_SHORT);
        fade.setInterpolator(Ui.EASE);
        fade.addUpdateListener(a -> root.setBackgroundColor((int) a.getAnimatedValue()));
        fade.start();
        buildPills();
    }

    /**
     * One pill per code, the shown one filled. They take the dark scheme's colours on the black
     * background and the light scheme's on the white one, whatever the phone's own mode is.
     */
    private void buildPills() {
        Configuration cf = new Configuration(getResources().getConfiguration());
        cf.uiMode = (cf.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        Context c = new ContextThemeWrapper(createConfigurationContext(cf), R.style.AppTheme);

        pills.removeAllViews();
        TextView chosen = null;
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            boolean on = i == current;
            int ink = Dyn.col(c, on ? R.color.on_primary : R.color.on_surface);
            String name = items.get(i).name;
            TextView t = Ui.text(c, name.isEmpty() ? "Mã " + (i + 1) : name, Ui.TITLE_S, ink);
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(1);
            t.setMinHeight(Ui.dp(this, 48));
            t.setMinWidth(Ui.dp(this, 72));
            GradientDrawable g = Ui.shape(c, on ? Dyn.col(c, R.color.primary) : 0, Ui.R_FULL);
            if (!on) g.setStroke(Ui.dp(this, 1), Dyn.col(c, R.color.outline));
            t.setBackground(Ui.pressable(g, ink));
            t.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
            t.setSelected(on);
            t.setClickable(true);
            t.setFocusable(true);
            t.setOnClickListener(v -> {
                if (idx != current) show(idx);
            });
            LinearLayout.LayoutParams lp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
            if (i > 0) lp.setMarginStart(Ui.dp(this, 8));
            pills.addView(t, lp);
            if (on) chosen = t;
        }
        final TextView keep = chosen;
        if (keep != null) {
            // Bring the chosen pill to the middle when the row is wider than the screen.
            strip.post(() -> strip.smoothScrollTo(keep.getLeft() + strip.getPaddingLeft()
                    - (strip.getWidth() - keep.getWidth()) / 2, 0));
        }
    }
}
