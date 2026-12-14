package ovtk.bikebuddy;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The quick panel's calculator. Mostly for money, so it has a 000 key and writes numbers the
 * Vietnamese way (1.250.000,5). What is typed stays there when the panel closes. Its second
 * tab works out the change for a cash fare ({@link ChangeView}).
 */
final class CalcView extends LinearLayout {
    // Kept as typed: digits, '.', the operators as + - * /, and '%' after a number.
    private static final StringBuilder expr = new StringBuilder();
    // True while the expression is the answer of the last '=': a digit then starts a new sum.
    private static boolean done;
    private static final int MAX_DIGITS = 15;
    /** The tab last used: 0 the calculator, 1 the change. */
    private static int mode;

    private static final String[][] KEYS = {
            {"C", "⌫", "%", "÷"},
            {"7", "8", "9", "×"},
            {"4", "5", "6", "−"},
            {"1", "2", "3", "+"},
            {"000", "0", ",", "="},
    };

    private final TextView line, result;

    /** @param resized called when switching tabs changes the height, so the panel can follow. */
    CalcView(Context c, Runnable resized) {
        super(c);
        setOrientation(VERTICAL);
        int ink = Dyn.col(c, R.color.on_surface);

        Seg tabs = new Seg(c, null, new String[]{"Máy tính", "Tiền thừa"}, Ui.R_FULL);
        addView(tabs, Ui.lp(Ui.MATCH, Ui.WRAP, 0));
        final LinearLayout calc = Ui.column(c);
        final ChangeView change = new ChangeView(c);
        LayoutParams bp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        bp.topMargin = Ui.dp(c, 8);
        addView(calc, bp);
        LayoutParams cp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        cp.topMargin = Ui.dp(c, 8);
        addView(change, cp);
        tabs.select(mode);
        calc.setVisibility(mode == 0 ? VISIBLE : GONE);
        change.setVisibility(mode == 1 ? VISIBLE : GONE);
        tabs.setOnPick(i -> {
            mode = i;
            tabs.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            calc.setVisibility(i == 0 ? VISIBLE : GONE);
            change.setVisibility(i == 1 ? VISIBLE : GONE);
            if (resized != null) resized.run();
        });

        LinearLayout disp = Ui.column(c);
        int p = Ui.dp(c, 16);
        disp.setPadding(p, Ui.dp(c, 8), p, Ui.dp(c, 8));
        disp.setBackground(Ui.shape(c, Dyn.col(c, R.color.surface_container_highest), Ui.R_MD));
        // The sum shrinks to fit rather than scroll.
        line = new TextView(c);
        line.setTextColor(ink);
        line.setTypeface(Typeface.create(Typeface.DEFAULT, 400, false));
        line.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        line.setMaxLines(1);
        line.setAutoSizeTextTypeUniformWithConfiguration(16, 32, 1, TypedValue.COMPLEX_UNIT_SP);
        disp.addView(line, Ui.lp(Ui.MATCH, Ui.dp(c, 44), 0));
        result = Ui.text(c, "", Ui.BODY_L, Dyn.col(c, R.color.on_surface_variant));
        result.setGravity(Gravity.END);
        result.setMaxLines(1);
        result.setEllipsize(TextUtils.TruncateAt.START);
        disp.addView(result, Ui.lp(Ui.MATCH, Ui.WRAP, 0));
        calc.addView(disp, Ui.lp(Ui.MATCH, Ui.WRAP, 0));

        for (String[] row : KEYS) {
            LinearLayout r = Ui.row(c);
            for (int i = 0; i < row.length; i++) {
                LinearLayout.LayoutParams kp = Ui.lp(0, Ui.dp(c, 48), 1);
                if (i > 0) kp.setMarginStart(Ui.dp(c, 6));
                r.addView(key(row[i]), kp);
            }
            LinearLayout.LayoutParams rp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
            rp.topMargin = Ui.dp(c, 6);
            calc.addView(r, rp);
        }
        show();
    }

