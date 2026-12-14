package ovtk.bikebuddy;

import android.content.Context;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * A list group whose rows the driver puts in order: hold a row's handle and drag it up or down,
 * and the other rows make way as it passes them. Near the top or bottom of the screen the page
 * scrolls along. Screen readers get "Chuyển lên" / "Chuyển xuống" on every row instead.
 */
final class ReorderList extends LinearLayout {
    interface OnMove {
        /** A row went from one place to another; the rows are already in their new order. */
        void moved(int from, int to);
    }

    private static final int ID_UP = View.generateViewId(), ID_DOWN = View.generateViewId();

    private OnMove onMove;
    private View drag;
    private int from, to;
    private float downY, lastY;
    private int scroll0;
    private ScrollView sv;
    private float[] shift = new float[0];
    private boolean edgeRunning;

    ReorderList(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
    }

    void setOnMove(OnMove m) {
        onMove = m;
    }

    /**
     * Adds a row that is dragged by {@code handle}. Set up the row's own click and screen-reader
     * behaviour first: the move actions are added on top of it.
     */
    void addRow(final View row, View handle) {
        addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, 0));
        handle.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    start(row, e.getRawY());
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (drag == row) {
                        lastY = e.getRawY();
                        follow();
                        edgeScroll();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (drag == row) end();
                    break;
            }
            return true;
        });
        final View.AccessibilityDelegate base = row.getAccessibilityDelegate();
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                if (base != null) base.onInitializeAccessibilityNodeInfo(host, info);
                else super.onInitializeAccessibilityNodeInfo(host, info);
                int i = indexOfChild(host);
                if (i > 0) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ID_UP, "Chuyển lên"));
                if (i >= 0 && i < getChildCount() - 1) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ID_DOWN, "Chuyển xuống"));
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action == ID_UP || action == ID_DOWN) {
                    int i = indexOfChild(host), j = i + (action == ID_UP ? -1 : 1);
                    if (i < 0 || j < 0 || j >= getChildCount()) return false;
                    removeViewAt(i);
                    addView(host, j);
                    seal();
                    if (onMove != null) onMove.moved(i, j);
                    return true;
                }
                return base != null ? base.performAccessibilityAction(host, action, args)
                        : super.performAccessibilityAction(host, action, args);
            }
        });
    }

    /** Containers for the rows as they stand now: big corners at the ends of the group. */
    void seal() {
        for (int i = 0; i < getChildCount(); i++) {
            ((LayoutParams) getChildAt(i).getLayoutParams()).topMargin = 0;
        }
        Ui.sealGroup(this);
    }

    // ---- dragging -----------------------------------------------------------------------------

    private void start(View row, float y) {
        if (drag != null) return;
        drag = row;
        from = to = indexOfChild(row);
        downY = lastY = y;
        shift = new float[getChildCount()];
        sv = null;
        for (ViewParent p = getParent(); p != null; p = p.getParent()) {
            if (p instanceof ScrollView) {
                sv = (ScrollView) p;
                break;
            }
        }
        scroll0 = sv == null ? 0 : sv.getScrollY();
        // The page must not scroll under the finger: the drag has it now.
        requestDisallowInterceptTouchEvent(true);
        Context c = getContext();
        row.setBackground(Ui.shape(c, Dyn.col(c, R.color.surface_container_highest), Ui.R_LG_INC));
        row.animate().translationZ(Ui.dp(c, 6)).setDuration(Ui.M_ENTER).start();
        row.performHapticFeedback(HapticFeedbackConstants.GESTURE_START);
    }

    /** Puts the row under the finger and moves the others out of its way. */
    private void follow() {
        View d = drag;
        float dy = lastY - downY + (sv == null ? 0 : sv.getScrollY() - scroll0);
        dy = Math.max(-d.getTop(), Math.min(getHeight() - d.getBottom(), dy));
        d.setTranslationY(dy);
        float top = d.getTop() + dy, bottom = d.getBottom() + dy;
        int t = from;
        for (int i = from + 1; i < getChildCount(); i++) {
            View o = getChildAt(i);
            if (bottom > (o.getTop() + o.getBottom()) / 2f) t = i;
        }
        for (int i = from - 1; i >= 0; i--) {
            View o = getChildAt(i);
            if (top < (o.getTop() + o.getBottom()) / 2f) t = i;
        }
        float gap = d.getHeight() + Ui.dp(getContext(), 2);
        for (int i = 0; i < getChildCount(); i++) {
            if (i == from) continue;
            float want = from < i && i <= t ? -gap : t <= i && i < from ? gap : 0;
            if (shift[i] != want) {
                shift[i] = want;
                getChildAt(i).animate().translationY(want).setDuration(150).setInterpolator(Ui.EASE).start();
            }
        }
        if (t != to) {
            to = t;
            d.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    /** Near the top or bottom of the page, the page scrolls on while the finger rests there. */
    private void edgeScroll() {
        if (edgeRunning || sv == null) return;
        edgeRunning = true;
        sv.postOnAnimation(new Runnable() {
            @Override
            public void run() {
                if (drag == null) {
                    edgeRunning = false;
                    return;
                }
                int[] at = new int[2];
                sv.getLocationOnScreen(at);
                float y = lastY - at[1];
                float zone = Ui.dp(getContext(), 64), max = Ui.dp(getContext(), 14);
                int step = 0;
                if (y < zone) step = -Math.round(max * Math.min(1f, (zone - y) / zone));
                else if (y > sv.getHeight() - zone) {
                    step = Math.round(max * Math.min(1f, (y - sv.getHeight() + zone) / zone));
                }
                if (step == 0 || !sv.canScrollVertically(step)) {
                    edgeRunning = false;
                    return;
                }
                sv.scrollBy(0, step);
                follow();
                sv.postOnAnimation(this);
            }
        });
    }

    private void end() {
        final View d = drag;
        drag = null;
        final float visualTop = d.getTop() + d.getTranslationY();
        for (int i = 0; i < getChildCount(); i++) {
            View o = getChildAt(i);
            o.animate().cancel();
            if (o != d) o.setTranslationY(0);
        }
        final int a = from, b = to;
        if (a != b) {
            removeViewAt(a);
            addView(d, b);
        }
        seal();
        // Once laid out in its new place, the row settles there from where it was let go.
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                d.setTranslationY(visualTop - d.getTop());
                d.animate().translationY(0).translationZ(0).setDuration(200).setInterpolator(Ui.EASE).start();
                return true;
            }
        });
        d.performHapticFeedback(HapticFeedbackConstants.GESTURE_END);
        if (a != b && onMove != null) onMove.moved(a, b);
    }
}
