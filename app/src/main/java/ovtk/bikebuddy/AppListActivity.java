package ovtk.bikebuddy;

import android.app.Activity;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.PowerManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One list screen, three uses: sleep level per app, protected apps, floating-button shortcuts. */
public class AppListActivity extends Activity {
    static final String EX_MODE = "mode";
    static final int M_SLEEP = 0, M_PROTECT = 1, M_SHORTCUT = 2;

    // Container and content colour roles of the level chip, by level; "Để yên" is outlined.
    // Rising emphasis: neutral tone, brand tone, then the contrasting accent for the hard lock.
    private static final int[] LV_FILL = {0, R.color.surface_container_highest,
            R.color.secondary_container, R.color.tertiary_container};
    private static final int[] LV_INK = {R.color.on_surface_variant, R.color.on_surface,
            R.color.on_secondary_container, R.color.on_tertiary_container};
    private static final String[] LEVEL_HINT = {
            "Không can thiệp",
            "Mở được nhưng không chạy ngầm",
            "Tắt hẳn khi bật chế độ chạy xe",
            "Tắt và khoá đến khi thoát chế độ"};
    private static final long DAY = 86_400_000L;
    private static final int SUGGEST_DAYS = 3;

    static final class Item {
        String pkg, label, sub;
        boolean system, on, exempt, alert;
        long last;
        int level;
    }

    private int mode;
    private final List<Item> all = new ArrayList<>();
    private final List<Item> shown = new ArrayList<>();
    private final LruCache<String, Drawable> icons = new LruCache<>(300);
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final Ad adapter = new Ad();
    private String query = "";
    private boolean dirty, usageOk;
    private TextView count;
    private List<String> shortcuts;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getIntExtra(EX_MODE, M_SLEEP);
        shortcuts = Cfg.shortcuts();
        final int onSurface = Dyn.col(this, R.color.on_surface);
        final int variant = Dyn.col(this, R.color.on_surface_variant);

        String title, desc;
        if (mode == M_SLEEP) {
            title = "Ứng dụng cho ngủ";
            desc = "Chạm vào ứng dụng để chọn mức ngủ khi bật chế độ chạy xe. "
                    + "Mọi thay đổi được hoàn tác khi tắt chế độ.";
        } else if (mode == M_PROTECT) {
            title = "Ứng dụng được bảo vệ";
            desc = "Các ứng dụng này được miễn tối ưu pin, không bị giới hạn chạy nền và không "
                    + "bị tắt khi máy thiếu RAM trong lúc chạy xe.";
        } else {
            title = "Lối tắt ứng dụng";
            desc = "Chọn tối đa " + Cfg.MAX_SHORTCUTS + " ứng dụng. Ứng dụng mới chọn đứng cuối "
                    + "bảng nhanh; đổi chỗ và chọn mở toàn màn hình hay cửa sổ nổi ở Cài đặt › "
                    + "Bảng nhanh › Nút và lối tắt.";
        }
        final Screen sc = new Screen(this, title, true);

