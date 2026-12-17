package ovtk.bikebuddy;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Stored settings. Three small preference files: flags, per-app sleep level, undo record. */
final class Cfg {
    static final String PKG = "ovtk.bikebuddy";
    static final String GRAB = "com.grabtaxi.driver2";
    static final String MAPS = "com.google.android.apps.maps";
    static final String ZALO = "com.zing.zalo";

    /**
     * Get location at full rate in background with drive mode off too (asked for 2026-12-17):
     * the system would otherwise give them a position only every ten minutes or so.
     */
    static final List<String> LOC_ALWAYS = java.util.Arrays.asList(MAPS, GRAB);

    static final int L_NONE = 0, L_BG = 1, L_STOP = 2, L_FREEZE = 3;
    static final String[] LEVEL_NAME = {"Để yên", "Chặn nền", "Buộc dừng", "Đóng băng"};
    static final int MAX_SHORTCUTS = 5;

    /**
     * The quick actions of the panel. Each can be turned off, and the driver puts them and the
     * app shortcuts in any order ({@link #order()}); the panel shows five to a page.
     */
    static final int QA_CALC = 0, QA_CAM = 1, QA_BRIGHT = 2, QA_HELP = 3, QA_PERF = 4,
            QA_REC = 5, QA_NOTE = 6, QA_N = 7;
    private static final String[] QA_KEY = {
            "qa_calc", "qa_cam", "qa_bright", "qa_help", "qa_perf", "qa_rec", "qa_note"};
    static final int PER_PAGE = 5;
    /** Apps the quick actions stand in for: dropped from the shortcuts once, when they arrive. */
    private static final String[] QA_REPLACES = {
            "com.android.camera", "com.miui.calculator", "com.google.android.GoogleCamera",
            "com.google.android.calculator", "com.sec.android.app.camera",
            "com.sec.android.app.popupcalculator",
    };

    private static final Pattern PKG_RE =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");

    /** Never put to sleep, whatever the list says. */
    private static final String[] ALWAYS_KEEP = {
            PKG, "android", "com.android.systemui", "com.android.settings", "com.android.phone",
            "com.android.server.telecom", "com.android.providers.telephony",
            "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
            "com.miui.home", "com.miui.securitycenter", "com.miui.powerkeeper",
            "com.lbe.security.miui", "com.xiaomi.xmsf", "com.android.shell",
            "me.weishu.kernelsu", "com.rifsxd.ksunext", "com.sukisu.ultra", "com.topjohnwu.magisk",
    };

    static SharedPreferences cfg() { return App.self.getSharedPreferences("cfg", 0); }
    static SharedPreferences sleep() { return App.self.getSharedPreferences("sleep", 0); }
    static SharedPreferences restore() { return App.self.getSharedPreferences("restore", 0); }

    static boolean validPkg(String p) {
        return p != null && p.length() < 200 && PKG_RE.matcher(p).matches();
    }

    static boolean drive() { return cfg().getBoolean("drive", false); }
    static boolean bubble() { return cfg().getBoolean("bubble", false); }
    static boolean gpsHot() { return cfg().getBoolean("gps_hot", true); }

    // Options from the settings screen.

    /** Diameter of the floating button in dp: small, medium (default) or large. */
    static final int[] BUBBLE_DP = {48, 56, 64};
    /** How solid the floating button stays when left alone: full (default), 70 % or 45 %. */
    static final float[] BUBBLE_IDLE = {1f, 0.7f, 0.45f};
    /** RAM-in-use levels (percent) at which drive mode cleans up by itself; 0 is off. */
    static final int[] AUTO_CLEAN = {0, 85, 90, 95};

    private static int pick(String key, int def, int count) {
        int v = cfg().getInt(key, def);
        return v >= 0 && v < count ? v : def;
    }

    static int bubbleSize() { return pick("bubble_size", 1, BUBBLE_DP.length); }
    static int bubbleIdle() { return pick("bubble_idle", 0, BUBBLE_IDLE.length); }
    static int autoClean() { return pick("auto_clean", 0, AUTO_CLEAN.length); }
    static boolean holdCts() { return cfg().getBoolean("hold_cts", true); }
    /** Light or dark: 0 follows the phone, 1 always light, 2 always dark. */
    static int theme() { return pick("theme", 0, 3); }
    static boolean loud() { return cfg().getBoolean("loud", true); }
    static boolean qrBright() { return cfg().getBoolean("qr_bright", true); }
    /** How bright the screen goes, as on the brightness slider, when the panel turns auto off. */
    static int brightMax() { return Math.max(10, Math.min(100, cfg().getInt("bright_max", 100))); }
    static boolean qa(int i) { return cfg().getBoolean(QA_KEY[i], true); }
    static void setQa(int i, boolean on) { cfg().edit().putBoolean(QA_KEY[i], on).apply(); }

    // ---- order of the panel's buttons ----------------------------------------------------------

    /** In {@link #order()}, an app shortcut is this followed by its package. */
    static final String APP = "app:";

    /** The quick action a token of {@link #order()} stands for, or -1 for an app. */
    static int qaOf(String token) {
        for (int i = 0; i < QA_N; i++) if (QA_KEY[i].equals(token)) return i;
        return -1;
    }

    static String qaToken(int i) { return QA_KEY[i]; }

