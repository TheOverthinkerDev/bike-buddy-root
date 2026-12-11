package ovtk.bikebuddy;

import android.app.Activity;
import android.app.StatusBarManager;
import android.app.UiModeManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * How the app behaves: the floating button, what drive mode does, the Ki kernel switches, the
 * QR view. Every choice is stored at once and, where something is running, applied at once.
 */
public class SettingsActivity extends Activity {
    private Sw swDyn;
    private Sw swBubble, swHold, swGps, swLoud, swBypass, swFast, swQrBright;
    private Seg segSize, segIdle, segClean, segTheme, kiSeg;
    private TextView shortSub, aboutSub;
    private int kiMask;
    private boolean binding;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Screen sc = new Screen(this, "Cài đặt", true);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(root);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> sc.setLifted(y > 0));
        TextView[] o = new TextView[2];

        // --- the floating button
        root.addView(Ui.section(this, "Nút ảo"));
        LinearLayout g1 = Ui.column(this);
        swBubble = new Sw(this);
        g1.addView(Ui.switchItem(this, R.drawable.ic_bubble, "Hiện nút ảo",
                "Chỉ hiện khi chế độ chạy xe đang bật", swBubble, null));
        segSize = new Seg(this, null, new String[]{"Nhỏ", "Vừa", "Lớn"}, Ui.R_MD);
        g1.addView(option(R.drawable.ic_size, "Kích thước nút",
                "Nút lớn dễ bấm hơn khi máy gắn trên xe", segSize));
        segIdle = new Seg(this, null, new String[]{"Rõ", "Mờ vừa", "Mờ nhiều"}, Ui.R_MD);
        g1.addView(option(R.drawable.ic_opacity, "Độ mờ khi để yên",
                "Sau 3 giây không chạm, nút mờ đi để đỡ che bản đồ", segIdle));
        swHold = new Sw(this);
        g1.addView(Ui.switchItem(this, R.drawable.ic_search, "Giữ nút để khoanh tìm",
                "Mở Khoanh tròn để tìm kiếm của Google", swHold, null));
        g1.addView(nav(R.drawable.ic_apps, "Lối tắt trong bảng nhanh", o,
                v -> startActivity(new Intent(this, AppListActivity.class)
                        .putExtra(AppListActivity.EX_MODE, AppListActivity.M_SHORTCUT))));
        shortSub = o[1];
        Ui.sealGroup(g1);
        root.addView(g1);

        // --- what drive mode does
        root.addView(Ui.section(this, "Chế độ chạy xe"));
        LinearLayout g2 = Ui.column(this);
        swGps = new Sw(this);
        g2.addView(Ui.switchItem(this, R.drawable.ic_pin, "Giữ GPS luôn nóng",
                "Máy không mất vị trí khi tắt màn hình", swGps, null));
        swLoud = new Sw(this);
        g2.addView(Ui.switchItem(this, R.drawable.ic_volume, "Chuông to khi chạy xe",
                "Bỏ rung, chuông và thông báo to nhất; tắt chế độ thì trả lại như cũ", swLoud, null));
        segClean = new Seg(this, null, new String[]{"Tắt", "85%", "90%", "95%"}, Ui.R_MD);
        g2.addView(option(R.drawable.ic_memory, "Tự dọn RAM",
                "Dọn khi RAM đã dùng chạm mức này, mỗi lần cách nhau ít nhất 3 phút", segClean));
        Ui.sealGroup(g2);
        root.addView(g2);

        // --- Ki kernel switches, when the phone runs that kernel
        kiMask = Ki.mask();
        if (kiMask != 0) {
            root.addView(Ui.section(this, "Ki kernel khi chạy xe"));
            LinearLayout g3 = Ui.column(this);
            if (Ki.has(Ki.PROFILE)) {
                kiSeg = new Seg(this,
                        new int[]{R.drawable.ic_eco, R.drawable.ic_balance, R.drawable.ic_speed},
                        new String[]{"Tiết kiệm", "Cân bằng", "Hiệu năng"}, Ui.R_MD);
                kiSeg.setOnPick(i -> kiChoose(Ki.PROFILE, i));
                g3.addView(option(R.drawable.ic_speed, "Cấu hình hiệu năng",
                        "Tắt chế độ chạy xe thì trả lại như cũ", kiSeg));
            }
            if (Ki.has(Ki.BYPASS)) {
                swBypass = new Sw(this);
                g3.addView(Ui.switchItem(this, R.drawable.ic_plug, "Sạc thẳng",
                        "Điện vào thẳng máy, bỏ qua pin nên pin không nóng", swBypass, null));
                swBypass.setOnCheckedChangeListener((v, on) -> {
                    if (!binding) kiChoose(Ki.BYPASS, on ? 1 : 0);
                });
            }
            if (Ki.has(Ki.FAST)) {
                swFast = new Sw(this);
                g3.addView(Ui.switchItem(this, R.drawable.ic_bolt, "Ép sạc nhanh",
                        "Tăng dòng sạc khi cắm cổng USB thường", swFast, null));
                swFast.setOnCheckedChangeListener((v, on) -> {
                    if (!binding) kiChoose(Ki.FAST, on ? 1 : 0);
                });
            }
            Ui.sealGroup(g3);
            root.addView(g3);
        }

        // --- the QR view
        root.addView(Ui.section(this, "Mã QR thanh toán"));
        LinearLayout g4 = Ui.column(this);
        swQrBright = new Sw(this);
        g4.addView(Ui.switchItem(this, R.drawable.ic_qr, "Sáng tối đa khi hiện mã",
                "Thoát màn hình mã thì độ sáng trở lại như cũ", swQrBright, null));
        Ui.sealGroup(g4);
        root.addView(g4);

        // --- light or dark
        root.addView(Ui.section(this, "Giao diện"));
        LinearLayout g6 = Ui.column(this);
        segTheme = new Seg(this, null, new String[]{"Theo máy", "Sáng", "Tối"}, Ui.R_MD);
        g6.addView(option(R.drawable.ic_theme, "Sáng hoặc tối",
                "Áp dụng cho cả app, nút ảo và bảng nhanh", segTheme));
        swDyn = new Sw(this);
        if (Dyn.SUPPORTED) {
            g6.addView(Ui.switchItem(this, R.drawable.ic_palette, "Màu theo hình nền",
                    "Lấy bảng màu của máy thay cho màu xanh Grab", swDyn, null));
        }
        Ui.sealGroup(g6);
        root.addView(g6);

        // --- the rest
        root.addView(Ui.section(this, "Khác"));
        LinearLayout g5 = Ui.column(this);
        g5.addView(nav(R.drawable.ic_helmet, "Thêm nút “Chạy xe”", o, v -> addTile()));
        o[1].setText("Vào Trung tâm điều khiển, để bật tắt ngay từ thanh kéo xuống");
        String version = "";
        try {
            version = " " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) { }
        g5.addView(Ui.listItem(this, R.drawable.ic_info, "Bike Buddy" + version,
                "Đang kiểm tra quyền root…", null, o));
        aboutSub = o[1];
        Ui.sealGroup(g5);
        root.addView(g5);

        sc.show(sv, root);

        swBubble.setOnCheckedChangeListener((v, on) -> {
            if (binding) return;
            Cfg.cfg().edit().putBoolean("bubble", on).apply();
            if (on && !Settings.canDrawOverlays(this)) grantOverlayThenSync();
            else CoreService.sync(this);
            if (on && !Cfg.drive()) App.toast("Nút ảo sẽ hiện khi bạn bật chế độ chạy xe");
        });
        segSize.setOnPick(i -> {
            Cfg.cfg().edit().putInt("bubble_size", i).apply();
            Bubble.restyleLive();
        });
        segIdle.setOnPick(i -> {
            Cfg.cfg().edit().putInt("bubble_idle", i).apply();
            Bubble.restyleLive();
        });
        swHold.setOnCheckedChangeListener((v, on) -> {
            if (!binding) Cfg.cfg().edit().putBoolean("hold_cts", on).apply();
        });
        swGps.setOnCheckedChangeListener((v, on) -> {
            if (binding) return;
            Cfg.cfg().edit().putBoolean("gps_hot", on).apply();
            CoreService.sync(this);
        });
        segTheme.setOnPick(i -> {
            if (i == Cfg.theme()) return;
            Cfg.cfg().edit().putInt("theme", i).apply();
            // The system remembers this for the app and rebuilds its screens in the new scheme.
            getSystemService(UiModeManager.class).setApplicationNightMode(
                    i == 1 ? UiModeManager.MODE_NIGHT_NO
                            : i == 2 ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_AUTO);
        });
        swDyn.setOnCheckedChangeListener((v, on) -> {
            if (on == Dyn.on()) return;
            Dyn.set(on);
            Bubble.restyleLive();
            recreate(); // every view holds resolved colours
        });
        swLoud.setOnCheckedChangeListener((v, on) -> {
            if (binding) return;
            Cfg.cfg().edit().putBoolean("loud", on).apply();
            if (Cfg.drive()) App.io.execute(on ? Sound::loud : Sound::restore);
        });
        segClean.setOnPick(i -> {
            Cfg.cfg().edit().putInt("auto_clean", i).apply();
            CoreService.sync(this);
        });
        swQrBright.setOnCheckedChangeListener((v, on) -> {
            if (!binding) Cfg.cfg().edit().putBoolean("qr_bright", on).apply();
        });
    }

    /** A setting with a few fixed choices: the usual list item with the choices under it. */
    private LinearLayout option(int icon, String title, String sub, Seg seg) {
        LinearLayout col = Ui.column(this);
        col.addView(Ui.listItem(this, icon, title, sub, null, null));
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        sp.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 16));
        col.addView(seg, sp);
        return col;
    }

    private View nav(int icon, String title, TextView[] out, View.OnClickListener l) {
        LinearLayout r = Ui.listItem(this, icon, title, "",
                Ui.icon(this, R.drawable.ic_chevron, Dyn.col(this, R.color.on_surface_variant)), out);
        r.setOnClickListener(l);
        return r;
    }

    /** Stores the choice; in drive mode it also goes to the kernel right away. */
    private void kiChoose(final int what, final int v) {
        App.io.execute(() -> {
            final boolean ok = Ki.choose(what, v);
            runOnUiThread(() -> {
                if (!ok) App.toast("Kernel không nhận thay đổi này");
                else if (!Cfg.drive()) App.toast("Sẽ áp dụng khi bạn bật chế độ chạy xe");
                refresh();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        App.io.execute(() -> {
            final boolean ok = Root.check();
            if (ok) Ki.poll();
            runOnUiThread(() -> {
                // The Ki section is built for the switches found last time: rebuild if that changed.
                if (Ki.mask() != kiMask) {
                    recreate();
                    return;
                }
                aboutSub.setText(ok ? "Quyền root: đã có"
                        : "Chưa có quyền root. Mở KernelSU › Superuser và bật cho Bike Buddy.");
                aboutSub.setTextColor(Dyn.col(this, ok ? R.color.on_surface_variant : R.color.error));
                refresh();
            });
        });
    }

    private void refresh() {
        binding = true;
        swBubble.setChecked(Cfg.bubble());
        swHold.setChecked(Cfg.holdCts());
        swGps.setChecked(Cfg.gpsHot());
        swDyn.setChecked(Dyn.on());
        swLoud.setChecked(Cfg.loud());
        swQrBright.setChecked(Cfg.qrBright());
        segSize.select(Cfg.bubbleSize());
        segIdle.select(Cfg.bubbleIdle());
        segClean.select(Cfg.autoClean());
        segTheme.select(Cfg.theme());
        if (kiSeg != null) kiSeg.select(Ki.shown(Ki.PROFILE));
        if (swBypass != null) swBypass.setChecked(Ki.shown(Ki.BYPASS) == 1);
        if (swFast != null) swFast.setChecked(Ki.shown(Ki.FAST) == 1);
        binding = false;
        int nSc = Cfg.shortcuts().size();
        shortSub.setText(nSc == 0 ? "Chưa chọn" : nSc + " ứng dụng mở nhanh");
    }

    /** Overlay permission: root grants it silently; the settings page is the fallback. */
    private void grantOverlayThenSync() {
        App.io.execute(() -> {
            Root.run("cmd appops set " + Cfg.PKG + " SYSTEM_ALERT_WINDOW allow");
            runOnUiThread(() -> {
                if (Settings.canDrawOverlays(this)) {
                    CoreService.sync(this);
                } else {
                    App.toast("Hãy cho phép Bike Buddy hiển thị trên ứng dụng khác");
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable ignored) { }
                }
            });
        });
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) {
            App.toast("Mở Trung tâm điều khiển › Sửa, rồi kéo nút “Chạy xe” vào");
            return;
        }
        try {
            getSystemService(StatusBarManager.class).requestAddTileService(
                    new ComponentName(this, DriveTile.class), "Chạy xe",
                    Icon.createWithResource(this, R.drawable.ic_helmet), getMainExecutor(),
                    r -> {
                        if (r == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                            App.toast("Nút “Chạy xe” đã có trong Trung tâm điều khiển");
                        }
                    });
        } catch (Throwable t) {
            App.toast("Mở Trung tâm điều khiển › Sửa, rồi kéo nút “Chạy xe” vào");
        }
    }
}
