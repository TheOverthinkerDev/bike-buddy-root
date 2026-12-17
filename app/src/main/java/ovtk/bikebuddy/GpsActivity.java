package ovtk.bikebuddy;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/** Live satellite status plus the two A-GPS refresh buttons. */
public class GpsActivity extends Activity {
    private TextView vSats, vAcc, vSig, vTtff, state;
    private SatView bars;
    private final Runnable onGps = this::render;
    private boolean askedRoot;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final int variant = Dyn.col(this, R.color.on_surface_variant);

        final Screen sc = new Screen(this, "Vệ tinh GPS", true);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(root);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> sc.setLifted(y > 0));

        state = Ui.text(this, "", Ui.BODY_M, variant);
        state.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 16));
        root.addView(state);

        LinearLayout r1 = Ui.row(this), r2 = Ui.row(this);
        vSats = tile(r1, "Vệ tinh dùng / thấy", 0);
        vAcc = tile(r1, "Độ chính xác", 8);
        vSig = tile(r2, "Tín hiệu trung bình", 0);
        vTtff = tile(r2, "Bắt vị trí lần đầu", 8);
        root.addView(r1);
        root.addView(r2);

        // Outlined card: the chart is reference material, a step quieter than the numbers.
        LinearLayout chart = Ui.column(this);
        GradientDrawable cb = Ui.shape(this, Dyn.col(this, R.color.surface), Ui.R_MD);
        cb.setStroke(Ui.dp(this, 1), Dyn.col(this, R.color.outline_variant));
        chart.setBackground(cb);
        chart.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        chart.addView(Ui.text(this, "Cường độ tín hiệu từng vệ tinh (dB-Hz)", Ui.TITLE_S,
                Dyn.col(this, R.color.on_surface)));
        bars = new SatView(this);
        chart.addView(bars, Ui.lp(Ui.MATCH, Ui.dp(this, 176), 0));
        chart.addView(Ui.text(this,
                "Cột đậm: đang dùng để tính vị trí. G GPS · R GLONASS · E Galileo · C BeiDou · J QZSS",
                Ui.BODY_S, variant));
        root.addView(chart);

        TextView soft = Ui.button(this, "Nạp lại A-GPS", Ui.B_FILLED, 56);
        soft.setOnClickListener(v -> App.toast(Gps.agps(false)));
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        sp.topMargin = Ui.dp(this, 24);
        root.addView(soft, sp);

        TextView cold = Ui.button(this, "Xoá dữ liệu cũ và nạp lại", Ui.B_OUTLINED, 56);
        cold.setOnClickListener(v -> {
            if (wipedLately()) return;
            Ui.confirm(this, "Xoá dữ liệu định vị?",
                    "Máy sẽ bắt vị trí lại từ đầu, mất khoảng 30–60 giây ngoài trời, có khi lâu hơn. "
                            + "Chỉ nên xoá khi vị trí bị trôi hoặc sai hẳn.",
                    "Xoá", () -> {
                        // Asked again: a double tap can open two of these dialogs.
                        if (wipedLately()) return;
                        Gps.ttffMs = -1;
                        App.toast(Gps.agps(true));
                    });
        });
        LinearLayout.LayoutParams cp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        cp.topMargin = Ui.dp(this, 8);
        root.addView(cold, cp);

        TextView note = Ui.text(this,
                "Nạp lại A-GPS tải mới quỹ đạo vệ tinh và giờ, giúp bắt vị trí nhanh hơn; cần có mạng. "
                        + "Xoá dữ liệu cũ là khởi động lạnh, chỉ nên dùng khi vị trí bị trôi hoặc sai hẳn. "
                        + "App không làm giả vị trí, chỉ giúp chip GPS của máy làm việc tốt nhất.",
                Ui.BODY_S, variant);
        note.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), 0);
        root.addView(note);

        sc.show(sv, root);
    }

    /** True, with a toast saying how long is left, while it is too soon to wipe again. */
    private static boolean wipedLately() {
        long s = (Gps.coldWaitMs() + 999) / 1000;
        if (s <= 0) return false;
        App.toast("Vừa xoá xong, chờ thêm " + (s >= 60 ? s / 60 + " phút " : "") + s % 60 + " giây nữa");
        return true;
    }

    /** Filled card holding one number. */
    private TextView tile(LinearLayout row, String label, int startDp) {
        LinearLayout c = Ui.column(this);
        c.setBackground(Ui.shape(this, Dyn.col(this, R.color.surface_container_highest), Ui.R_MD));
        c.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        c.addView(Ui.text(this, label, Ui.LABEL_M, Dyn.col(this, R.color.on_surface_variant)));
        TextView v = Ui.text(this, "—", Ui.HEADLINE_S, Dyn.col(this, R.color.on_surface));
        c.addView(v);
        LinearLayout.LayoutParams p = Ui.lp(0, Ui.WRAP, 1);
        p.setMarginStart(Ui.dp(this, startDp));
        p.bottomMargin = Ui.dp(this, 8);
        row.addView(c, p);
        return v;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Gps.listeners.add(onGps);
        start();
        render();
    }

    private void start() {
        if (Gps.acquire("ui")) return;
        if (!askedRoot) {
            // Let root grant the permission; fall back to the normal dialog.
            askedRoot = true;
            App.io.execute(() -> {
                Root.run(DriveMode.setupScript());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (!Gps.acquire("ui")) {
                        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
                    }
                    render();
                });
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        Gps.acquire("ui");
        render();
    }

    @Override
    protected void onPause() {
        Gps.listeners.remove(onGps);
        Gps.release("ui");
        super.onPause();
    }

    private void render() {
        if (!Gps.running) {
            state.setText("Chưa có quyền vị trí hoặc GPS đang tắt");
        } else if (Gps.hasFix()) {
            state.setText(String.format(Locale.US, "Đã có vị trí · tốc độ %.0f km/h", Gps.speed * 3.6f));
        } else {
            state.setText("Đang dò vệ tinh… ra chỗ thoáng để bắt nhanh hơn");
        }
        vSats.setText(Gps.running ? Gps.used + " / " + Gps.inView : "—");
        vAcc.setText(Gps.hasFix() ? String.format(Locale.US, "±%.0f m", Gps.acc) : "—");
        vSig.setText(Gps.used > 0 ? String.format(Locale.US, "%.0f dB", Gps.cn0Avg) : "—");
        vTtff.setText(Gps.ttffMs >= 0 ? String.format(Locale.US, "%.1f giây", Gps.ttffMs / 1000f) : "—");
        bars.invalidate();
    }

    /** Bar per satellite, height = signal strength; reads straight from {@link Gps}. */
    static final class SatView extends View {
        private static final float MAX = 50f;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        SatView(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas cv) {
            final float[] cn = Gps.cn0;
            final boolean[] us = Gps.usedIn;
            final int[] sv = Gps.svid, ty = Gps.type;
            int n = 0;
            for (float f : cn) if (f > 0) n++;
            final int w = getWidth(), h = getHeight();
            final int labelH = Ui.dp(getContext(), 16), top = Ui.dp(getContext(), 8);
            final int accent = Dyn.col(getContext(), R.color.primary);
            final int dim = Dyn.col(getContext(), R.color.outline_variant);
            final int sub = Dyn.col(getContext(), R.color.on_surface_variant);
            p.setTextAlign(Paint.Align.CENTER);
            if (n == 0) {
                p.setColor(sub);
                p.setTextSize(Ui.sp(getContext(), Ui.BODY_M[0]));
                cv.drawText("Chưa thấy vệ tinh nào", w / 2f, h / 2f, p);
                return;
            }
            float slot = Math.min(Ui.dp(getContext(), 28), (float) w / n);
            float bw = slot * 0.62f;
            float x = (w - slot * n) / 2f + slot / 2f;
            float area = h - labelH - top;
            p.setTextSize(Ui.sp(getContext(), Ui.LABEL_S[0]));
            boolean labels = slot >= Ui.dp(getContext(), 20);
            for (int i = 0; i < cn.length; i++) {
                if (cn[i] <= 0) continue;
                float bh = Math.max(Ui.dp(getContext(), 2), area * Math.min(cn[i], MAX) / MAX);
                p.setColor(us[i] ? accent : dim);
                cv.drawRoundRect(x - bw / 2, top + area - bh, x + bw / 2, top + area,
                        bw / 3, bw / 3, p);
                if (labels) {
                    p.setColor(sub);
                    cv.drawText(Gps.constellation(ty[i]) + sv[i], x, h - Ui.dp(getContext(), 3), p);
                }
                x += slot;
            }
        }
    }
}