    private View key(final String k) {
        Context c = getContext();
        int fill, ink;
        if (k.equals("=")) {
            fill = R.color.primary;
            ink = R.color.on_primary;
        } else if (Character.isDigit(k.charAt(0)) || k.equals(",")) {
            fill = R.color.surface_container_highest;
            ink = R.color.on_surface;
        } else if (k.equals("C")) {
            fill = R.color.error_container;
            ink = R.color.on_error_container;
        } else {
            fill = R.color.secondary_container;
            ink = R.color.on_secondary_container;
        }
        int inkC = Dyn.col(c, ink);
        FrameLayout f = new FrameLayout(c);
        f.setBackground(Ui.pressable(Ui.shape(c, Dyn.col(c, fill), Ui.R_FULL), inkC));
        if (k.equals("⌫")) {
            f.addView(Ui.icon(c, R.drawable.ic_backspace, inkC),
                    new FrameLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22), Gravity.CENTER));
        } else {
            TextView t = Ui.text(c, k, Ui.TITLE_L, inkC);
            t.setGravity(Gravity.CENTER);
            f.addView(t, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        }
        f.setContentDescription(spoken(k));
        f.setClickable(true);
        f.setFocusable(true);
        f.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            press(k);
            show();
        });
        return f;
    }

    private static String spoken(String k) {
        switch (k) {
            case "C": return "Xoá hết";
            case "⌫": return "Xoá lùi";
            case "%": return "Phần trăm";
            case "÷": return "Chia";
            case "×": return "Nhân";
            case "−": return "Trừ";
            case "+": return "Cộng";
            case "=": return "Bằng";
            case ",": return "Dấu phẩy";
            default: return k;
        }
    }

    private void show() {
        line.setText(expr.length() == 0 ? "0" : pretty(expr));
        result.setTextColor(Dyn.col(getContext(), R.color.on_surface_variant));
        String r = "";
        if (!done) {
            try {
                BigDecimal v = eval(expr.toString());
                if (v != null) r = "= " + fmt(v);
            } catch (ArithmeticException e) {
                r = "Không chia được cho 0";
                result.setTextColor(Dyn.col(getContext(), R.color.error));
            } catch (NumberFormatException ignored) { }
        }
        result.setText(r);
    }

    // ---- input ----------------------------------------------------------------------------

    private static boolean isOp(char ch) {
        return ch == '+' || ch == '-' || ch == '*' || ch == '/';
    }

    private static char last() {
        return expr.length() > 0 ? expr.charAt(expr.length() - 1) : 0;
    }

    /** The number being typed: the run of digits and '.' at the end. */
    private static String tailNumber() {
        int i = expr.length();
        while (i > 0 && (Character.isDigit(expr.charAt(i - 1)) || expr.charAt(i - 1) == '.')) i--;
        return expr.substring(i);
    }

    private static void press(String k) {
        switch (k) {
            case "C":
                expr.setLength(0);
                done = false;
                return;
            case "⌫":
                if (done) expr.setLength(0);
                else if (expr.length() > 0) expr.setLength(expr.length() - 1);
                done = false;
                return;
            case "=":
                try {
                    BigDecimal v = eval(expr.toString());
                    if (v != null) {
                        expr.setLength(0);
                        expr.append(v.setScale(8, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
                        done = true;
                    }
                } catch (RuntimeException ignored) {
                    // division by zero: the line under the sum already says so
                }
                return;
            case "÷":
            case "×":
            case "−":
            case "+": {
                char op = k.equals("÷") ? '/' : k.equals("×") ? '*' : k.equals("−") ? '-' : '+';
                done = false;
                if (expr.length() == 0) {
                    if (op == '-') expr.append('-'); // a negative first number
                    return;
                }
                if (isOp(last())) {
                    if (expr.length() > 1) expr.setCharAt(expr.length() - 1, op);
                } else {
                    expr.append(op);
                }
                return;
            }
            case "%": {
                char l = last();
                if (Character.isDigit(l) || l == '.') expr.append('%');
                done = false;
                return;
            }
        }
        // A digit, 000 or the decimal comma.
        if (done) {
            expr.setLength(0);
            done = false;
        }
        if (last() == '%') return;
        String num = tailNumber();
        if (k.equals(",")) {
            if (num.indexOf('.') >= 0) return;
            if (num.isEmpty()) expr.append('0');
            expr.append('.');
            return;
        }
        if (num.replace(".", "").length() + k.length() > MAX_DIGITS) return;
        if (num.equals("0")) {
            if (k.charAt(0) == '0') return;
            expr.setLength(expr.length() - 1);
        } else if (num.isEmpty() && k.equals("000")) {
            k = "0";
        }
        expr.append(k);
    }

    // ---- arithmetic -----------------------------------------------------------------------

    private static BigDecimal hundredth(BigDecimal v) {
        return v.movePointLeft(2);
    }

    /**
     * The value of a sum as typed, or null when there is nothing to work out yet (a lone
     * number). × and ÷ before + and −. A percent after + or − is that share of what comes before
     * it (200.000 + 10% = 220.000); anywhere else it is a hundredth. Throws ArithmeticException
     * on division by zero.
     */
    static BigDecimal eval(String s) {
        List<BigDecimal> num = new ArrayList<>();
        List<Boolean> pct = new ArrayList<>();
        List<Character> ops = new ArrayList<>();
        boolean work = false;
        int i = 0, n = s.length();
        while (i < n) {
            int st = i;
            if (s.charAt(i) == '-') i++;
            while (i < n && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            String t = s.substring(st, i);
            if (t.isEmpty() || t.equals("-")) break;
            if (t.endsWith(".")) t += "0";
            num.add(new BigDecimal(t));
            boolean p = i < n && s.charAt(i) == '%';
            if (p) {
                i++;
                work = true;
            }
            pct.add(p);
            if (i >= n) break;
            char op = s.charAt(i++);
            if (i >= n) break; // an operator with nothing after it yet
            ops.add(op);
            work = true;
        }
        if (num.isEmpty() || !work) return null;
        while (ops.size() > num.size() - 1) ops.remove(ops.size() - 1);

        MathContext mc = MathContext.DECIMAL64;
        List<BigDecimal> term = new ArrayList<>();
        List<Boolean> termPct = new ArrayList<>();
        List<Character> add = new ArrayList<>();
        BigDecimal cur = num.get(0);
        boolean curPct = pct.get(0), single = true;
        for (int k = 0; k < ops.size(); k++) {
            char op = ops.get(k);
            BigDecimal v = num.get(k + 1);
            boolean vp = pct.get(k + 1);
            if (op == '*' || op == '/') {
                BigDecimal a = single && curPct ? hundredth(cur) : cur;
                BigDecimal b = vp ? hundredth(v) : v;
                cur = op == '*' ? a.multiply(b, mc) : a.divide(b, mc);
                single = false;
                curPct = false;
            } else {
                term.add(cur);
                termPct.add(single && curPct);
                add.add(op);
                cur = v;
                curPct = vp;
                single = true;
            }
        }
        term.add(cur);
        termPct.add(single && curPct);
        BigDecimal acc = termPct.get(0) ? hundredth(term.get(0)) : term.get(0);
        for (int k = 0; k < add.size(); k++) {
            BigDecimal t = term.get(k + 1);
            BigDecimal v = termPct.get(k + 1) ? acc.multiply(hundredth(t), mc) : t;
            acc = add.get(k) == '+' ? acc.add(v, mc) : acc.subtract(v, mc);
        }
        return acc;
    }

    // ---- writing numbers ------------------------------------------------------------------

    static String fmt(BigDecimal v) {
        DecimalFormatSymbols sy = new DecimalFormatSymbols(Locale.US);
        sy.setGroupingSeparator('.');
        sy.setDecimalSeparator(',');
        sy.setMinusSign('−');
        DecimalFormat f = new DecimalFormat("#,##0.########", sy);
        f.setRoundingMode(RoundingMode.HALF_UP);
        return f.format(v);
    }

    /** "1250000.5*3" as "1.250.000,5 × 3". */
    static String pretty(CharSequence s) {
        StringBuilder out = new StringBuilder();
        int i = 0, n = s.length();
        while (i < n) {
            char ch = s.charAt(i);
            if (Character.isDigit(ch) || ch == '.') {
                int st = i;
                while (i < n && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                String t = s.subSequence(st, i).toString();
                int dot = t.indexOf('.');
                out.append(group(dot < 0 ? t : t.substring(0, dot)));
                if (dot >= 0) out.append(',').append(t.substring(dot + 1));
                continue;
            }
            switch (ch) {
                case '+': out.append(" + "); break;
                case '-': out.append(i == 0 ? "−" : " − "); break;
                case '*': out.append(" × "); break;
                case '/': out.append(" ÷ "); break;
                default: out.append(ch);
            }
            i++;
        }
        return out.toString();
    }

    private static String group(String digits) {
        StringBuilder b = new StringBuilder();
        int n = digits.length();
        for (int k = 0; k < n; k++) {
            if (k > 0 && (n - k) % 3 == 0) b.append('.');
            b.append(digits.charAt(k));
        }
        return b.toString();
    }
}
