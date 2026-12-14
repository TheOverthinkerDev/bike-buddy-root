package ovtk.bikebuddy;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;

/**
 * Change for a cash fare, in the calculator's second tab: type the fare, then what the customer
 * hands over (or tap one of the likely notes), and the amount to give back shows at once. Both
 * amounts stay there when the panel closes, until "Cuốc mới".
 */
final class ChangeView extends LinearLayout {
    private static final int FARE = 0, PAID = 1;
    private static final int MAX_DIGITS = 10;
    private static final String[] NAME = {"Tiền cuốc", "Khách đưa"};
    /** Round amounts a customer is likely to hand over: the next multiple of each, above the fare. */
    private static final long[] STEPS = {10_000, 20_000, 50_000, 100_000, 200_000, 500_000, 1_000_000};
    /** Before a fare is typed: the usual notes. */
    private static final long[] NOTES = {50_000, 100_000, 200_000, 500_000};
    private static final int CHIPS = 4;

    // Digits as typed, kept while the app runs.
    private static final StringBuilder[] val = {new StringBuilder(), new StringBuilder()};
    private static int active = FARE;

    private final GradientDrawable[] boxBg = new GradientDrawable[2];
    private final TextView[] boxLabel = new TextView[2], boxValue = new TextView[2];
    private final View[] box = new View[2];
    private final LinearLayout res;
    private final GradientDrawable resBg;
    private final TextView resLabel, resValue;
    private final TextView[] chip = new TextView[CHIPS];
    private final GradientDrawable[] chipBg = new GradientDrawable[CHIPS];
    private final long[] chipAmt = new long[CHIPS];
    private final GradientDrawable nextBg;
    private final TextView nextText;
    private final View next;