        // Search bar, pinned under the app bar.
        LinearLayout sb = Ui.row(this);
        sb.setBackground(Ui.shape(this, Dyn.col(this, R.color.surface_container_high), Ui.R_FULL));
        sb.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 4), 0);
        sb.addView(Ui.icon(this, R.drawable.ic_search, onSurface),
                Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24), 0));
        final EditText search = new EditText(this);
        search.setHint("Tìm ứng dụng");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        Ui.type(search, Ui.BODY_L);
        search.setTextColor(onSurface);
        search.setHintTextColor(variant);
        search.setBackground(null);
        search.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 8), 0);
        sb.addView(search, Ui.lp(0, Ui.MATCH, 1));
        final View clear = Ui.iconButton(this, R.drawable.ic_close, "Xoá nội dung tìm");
        clear.setVisibility(View.INVISIBLE);
        clear.setOnClickListener(v -> search.setText(""));
        sb.addView(clear);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.INVISIBLE);
                filter();
            }
        });
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Ui.dp(this, 56), 0);
        sp.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 8));
        sc.bar.addView(sb, sp);

        // What scrolls away with the list: the explanation, bulk actions and the tally.
        LinearLayout head = Ui.column(this);
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        head.addView(Ui.text(this, desc, Ui.BODY_M, variant));
        if (mode == M_SLEEP) {
            LinearLayout chips = Ui.row(this);
            chips.setPadding(0, Ui.dp(this, 8), 0, 0);
            TextView sug = Ui.chip(this, "Gợi ý app ít dùng");
            sug.setOnClickListener(v -> suggest());
            chips.addView(sug);
            TextView none = Ui.chip(this, "Bỏ chọn hết");
            none.setOnClickListener(v -> clearAll());
            LinearLayout.LayoutParams np = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
            np.setMarginStart(Ui.dp(this, 8));
            chips.addView(none, np);
            head.addView(chips);
        }
        count = Ui.text(this, "", Ui.LABEL_L, variant);
        count.setPadding(0, Ui.dp(this, 8), 0, 0);
        head.addView(count);

        final ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setClipToPadding(false);
        lv.setPadding(0, 0, 0, Ui.dp(this, 16));
        lv.addHeaderView(head, null, false);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((p, v, pos, id) -> {
            Object it = p.getItemAtPosition(pos);
            if (it instanceof Item) tap((Item) it, v);
        });
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) { }
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                sc.setLifted(v.canScrollVertically(-1));
            }
        });
        sc.show(lv, lv);

        pool.execute(this::load);
    }

    private void load() {
        PackageManager pm = getPackageManager();
        Set<String> excl = new HashSet<>();
        excl.add(Cfg.PKG);
        if (mode == M_SLEEP) {
            excl.addAll(Cfg.critical(this));
            excl.addAll(Cfg.protect());
        }
        Map<String, UsageStats> us = Collections.emptyMap();
        if (mode == M_SLEEP) {
            try {
                long now = System.currentTimeMillis();
                us = getSystemService(UsageStatsManager.class)
                        .queryAndAggregateUsageStats(now - 30 * DAY, now);
            } catch (Throwable ignored) { }
        }
        final boolean gotUsage = !us.isEmpty();

        Set<String> launchable = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            launchable.add(ri.activityInfo.packageName);
        }
        Map<String, Integer> sleep = Cfg.sleepMap();
        Set<String> prot = Cfg.protect();
        // Apps that came back to life after the last "Buộc dừng" (the ROM restarts some itself).
        Set<String> revived = Cfg.cfg().getStringSet("revived", Collections.<String>emptySet());
        PowerManager power = getSystemService(PowerManager.class);
        long now = System.currentTimeMillis();

        final List<Item> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            String p = ai.packageName;
            if (excl.contains(p) || !launchable.contains(p) || !Cfg.validPkg(p)) continue;
            Item it = new Item();
            it.pkg = p;
            it.label = String.valueOf(ai.loadLabel(pm));
            it.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (mode == M_SLEEP) {
                Integer lv = sleep.get(p);
                it.level = lv == null ? 0 : lv;
                UsageStats u = us.get(p);
                it.last = u == null ? 0 : u.getLastTimeUsed();
                try {
                    it.exempt = power.isIgnoringBatteryOptimizations(p);
                } catch (Throwable ignored) { }
                it.alert = it.level == Cfg.L_STOP && revived.contains(p);
                if (it.alert) {
                    it.sub = "Tự chạy lại sau khi bị dừng · chọn Đóng băng để giữ tắt";
                } else {
                    it.sub = lastUsedText(it.last, now, gotUsage)
                            + (it.exempt ? " · miễn tối ưu pin" : "")
                            + (it.system ? " · hệ thống" : "");
                }
            } else {
                it.on = mode == M_PROTECT ? prot.contains(p) : shortcuts.contains(p);
                it.sub = p;
            }
            out.add(it);
        }
        final Collator col = Collator.getInstance(new Locale("vi"));
        Collections.sort(out, (a, b) -> {
            boolean sa = a.level > 0 || a.on, sb = b.level > 0 || b.on;
            if (sa != sb) return sa ? -1 : 1;
            return col.compare(a.label, b.label);
        });
        runOnUiThread(() -> {
            usageOk = gotUsage;
            all.clear();
            all.addAll(out);
            filter();
        });
    }

    private static String lastUsedText(long last, long now, boolean gotUsage) {
        if (!gotUsage) return "Chưa đọc được lịch sử sử dụng";
        if (last <= 0) return "Hơn 30 ngày chưa mở";
        long days = (now - last) / DAY;
        if (days <= 0) return "Mở hôm nay";
        if (days == 1) return "Mở hôm qua";
        return "Mở " + days + " ngày trước";
    }

    private void filter() {
        shown.clear();
        int n = 0;
        for (Item it : all) {
            if (it.level > 0 || it.on) n++;
            if (query.isEmpty() || it.label.toLowerCase(Locale.ROOT).contains(query)
                    || it.pkg.toLowerCase(Locale.ROOT).contains(query)) shown.add(it);
        }
        count.setText(all.isEmpty() ? "Đang tải…" : "Đã chọn " + n + " / " + all.size());
        adapter.notifyDataSetChanged();
    }

    private void tap(Item it, View row) {
        if (mode == M_SLEEP) {
            levelMenu(it, ((Holder) row.getTag()).state);
            return;
        }
        if (mode == M_PROTECT) {
            it.on = !it.on;
            Set<String> s = Cfg.protect();
            if (it.on) s.add(it.pkg);
            else s.remove(it.pkg);
            Cfg.setProtect(s);
            // A protected app must not also be on the sleep list.
            if (it.on) Cfg.setLevel(it.pkg, Cfg.L_NONE);
        } else {
            if (!it.on && shortcuts.size() >= Cfg.MAX_SHORTCUTS) {
                App.toast("Tối đa " + Cfg.MAX_SHORTCUTS + " lối tắt");
                return;
            }
            it.on = !it.on;
            if (it.on) shortcuts.add(it.pkg);
            else shortcuts.remove(it.pkg);
            Cfg.setShortcuts(shortcuts);
        }
        dirty = true;
        filter();
    }

    /** Menu with the four sleep levels and what each does; the current one is marked. */
    private void levelMenu(final Item it, View anchor) {
        LinearLayout m = Ui.column(this);
        int inset = Ui.dp(this, 4);
        m.setPadding(inset, inset, inset, inset);
        final int menuW = Ui.dp(this, 296);
        final PopupWindow pw = new PopupWindow(m, menuW, Ui.WRAP, true);
        pw.setBackgroundDrawable(Ui.shape(this, Dyn.col(this, R.color.surface_container), Ui.R_LG));
        pw.setElevation(Ui.dp(this, 3));
        for (int i = 0; i < LEVEL_HINT.length; i++) {
            final int lv = i;
            boolean sel = it.level == lv;
            int ink = Dyn.col(this, sel ? R.color.on_secondary_container : R.color.on_surface);
            int soft = Dyn.col(this, sel ? R.color.on_secondary_container : R.color.on_surface_variant);
            LinearLayout r = Ui.row(this);
            r.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
            r.setMinimumHeight(Ui.dp(this, 56));
            LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24), 0);
            ip.setMarginEnd(Ui.dp(this, 12));
            View tick = Ui.icon(this, R.drawable.ic_check, ink);
            tick.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            r.addView(tick, ip);
            LinearLayout col = Ui.column(this);
            col.addView(Ui.text(this, Cfg.LEVEL_NAME[lv], Ui.BODY_L, ink));
            col.addView(Ui.text(this, LEVEL_HINT[lv], Ui.BODY_S, soft));
            r.addView(col, Ui.lp(0, Ui.WRAP, 1));
            r.setBackground(sel
                    ? Ui.pressable(Ui.shape(this, Dyn.col(this, R.color.secondary_container), Ui.R_MD), ink)
                    : Ui.stateLayer(this, ink, Ui.R_MD));
            r.setOnClickListener(v -> {
                pw.dismiss();
                if (it.level == lv) return;
                it.level = lv;
                Cfg.setLevel(it.pkg, lv);
                dirty = true;
                filter();
            });
            LinearLayout.LayoutParams rp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
            if (i > 0) rp.topMargin = Ui.dp(this, 2);
            m.addView(r, rp);
        }
        // An explicit height lets the popup open upwards when there is no room below the row.
        m.measure(View.MeasureSpec.makeMeasureSpec(menuW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        pw.setHeight(m.getMeasuredHeight());
        pw.showAsDropDown(anchor, 0, Ui.dp(this, 4), Gravity.END);
    }

    /** Marks apps not opened for a few days as "Buộc dừng". The user reviews the result. */
    private void suggest() {
        if (!usageOk) {
            App.toast("Chưa đọc được lịch sử sử dụng. Cấp quyền root cho Bike Buddy rồi mở lại màn hình này.");
            return;
        }
        long cut = System.currentTimeMillis() - SUGGEST_DAYS * DAY;
        int n = 0;
        for (Item it : all) {
            // Skip apps the user exempted from battery optimisation: they are meant to keep running.
            if (it.level > 0 || it.system || it.exempt || it.last > cut) continue;
            if (it.pkg.equals(Cfg.ZALO) || it.pkg.equals(Cfg.MAPS) || shortcuts.contains(it.pkg)) continue;
            it.level = Cfg.L_STOP;
            Cfg.setLevel(it.pkg, it.level);
            n++;
        }
        dirty |= n > 0;
        filter();
        App.toast(n == 0 ? "Không có thêm ứng dụng nào ít dùng"
                : "Đã đánh dấu " + n + " ứng dụng không mở trong " + SUGGEST_DAYS
                + " ngày. Xem lại và chạm để đổi mức.");
    }

    private void clearAll() {
        for (Item it : all) {
            if (it.level > 0) {
                it.level = 0;
                Cfg.setLevel(it.pkg, 0);
                dirty = true;
            }
        }
        filter();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (dirty && mode != M_SHORTCUT && Cfg.drive()) {
            App.toast("Đang áp dụng lại chế độ chạy xe…");
            DriveMode.setAsync(true, r -> App.toast(r.msg));
        }
        dirty = false;
    }

    @Override
    protected void onDestroy() {
        pool.shutdownNow();
        super.onDestroy();
    }

    private static final class Holder {
        ImageView icon;
        TextView title, sub, state;
        Check check;
        String pkg;
    }

    private final class Ad extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            final Activity a = AppListActivity.this;
            Holder h;
            if (cv == null) {
                h = new Holder();
                View trailing;
                if (mode == M_SLEEP) {
                    // Looks like a chip with a menu arrow; the row is what gets tapped.
                    h.state = Ui.text(a, "", Ui.LABEL_L, 0);
                    h.state.setGravity(Gravity.CENTER_VERTICAL);
                    h.state.setMinHeight(Ui.dp(a, 32));
                    h.state.setMinWidth(Ui.dp(a, 108));
                    h.state.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 4), 0);
                    trailing = h.state;
                } else {
                    h.check = new Check(a);
                    trailing = h.check;
                }
                TextView[] o = new TextView[2];
                LinearLayout r = Ui.listItem(a, 0, "", "", trailing, o);
                h.icon = new ImageView(a);
                LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(a, 40), Ui.dp(a, 40), 0);
                ip.setMarginEnd(Ui.dp(a, 16));
                r.addView(h.icon, 0, ip);
                h.title = o[0];
                h.title.setMaxLines(1);
                h.title.setEllipsize(TextUtils.TruncateAt.END);
                h.sub = o[1];
                h.sub.setMaxLines(2);
                h.sub.setEllipsize(TextUtils.TruncateAt.END);
                r.setTag(h);
                cv = r;
            } else {
                h = (Holder) cv.getTag();
            }
            Item it = shown.get(pos);
            h.title.setText(it.label);
            h.sub.setText(it.sub);
            h.sub.setTextColor(Dyn.col(AppListActivity.this, it.alert ? R.color.error : R.color.on_surface_variant));
            if (h.check != null) {
                h.check.setChecked(it.on);
            } else {
                int ink = Dyn.col(AppListActivity.this, LV_INK[it.level]);
                h.state.setText(Cfg.LEVEL_NAME[it.level]);
                h.state.setTextColor(ink);
                GradientDrawable g = Ui.shape(a, it.level == 0 ? 0 : Dyn.col(AppListActivity.this, LV_FILL[it.level]), Ui.R_SM);
                if (it.level == 0) g.setStroke(Ui.dp(a, 1), Dyn.col(AppListActivity.this, R.color.outline_variant));
                h.state.setBackground(g);
                Drawable arrow = getDrawable(R.drawable.ic_drop).mutate();
                arrow.setTint(ink);
                arrow.setBounds(0, 0, Ui.dp(a, 24), Ui.dp(a, 24));
                h.state.setCompoundDrawablesRelative(null, null, arrow, null);
            }
            bindIcon(h, it.pkg);
            return cv;
        }
    }

    private void bindIcon(final Holder h, final String pkg) {
        h.pkg = pkg;
        Drawable d = icons.get(pkg);
        h.icon.setImageDrawable(d);
        if (d != null || pool.isShutdown()) return;
        pool.execute(() -> {
            try {
                final Drawable ic = getPackageManager().getApplicationIcon(pkg);
                runOnUiThread(() -> {
                    icons.put(pkg, ic);
                    if (pkg.equals(h.pkg)) h.icon.setImageDrawable(ic);
                });
            } catch (Throwable ignored) { }
        });
    }
}
