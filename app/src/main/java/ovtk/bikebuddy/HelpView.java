package ovtk.bikebuddy;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Quick help for Grab jobs, in the quick panel: topics under group labels, one open at a time.
 * The text is in assets/hotro.txt, whose header explains its light markup: numbered steps,
 * bullets, arrows, a red warning box, and a "Kinh nghiệm tài xế" box that keeps other drivers'
 * tips apart from Grab's own rules.
 */
final class HelpView extends ScrollView {
    private static final int NORMAL = 0, WARN = 1, TIP = 2;

    private static final class Topic {
        String title;
        int icon;
        final List<String> lines = new ArrayList<>();
        LinearLayout block, body;
        ImageView arrow;
        View head;
        boolean built;
    }

    private final Context c;
    private final Runnable onResize;
    private final int maxH;
    private final List<Topic> topics = new ArrayList<>();

    /** onResize runs when a topic opens or closes, so the panel can find room for it. */
    HelpView(Context c, Runnable onResize) {
        super(c);
        this.c = c;
        this.onResize = onResize;
        maxH = Ui.dp(c, 380);
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        int ink = Dyn.col(c, R.color.on_surface), soft = Dyn.col(c, R.color.on_surface_variant);
        int accent = Dyn.col(c, R.color.primary);

        LinearLayout col = Ui.column(c);
        boolean afterLabel = false;
        for (Object o : load(c)) {
            if (o instanceof String) {
                TextView label = Ui.text(c, (String) o, Ui.LABEL_L, accent);
                label.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
                add(col, label, Ui.dp(c, 8));
                afterLabel = true;
                continue;
            }
            final Topic tp = (Topic) o;
            topics.add(tp);
            tp.block = Ui.column(c);
            tp.block.setBackground(Ui.shape(c, Dyn.col(c, R.color.surface_container_highest), Ui.R_MD));

            LinearLayout head = Ui.row(c);
            head.setMinimumHeight(Ui.dp(c, 48));
            head.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8));
            head.setBackground(Ui.stateLayer(c, ink, Ui.R_MD));
            if (tp.icon != 0) {
                LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24), 0);
                ip.setMarginEnd(Ui.dp(c, 16));
                head.addView(Ui.icon(c, tp.icon, accent), ip);
            }
            head.addView(Ui.text(c, tp.title, Ui.TITLE_S, ink), Ui.lp(0, Ui.WRAP, 1));
            tp.arrow = Ui.icon(c, R.drawable.ic_expand, soft);
            head.addView(tp.arrow, Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24), 0));
            head.setClickable(true);
            head.setFocusable(true);
            head.setOnClickListener(v -> toggle(tp));
            tp.head = head;
            tp.block.addView(head);

            tp.body = Ui.column(c);
            tp.body.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 16));
            tp.block.addView(tp.body);
            setOpen(tp, false, false);

            add(col, tp.block, afterLabel ? 0 : Ui.dp(c, 4));
            afterLabel = false;
        }
        if (topics.isEmpty()) {
            TextView t = Ui.text(c, "Chưa có thông tin hỗ trợ.", Ui.BODY_M, soft);
            t.setPadding(Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16));
            col.addView(t);
        } else if (topics.size() == 1) {
            setOpen(topics.get(0), true, false);
        }
        addView(col);
    }

    @Override
    protected void onMeasure(int w, int h) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
    }

    // ---- open and close -----------------------------------------------------------------------

    /** Opens a topic and closes the one that was open, so the short panel shows one at a time. */
    private void toggle(Topic t) {
        boolean show = t.body.getVisibility() != View.VISIBLE;
        if (show) {
            for (Topic o : topics) {
                if (o != t && o.body.getVisibility() == View.VISIBLE) setOpen(o, false, true);
            }
        }
        setOpen(t, show, true);
        if (show) scrollToTop(t.block);
        if (onResize != null) post(onResize);
    }

    private void setOpen(Topic t, boolean show, boolean animate) {
        if (show && !t.built) {
            fill(t.body, t.lines);
            t.built = true;
        }
        t.body.setVisibility(show ? View.VISIBLE : View.GONE);
        if (animate) {
            t.arrow.animate().rotation(show ? 180 : 0).setDuration(Ui.M_SHORT)
                    .setInterpolator(Ui.EASE).start();
        } else {
            t.arrow.setRotation(show ? 180 : 0);
        }
        t.head.setStateDescription(show ? "Đang mở" : "Đang đóng");
    }

    /** Once the opened topic is laid out, brings its title to the top of the panel. */
    private void scrollToTop(final View v) {
        getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                getViewTreeObserver().removeOnGlobalLayoutListener(this);
                smoothScrollTo(0, v.getTop());
            }
        });
    }

    // ---- topic text -----------------------------------------------------------------------------

    /** Builds a topic's text the first time it opens. */
    private void fill(LinearLayout body, List<String> lines) {
        LinearLayout box = null;
        int boxKind = NORMAL;
        boolean boxHead = false;
        for (String raw : lines) {
            String l = stripEnd(raw);
            if (l.trim().isEmpty()) {
                box = null;
                continue;
            }
            if (l.startsWith("!! ")) {
                box = box(WARN, l.substring(3).trim());
                boxKind = WARN;
                boxHead = true;
                add(body, box, Ui.dp(c, 12));
                continue;
            }
            int kind = NORMAL;
            if (l.startsWith("! ")) {
                kind = WARN;
                l = l.substring(2);
            } else if (l.startsWith("* ")) {
                kind = TIP;
                l = l.substring(2);
            }
            if (kind == NORMAL) {
                box = null;
                line(body, l, NORMAL, false);
                continue;
            }
            if (box == null || boxKind != kind) {
                boxHead = kind == TIP;
                box = box(kind, kind == TIP ? "Kinh nghiệm tài xế" : null);
                boxKind = kind;
                add(body, box, Ui.dp(c, 12));
            }
            line(box, l, kind, boxHead);
        }
        if (body.getChildCount() == 0) {
            body.addView(Ui.text(c, "Chưa có nội dung.", Ui.BODY_M,
                    Dyn.col(c, R.color.on_surface_variant)));
        }
    }

    /**
     * A box: filled red for warnings; outlined, with a tertiary title, for drivers' tips, so they
     * read as quieter than Grab's own rules.
     */
    private LinearLayout box(int kind, String title) {
        LinearLayout b = Ui.column(c);
        if (kind == WARN) {
            b.setBackground(Ui.shape(c, Dyn.col(c, R.color.error_container), Ui.R_SM));
        } else {
            GradientDrawable g = Ui.shape(c, 0, Ui.R_SM);
            g.setStroke(Ui.dp(c, 1), Dyn.col(c, R.color.outline_variant));
            b.setBackground(g);
        }
        int p = Ui.dp(c, 12);
        b.setPadding(p, p, p, p);
        if (title != null) {
            int accent = accent(kind);
            LinearLayout r = Ui.row(c);
            r.addView(Ui.icon(c, kind == WARN ? R.drawable.ic_warning : R.drawable.ic_lightbulb, accent),
                    Ui.lp(Ui.dp(c, 20), Ui.dp(c, 20), 0));
            LinearLayout.LayoutParams tp = Ui.lp(0, Ui.WRAP, 1);
            tp.setMarginStart(Ui.dp(c, 8));
            r.addView(Ui.text(c, rich(title), Ui.TITLE_S, accent), tp);
            b.addView(r);
        }
        return b;
    }

    /** One line of a topic: a subheading, a step, a bullet, an arrow or plain text. */
    private void line(LinearLayout parent, String l, int kind, boolean headed) {
        int indent = 0;
        while (indent < l.length() && l.charAt(indent) == ' ') indent++;
        String s = l.trim();
        int ink = ink(kind);
        int accent = accent(kind);

        if (s.startsWith("## ")) {
            add(parent, Ui.text(c, rich(s.substring(3).trim()), Ui.LABEL_L, accent), Ui.dp(c, 12));
            return;
        }
        View mark = null;
        String text = s;
        int dot = s.indexOf(". ");
        if (dot > 0 && dot <= 2 && isDigits(s.substring(0, dot))) {
            mark = badge(s.substring(0, dot), kind);
            text = s.substring(dot + 2);
        } else if (s.startsWith("- ")) {
            mark = glyph("•", accent);
            text = s.substring(2);
        } else if (s.startsWith("→ ")) {
            mark = glyph("→", accent);
            text = s.substring(2);
        } else if (kind == WARN && !headed) {
            mark = Ui.icon(c, R.drawable.ic_warning, accent);
        } else if (kind != NORMAL) {
            mark = glyph("•", accent);
        }
        TextView t = Ui.text(c, rich(text.trim()), Ui.BODY_M, ink);
        if (mark == null && indent == 0) {
            add(parent, t, Ui.dp(c, 6));
            return;
        }
        LinearLayout r = Ui.row(c);
        r.setGravity(Gravity.TOP);
        r.setPaddingRelative(Ui.dp(c, 28) * (indent / 2), 0, 0, 0);
        if (mark != null) {
            boolean fixed = !(mark instanceof TextView) || mark.getBackground() != null;
            r.addView(mark, Ui.lp(Ui.dp(c, 20), fixed ? Ui.dp(c, 20) : Ui.WRAP, 0));
        }
        LinearLayout.LayoutParams tp = Ui.lp(0, Ui.WRAP, 1);
        if (mark != null) tp.setMarginStart(Ui.dp(c, 8));
        r.addView(t, tp);
        add(parent, r, Ui.dp(c, 6));
    }

    /** Step number in a filled circle. */
    private TextView badge(String n, int kind) {
        int on = Dyn.col(c, kind == WARN ? R.color.error_container
                : kind == TIP ? R.color.on_tertiary : R.color.on_primary);
        TextView b = Ui.text(c, n, Ui.LABEL_M, on);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setBackground(Ui.shape(c, accent(kind), Ui.R_FULL));
        return b;
    }

    private TextView glyph(String g, int color) {
        TextView t = Ui.text(c, g, Ui.BODY_M, color);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Text colour. */
    private int ink(int kind) {
        if (kind == WARN) return Dyn.col(c, R.color.on_error_container);
        if (kind == TIP) return Dyn.col(c, R.color.on_surface_variant);
        return Dyn.col(c, R.color.on_surface);
    }

    /** Colour of bullets, arrows, step circles, subheadings and box titles. */
    private int accent(int kind) {
        if (kind == WARN) return Dyn.col(c, R.color.on_error_container);
        if (kind == TIP) return Dyn.col(c, R.color.tertiary);
        return Dyn.col(c, R.color.primary);
    }

    /** Adds a view with a gap above it, unless it is the first in its parent. */
    private static void add(LinearLayout parent, View v, int gap) {
        LinearLayout.LayoutParams p = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        if (parent.getChildCount() > 0) p.topMargin = gap;
        parent.addView(v, p);
    }

    /** "**word**" in bold. */
    private static CharSequence rich(String s) {
        if (!s.contains("**")) return s;
        SpannableStringBuilder b = new SpannableStringBuilder();
        boolean bold = false;
        int i = 0;
        while (true) {
            int j = s.indexOf("**", i);
            if (j < 0) {
                b.append(s, i, s.length());
                break;
            }
            int start = b.length();
            b.append(s, i, j);
            if (bold) {
                b.setSpan(new StyleSpan(Typeface.BOLD), start, b.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            bold = !bold;
            i = j + 2;
        }
        return b;
    }

    private static boolean isDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return !s.isEmpty();
    }

    private static String stripEnd(String s) {
        int e = s.length();
        while (e > 0 && Character.isWhitespace(s.charAt(e - 1))) e--;
        return s.substring(0, e);
    }

    // ---- file -----------------------------------------------------------------------------------

    /** Group labels (String) and topics, in file order; lines above the first are notes. */
    private static List<Object> load(Context c) {
        List<Object> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getAssets().open("hotro.txt"), StandardCharsets.UTF_8))) {
            Topic t = null;
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("@ ")) {
                    out.add(l.substring(2).trim());
                    t = null;
                } else if (l.startsWith("# ")) {
                    t = new Topic();
                    String h = l.substring(2);
                    int bar = h.lastIndexOf(" | ");
                    if (bar >= 0) {
                        t.icon = iconFor(h.substring(bar + 3).trim());
                        h = h.substring(0, bar);
                    }
                    t.title = h.trim();
                    out.add(t);
                } else if (t != null) {
                    t.lines.add(l);
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** Icons a topic may name; listed here (not looked up by name) so every one is kept. */
    private static int iconFor(String name) {
        switch (name) {
            case "undo": return R.drawable.ic_undo;
            case "pin": return R.drawable.ic_pin;
            case "payments": return R.drawable.ic_payments;
            case "doc": return R.drawable.ic_doc;
            case "block": return R.drawable.ic_block;
            case "lightbulb": return R.drawable.ic_lightbulb;
            case "helmet": return R.drawable.ic_helmet;
            case "schedule": return R.drawable.ic_schedule;
            default: return 0;
        }
    }
}
