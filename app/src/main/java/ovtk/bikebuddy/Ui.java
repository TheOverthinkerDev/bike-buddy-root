package ovtk.bikebuddy;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The app's Material 3 kit: shape and type tokens plus the handful of components the screens use.
 * Colours are the roles in res/values(-night)/res.xml; nothing here hardcodes a colour.
 * The whole UI is built in code (no layout files, no libraries) to keep the APK tiny.
 */
final class Ui {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    // Shape scale, corner radius in dp.
    static final int R_XS = 4, R_SM = 8, R_MD = 12, R_LG = 16, R_LG_INC = 20, R_XL = 28, R_FULL = 1000;

    // Type scale: {size sp, line height sp, weight, tracking sp}.
    static final float[] HEADLINE_M = {28, 36, 400, 0f};
    static final float[] HEADLINE_S = {24, 32, 400, 0f};
    static final float[] TITLE_L = {22, 28, 400, 0f};
    static final float[] TITLE_M = {16, 24, 500, 0.15f};
    static final float[] TITLE_S = {14, 20, 500, 0.1f};
    static final float[] BODY_L = {16, 24, 400, 0.5f};
    static final float[] BODY_M = {14, 20, 400, 0.25f};
    static final float[] BODY_S = {12, 16, 400, 0.4f};
    static final float[] LABEL_L = {14, 20, 500, 0.1f};
    static final float[] LABEL_M = {12, 16, 500, 0.5f};
    static final float[] LABEL_S = {11, 16, 500, 0.5f};

