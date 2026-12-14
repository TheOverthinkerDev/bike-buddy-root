package ovtk.bikebuddy;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The driver's notes in the quick panel: one row per fact the driver filled in (activity ID,
 * plate, phone, account email), just the fact under its name. A tap copies that fact to the
 * clipboard and says so in a toast, ready to paste into a support chat. The facts are typed in
 * Settings › Ghi chú tài xế; {@code edit} leads there.
 */
final class NoteView extends LinearLayout {
    /** The last toast, replaced at once when another row is tapped. */
    private static Toast said;

    NoteView(Context c, Runnable edit) {
        super(c);
        setOrientation(VERTICAL);
        int ink = Dyn.col(c, R.color.on_surface), soft = Dyn.col(c, R.color.on_surface_variant);

        int filled = 0;
        for (int i = 0; i < Cfg.NOTE_N; i++) if (!Cfg.note(i).isEmpty()) filled++;
        if (filled == 0) {
            TextView t = Ui.text(c, "Chưa có ghi chú. Điền ID hoạt động, biển số xe, số điện thoại "
                    + "và email một lần trong Cài đặt, rồi chạm vào đây để chép.", Ui.BODY_M, soft);
            t.setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 4));
            addView(t);
            TextView go = Ui.button(c, "Điền ghi chú", Ui.B_TONAL, 48);
            go.setOnClickListener(v -> edit.run());
            LayoutParams gp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
            gp.gravity = Gravity.END;
            gp.topMargin = Ui.dp(c, 8);
            addView(go, gp);
            return;
        }

        int fill = Dyn.col(c, R.color.surface_container_highest);
        int n = 0;
        for (int i = 0; i < Cfg.NOTE_N; i++) {
            final String value = Cfg.note(i);
            if (value.isEmpty()) continue;
            final String name = Cfg.NOTE_NAME[i], what = Cfg.NOTE_SHORT[i];
            LinearLayout row = Ui.column(c);
            row.setMinimumHeight(Ui.dp(c, 64));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
            // A group of rows: large corners outside, small ones between, 2dp apart.
            boolean first = n == 0, last = n == filled - 1;
            row.setBackground(Ui.pressable(Ui.shape(c, fill, first ? Ui.R_MD : Ui.R_XS,
                    last ? Ui.R_MD : Ui.R_XS), ink));
            TextView val = Ui.text(c, value, Ui.TITLE_M, ink);
            val.setMaxLines(1);
            val.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row.addView(Ui.text(c, name, Ui.LABEL_M, soft));
            row.addView(val);
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription(name + ": " + value + ". Chạm để sao chép");
            row.setOnClickListener(v -> {
                if (!copy(c, name, value)) {
                    say(c, "Không sao chép được " + what);
                    return;
                }
                v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                say(c, "Đã sao chép " + what);
            });
            LayoutParams rp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
            if (n > 0) rp.topMargin = Ui.dp(c, 2);
            addView(row, rp);
            n++;
        }

        TextView change = Ui.button(c, "Sửa ghi chú", Ui.B_TEXT, 48);
        change.setOnClickListener(v -> edit.run());
        LayoutParams cp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
        cp.gravity = Gravity.END;
        cp.topMargin = Ui.dp(c, 4);
        addView(change, cp);
    }

    private static boolean copy(Context c, String name, String value) {
        try {
            c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(name, value));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void say(Context c, String s) {
        if (said != null) said.cancel();
        said = Toast.makeText(c.getApplicationContext(), s, Toast.LENGTH_SHORT);
        said.show();
    }
}
