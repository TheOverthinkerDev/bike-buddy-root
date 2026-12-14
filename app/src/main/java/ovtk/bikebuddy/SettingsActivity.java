package ovtk.bikebuddy;

import android.Manifest;
import android.app.Activity;
import android.app.StatusBarManager;
import android.app.UiModeManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How the app behaves. The first page is a short index, one row per area with a line on how it
 * is set now; each row opens that area's own page (the same activity, another page number).
 * Every choice is stored at once and, where something is running, applied at once.
 */
public class SettingsActivity extends Activity {
    static final String EX_PAGE = "page";
    /** Asks for the camera and microphone at once: emergency video was tapped without them. */
    static final String EX_ASK_REC = "ask_rec";
    static final int P_INDEX = 0, P_BUBBLE = 1, P_PANEL = 2, P_DRIVE = 3, P_KI = 4, P_LOOK = 5,
            P_NOTE = 6;
    private static final String[] TITLE = {
            "Cài đặt", "Nút ảo", "Bảng nhanh", "Chế độ chạy xe", "Ki kernel", "Giao diện",
            "Ghi chú tài xế"};
    private static final String[] OPEN_AS = {"Toàn màn hình", "Cửa sổ nổi"};
    private static final int ASK_REC = 7;
    private static final String[] SIZE = {"Nhỏ", "Vừa", "Lớn"};
    private static final String[] IDLE = {"Rõ", "Mờ vừa", "Mờ nhiều"};
    private static final String[] THEME = {"Theo máy", "Sáng", "Tối"};
    private static final String[] PROFILE = {"Tiết kiệm", "Cân bằng", "Hiệu năng"};

