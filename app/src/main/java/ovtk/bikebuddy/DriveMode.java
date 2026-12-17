package ovtk.bikebuddy;

import android.app.ActivityManager;
import android.content.Context;

import java.util.Map;
import java.util.Set;

/**
 * Drive mode: put the chosen apps to sleep, shield the protected ones, set the kernel switches
 * the driver chose ({@link Ki}), undo it all on exit.
 * Every change made on the way in is written to the "restore" record first-hand from the
 * device's own answers, and the way out replays that record, not the current lists.
 */
final class DriveMode {
    interface Done {
        void done(Res r);
    }

    static final class Res {
        final boolean ok;
        final String msg;

        Res(boolean ok, String msg) {
            this.ok = ok;
            this.msg = msg;
        }
    }

    static volatile boolean busy;
    /** Requests accepted and not finished yet; {@link #busy} holds while there is one. */
    private static final java.util.concurrent.atomic.AtomicInteger pending =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final String NOT_RESTORED =
            "Chưa khôi phục xong các ứng dụng. Chế độ chạy xe vẫn bật, hãy tắt lại lần nữa.";

    static final String NO_ROOT =
            "Chưa có quyền root. Mở KernelSU › Superuser và bật cho Bike Buddy.";
    private static final String LBT = "location_background_throttle_package_whitelist";
    private static final String Q = " >/dev/null 2>&1\n";

    /** Defines fs(): force-stop a package unless it is the app on screen right now. */
    private static final String TOP_FN =
            "TOP=$(dumpsys activity activities 2>/dev/null"
                    + " | grep -m1 -E 'topResumedActivity|mResumedActivity')\n"
                    + "fs() { case \"$TOP\" in *\" $1/\"*) ;;"
                    + " *) cmd activity force-stop \"$1\" >/dev/null 2>&1;; esac; }\n"
                    // rv(): report a package that is running again although it was stopped.
                    + "rv() { case \"$TOP\" in *\" $1/\"*) return;; esac;"
                    + " [ -n \"$(pidof \"$1\")\" ] && echo \"R $1\"; }\n";

    /** Apps are handled this many at a time; each one is half a dozen slow shell calls. */
    private static final int BATCH = 8;

    /** What the request in progress is switching to; meaningful while {@link #busy}. */
    static volatile boolean target;
    /** Screens that show the drive-mode state; run on the main thread at every change. */
    static final java.util.List<Runnable> watchers = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Tells every place that shows the state (open screens, the control-centre tile). */
    private static void announce() {
        for (Runnable w : watchers) w.run();
        try {
            android.service.quicksettings.TileService.requestListeningState(App.self,
                    new android.content.ComponentName(App.self, DriveTile.class));
        } catch (Throwable ignored) { }
    }

    static void setAsync(final boolean on, final Done cb) {
        pending.incrementAndGet();
        busy = true;
        target = on;
        App.ui.post(DriveMode::announce);
        App.io.execute(() -> {
            Res r;
            try {
                r = on ? enable() : disable();
            } catch (Throwable t) {
                r = new Res(false, "Lỗi: " + t);
            }
            busy = pending.decrementAndGet() > 0;
            final Res fr = r;
            App.ui.post(() -> {
                CoreService.sync(App.self);
                if (cb != null) cb.done(fr);
                announce();
            });
        });
    }

    /** Grants this app what it needs, so the user never sees a permission dialog. */
    static String setupScript() {
        String p = Cfg.PKG;
        return "pm grant " + p + " android.permission.ACCESS_FINE_LOCATION" + Q
                + "pm grant " + p + " android.permission.ACCESS_COARSE_LOCATION" + Q
                + "pm grant " + p + " android.permission.ACCESS_BACKGROUND_LOCATION" + Q
                + "pm grant " + p + " android.permission.POST_NOTIFICATIONS" + Q
                + "cmd appops set " + p + " SYSTEM_ALERT_WINDOW allow" + Q
                + "cmd appops set " + p + " GET_USAGE_STATS allow" + Q
                + "cmd deviceidle whitelist +" + p + Q
                // MIUI/HyperOS extras: autostart (10008) and start-from-background (10021).
                + "cmd appops set " + p + " 10008 allow" + Q
                + "cmd appops set " + p + " 10021 allow" + Q;
    }

    /** Battery-unrestricted settings for a protected app. Left in place on exit by design. */
    private static String protectLines(String q) {
        return "cmd deviceidle whitelist +" + q + Q
                + "cmd appops set " + q + " RUN_ANY_IN_BACKGROUND allow" + Q
                + "cmd appops set " + q + " RUN_IN_BACKGROUND allow" + Q
                + "cmd activity set-standby-bucket " + q + " active" + Q
                + "cmd appops set " + q + " 10008 allow" + Q;
    }