    /**
     * Every quick action (on or off) and every app shortcut, in the order the panel shows them.
     * What the saved order lacks goes where it used to: a quick action after the others, an app
     * at the end.
     */
    static List<String> order() {
        List<String> sc = shortcuts();
        List<String> out = new ArrayList<>();
        for (String t : cfg().getString("panel_order", "").split(",")) {
            if (out.contains(t)) continue;
            if (qaOf(t) >= 0 || (t.startsWith(APP) && sc.contains(t.substring(APP.length())))) out.add(t);
        }
        for (int i = 0; i < QA_N; i++) {
            if (out.contains(QA_KEY[i])) continue;
            int at = 0;
            for (int j = 0; j < out.size(); j++) if (qaOf(out.get(j)) >= 0) at = j + 1;
            out.add(at, QA_KEY[i]);
        }
        for (String p : sc) if (!out.contains(APP + p)) out.add(APP + p);
        return out;
    }

    static void setOrder(List<String> l) {
        cfg().edit().putString("panel_order", String.join(",", l)).apply();
    }

    /** Whether an app shortcut opens in a HyperOS floating window instead of full screen. */
    static boolean appWindow(String pkg) {
        return cfg().getStringSet("window_apps", Collections.<String>emptySet()).contains(pkg);
    }

    static void setAppWindow(String pkg, boolean on) {
        Set<String> s = new HashSet<>(cfg().getStringSet("window_apps", Collections.<String>emptySet()));
        if (on) s.add(pkg);
        else s.remove(pkg);
        cfg().edit().putStringSet("window_apps", s).apply();
    }

    /**
     * The driver's notes: facts the driver types once and copies from the panel whenever asked
     * for them. Kept on the phone only, in the app's private settings.
     */
    static final int NOTE_ID = 0, NOTE_PLATE = 1, NOTE_PHONE = 2, NOTE_EMAIL = 3, NOTE_N = 4;
    static final String[] NOTE_NAME = {"ID hoạt động", "Biển số xe", "Số điện thoại", "Email tài khoản"};
    /** The same, as they read inside a sentence. */
    static final String[] NOTE_SHORT = {"ID hoạt động", "biển số xe", "số điện thoại", "email"};
    private static final String[] NOTE_KEY = {"note_id", "note_plate", "note_phone", "note_email"};
    static String note(int i) { return cfg().getString(NOTE_KEY[i], "").trim(); }
    static void setNote(int i, String v) { cfg().edit().putString(NOTE_KEY[i], v.trim()).apply(); }

    static Set<String> protect() {
        return new TreeSet<>(cfg().getStringSet("protect", Collections.<String>emptySet()));
    }

    static void setProtect(Set<String> s) {
        cfg().edit().putStringSet("protect", new HashSet<>(s)).apply();
    }

    static List<String> shortcuts() {
        List<String> out = new ArrayList<>();
        for (String p : cfg().getString("shortcuts", "").split(",")) {
            if (validPkg(p) && !out.contains(p) && out.size() < MAX_SHORTCUTS) out.add(p);
        }
        return out;
    }

    static void setShortcuts(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String p : l) {
            if (b.length() > 0) b.append(',');
            b.append(p);
        }
        cfg().edit().putString("shortcuts", b.toString()).apply();
        // A removed shortcut forgets how it opened.
        Set<String> w = new HashSet<>(cfg().getStringSet("window_apps", Collections.<String>emptySet()));
        if (w.retainAll(l)) cfg().edit().putStringSet("window_apps", w).apply();
    }

    static Map<String, Integer> sleepMap() {
        Map<String, Integer> out = new TreeMap<>();
        for (Map.Entry<String, ?> e : sleep().getAll().entrySet()) {
            if (e.getValue() instanceof Integer && validPkg(e.getKey())) {
                int lv = (Integer) e.getValue();
                if (lv >= L_BG && lv <= L_FREEZE) out.put(e.getKey(), lv);
            }
        }
        return out;
    }

    static void setLevel(String pkg, int lv) {
        if (lv == L_NONE) sleep().edit().remove(pkg).apply();
        else sleep().edit().putInt(pkg, lv).apply();
    }

    static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static void initDefaults(Context c) {
        if (cfg().contains("app_window")) {
            // One switch for every shortcut became a choice per app: keep what it said for each.
            if (cfg().getBoolean("app_window", false)) {
                for (String p : shortcuts()) setAppWindow(p, true);
            }
            cfg().edit().remove("app_window").apply();
        }
        if (!cfg().getBoolean("qa_moved", false)) {
            // The camera and calculator buttons now come with the panel: drop their app shortcuts.
            List<String> sc = shortcuts();
            for (String p : QA_REPLACES) sc.remove(p);
            setShortcuts(sc);
            cfg().edit().putBoolean("qa_moved", true).apply();
        }
        if (cfg().getBoolean("init", false)) return;
        Set<String> prot = new HashSet<>();
        if (installed(c, GRAB)) prot.add(GRAB);
        List<String> sc = new ArrayList<>();
        for (String p : new String[]{GRAB, MAPS, ZALO}) if (installed(c, p)) sc.add(p);
        cfg().edit().putBoolean("init", true).putStringSet("protect", prot).apply();
        setShortcuts(sc);
    }

    /** Packages the phone needs to stay usable: launcher, keyboard, dialer, SMS, core services. */
    static Set<String> critical(Context c) {
        Set<String> s = new HashSet<>();
        Collections.addAll(s, ALWAYS_KEEP);
        try {
            ResolveInfo home = c.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            if (home != null && home.activityInfo != null) s.add(home.activityInfo.packageName);
        } catch (Throwable ignored) { }
        try {
            String ime = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.contains("/")) s.add(ime.substring(0, ime.indexOf('/')));
        } catch (Throwable ignored) { }
        try {
            String d = c.getSystemService(TelecomManager.class).getDefaultDialerPackage();
            if (d != null) s.add(d);
        } catch (Throwable ignored) { }
        try {
            String sms = Telephony.Sms.getDefaultSmsPackage(c);
            if (sms != null) s.add(sms);
        } catch (Throwable ignored) { }
        return s;
    }
}