    private int page;
    // Only the controls of the page on show exist; the others stay null.
    private Sw swDyn, swBubble, swHold, swGps, swLoud, swBypass, swFast, swQrBright;
    private Sw[] swQa;
    private Seg segSize, segIdle, segClean, segTheme, kiSeg, segWin;
    private TextView shortSub, aboutSub, brightVal;
    private Slider slBright;
    private final TextView[] pageSub = new TextView[TITLE.length];
    private int kiMask;
    private boolean binding;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        page = getIntent().getIntExtra(EX_PAGE, P_INDEX);
        if (page < 0 || page >= TITLE.length) page = P_INDEX;
        kiMask = Ki.mask();
        final Screen sc = new Screen(this, TITLE[page], true);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(root);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> sc.setLifted(y > 0));
        switch (page) {
            case P_BUBBLE: bubblePage(root); break;
            case P_PANEL: panelPage(root); break;
            case P_DRIVE: drivePage(root); break;
            case P_KI: kiPage(root); break;
            case P_LOOK: lookPage(root); break;
            case P_NOTE: notePage(root); break;
            default: indexPage(root);
        }
        sc.show(sv, root);
        if (b == null && getIntent().getBooleanExtra(EX_ASK_REC, false)) askRec();
    }

    // ---- pages ----------------------------------------------------------------------------

    private void indexPage(LinearLayout root) {
        LinearLayout g = Ui.column(this);
        g.addView(pageItem(P_BUBBLE, R.drawable.ic_bubble));
        g.addView(pageItem(P_PANEL, R.drawable.ic_apps));
        g.addView(pageItem(P_NOTE, R.drawable.ic_badge));
        g.addView(pageItem(P_DRIVE, R.drawable.ic_helmet));
        if (kiMask != 0) g.addView(pageItem(P_KI, R.drawable.ic_speed));
        g.addView(pageItem(P_LOOK, R.drawable.ic_theme));
        Ui.sealGroup(g);
        root.addView(g);

        root.addView(Ui.section(this, "Khác"));
        LinearLayout g2 = Ui.column(this);
        TextView[] o = new TextView[2];
        g2.addView(nav(R.drawable.ic_helmet, "Thêm nút “Chạy xe”", o, v -> addTile()));
        o[1].setText("Vào Trung tâm điều khiển, để bật tắt ngay từ thanh kéo xuống");
        String version = "";
        try {
            version = " " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) { }
        g2.addView(Ui.listItem(this, R.drawable.ic_info, "Bike Buddy" + version,
                "Đang kiểm tra quyền root…", null, o));
        aboutSub = o[1];
        Ui.sealGroup(g2);
        root.addView(g2);
    }

    private void bubblePage(LinearLayout root) {
        LinearLayout g = Ui.column(this);
        swBubble = new Sw(this);
        g.addView(Ui.switchItem(this, R.drawable.ic_bubble, "Hiện nút ảo",
                "Chỉ hiện khi chế độ chạy xe đang bật", swBubble, null));
        segSize = new Seg(this, null, SIZE, Ui.R_MD);
        g.addView(option(R.drawable.ic_size, "Kích thước nút",
                "Nút lớn dễ bấm hơn khi máy gắn trên xe", segSize));
        segIdle = new Seg(this, null, IDLE, Ui.R_MD);
        g.addView(option(R.drawable.ic_opacity, "Độ mờ khi để yên",
                "Sau 3 giây không chạm, nút mờ đi để đỡ che bản đồ", segIdle));
        swHold = new Sw(this);
        g.addView(Ui.switchItem(this, R.drawable.ic_search, "Giữ nút để khoanh tìm",
                "Mở Khoanh tròn để tìm kiếm của Google", swHold, null));
        Ui.sealGroup(g);
        root.addView(g);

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
    }

    private void panelPage(LinearLayout root) {
        note(root, "Chạm nút ảo để mở bảng nhanh. Mỗi trang có 5 nút: các nút thao tác nhanh "
                + "đứng trước, lối tắt ứng dụng nối tiếp sau. Vuốt sang trái để xem trang sau.");
        root.addView(Ui.section(this, "Nút thao tác nhanh"));
        LinearLayout g = Ui.column(this);
        int[] icon = {R.drawable.ic_calculate, R.drawable.ic_camera,
                R.drawable.ic_brightness_auto, R.drawable.ic_support, R.drawable.ic_speed,
                R.drawable.ic_videocam, R.drawable.ic_badge};
        String[] name = {"Máy tính", "Máy ảnh", "Độ sáng tự động", "Hỗ trợ Grab", "Hiệu năng",
                "Quay khẩn cấp", "Ghi chú tài xế"};
        String[] sub = {
                "Tính tiền và tính tiền thừa trả khách ngay trong bảng nhanh",
                "Mở ứng dụng máy ảnh của máy",
                "Bật hoặc tắt sáng tự động; tắt thì màn hình sáng theo mức bên dưới",
                "Cách xử lý nhanh khi trả hàng, giao hàng",
                "Chạm để đổi Tiết kiệm, Cân bằng, Hiệu năng của Ki kernel",
                "Quay ngầm bằng cam trước, có tiếng, lưu vào album Bike Buddy",
                "ID hoạt động, biển số, số điện thoại, email; chạm một dòng để chép",
        };
        swQa = new Sw[Cfg.QA_N];
        for (int i = 0; i < Cfg.QA_N; i++) {
            if (i == Cfg.QA_PERF && !Ki.has(Ki.PROFILE)) continue;
            final int id = i;
            swQa[i] = new Sw(this);
            g.addView(Ui.switchItem(this, icon[i], name[i], sub[i], swQa[i], null));
            swQa[i].setOnCheckedChangeListener((v, on) -> {
                if (binding) return;
                Cfg.setQa(id, on);
                if (on && id == Cfg.QA_REC) askRec();
            });
            if (i == Cfg.QA_BRIGHT) g.addView(brightLevel());
        }
        Ui.sealGroup(g);
        root.addView(g);

        root.addView(Ui.section(this, "Lối tắt và mã QR"));
        LinearLayout g2 = Ui.column(this);
        TextView[] o = new TextView[2];
        g2.addView(nav(R.drawable.ic_apps, "Lối tắt ứng dụng", o,
                v -> startActivity(new Intent(this, AppListActivity.class)
                        .putExtra(AppListActivity.EX_MODE, AppListActivity.M_SHORTCUT))));
        shortSub = o[1];
        segWin = new Seg(this, null, OPEN_AS, Ui.R_MD);
        g2.addView(option(R.drawable.ic_window, "Mở lối tắt ứng dụng",
                "Cửa sổ nổi mở ứng dụng nhỏ trên ứng dụng đang dùng, như Maps nổi trên Grab",
                segWin));
        swQrBright = new Sw(this);
        g2.addView(Ui.switchItem(this, R.drawable.ic_qr, "Sáng tối đa khi hiện mã QR",
                "Thoát màn hình mã thì độ sáng trở lại như cũ", swQrBright, null));
        Ui.sealGroup(g2);
        root.addView(g2);

        swQrBright.setOnCheckedChangeListener((v, on) -> {
            if (!binding) Cfg.cfg().edit().putBoolean("qr_bright", on).apply();
        });
        segWin.setOnPick(i -> Cfg.cfg().edit().putBoolean("app_window", i == 1).apply());
    }

    /** The driver's notes: typed once here, copied from the quick panel whenever needed. */
    private void notePage(LinearLayout root) {
        note(root, "Điền một lần, dùng mãi. Trong bảng nhanh, chạm nút Ghi chú rồi chạm một dòng "
                + "để chép vào bộ nhớ tạm, dán vào chat hỗ trợ hay gửi cho người cần. "
                + "Thông tin chỉ lưu trên điện thoại này.");
        String[] hint = {"Mã trong ứng dụng Grab Driver", "Như trên giấy đăng ký xe",
                "Số đăng ký tài khoản tài xế", "Email đăng ký tài khoản tài xế"};
        int[] type = {
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                InputType.TYPE_CLASS_PHONE,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        };
        int[] max = {60, 20, 20, 100};
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), 0);
        for (int i = 0; i < Cfg.NOTE_N; i++) {
            final int id = i;
            TextView label = Ui.text(this, Cfg.NOTE_NAME[i], Ui.LABEL_L,
                    Dyn.col(this, R.color.on_surface_variant));
            label.setPadding(0, Ui.dp(this, i == 0 ? 8 : 20), 0, Ui.dp(this, 8));
            box.addView(label);
            EditText f = Ui.field(this, hint[i], max[i]);
            f.setInputType(type[i]);
            if (i == Cfg.NOTE_PLATE) {
                // Plates are written in capitals, whatever the keyboard sends.
                f.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.AllCaps(),
                        new android.text.InputFilter.LengthFilter(max[i])});
            }
            f.setText(Cfg.note(i));
            f.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable e) { Cfg.setNote(id, e.toString()); }
            });
            box.addView(f, Ui.lp(Ui.MATCH, Ui.WRAP, 0));
        }
        root.addView(box);
    }

    /** Camera for the emergency video, and the microphone for its sound. */
    private void askRec() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, ASK_REC);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != ASK_REC) return;
        if (!RecService.permitted(this)) {
            App.toast("Quay khẩn cấp cần quyền dùng camera");
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            App.toast("Chưa có quyền micro: video quay khẩn cấp sẽ không có tiếng");
        } else if (getIntent().getBooleanExtra(EX_ASK_REC, false)) {
            App.toast("Đã cấp quyền. Chạm lại nút Khẩn cấp ở bảng nhanh để quay");
        }
    }

    private void drivePage(LinearLayout root) {
        note(root, "Những việc làm thêm khi bật chế độ chạy xe, ngoài cho app ngủ và bảo vệ app. "
                + "Tắt chế độ thì mọi thứ trở lại như cũ.");
        LinearLayout g = Ui.column(this);
        swGps = new Sw(this);
        g.addView(Ui.switchItem(this, R.drawable.ic_pin, "Giữ GPS luôn nóng",
                "Máy không mất vị trí khi tắt màn hình", swGps, null));
        swLoud = new Sw(this);
        g.addView(Ui.switchItem(this, R.drawable.ic_volume, "Chuông to khi chạy xe",
                "Bỏ rung, chuông và thông báo to nhất", swLoud, null));
        segClean = new Seg(this, null, new String[]{"Tắt", "85%", "90%", "95%"}, Ui.R_MD);
        g.addView(option(R.drawable.ic_memory, "Tự dọn RAM",
                "Dọn khi RAM đã dùng chạm mức này, mỗi lần cách nhau ít nhất 3 phút", segClean));
        Ui.sealGroup(g);
        root.addView(g);

        swGps.setOnCheckedChangeListener((v, on) -> {
            if (binding) return;
            Cfg.cfg().edit().putBoolean("gps_hot", on).apply();
            CoreService.sync(this);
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
    }

    private void kiPage(LinearLayout root) {
        if (kiMask == 0) {
            note(root, "Không thấy Ki kernel trên máy này, hoặc chưa có quyền root.");
            return;
        }
        note(root, "Áp dụng khi bật chế độ chạy xe; tắt chế độ thì kernel trở lại như cũ. "
                + "Chưa chọn gì thì app không đụng tới kernel.");
        LinearLayout g = Ui.column(this);
        if (Ki.has(Ki.PROFILE)) {
            kiSeg = new Seg(this,
                    new int[]{R.drawable.ic_eco, R.drawable.ic_balance, R.drawable.ic_speed},
                    PROFILE, Ui.R_MD);
            kiSeg.setOnPick(i -> kiChoose(Ki.PROFILE, i));
            g.addView(option(R.drawable.ic_speed, "Cấu hình hiệu năng",
                    "Đổi nhanh trong lúc chạy bằng nút Hiệu năng ở bảng nhanh", kiSeg));
        }
        if (Ki.has(Ki.BYPASS)) {
            swBypass = new Sw(this);
            g.addView(Ui.switchItem(this, R.drawable.ic_plug, "Sạc thẳng",
                    "Điện vào thẳng máy, bỏ qua pin nên pin không nóng", swBypass, null));
            swBypass.setOnCheckedChangeListener((v, on) -> {
                if (!binding) kiChoose(Ki.BYPASS, on ? 1 : 0);
            });
        }
        if (Ki.has(Ki.FAST)) {
            swFast = new Sw(this);
            g.addView(Ui.switchItem(this, R.drawable.ic_bolt, "Ép sạc nhanh",
                    "Tăng dòng sạc khi cắm cổng USB thường", swFast, null));
            swFast.setOnCheckedChangeListener((v, on) -> {
                if (!binding) kiChoose(Ki.FAST, on ? 1 : 0);
            });
        }
        Ui.sealGroup(g);
        root.addView(g);
    }

    private void lookPage(LinearLayout root) {
        LinearLayout g = Ui.column(this);
        segTheme = new Seg(this, null, THEME, Ui.R_MD);
        g.addView(option(R.drawable.ic_theme, "Sáng hoặc tối",
                "Áp dụng cho cả app, nút ảo và bảng nhanh", segTheme));
        if (Dyn.SUPPORTED) {
            swDyn = new Sw(this);
            g.addView(Ui.switchItem(this, R.drawable.ic_palette, "Màu theo hình nền",
                    "Lấy bảng màu của máy thay cho màu xanh Grab", swDyn, null));
            swDyn.setOnCheckedChangeListener((v, on) -> {
                if (on == Dyn.on()) return;
                Dyn.set(on);
                Bubble.restyleLive();
                recreate(); // every view holds resolved colours
            });
        }
        Ui.sealGroup(g);
        root.addView(g);

        segTheme.setOnPick(i -> {
            if (i == Cfg.theme()) return;
            Cfg.cfg().edit().putInt("theme", i).apply();
            // The system remembers this for the app and rebuilds its screens in the new scheme.
            getSystemService(UiModeManager.class).setApplicationNightMode(
                    i == 1 ? UiModeManager.MODE_NIGHT_NO
                            : i == 2 ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_AUTO);
        });
    }

    /**
     * How bright the brightness button makes the screen when it turns auto off: a slider in
     * steps of 5 %. While the screen is off auto, letting go applies the new level at once.
     */
    private View brightLevel() {
        LinearLayout col = Ui.column(this);
        TextView[] o = new TextView[2];
        brightVal = Ui.text(this, "", Ui.TITLE_M, Dyn.col(this, R.color.primary));
        col.addView(Ui.listItem(this, R.drawable.ic_brightness_high, "Mức sáng khi tắt tự động",
                "Theo thanh độ sáng của máy; 100% là sáng nhất khi không ở ngoài nắng gắt",
                brightVal, o));
        slBright = new Slider(this, 10, 100, 5);
        slBright.setUnit("%");
        slBright.setContentDescription("Mức sáng khi tắt tự động");
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        sp.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 12));
        col.addView(slBright, sp);
        slBright.setOnChange((v, done) -> {
            brightVal.setText(v + "%");
            if (!done || binding) return;
            Cfg.cfg().edit().putInt("bright_max", v).apply();
            if (!Bright.auto(this)) App.io.execute(() -> Bright.level(v, false));
        });
        return col;
    }

    // ---- building blocks ------------------------------------------------------------------

    /** A row of the index: the area's name, how it is set now, and the way into its page. */
    private View pageItem(final int p, int icon) {
        TextView[] o = new TextView[2];
        View v = nav(icon, TITLE[p], o, x -> startActivity(
                new Intent(this, SettingsActivity.class).putExtra(EX_PAGE, p)));
        pageSub[p] = o[1];
        return v;
    }

    /** A line of explanation at the head of a page. */
    private void note(LinearLayout root, String s) {
        TextView t = Ui.text(this, s, Ui.BODY_M, Dyn.col(this, R.color.on_surface_variant));
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        root.addView(t);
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
        if (page != P_INDEX && page != P_KI && page != P_PANEL) return;
        App.io.execute(() -> {
            final boolean ok = Root.check();
            if (ok) Ki.poll();
            runOnUiThread(() -> {
                // What these pages show depends on the switches the kernel has: rebuild if that changed.
                if (Ki.mask() != kiMask) {
                    recreate();
                    return;
                }
                if (aboutSub != null) {
                    aboutSub.setText(ok ? "Quyền root: đã có"
                            : "Chưa có quyền root. Mở KernelSU › Superuser và bật cho Bike Buddy.");
                    aboutSub.setTextColor(Dyn.col(this, ok ? R.color.on_surface_variant : R.color.error));
                }
                refresh();
            });
        });
    }

    private static void check(Sw s, boolean on) {
        if (s != null) s.setChecked(on);
    }

    private static void pick(Seg s, int i) {
        if (s != null) s.select(i);
    }

    private void refresh() {
        binding = true;
        check(swBubble, Cfg.bubble());
        check(swHold, Cfg.holdCts());
        check(swGps, Cfg.gpsHot());
        check(swDyn, Dyn.on());
        check(swLoud, Cfg.loud());
        check(swQrBright, Cfg.qrBright());
        pick(segSize, Cfg.bubbleSize());
        pick(segIdle, Cfg.bubbleIdle());
        pick(segClean, Cfg.autoClean());
        pick(segTheme, Cfg.theme());
        pick(segWin, Cfg.appWindow() ? 1 : 0);
        pick(kiSeg, Ki.shown(Ki.PROFILE));
        check(swBypass, Ki.shown(Ki.BYPASS) == 1);
        check(swFast, Ki.shown(Ki.FAST) == 1);
        if (swQa != null) for (int i = 0; i < swQa.length; i++) check(swQa[i], Cfg.qa(i));
        if (slBright != null) {
            slBright.setValue(Cfg.brightMax());
            brightVal.setText(Cfg.brightMax() + "%");
        }
        binding = false;
        int nSc = Cfg.shortcuts().size();
        if (shortSub != null) {
            shortSub.setText(nSc == 0 ? "Chưa chọn" : nSc + " ứng dụng, nối sau các nút thao tác nhanh");
        }
        if (page == P_INDEX) summarize(nSc);
    }

    /** The index's second lines: how each area is set right now. */
    private void summarize(int nSc) {
        say(P_BUBBLE, !Cfg.bubble() ? "Đang tắt"
                : "Hiện khi chạy xe · cỡ " + SIZE[Cfg.bubbleSize()].toLowerCase(Locale.ROOT)
                + " · " + (Cfg.bubbleIdle() == 0 ? "không mờ" : IDLE[Cfg.bubbleIdle()].toLowerCase(Locale.ROOT)));

        int nQa = 0;
        for (int i = 0; i < Cfg.QA_N; i++) {
            if (Cfg.qa(i) && (i != Cfg.QA_PERF || Ki.has(Ki.PROFILE))) nQa++;
        }
        say(P_PANEL, nQa + " nút thao tác nhanh · " + nSc + " lối tắt ứng dụng");

        List<String> nt = new ArrayList<>();
        for (int i = 0; i < Cfg.NOTE_N; i++) if (!Cfg.note(i).isEmpty()) nt.add(Cfg.NOTE_SHORT[i]);
        say(P_NOTE, nt.isEmpty() ? "Chưa điền" : "Đã điền " + String.join(", ", nt));

        List<String> d = new ArrayList<>();
        if (Cfg.gpsHot()) d.add("GPS nóng");
        if (Cfg.loud()) d.add("chuông to");
        if (Cfg.autoClean() > 0) d.add("tự dọn RAM ở " + Cfg.AUTO_CLEAN[Cfg.autoClean()] + "%");
        say(P_DRIVE, d.isEmpty() ? "Chỉ cho app ngủ và bảo vệ app" : join(d));

        List<String> k = new ArrayList<>();
        int prof = Ki.shown(Ki.PROFILE);
        if (Ki.has(Ki.PROFILE) && prof >= 0 && prof < PROFILE.length) k.add(PROFILE[prof]);
        if (Ki.has(Ki.BYPASS) && Ki.shown(Ki.BYPASS) == 1) k.add("sạc thẳng");
        if (Ki.has(Ki.FAST) && Ki.shown(Ki.FAST) == 1) k.add("ép sạc nhanh");
        say(P_KI, k.isEmpty() ? "Chưa chọn gì" : join(k));

        say(P_LOOK, THEME[Cfg.theme()] + " · " + (Dyn.on() ? "màu theo hình nền" : "màu Grab"));
    }

    private void say(int p, String s) {
        if (pageSub[p] != null) pageSub[p].setText(s);
    }

    /** "a · b · c", with the first letter made a capital. */
    private static String join(List<String> parts) {
        String s = String.join(" · ", parts);
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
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
