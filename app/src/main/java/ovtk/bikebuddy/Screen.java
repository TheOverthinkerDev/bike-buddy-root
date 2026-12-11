package ovtk.bikebuddy;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Insets;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The scaffold every screen shares: an edge-to-edge window, a small top app bar that takes the
 * next tonal surface once content scrolls under it, and a body padded for the system bars, the
 * display cutout and the keyboard. On wide windows the body is held to a readable width.
 */
final class Screen {
    private static final int MAX_BODY_DP = 640;

    final LinearLayout root, bar;
    final TextView title;
    private final Activity a;
    private final LinearLayout top;
    private final int flat, raised;
    private boolean lifted;
    private ValueAnimator anim;

    Screen(Activity a, String titleText, boolean back) {
        this.a = a;
        a.getWindow().setDecorFitsSystemWindows(false);
        flat = Dyn.col(a, R.color.surface);
        // The theme paints the window in the app's own surface colour; follow the scheme in use.
        a.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(flat));
        raised = Dyn.col(a, R.color.surface_container);

        root = Ui.column(a);
        bar = Ui.column(a);
        bar.setBackgroundColor(flat);

        LinearLayout r = Ui.row(a);
        r.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0);
        if (back) {
            View b = Ui.iconButton(a, R.drawable.ic_back, "Quay lại");
            b.setOnClickListener(v -> a.finish());
            r.addView(b);
        }
        title = Ui.text(a, titleText, Ui.TITLE_L, Dyn.col(a, R.color.on_surface));
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = Ui.lp(0, Ui.WRAP, 1);
        tp.setMarginStart(Ui.dp(a, back ? 4 : 12));
        tp.setMarginEnd(Ui.dp(a, 12));
        r.addView(title, tp);
        top = r;
        bar.addView(r, Ui.lp(Ui.MATCH, Ui.dp(a, 64), 0));
        root.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP, 0));
    }

    /** Adds an icon button at the end of the top app bar. */
    void action(int icon, String description, View.OnClickListener l) {
        View b = Ui.iconButton(a, icon, description);
        b.setOnClickListener(l);
        top.addView(b);
    }

    /**
     * Installs the body under the bar and shows the screen. {@code padded} is the view inside
     * {@code body} that receives the inset padding on top of the padding it already has.
     */
    void show(View body, final View padded) {
        root.addView(body, Ui.lp(Ui.MATCH, 0, 1));
        final int l = padded.getPaddingLeft(), t = padded.getPaddingTop(),
                r = padded.getPaddingRight(), b = padded.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, in) -> {
            Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = in.getInsets(WindowInsets.Type.ime());
            int w = a.getWindowManager().getCurrentWindowMetrics().getBounds().width();
            int side = Math.max(0, (w - s.left - s.right - Ui.dp(a, MAX_BODY_DP)) / 2);
            bar.setPadding(s.left, s.top, s.right, 0);
            padded.setPadding(l + s.left + side, t, r + s.right + side,
                    b + Math.max(s.bottom, ime.bottom));
            return WindowInsets.CONSUMED;
        });
        a.setContentView(root);
    }

    /** Whether content has scrolled under the bar; the bar's colour follows. */
    void setLifted(boolean on) {
        if (on == lifted) return;
        lifted = on;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofArgb(on ? flat : raised, on ? raised : flat);
        anim.setDuration(Ui.M_SHORT);
        anim.setInterpolator(Ui.EASE);
        anim.addUpdateListener(x -> bar.setBackgroundColor((int) x.getAnimatedValue()));
        anim.start();
    }
}