    // Motion: every animation in the app takes its duration (ms) and easing from here.
    // SHORT for small utility changes (a colour, a fade), MEDIUM for a control changing state,
    // ENTER for something coming onto the screen.
    static final int M_SHORT = 200, M_MEDIUM = 300, M_ENTER = 400;
    /** Standard / emphasized: begins and ends on screen. */
    static final Interpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** Emphasized decelerate: enters the screen. */
    static final Interpolator EASE_IN = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    // Button variants, by falling emphasis.
    static final int B_FILLED = 0, B_TONAL = 1, B_OUTLINED = 2, B_TEXT = 3;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static int sp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                c.getResources().getDisplayMetrics()));
    }

    /** The colour with its alpha replaced, for state layers and disabled content. */
    static int alpha(int color, float a) {
        return (color & 0x00FFFFFF) | (Math.round(a * 255) << 24);
    }

    // ---- shape ------------------------------------------------------------------------------

    static GradientDrawable shape(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /** A container whose top and bottom corners differ, as list items in a group need. */
    static GradientDrawable shape(Context c, int color, float topDp, float bottomDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float t = dp(c, topDp), b = dp(c, bottomDp);
        g.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
        return g;
    }

    /** Wraps a container in the pressed state layer of its content colour, clipped to it. */
    static Drawable pressable(Drawable container, int contentColor) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(contentColor, 0.12f)), container, null);
    }

    /** State layer alone, for content that has no container of its own. */
    static Drawable stateLayer(Context c, int contentColor, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(contentColor, 0.12f)), null,
                shape(c, 0xFFFFFFFF, radiusDp));
    }

    // ---- type -------------------------------------------------------------------------------

    static void type(TextView t, float[] style) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, style[0]);
        t.setLineHeight(sp(t.getContext(), style[1]));
        t.setTypeface(Typeface.create(Typeface.DEFAULT, (int) style[2], false));
        t.setLetterSpacing(style[3] / style[0]);
    }

    static TextView text(Context c, CharSequence s, float[] style, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        type(t, style);
        t.setTextColor(color);
        return t;
    }

    // ---- layout -----------------------------------------------------------------------------

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // ---- icons ------------------------------------------------------------------------------

    static ImageView icon(Context c, int res, int tint) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(tint));
        return v;
    }

    /** Standard icon button: 24dp glyph, 40dp state layer, 48dp touch target. */
    static ImageView iconButton(Context c, int res, String description) {
        int tint = Dyn.col(c, R.color.on_surface_variant);
        ImageView v = icon(c, res, tint);
        // Background first: an inset drawable brings its own padding and would replace ours.
        v.setBackground(new InsetDrawable(stateLayer(c, tint, R_FULL), dp(c, 4)));
        int p = dp(c, 12);
        v.setPadding(p, p, p, p);
        v.setLayoutParams(lp(dp(c, 48), dp(c, 48), 0));
        v.setContentDescription(description);
        v.setClickable(true);
        v.setFocusable(true);
        return v;
    }

    // ---- buttons and chips ------------------------------------------------------------------

    /**
     * Common button, fully rounded. 56dp tall for a screen's main actions, 48dp where space is
     * tight; both are comfortable to hit with a thumb while the phone is on a bike mount.
     */
    static TextView button(Context c, String label, int kind, int heightDp) {
        int fill, content;
        if (kind == B_FILLED) {
            fill = Dyn.col(c, R.color.primary);
            content = Dyn.col(c, R.color.on_primary);
        } else if (kind == B_TONAL) {
            fill = Dyn.col(c, R.color.secondary_container);
            content = Dyn.col(c, R.color.on_secondary_container);
        } else {
            fill = 0;
            content = Dyn.col(c, R.color.primary);
        }
        int off = Dyn.col(c, R.color.on_surface);
        int[][] states = {{-android.R.attr.state_enabled}, {}};

        TextView b = new TextView(c);
        b.setText(label);
        type(b, heightDp >= 56 ? TITLE_M : LABEL_L);
        b.setTextColor(new ColorStateList(states, new int[]{alpha(off, 0.38f), content}));
        b.setGravity(Gravity.CENTER);
        b.setMaxLines(1);
        b.setMinHeight(dp(c, heightDp));
        int pad = dp(c, heightDp >= 56 ? 24 : 16);
        b.setPadding(pad, 0, pad, 0);

        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, R_FULL));
        if (kind == B_FILLED || kind == B_TONAL) {
            g.setColor(new ColorStateList(states, new int[]{alpha(off, 0.10f), fill}));
        } else {
            g.setColor(0);
            if (kind == B_OUTLINED) g.setStroke(dp(c, 1), Dyn.col(c, R.color.outline_variant));
        }
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(content, 0.12f)), g,
                shape(c, 0xFFFFFFFF, R_FULL)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        return b;
    }

    /** Assist chip: 32dp tall, outlined; the invisible margin above and below makes it 48dp to touch. */
    static TextView chip(Context c, String label) {
        TextView t = text(c, label, LABEL_L, Dyn.col(c, R.color.on_surface));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 48));
        GradientDrawable g = shape(c, 0, R_SM);
        g.setStroke(dp(c, 1), Dyn.col(c, R.color.outline_variant));
        Drawable d = new RippleDrawable(
                ColorStateList.valueOf(Dyn.col(c, R.color.state_layer)), g, shape(c, 0xFFFFFFFF, R_SM));
        t.setBackground(new InsetDrawable(d, 0, dp(c, 8), 0, dp(c, 8)));
        t.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    // ---- lists ------------------------------------------------------------------------------

    /** Subheader over a list group. */
    static TextView section(Context c, String label) {
        TextView t = text(c, label, TITLE_S, Dyn.col(c, R.color.on_surface_variant));
        t.setPadding(dp(c, 16), dp(c, 24), dp(c, 16), dp(c, 8));
        return t;
    }

    /**
     * Two-line list item: leading icon, headline over supporting text, optional trailing view.
     * The headline and supporting labels come back in out[0] and out[1].
     */
    static LinearLayout listItem(Context c, int iconRes, String title, String sub, View trailing,
                                 TextView[] out) {
        LinearLayout r = row(c);
        r.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        r.setMinimumHeight(dp(c, 72));
        if (iconRes != 0) {
            LinearLayout.LayoutParams ip = lp(dp(c, 24), dp(c, 24), 0);
            ip.setMarginEnd(dp(c, 16));
            r.addView(icon(c, iconRes, Dyn.col(c, R.color.on_surface_variant)), ip);
        }
        LinearLayout col = column(c);
        TextView t = text(c, title, BODY_L, Dyn.col(c, R.color.on_surface));
        TextView s = text(c, sub, BODY_M, Dyn.col(c, R.color.on_surface_variant));
        col.addView(t);
        col.addView(s);
        r.addView(col, lp(0, WRAP, 1));
        if (trailing != null) {
            LinearLayout.LayoutParams tp = lp(WRAP, WRAP, 0);
            tp.setMarginStart(dp(c, 16));
            r.addView(trailing, tp);
        }
        if (out != null) {
            out[0] = t;
            out[1] = s;
        }
        return r;
    }

    /** List item whose trailing control is a switch; the whole row toggles it. */
    static LinearLayout switchItem(Context c, int iconRes, String title, String sub, final Sw s,
                                   TextView[] out) {
        LinearLayout r = listItem(c, iconRes, title, sub, s, out);
        asSwitch(r, s);
        return r;
    }

    /** Makes a container the click target and the screen-reader node of the switch inside it. */
    static void asSwitch(View container, final Sw s) {
        container.setOnClickListener(v -> {
            if (s.isEnabled()) s.toggle();
        });
        container.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(s.isChecked());
                info.setEnabled(s.isEnabled());
            }
        });
    }

    /**
     * Gives the items of a vertical group their containers: separate tonal surfaces 2dp apart,
     * with large corners on the outside of the group and small ones between items.
     */
    static void sealGroup(LinearLayout group) {
        Context c = group.getContext();
        int fill = Dyn.col(c, R.color.surface_container);
        int content = Dyn.col(c, R.color.on_surface);
        int n = group.getChildCount();
        for (int i = 0; i < n; i++) {
            View v = group.getChildAt(i);
            v.setBackground(pressable(shape(c, fill, i == 0 ? R_LG_INC : R_XS,
                    i == n - 1 ? R_LG_INC : R_XS), content));
            if (i > 0) ((LinearLayout.LayoutParams) v.getLayoutParams()).topMargin = dp(c, 2);
        }
    }

    // ---- text field and dialog --------------------------------------------------------------

    /** Outlined text field, one line; the outline thickens and takes the primary colour on focus. */
    static EditText field(final Context c, String hint, int maxLen) {
        EditText e = new EditText(c);
        type(e, BODY_L);
        e.setTextColor(Dyn.col(c, R.color.on_surface));
        e.setHintTextColor(Dyn.col(c, R.color.on_surface_variant));
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        final GradientDrawable g = shape(c, 0, R_XS);
        g.setStroke(dp(c, 1), Dyn.col(c, R.color.outline));
        e.setBackground(g);
        e.setMinHeight(dp(c, 56));
        e.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        e.setOnFocusChangeListener((v, on) -> g.setStroke(dp(c, on ? 2 : 1),
                Dyn.col(c, on ? R.color.primary : R.color.outline)));
        return e;
    }

    /** Basic dialog asking to confirm one action; {@code onOk} runs when it is confirmed. */
    static void confirm(Activity a, String title, String body, String action, final Runnable onOk) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout col = column(a);
        col.setPadding(dp(a, 24), dp(a, 24), dp(a, 24), dp(a, 16));
        col.setBackground(shape(a, Dyn.col(a, R.color.surface_container_high), R_XL));
        col.addView(text(a, title, HEADLINE_S, Dyn.col(a, R.color.on_surface)));
        TextView b = text(a, body, BODY_M, Dyn.col(a, R.color.on_surface_variant));
        b.setPadding(0, dp(a, 16), 0, dp(a, 16));
        col.addView(b);
        LinearLayout acts = row(a);
        acts.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView no = button(a, "Huỷ", B_TEXT, 48), yes = button(a, action, B_TEXT, 48);
        no.setOnClickListener(v -> d.dismiss());
        yes.setOnClickListener(v -> {
            d.dismiss();
            onOk.run();
        });
        acts.addView(no);
        acts.addView(yes);
        col.addView(acts);
        d.setContentView(col);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            int screen = a.getWindowManager().getCurrentWindowMetrics().getBounds().width();
            w.setLayout(Math.min(dp(a, 360), screen - dp(a, 48)), WRAP);
        }
        d.show();
    }
}
