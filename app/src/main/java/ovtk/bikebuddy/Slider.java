package ovtk.bikebuddy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Material 3 slider with steps: a 16dp track, full colour up to the value and the container
 * colour after it, cut by a narrow upright handle with a little gap on each side; a dot marks
 * the end. The handle gets thinner while it is held.
 */
final class Slider extends View {
    interface OnChange {
        /** done: the finger let go (or a screen reader moved it), so the value is final. */
        void change(int value, boolean done);
    }

    private final int min, max, step;
    private int value;
    private OnChange listener;
    private boolean held;
    private String unit = "";

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final int on, off;
    private final float trackH, handleH, handleW, handleHeldW, gap, outer, inner, dot;

    Slider(Context c, int min, int max, int step) {
        super(c);
        this.min = min;
        this.max = max;
        this.step = step;
        value = min;
        on = Dyn.col(c, R.color.primary);
        off = Dyn.col(c, R.color.secondary_container);
        trackH = Ui.dp(c, 16);
        handleH = Ui.dp(c, 44);
        handleW = Ui.dp(c, 4);
        handleHeldW = Ui.dp(c, 2);
        gap = Ui.dp(c, 6);
        outer = trackH / 2;
        inner = Ui.dp(c, 2);
        dot = Ui.dp(c, 2);
        setFocusable(true);
        setClickable(true);
    }

    void setOnChange(OnChange l) {
        listener = l;
    }

    /** What a screen reader says after the number, e.g. "%". */
    void setUnit(String u) {
        unit = u;
    }

    int value() {
        return value;
    }

    void setValue(int v) {
        v = snap(v);
        if (v == value) return;
        value = v;
        invalidate();
    }

    private int snap(int v) {
        v = min + Math.round((v - min) / (float) step) * step;
        return Math.max(min, Math.min(max, v));
    }

    private float x0() {
        return getPaddingLeft() + handleW / 2;
    }

    private float x1() {
        return getWidth() - getPaddingRight() - handleW / 2;
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w),
                resolveSize(Math.round(handleH) + Ui.dp(getContext(), 4), h));
    }

    private void track(Canvas cv, float left, float right, float rl, float rr, int color) {
        if (right - left < 1) return;
        float cy = getHeight() / 2f;
        r.set(left, cy - trackH / 2, right, cy + trackH / 2);
        path.reset();
        path.addRoundRect(r, new float[]{rl, rl, rr, rr, rr, rr, rl, rl}, Path.Direction.CW);
        paint.setColor(color);
        cv.drawPath(path, paint);
    }

    @Override
    protected void onDraw(Canvas cv) {
        float cy = getHeight() / 2f;
        float pos = x0() + (x1() - x0()) * (value - min) / (float) (max - min);
        float hw = held ? handleHeldW : handleW;
        float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
        track(cv, left, pos - hw / 2 - gap, outer, inner, on);
        float restStart = pos + hw / 2 + gap;
        track(cv, restStart, right, inner, outer, off);
        // The stop dot at the end of the track, while there is track left to put it on.
        if (right - restStart > trackH) {
            paint.setColor(on);
            cv.drawCircle(right - trackH / 2, cy, dot, paint);
        }
        paint.setColor(on);
        r.set(pos - hw / 2, cy - handleH / 2, pos + hw / 2, cy + handleH / 2);
        cv.drawRoundRect(r, hw / 2, hw / 2, paint);
    }

    private void moveTo(float x) {
        float t = (x - x0()) / Math.max(1f, x1() - x0());
        int v = snap(min + Math.round(t * (max - min)));
        if (v == value) return;
        value = v;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
        if (listener != null) listener.change(value, false);
    }

    // Where the finger came down. The slider only takes the gesture once it moves sideways, so a
    // swipe up or down that starts on it still scrolls the page; a plain tap sets the value.
    private float downX, downY;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                held = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!held) {
                    float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
                    if (dx < ViewConfiguration.get(getContext()).getScaledTouchSlop() || dx < dy) {
                        return true;
                    }
                    held = true;
                    ViewParent p = getParent();
                    if (p != null) p.requestDisallowInterceptTouchEvent(true);
                }
                moveTo(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
                if (!held) moveTo(e.getX()); // a tap
                held = false;
                invalidate();
                performClick();
                if (listener != null) listener.change(value, true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                // The page took the gesture to scroll: keep the value as it was.
                held = false;
                invalidate();
                return true;
        }
        return false;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.SeekBar");
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min, max, value));
        info.setStateDescription(value + unit);
        if (isEnabled()) {
            if (value > min) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            if (value < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle args) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
            int v = snap(value + (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? step : -step));
            if (v != value) {
                value = v;
                invalidate();
                if (listener != null) listener.change(value, true);
            }
            return true;
        }
        return super.performAccessibilityAction(action, args);
    }
}