    private static Res enable() {
        if (!Root.check()) return new Res(false, NO_ROOT);
        if (Cfg.drive()) {
            String err = restoreInternal();
            if (err != null) return new Res(false, err);
        }
        Context c = App.self;
        Root.run(setupScript());

        long before = availMb();
        Set<String> crit = Cfg.critical(c);
        Set<String> prot = Cfg.protect();
        Map<String, Integer> sleep = Cfg.sleepMap();

        StringBuilder s = new StringBuilder(TOP_FN);
        for (String q : prot) if (Cfg.validPkg(q)) s.append(protectLines(q));
        locList(true);

        int n = 0;
        StringBuilder check = new StringBuilder();
        for (Map.Entry<String, Integer> e : sleep.entrySet()) {
            String p = e.getKey();
            int lv = e.getValue();
            if (crit.contains(p) || prot.contains(p)) continue;
            n++;
            s.append("{\n");
            // Record what was there before touching it.
            s.append("echo \"B ").append(p).append(" $(cmd activity get-standby-bucket ")
                    .append(p).append(" 2>/dev/null)\"\n");
            s.append("echo \"A ").append(p).append(" $(cmd appops get ").append(p)
                    .append(" RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n1)\"\n");
            s.append("echo \"L ").append(p).append(' ').append(lv).append("\"\n");
            s.append("cmd appops set ").append(p).append(" RUN_ANY_IN_BACKGROUND ignore").append(Q);
            s.append("cmd activity set-standby-bucket ").append(p).append(" restricted").append(Q);
            // Suspend first: on HyperOS a stopped app can be revived at once unless it is frozen.
            if (lv == Cfg.L_FREEZE) s.append("cmd package suspend ").append(p).append(Q);
            if (lv >= Cfg.L_STOP) {
                s.append("fs ").append(p).append('\n');
                check.append("rv ").append(p).append('\n');
            }
            s.append("} &\n");
            if (n % BATCH == 0) s.append("wait\n");
        }
        s.append("wait\n");
        s.append("cmd activity kill-all").append(Q);
        // Give the ROM a moment, then list what came back to life.
        s.append("sleep 2\n").append(check);

        Root.R r = Root.run(s.toString(), 180);
        if (r.code == Root.NO_SU) return new Res(false, NO_ROOT);
        int revived = saveRecord(r.out);
        Cfg.cfg().edit().putBoolean("drive", true).apply();
        Ki.applyWanted();
        Sound.loud();

        long freed = Math.max(0, availMb() - before);
        return new Res(true, "Đã bật chế độ chạy xe: " + n + " app ngủ, +" + freed + " MB RAM"
                + (revived > 0 ? " · " + revived + " app tự chạy lại (xem danh sách)" : ""));
    }

    /**
     * Lets the protected apps, and our keep-alive, get location at full rate in background
     * ({@code on}), or takes out again what that added and nothing else. {@link Cfg#LOC_ALWAYS}
     * are on the list either way. False when the system's list could not be read or written.
     */
    private static boolean locList(boolean on) {
        Root.R r = Root.run("V=$(settings get global " + LBT + " 2>/dev/null) || exit 1\n"
                + "echo \"S $V\"\n", 30);
        String raw = null;
        for (String line : r.out.split("\n")) if (line.startsWith("S ")) raw = line.substring(2);
        // Without knowing what is there, writing would wipe what others put in.
        if (r.code != 0 || raw == null) return false;
        Set<String> now = LocList.parse(raw);

        Set<String> wanted = new java.util.LinkedHashSet<>();
        wanted.add(Cfg.PKG);
        for (String q : Cfg.protect()) if (Cfg.validPkg(q)) wanted.add(q);
        Set<String> stay = new java.util.LinkedHashSet<>();
        for (String q : Cfg.LOC_ALWAYS) if (Cfg.installed(App.self, q)) stay.add(q);

        Set<String> none = java.util.Collections.emptySet();
        Set<String> own = Cfg.cfg().getStringSet("lbt_added", null);
        Set<String> next;
        if (on) {
            own = LocList.owned(own == null ? none : own, now, wanted, Cfg.LOC_ALWAYS, Cfg.PKG);
            // On disk before the list changes, so a run cut short still knows what is its own.
            if (!Cfg.cfg().edit().putStringSet("lbt_added", own).commit()) return false;
            wanted.addAll(stay);
            next = LocList.change(now, none, wanted);
        } else {
            if (own == null) {
                // Turned on by a version that kept the whole old list instead ("prev_lbt").
                String prev = Cfg.cfg().getString("prev_lbt", null);
                own = LocList.owned(none, prev == null ? now : LocList.parse(prev), wanted,
                        Cfg.LOC_ALWAYS, Cfg.PKG);
            }
            next = LocList.change(now, own, stay);
        }
        if (next.equals(now)) return true;
        return Root.run(next.isEmpty() ? "settings delete global " + LBT + Q
                : "settings put global " + LBT + " '" + String.join(",", next) + "'" + Q, 30).code == 0;
    }

