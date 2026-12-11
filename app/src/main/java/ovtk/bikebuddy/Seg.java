package ovtk.bikebuddy;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Connected button group for picking one of a few options: segments 2dp apart, each a name
 * (under an icon, when icons are given), round on the outside of the group and nearly square
 * between segments. The chosen one takes the primary colour.
 */
final class Seg extends LinearLayout {
    interface OnPick {
        void pick(int i);
    }

    private final GradientDrawable[] fill;
    private final ImageView[] icon;
    private final TextView[] name;
    private final int offFill, offInk, onFill, onInk;
    private int sel = -1;
    private OnPick listener;

    Seg(Context c, int[] icons, String[] names, float outerDp) {
        super(c);
        setOrientation(HORIZONTAL);
        setBaselineAligned(false);
        offFill = Dyn.col(c, R.color.secondary_container);
        offInk = Dyn.col(c, R.color.on_secondary_container);
        onFill = Dyn.col(c, R.color.primary);
        onInk = Dyn.col(c, R.color.on_primary);
        int n = names.length;
        fill = new GradientDrawable[n];
        icon = new ImageView[n];
        name = new TextView[n];
        float out = Ui.dp(c, outerDp), in = Ui.dp(c, Ui.R_XS);
        for (int i = 0; i < n; i++) {
            final int idx = i;
            LinearLayout cell = Ui.column(c);
            cell.setGravity(Gravity.CENTER);
            cell.setMinimumHeight(Ui.dp(c, icons != null ? 56 : 48));
            cell.setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8));
            float l = i == 0 ? out : in, r = i == n - 1 ? out : in;
            fill[i] = new GradientDrawable();
            fill[i].setCornerRadii(new float[]{l, l, r, r, r, r, l, l});
            fill[i].setColor(offFill);
            cell.setBackground(Ui.pressable(fill[i], offInk));
            if (icons != null) {
                icon[i] = Ui.icon(c, icons[i], offInk);
                cell.addView(icon[i], Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24), 0));
            }
            name[i] = Ui.text(c, names[i], icons != null ? Ui.LABEL_M : Ui.LABEL_L, offInk);
            name[i].setMaxLines(1);
            name[i].setGravity(Gravity.CENTER);
            if (icons != null) name[i].setPadding(0, Ui.dp(c, 2), 0, 0);
            cell.addView(name[i]);
            cell.setContentDescription(names[i]);
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setOnClickListener(v -> {
                if (idx == sel) return;
                select(idx);
                if (listener != null) listener.pick(idx);
            });
            LayoutParams p = Ui.lp(0, Ui.WRAP, 1);
            if (i > 0) p.setMarginStart(Ui.dp(c, 2));
            addView(cell, p);
        }
    }

    void setOnPick(OnPick l) {
        listener = l;
    }

    /** Shows option i as the chosen one (none for -1) without telling the listener. */
    void select(int i) {
        if (i == sel) return;
        sel = i;
        for (int k = 0; k < fill.length; k++) {
            boolean on = k == i;
            fill[k].setColor(on ? onFill : offFill);
            if (icon[k] != null) icon[k].setImageTintList(ColorStateList.valueOf(on ? onInk : offInk));
            name[k].setTextColor(on ? onInk : offInk);
            getChildAt(k).setSelected(on);
        }
    }
}
