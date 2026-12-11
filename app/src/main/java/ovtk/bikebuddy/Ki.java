package ovtk.bikebuddy;

import android.content.SharedPreferences;

/**
 * The three switches Ki kernel exposes under /proc: performance profile, bypass charging and
 * force fast charge. They belong to drive mode: what the driver picks is written while the mode
 * is on, and the kernel gets its earlier values back when the mode goes off.
 * An app is not allowed to open these files itself, so every read and write goes through root:
 * {@link #poll}, {@link #choose}, {@link #applyWanted} and {@link #restore} block; call them
 * off the main thread.
 */
final class Ki {
    static final int PROFILE = 0, BYPASS = 1, FAST = 2;
    private static final int N = 3, KEEP = -1;
    private static final String[] NODE = {
            "/proc/ki_profile", "/proc/bypass_charging", "/proc/fast_charge"};
    private static final String[] KEY = {"ki_profile", "ki_bypass", "ki_fast"};
    private static final int[] MAX = {2, 1, 1};

    /** The values last read from the kernel; -1 where a switch is missing or not read yet. */
    static volatile int[] cur = {-1, -1, -1};

    /** Which switches this kernel has, as of the last read: bit i for switch i. */
    static int mask() {
        return Cfg.cfg().getInt("ki_nodes", 0);
    }

    static boolean has(int what) {
        return (mask() & (1 << what)) != 0;
    }

    /** What a control should show: the live value in drive mode, otherwise the driver's choice. */
    static int shown(int what) {
        int w = Cfg.cfg().getInt(KEY[what], KEEP);
        return Cfg.drive() || w < 0 ? cur[what] : w;
    }

    /** Reads the switches. False when root did not answer. */
    static boolean poll() {
        return exec(new int[]{KEEP, KEEP, KEEP}, false);
    }

    /**
     * The driver's choice for drive mode. Remembered always; written to the kernel at once when
     * the mode is on. False when the kernel did not take the value.
     */
    static boolean choose(int what, int v) {
        if (v < 0 || v > MAX[what]) return false;
        Cfg.cfg().edit().putInt(KEY[what], v).apply();
        if (!Cfg.drive()) return true;
        int[] set = {KEEP, KEEP, KEEP};
        set[what] = v;
        return exec(set, true) && cur[what] == v;
    }

    /** On the way into drive mode (and after a reboot in it): write what the driver chose. */
    static void applyWanted() {
        SharedPreferences p = Cfg.cfg();
        int[] set = new int[N];
        for (int i = 0; i < N; i++) set[i] = p.getInt(KEY[i], KEEP);
        exec(set, true);
    }

    /** On the way out: give the kernel back the values it had before this app changed them. */
    static void restore() {
        SharedPreferences p = Cfg.cfg();
        int[] set = new int[N];
        boolean any = false;
        for (int i = 0; i < N; i++) {
            set[i] = p.getInt("ki_prev" + i, KEEP);
            any |= set[i] >= 0;
        }
        if (!any || !exec(set, false)) return; // no root now: keep the record for the next try
        SharedPreferences.Editor ed = p.edit();
        for (int i = 0; i < N; i++) ed.remove("ki_prev" + i);
        ed.apply();
    }

    /**
     * One root round trip: for every switch that exists, print its value, write set[i] if that
     * is a value, print it again. With {@code remember}, the value found before the first write
     * to a switch is kept as the one to restore.
     */
    private static boolean exec(int[] set, boolean remember) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < N; i++) {
            String f = NODE[i];
            s.append("[ -e ").append(f).append(" ] && { echo \"P ").append(i)
                    .append(" $(cat ").append(f).append(")\"; ");
            if (set[i] >= 0 && set[i] <= MAX[i]) {
                s.append("echo ").append(set[i]).append(" > ").append(f).append("; ");
            }
            s.append("echo \"N ").append(i).append(" $(cat ").append(f).append(")\"; }\n");
        }
        s.append("true\n");
        Root.R r = Root.run(s.toString(), 15);
        if (r.code != 0) return false;

        SharedPreferences p = Cfg.cfg();
        SharedPreferences.Editor ed = p.edit();
        int[] now = {-1, -1, -1};
        int mask = 0;
        for (String line : r.out.split("\n")) {
            String[] t = line.trim().split(" ", 3);
            if (t.length < 3 || t[1].length() != 1) continue;
            int i = t[1].charAt(0) - '0';
            if (i < 0 || i >= N) continue;
            int v = leadingInt(t[2]);
            if (t[0].equals("N")) {
                now[i] = v;
                mask |= 1 << i;
            } else if (t[0].equals("P") && remember && set[i] >= 0 && v >= 0
                    && !p.contains("ki_prev" + i)) {
                ed.putInt("ki_prev" + i, v);
            }
        }
        cur = now;
        ed.putInt("ki_nodes", mask).apply();
        return true;
    }

    /** "1 (balanced)" -> 1; anything that does not start with a small number -> -1. */
    private static int leadingInt(String s) {
        s = s.trim();
        return !s.isEmpty() && s.charAt(0) >= '0' && s.charAt(0) <= '9'
                && (s.length() == 1 || !Character.isDigit(s.charAt(1))) ? s.charAt(0) - '0' : -1;
    }
}
