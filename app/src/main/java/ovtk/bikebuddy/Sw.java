package ovtk.bikebuddy;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Material 3 switch: 52x32dp track; the handle is 16dp when off, 24dp when on and 28dp while
 * pressed, and it grows as it travels. Not clickable itself: the row that holds it is the touch
 * target and the screen-reader node (see {@link Ui#asSwitch}), so pressing the row presses this.
 */
final class Sw extends View {
    interface OnChange {
        void onChange(Sw s, boolean on);
    }

    private static final ArgbEvaluator MIX = new ArgbEvaluator();

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private int trackOn, handleOn, trackOff, lineOff;
    private boolean checked;
    private float pos;
    private ValueAnimator anim;
    private OnChange listener;

    Sw(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        trackOn = Dyn.col(c, R.color.primary);
        handleOn = Dyn.col(c, R.color.on_primary);
        trackOff = Dyn.col(c, R.color.surface_container_highest);
        lineOff = Dyn.col(c, R.color.outline);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** On-state colours, for a switch that sits on a coloured container. */
    void setOnColors(int track, int handle) {
        trackOn = track;
        handleOn = handle;
        invalidate();
    }

    void setOnCheckedChangeListener(OnChange l) {
        listener = l;
    }

    boolean isChecked() {
        return checked;
    }

    void toggle() {
        setChecked(!checked);
    }

    void setChecked(boolean on) {
        if (on == checked) return;
        checked = on;
        if (anim != null) anim.cancel();
        float to = on ? 1f : 0f;
        if (isLaidOut() && isShown()) {
            anim = ValueAnimator.ofFloat(pos, to);
            anim.setDuration(Ui.M_MEDIUM);
            anim.setInterpolator(Ui.EASE);
            anim.addUpdateListener(a -> {
                pos = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        } else {
            pos = to;
            invalidate();
        }
        if (listener != null) listener.onChange(this, on);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.38f);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(52 * d), Math.round(32 * d));
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        final float w = 52 * d, h = 32 * d;
        p.setStyle(Paint.Style.FILL);
        p.setColor((int) MIX.evaluate(pos, trackOff, trackOn));
        cv.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
        if (pos < 1f) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * d);
            p.setColor(Ui.alpha(lineOff, 1f - pos));
            cv.drawRoundRect(d, d, w - d, h - d, h / 2 - d, h / 2 - d, p);
            p.setStyle(Paint.Style.FILL);
        }
        float r = isPressed() ? 14 * d : (8 + 4 * pos) * d;
        p.setColor((int) MIX.evaluate(pos, lineOff, handleOn));
        cv.drawCircle((16 + 20 * pos) * d, h / 2, r, p);
    }
}
