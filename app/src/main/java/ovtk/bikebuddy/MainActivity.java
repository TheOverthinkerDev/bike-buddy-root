package ovtk.bikebuddy;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static boolean setupDone;

    private TextView rootLine, driveSub, sleepSub, protSub, qrSub, heroTitle;
    private Sw swDrive;
    private LinearLayout hero;
    private GradientDrawable heroBg;
    private ImageView heroIcon;
    private ValueAnimator heroAnim;
    private final boolean builtDyn = Dyn.on();
    private int heroColor;
    private boolean binding;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final int onSurface = Dyn.col(this, R.color.on_surface);
        final int variant = Dyn.col(this, R.color.on_surface_variant);

        // Large top app bar: the big title scrolls with the page and the bar picks it up.
        final Screen sc = new Screen(this, "Bike Buddy", false);
        sc.title.setAlpha(0f);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(root);

        final LinearLayout head = Ui.column(this);
        head.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 24));
        head.addView(Ui.text(this, "Bike Buddy", Ui.HEADLINE_M, onSurface));
        rootLine = Ui.text(this, "Đang kiểm tra quyền root…", Ui.BODY_M, variant);
        head.addView(rootLine);
        root.addView(head);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            sc.setLifted(y > 0);
            float gone = head.getHeight() - Ui.dp(this, 40);
            sc.title.setAlpha(Math.max(0f, Math.min(1f, (y - gone) / Ui.dp(this, 24))));
        });

        // --- the one thing this app is for: a hero card that is the drive-mode switch
        hero = Ui.row(this);
        hero.setPadding(Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20));
        hero.setMinimumHeight(Ui.dp(this, 96));
        heroBg = Ui.shape(this, Dyn.col(this, R.color.surface_container_high), Ui.R_XL);
        hero.setBackground(Ui.pressable(heroBg, onSurface));
        heroIcon = Ui.icon(this, R.drawable.ic_helmet, variant);
        LinearLayout.LayoutParams hip = Ui.lp(Ui.dp(this, 32), Ui.dp(this, 32), 0);
        hip.setMarginEnd(Ui.dp(this, 16));
        hero.addView(heroIcon, hip);
        LinearLayout hcol = Ui.column(this);
        heroTitle = Ui.text(this, "Chế độ chạy xe", Ui.TITLE_L, onSurface);
        driveSub = Ui.text(this, "", Ui.BODY_M, variant);
        hcol.addView(heroTitle);
        hcol.addView(driveSub);
        hero.addView(hcol, Ui.lp(0, Ui.WRAP, 1));
        swDrive = new Sw(this);
        swDrive.setOnColors(Dyn.col(this, R.color.on_primary_container), Dyn.col(this, R.color.primary_container));
        LinearLayout.LayoutParams hsp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
        hsp.setMarginStart(Ui.dp(this, 16));
        hero.addView(swDrive, hsp);
        Ui.asSwitch(hero, swDrive);
        root.addView(hero);

        // --- the lists drive mode works from, the tools, and the way into settings
        root.addView(Ui.section(this, "Quản lý"));
        LinearLayout g2 = Ui.column(this);
        TextView[] o = new TextView[2];
        g2.addView(navItem(R.drawable.ic_sleep, "Ứng dụng cho ngủ", o,
                v -> openList(AppListActivity.M_SLEEP)));
        sleepSub = o[1];
        g2.addView(navItem(R.drawable.ic_shield, "Ứng dụng được bảo vệ", o,
                v -> openList(AppListActivity.M_PROTECT)));
        protSub = o[1];
        g2.addView(navItem(R.drawable.ic_qr, "Mã QR thanh toán", o,
                v -> startActivity(new Intent(this, QrListActivity.class))));
        qrSub = o[1];
        g2.addView(navItem(R.drawable.ic_gps, "Vệ tinh GPS và A-GPS", o,
                v -> startActivity(new Intent(this, GpsActivity.class))));
        o[1].setText("Xem tín hiệu, nạp lại dữ liệu hỗ trợ định vị");
        g2.addView(navItem(R.drawable.ic_settings, "Cài đặt", o,
                v -> startActivity(new Intent(this, SettingsActivity.class))));
        o[1].setText("Nút ảo, bảng nhanh, ghi chú tài xế, chế độ chạy xe, kernel, giao diện");
        Ui.sealGroup(g2);
        root.addView(g2);

        sc.show(sv, root);

        swDrive.setOnCheckedChangeListener((v, on) -> {
            paintHero(on, true);
            if (binding) return;
            DriveMode.setAsync(on, r -> App.toast(r.msg));
            refresh();
        });
    }

    /** The hero card takes the brand container colour while drive mode is on. */
    private void paintHero(boolean on, boolean animate) {
        final int from = heroColor;
        final int to = Dyn.col(this, on ? R.color.primary_container : R.color.surface_container_high);
        int title = Dyn.col(this, on ? R.color.on_primary_container : R.color.on_surface);
        int sub = Dyn.col(this, on ? R.color.on_primary_container : R.color.on_surface_variant);
        heroTitle.setTextColor(title);
        driveSub.setTextColor(sub);
        heroIcon.setImageTintList(ColorStateList.valueOf(sub));
        heroColor = to;
        if (heroAnim != null) heroAnim.cancel();
        if (!animate || from == 0 || from == to) {
            heroBg.setColor(to);
            return;
        }
        heroAnim = ValueAnimator.ofArgb(from, to);
        heroAnim.setDuration(Ui.M_MEDIUM);
        heroAnim.setInterpolator(Ui.EASE);
        heroAnim.addUpdateListener(x -> heroBg.setColor((int) x.getAnimatedValue()));
        heroAnim.start();
    }

    private View navItem(int icon, String title, TextView[] out, View.OnClickListener l) {
        LinearLayout r = Ui.listItem(this, icon, title, "",
                Ui.icon(this, R.drawable.ic_chevron, Dyn.col(this, R.color.on_surface_variant)), out);
        r.setOnClickListener(l);
        return r;
    }

    private void openList(int mode) {
        startActivity(new Intent(this, AppListActivity.class).putExtra(AppListActivity.EX_MODE, mode));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (builtDyn != Dyn.on()) { // changed in Settings: the views hold resolved colours
            recreate();
            return;
        }
        refresh();
        App.io.execute(() -> {
            final boolean ok = Root.check();
            if (ok && !setupDone) {
                Root.run(DriveMode.setupScript());
                setupDone = true;
            }
            if (ok) Ki.poll();
            runOnUiThread(() -> {
                refresh();
                rootLine.setText(ok ? "Quyền root: đã có"
                        : "Chưa có quyền root. Mở KernelSU › Superuser và bật cho Bike Buddy.");
                rootLine.setTextColor(Dyn.col(this, ok ? R.color.on_surface_variant : R.color.error));
                // The service may have been waiting on a permission root just granted.
                if (ok) CoreService.sync(this);
            });
        });
    }

    private final Runnable driveWatch = this::refresh;

    @Override
    protected void onStart() {
        super.onStart();
        DriveMode.watchers.add(driveWatch);
    }

    @Override
    protected void onStop() {
        DriveMode.watchers.remove(driveWatch);
        super.onStop();
    }

    private void refresh() {
        binding = true;
        // While a switch is under way show where it is heading, wherever it was started.
        boolean drive = DriveMode.busy ? DriveMode.target : Cfg.drive();
        swDrive.setChecked(drive);
        swDrive.setEnabled(!DriveMode.busy);
        binding = false;
        paintHero(drive, false);

        int nSleep = Cfg.sleepMap().size(), nProt = Cfg.protect().size();
        int nRev = Cfg.cfg().getStringSet("revived", java.util.Collections.<String>emptySet()).size();
        driveSub.setText(DriveMode.busy ? "Đang xử lý…"
                : drive ? "Đang bật · " + Cfg.restore().getAll().size() + " app ngủ"
                + (nRev > 0 ? " · " + nRev + " tự chạy lại" : "")
                : "Đang tắt");
        sleepSub.setText(nSleep == 0 ? "Chưa chọn ứng dụng nào" : nSleep + " ứng dụng");
        protSub.setText(nProt == 0 ? "Chưa chọn (nên thêm Grab Driver)"
                : nProt + " ứng dụng không bị hệ thống tắt");
        int nQr = Qr.list().size();
        qrSub.setText(nQr == 0 ? "Chưa có mã · thêm để mở nhanh từ nút ảo"
                : nQr + " mã · hiện toàn màn hình từ nút ảo");
    }
}