    /** Parses the B/A/L/R lines the enable script printed and stores them as the undo record. */
    private static int saveRecord(String out) {
        android.content.SharedPreferences.Editor ed = Cfg.restore().edit().clear();
        java.util.Map<String, String[]> rec = new java.util.HashMap<>();
        java.util.Set<String> revived = new java.util.HashSet<>();
        for (String line : out.split("\n")) {
            line = line.trim();
            if (line.length() < 3 || line.charAt(1) != ' ') continue;
            char kind = line.charAt(0);
            String[] parts = line.substring(2).split(" ", 2);
            if (!Cfg.validPkg(parts[0])) continue;
            if (kind == 'R') {
                revived.add(parts[0]);
                continue;
            }
            String val = parts.length > 1 ? parts[1].trim() : "";
            String[] v = rec.get(parts[0]);
            if (v == null) {
                v = new String[]{"1", "", "default"};
                rec.put(parts[0], v);
            }
            if (kind == 'L') v[0] = val;
            else if (kind == 'B') v[1] = val.matches("\\d{1,3}") ? val : "";
            else if (kind == 'A') v[2] = parseAppOp(val);
        }
        for (Map.Entry<String, String[]> e : rec.entrySet()) {
            String[] v = e.getValue();
            ed.putString(e.getKey(), v[0] + "|" + v[1] + "|" + v[2]);
        }
        ed.apply();
        Cfg.cfg().edit().putStringSet("revived", revived).apply();
        return revived.size();
    }

    /** "RUN_ANY_IN_BACKGROUND: ignore; time=..." -> "ignore"; anything unclear -> "default". */
    private static String parseAppOp(String s) {
        int i = s.indexOf(':');
        if (i < 0) return "default";
        String m = s.substring(i + 1).trim().split("[;\\s]", 2)[0];
        switch (m) {
            case "allow":
            case "ignore":
            case "deny":
            case "foreground":
                return m;
            default:
                return "default";
        }
    }

    private static Res disable() {
        if (!Root.check()) return new Res(false, NO_ROOT);
        int n = Cfg.restore().getAll().size();
        String err = restoreInternal();
        if (err != null) return new Res(false, err);
        return new Res(true, "Đã tắt chế độ chạy xe, khôi phục " + n + " ứng dụng");
    }

    /**
     * Undoes drive mode. Returns null when done, otherwise the message for the user; the undo
     * record is kept unless the whole script ran, so a second try can finish the job.
     */
    private static String restoreInternal() {
        StringBuilder s = new StringBuilder();
        int k = 0;
        for (Map.Entry<String, ?> e : Cfg.restore().getAll().entrySet()) {
            String p = e.getKey();
            if (!Cfg.validPkg(p)) continue;
            s.append("{\n");
            String[] v = String.valueOf(e.getValue()).split("\\|", -1);
            String lv = v.length > 0 ? v[0] : "1";
            String bucket = v.length > 1 && v[1].matches("\\d{1,3}") ? v[1] : "30";
            // A shell cannot put an app back into "never used" (50); "rare" is the closest.
            if (Integer.parseInt(bucket) > 45) bucket = "40";
            String aop = v.length > 2 && v[2].matches("[a-z]+") ? v[2] : "default";
            if ("3".equals(lv)) s.append("cmd package unsuspend ").append(p).append(Q);
            s.append("cmd appops set ").append(p).append(" RUN_ANY_IN_BACKGROUND ").append(aop).append(Q);
            s.append("cmd activity set-standby-bucket ").append(p).append(' ').append(bucket).append(Q);
            s.append("} &\n");
            if (++k % BATCH == 0) s.append("wait\n");
        }
        s.append("wait\n");
        s.append("true\n");
        Root.R r = Root.run(s.toString(), 180);
        if (r.code == Root.NO_SU) return NO_ROOT;
        if (r.code != 0) return NOT_RESTORED; // timed out or killed: some apps may still sleep
        if (!locList(false)) return NOT_RESTORED;
        Ki.restore();
        Sound.restore();
        Cfg.restore().edit().clear().apply();
        Cfg.cfg().edit().remove("lbt_added").remove("prev_lbt").remove("revived")
                .putBoolean("drive", false).apply();
        return null;
    }

    /** One-tap clean: stop the listed apps (level "Buộc dừng" and up) and all cached processes. */
    static Res cleanRam() {
        if (!Root.check()) return new Res(false, NO_ROOT);
        Context c = App.self;
        long before = availMb();
        Set<String> crit = Cfg.critical(c);
        Set<String> prot = Cfg.protect();
        StringBuilder s = new StringBuilder(TOP_FN);
        for (Map.Entry<String, Integer> e : Cfg.sleepMap().entrySet()) {
            if (e.getValue() < Cfg.L_STOP) continue;
            if (crit.contains(e.getKey()) || prot.contains(e.getKey())) continue;
            s.append("fs ").append(e.getKey()).append('\n');
        }
        s.append("cmd activity kill-all").append(Q);
        Root.R r = Root.run(s.toString(), 120);
        if (r.code == Root.NO_SU) return new Res(false, NO_ROOT);
        sleepQuiet(700);
        long after = availMb();
        return new Res(true, "Đã dọn RAM: +" + Math.max(0, after - before)
                + " MB · còn trống " + after + " MB");
    }

    static long availMb() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        App.self.getSystemService(ActivityManager.class).getMemoryInfo(mi);
        return mi.availMem / (1024 * 1024);
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) { }
    }
}