    ChangeView(Context c) {
        super(c);
        setOrientation(VERTICAL);
        int ink = Dyn.col(c, R.color.on_surface);

        // The two amounts, as outlined fields: the one being typed has the primary outline.
        LinearLayout fields = Ui.row(c);
        for (int i = 0; i < 2; i++) {
            final int id = i;
            LinearLayout b = Ui.column(c);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setMinimumHeight(Ui.dp(c, 64));
            b.setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6));
            boxBg[i] = Ui.shape(c, 0, Ui.R_XS);
            b.setBackground(Ui.pressable(boxBg[i], ink));
            boxLabel[i] = Ui.text(c, NAME[i], Ui.LABEL_M, Dyn.col(c, R.color.on_surface_variant));
            boxValue[i] = new TextView(c);
            boxValue[i].setMaxLines(1);
            boxValue[i].setGravity(Gravity.CENTER_VERTICAL);
            boxValue[i].setAutoSizeTextTypeUniformWithConfiguration(14, 22, 1, TypedValue.COMPLEX_UNIT_SP);
            b.addView(boxLabel[i]);
            b.addView(boxValue[i], Ui.lp(Ui.MATCH, Ui.dp(c, 30), 0));
            b.setClickable(true);
            b.setFocusable(true);
            b.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                active = id;
                show();
            });
            box[i] = b;
            LayoutParams p = Ui.lp(0, Ui.WRAP, 1);
            if (i > 0) p.setMarginStart(Ui.dp(c, 8));
            fields.addView(b, p);
        }
        addView(fields, Ui.lp(Ui.MATCH, Ui.WRAP, 0));

        // What to give back, or what is still owed.
        res = Ui.row(c);
        res.setGravity(Gravity.CENTER_VERTICAL);
        res.setMinimumHeight(Ui.dp(c, 56));
        res.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 4));
        resBg = Ui.shape(c, 0, Ui.R_MD);
        res.setBackground(resBg);
        res.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        resLabel = Ui.text(c, "", Ui.LABEL_L, ink);
        res.addView(resLabel, Ui.lp(0, Ui.WRAP, 1));
        resValue = Ui.text(c, "", Ui.HEADLINE_S, ink);
        resValue.setMaxLines(1);
        resValue.setEllipsize(TextUtils.TruncateAt.START);
        LayoutParams vp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
        vp.setMarginStart(Ui.dp(c, 8));
        res.addView(resValue, vp);
        LayoutParams rp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        rp.topMargin = Ui.dp(c, 8);
        addView(res, rp);

        // Likely notes for what the customer hands over.
        LinearLayout chips = Ui.row(c);
        for (int i = 0; i < CHIPS; i++) {
            final int id = i;
            TextView t = new TextView(c);
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(1);
            t.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
            Ui.type(t, Ui.LABEL_L);
            t.setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0);
            chipBg[i] = Ui.shape(c, 0, Ui.R_SM);
            t.setBackground(Ui.pressable(chipBg[i], ink));
            t.setClickable(true);
            t.setFocusable(true);
            t.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                val[PAID].setLength(0);
                val[PAID].append(chipAmt[id]);
                active = PAID;
                show();
            });
            chip[i] = t;
            LayoutParams p = Ui.lp(0, Ui.dp(c, 40), 1);
            if (i > 0) p.setMarginStart(Ui.dp(c, 6));
            chips.addView(t, p);
        }
        LayoutParams cp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        cp.topMargin = Ui.dp(c, 8);
        addView(chips, cp);

        // Keys, on one grid so the columns line up: digits on the left; on the right delete,
        // clear, and a tall "next" key over the last two rows.
        GridLayout g = new GridLayout(c);
        g.setColumnCount(4);
        g.setRowCount(4);
        String[][] keys = {{"7", "8", "9", "⌫"}, {"4", "5", "6", "C"}, {"1", "2", "3"}};
        for (int r = 0; r < keys.length; r++) {
            for (int k = 0; k < keys[r].length; k++) cell(g, key(c, keys[r][k]), r, k, 1, 1);
        }
        cell(g, key(c, "000"), 3, 0, 1, 1);
        cell(g, key(c, "0"), 3, 1, 1, 2);
        FrameLayout n = new FrameLayout(c);
        nextBg = Ui.shape(c, 0, Ui.R_FULL);
        n.setBackground(Ui.pressable(nextBg, ink));
        nextText = Ui.text(c, "", Ui.LABEL_L, ink);
        nextText.setGravity(Gravity.CENTER);
        n.addView(nextText, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        n.setClickable(true);
        n.setFocusable(true);
        n.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (active == FARE) {
                active = PAID;
            } else {
                val[FARE].setLength(0);
                val[PAID].setLength(0);
                active = FARE;
            }
            show();
        });
        next = n;
        cell(g, n, 2, 3, 2, 1);
        LayoutParams gp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        gp.topMargin = Ui.dp(c, 6);
        addView(g, gp);

        show();
    }

    /** Places a key on the grid: 48dp rows, 6dp apart, columns of equal width. */
    private static void cell(GridLayout g, View v, int row, int col, int rows, int cols) {
        Context c = g.getContext();
        GridLayout.LayoutParams p = new GridLayout.LayoutParams(
                GridLayout.spec(row, rows, GridLayout.FILL),
                GridLayout.spec(col, cols, GridLayout.FILL, 1f));
        int half = Ui.dp(c, 3);
        p.width = 0;
        p.height = Ui.dp(c, 48 * rows + 6 * (rows - 1));
        p.setMargins(col == 0 ? 0 : half, row == 0 ? 0 : half,
                col + cols == 4 ? 0 : half, row + rows == 4 ? 0 : half);
        g.addView(v, p);
    }

    private View key(Context c, final String k) {
        int fill, ink;
        if (k.equals("C")) {
            fill = R.color.error_container;
            ink = R.color.on_error_container;
        } else if (k.equals("⌫")) {
            fill = R.color.secondary_container;
            ink = R.color.on_secondary_container;
        } else {
            fill = R.color.surface_container_highest;
            ink = R.color.on_surface;
        }
        int inkC = Dyn.col(c, ink);
        FrameLayout f = new FrameLayout(c);
        f.setBackground(Ui.pressable(Ui.shape(c, Dyn.col(c, fill), Ui.R_FULL), inkC));
        if (k.equals("⌫")) {
            f.addView(Ui.icon(c, R.drawable.ic_backspace, inkC),
                    new FrameLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22), Gravity.CENTER));
            f.setContentDescription("Xoá lùi");
        } else {
            TextView t = Ui.text(c, k, Ui.TITLE_L, inkC);
            t.setGravity(Gravity.CENTER);
            f.addView(t, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            f.setContentDescription(k.equals("C") ? "Xoá ô đang nhập" : k);
        }
        f.setClickable(true);
        f.setFocusable(true);
        f.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            press(k);
            show();
        });
        return f;
    }

    private static void press(String k) {
        StringBuilder s = val[active];
        if (k.equals("C")) {
            s.setLength(0);
        } else if (k.equals("⌫")) {
            if (s.length() > 0) s.setLength(s.length() - 1);
        } else {
            // A digit or 000. No leading zeros: an amount starts with 1-9.
            if (s.length() == 0 && k.charAt(0) == '0') return;
            if (s.length() + k.length() > MAX_DIGITS) return;
            s.append(k);
        }
    }

    private static long num(int i) {
        return val[i].length() == 0 ? 0 : Long.parseLong(val[i].toString());
    }

    private static String money(long v) {
        return CalcView.fmt(BigDecimal.valueOf(v));
    }

    private void show() {
        Context c = getContext();
        int primary = Dyn.col(c, R.color.primary), soft = Dyn.col(c, R.color.on_surface_variant),
                ink = Dyn.col(c, R.color.on_surface), line = Dyn.col(c, R.color.outline);
        for (int i = 0; i < 2; i++) {
            boolean on = i == active;
            boxBg[i].setStroke(Ui.dp(c, on ? 2 : 1), on ? primary : line);
            boxLabel[i].setTextColor(on ? primary : soft);
            boolean empty = val[i].length() == 0;
            boxValue[i].setText(empty ? "0" : money(num(i)));
            boxValue[i].setTextColor(empty ? soft : ink);
            box[i].setContentDescription(NAME[i] + ": " + (empty ? "chưa nhập" : money(num(i)))
                    + (on ? ", đang nhập" : ". Chạm để nhập"));
            box[i].invalidate();
        }

        long fare = num(FARE), paid = num(PAID);
        int fill, text;
        String label, value;
        if (val[FARE].length() == 0) {
            fill = R.color.surface_container_highest;
            text = R.color.on_surface_variant;
            label = "Nhập tiền cuốc, rồi chạm Tiếp";
            value = "";
        } else if (val[PAID].length() == 0) {
            fill = R.color.surface_container_highest;
            text = R.color.on_surface_variant;
            label = "Chọn hoặc nhập tiền khách đưa";
            value = "";
        } else if (paid >= fare) {
            fill = R.color.primary_container;
            text = R.color.on_primary_container;
            label = paid == fare ? "Khách đưa vừa đủ" : "Trả lại khách";
            value = paid == fare ? "" : money(paid - fare);
        } else {
            fill = R.color.error_container;
            text = R.color.on_error_container;
            label = "Khách còn thiếu";
            value = money(fare - paid);
        }
        resBg.setColor(Dyn.col(c, fill));
        resLabel.setTextColor(Dyn.col(c, text));
        resValue.setTextColor(Dyn.col(c, text));
        Ui.type(resLabel, value.isEmpty() ? Ui.BODY_M : Ui.LABEL_L);
        resLabel.setText(label);
        resValue.setText(value);
        resValue.setVisibility(value.isEmpty() ? GONE : VISIBLE);
        res.setContentDescription(value.isEmpty() ? label : label + " " + value);

        long[] amt = suggestions(val[FARE].length() == 0 ? -1 : fare);
        int sel = Dyn.col(c, R.color.secondary_container), selInk = Dyn.col(c, R.color.on_secondary_container),
                lineV = Dyn.col(c, R.color.outline_variant);
        for (int i = 0; i < CHIPS; i++) {
            chipAmt[i] = amt[i];
            boolean on = val[PAID].length() > 0 && paid == amt[i];
            chip[i].setText(money(amt[i]));
            chip[i].setContentDescription("Khách đưa " + money(amt[i]));
            chipBg[i].setColor(on ? sel : 0);
            chipBg[i].setStroke(on ? 0 : Ui.dp(c, 1), lineV);
            chip[i].setTextColor(on ? selInk : ink);
            chip[i].invalidate();
        }

        boolean toPaid = active == FARE;
        nextBg.setColor(Dyn.col(c, toPaid ? R.color.primary : R.color.secondary_container));
        nextText.setTextColor(Dyn.col(c, toPaid ? R.color.on_primary : R.color.on_secondary_container));
        nextText.setText(toPaid ? "Tiếp" : "Cuốc\nmới");
        next.setContentDescription(toPaid ? "Tiếp: nhập tiền khách đưa" : "Cuốc mới: xoá cả hai số");
        next.invalidate();
    }

    /** Four amounts above the fare that a customer is likely to hand over, smallest first. */
    static long[] suggestions(long fare) {
        if (fare < 0) return NOTES.clone();
        // For each step the next multiple above the fare (37.000: 40.000, 50.000, 100.000,
        // 200.000 ...), each amount once, smallest first.
        long[] all = new long[STEPS.length];
        for (int i = 0; i < STEPS.length; i++) all[i] = (fare / STEPS[i] + 1) * STEPS[i];
        java.util.Arrays.sort(all);
        long[] out = new long[CHIPS];
        int n = 0;
        for (long m : all) {
            if (n == CHIPS) break;
            if (n == 0 || out[n - 1] != m) out[n++] = m;
        }
        // Just under a big round number they all meet there (999.000): go on by 100.000.
        while (n < CHIPS) {
            out[n] = out[n - 1] + 100_000;
            n++;
        }
        return out;
    }
}
