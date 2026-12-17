package ovtk.bikebuddy;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Keeps the GNSS engine running (a continuous 1 Hz request) and exposes what it reports.
 * Reference-counted by holder name: the service holds it in drive mode, the GPS screen while open.
 * All methods are main-thread only. Real fixes only; nothing here fakes a position.
 */
final class Gps {
    static boolean running;
    static int inView, used;
    static float cn0Avg;
    static float acc = -1, speed;
    static long lastFixRt;
    static int ttffMs = -1;
    static int[] svid = new int[0], type = new int[0];
    static float[] cn0 = new float[0];
    static boolean[] usedIn = new boolean[0];

    static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final Set<String> holders = new HashSet<>();

    private static final LocationListener LL = new LocationListener() {
        @Override
        public void onLocationChanged(Location l) {
            acc = l.hasAccuracy() ? l.getAccuracy() : -1;
            speed = l.hasSpeed() ? l.getSpeed() : 0;
            lastFixRt = SystemClock.elapsedRealtime();
            fire();
        }

        @Override
        public void onProviderDisabled(String p) { }

        @Override
        public void onProviderEnabled(String p) { }
    };

    private static final GnssStatus.Callback CB = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus s) {
            int n = s.getSatelliteCount();
            int[] sv = new int[n], ty = new int[n];
            float[] cn = new float[n];
            boolean[] us = new boolean[n];
            int u = 0, v = 0;
            float sum = 0;
            for (int i = 0; i < n; i++) {
                sv[i] = s.getSvid(i);
                ty[i] = s.getConstellationType(i);
                cn[i] = s.getCn0DbHz(i);
                us[i] = s.usedInFix(i);
                if (cn[i] > 0) v++;
                if (us[i]) {
                    u++;
                    sum += cn[i];
                }
            }
            svid = sv;
            type = ty;
            cn0 = cn;
            usedIn = us;
            inView = v;
            used = u;
            cn0Avg = u > 0 ? sum / u : 0;
            fire();
        }

        @Override
        public void onFirstFix(int ttffMillis) {
            ttffMs = ttffMillis;
            fire();
        }

        @Override
        public void onStopped() {
            used = 0;
            fire();
        }
    };

    private static void fire() {
        for (Runnable r : listeners) r.run();
    }

    private static LocationManager lm() {
        return App.self.getSystemService(LocationManager.class);
    }

    static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    static boolean acquire(String who) {
        holders.add(who);
        if (running) return true;
        if (!permitted(App.self)) return false;
        try {
            LocationManager lm = lm();
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, LL,
                    Looper.getMainLooper());
            lm.registerGnssStatusCallback(CB, App.ui);
            running = true;
        } catch (Throwable t) {
            running = false;
        }
        return running;
    }

    static void release(String who) {
        holders.remove(who);
        if (!holders.isEmpty() || !running) return;
        try {
            LocationManager lm = lm();
            lm.removeUpdates(LL);
            lm.unregisterGnssStatusCallback(CB);
        } catch (Throwable ignored) { }
        running = false;
        used = 0;
        inView = 0;
        acc = -1;
        fire();
    }

    static boolean hasFix() {
        return running && acc >= 0 && SystemClock.elapsedRealtime() - lastFixRt < 5000;
    }

    /** Shortest time between two wipes: wiping again mid-search only starts the search over. */
    private static final long COLD_GAP_MS = 5 * 60_000L;
    private static long lastColdRt;

    /** How long until the chip's data may be wiped again; 0 when it may be now. */
    static long coldWaitMs() {
        if (lastColdRt == 0) return 0;
        return Math.max(0, lastColdRt + COLD_GAP_MS - SystemClock.elapsedRealtime());
    }

    /**
     * Refreshes the assistance data (satellite orbits + time). {@code cold} also wipes what the
     * chip has, which forces a slow cold start: only worth it when the position is badly off.
     */
    static String agps(boolean cold) {
        if (cold) lastColdRt = SystemClock.elapsedRealtime();
        boolean ok = false;
        try {
            LocationManager lm = lm();
            String g = LocationManager.GPS_PROVIDER;
            if (cold) lm.sendExtraCommand(g, "delete_aiding_data", null);
            lm.sendExtraCommand(g, "force_time_injection", null);
            ok = lm.sendExtraCommand(g, "force_psds_injection", null);
            lm.sendExtraCommand(g, "force_xtra_injection", null);
        } catch (Throwable ignored) { }
        if (!ok) {
            // No location permission yet: do the same through the root shell.
            final String pre = "cmd location providers send-extra-command gps ";
            final String sc = (cold ? pre + "delete_aiding_data\n" : "")
                    + pre + "force_time_injection\n" + pre + "force_psds_injection\n"
                    + pre + "force_xtra_injection\n";
            App.io.execute(() -> Root.run(sc, 20));
        }
        return cold ? "Đã xoá và nạp lại A-GPS. Máy cần 30–60 giây ngoài trời để bắt lại vị trí."
                : "Đã yêu cầu nạp lại dữ liệu A-GPS (quỹ đạo vệ tinh + giờ).";
    }

    static String constellation(int t) {
        switch (t) {
            case GnssStatus.CONSTELLATION_GPS: return "G";
            case GnssStatus.CONSTELLATION_GLONASS: return "R";
            case GnssStatus.CONSTELLATION_GALILEO: return "E";
            case GnssStatus.CONSTELLATION_BEIDOU: return "C";
            case GnssStatus.CONSTELLATION_QZSS: return "J";
            case GnssStatus.CONSTELLATION_IRNSS: return "I";
            case GnssStatus.CONSTELLATION_SBAS: return "S";
            default: return "?";
        }
    }
}
