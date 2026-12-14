package ovtk.bikebuddy;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The one long-running piece: alive only while drive mode is on.
 * Holds the GPS keep-alive, the floating button and the keep-Grab-alive watchdog.
 */
public class CoreService extends Service {
    private static final String CH = "core";
    private static final long WATCHDOG_MS = 20_000;
    /** After cleaning by itself the service waits this long, however full the RAM still is. */
    private static final long AUTO_CLEAN_GAP_MS = 180_000;

    private Bubble bubble;
    private boolean watchdog;
    private long lastAutoClean;
    private boolean autoCleaning;
    private java.lang.Process keeper;
    private String keepList;

    private final Runnable wd = new Runnable() {
        @Override
        public void run() {
            if (!watchdog) return;
            keepAlive();
            autoClean();
            App.ui.postDelayed(this, WATCHDOG_MS);
        }
    };

    static void sync(Context c) {
        Intent i = new Intent(c, CoreService.class);
        // Nothing of this app runs outside drive mode: no service, no floating button, no GPS.
        if (Cfg.drive()) {
            try {
                c.startForegroundService(i);
            } catch (Throwable t) {
                App.toast("Không khởi động được dịch vụ nền: " + t.getMessage());
            }
        } else {
            c.stopService(i);
        }
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CH, "Trạng thái", NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        apply();
        return START_STICKY;
    }

    private void apply() {
        boolean drive = Cfg.drive(), wantBubble = drive && Cfg.bubble();
        boolean wantGps = drive && Cfg.gpsHot() && Gps.permitted(this);

        Notification n = notif(drive);
        boolean fg = false;
        if (wantGps) {
            try {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                fg = true;
            } catch (Throwable ignored) { }
        }
        if (!fg) {
            try {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                fg = true;
            } catch (Throwable ignored) { }
        }
        if (!fg) {
            try {
                startForeground(1, n);
            } catch (Throwable ignored) { }
        }

        if (!drive) {
            RecService.stop();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        if (wantGps) Gps.acquire("svc");
        else Gps.release("svc");

        if (wantBubble && Settings.canDrawOverlays(this)) {
            if (bubble == null) bubble = new Bubble(this);
            bubble.show();
            bubble.refresh();
        } else if (bubble != null) {
            bubble.hide();
            bubble = null;
        }

        boolean wantWd = drive && (!Cfg.protect().isEmpty() || Cfg.autoClean() > 0);
        if (wantWd && !watchdog) {
            watchdog = true;
            App.ui.post(wd);
        } else if (!wantWd && watchdog) {
            watchdog = false;
            App.ui.removeCallbacks(wd);
        }
        if (!wantWd || Cfg.protect().isEmpty()) stopKeepAlive();
    }

    /** Cleans the RAM when the share in use has reached the level chosen in settings. */
    private void autoClean() {
        int level = Cfg.AUTO_CLEAN[Cfg.autoClean()];
        long now = SystemClock.elapsedRealtime();
        if (level == 0 || autoCleaning || DriveMode.busy
                || (lastAutoClean != 0 && now - lastAutoClean < AUTO_CLEAN_GAP_MS)) {
            return;
        }
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(mi);
        if (100.0 * (mi.totalMem - mi.availMem) / mi.totalMem < level) return;
        autoCleaning = true;
        lastAutoClean = now;
        App.io.execute(() -> {
            final DriveMode.Res r = DriveMode.cleanRam();
            if (r.ok) App.toast(r.msg.replace("Đã dọn RAM", "Tự dọn RAM"));
            App.ui.post(() -> autoCleaning = false);
        });
    }

    /**
     * Pins the protected apps' processes at a kill priority the low-memory killer skips. The
     * system rewrites the value whenever an app changes state, so it has to be repeated: one
     * root shell does that in a loop for the whole ride, instead of a new root process every
     * round. The loop reads the app list from a file each round and ends by itself when the
     * file is gone or this app's process has died.
     */
    private void keepAlive() {
        StringBuilder list = new StringBuilder();
        for (String q : Cfg.protect()) {
            // As a pattern for one exact process name, or that name plus ":service".
            if (Cfg.validPkg(q)) list.append(q.replace(".", "\\.")).append(' ');
        }
        final File f = keepFile();
        if (list.length() == 0) {
            f.delete();
            return;
        }
        if (!list.toString().equals(keepList) || !f.isFile()) {
            try (FileOutputStream os = new FileOutputStream(f)) {
                os.write(list.toString().getBytes(StandardCharsets.UTF_8));
                keepList = list.toString();
            } catch (Throwable t) {
                return;
            }
        }
        if (keeper != null && keeper.isAlive()) return;
        try {
            keeper = new ProcessBuilder("su").redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.to(new File("/dev/null"))).start();
            String sc = "F='" + f.getPath() + "'\n"
                    + "while [ -f \"$F\" ] && [ -d /proc/" + Process.myPid() + " ]; do\n"
                    + " for q in $(cat \"$F\"); do for p in $(pgrep -f \"^$q(:|\\$)\"); do"
                    + " a=$(cat /proc/$p/oom_score_adj 2>/dev/null);"
                    + " [ -n \"$a\" ] && [ \"$a\" -gt -800 ] && echo -800 > /proc/$p/oom_score_adj;"
                    + " done; done 2>/dev/null\n"
                    + " sleep " + (WATCHDOG_MS / 1000) + "\n"
                    + "done\n";
            OutputStream os = keeper.getOutputStream();
            os.write(sc.getBytes(StandardCharsets.UTF_8));
            os.close();
        } catch (Throwable t) {
            keeper = null; // no root now: the next round tries again
        }
    }

    private void stopKeepAlive() {
        keepFile().delete(); // the loop sees this within one round
        keepList = null;
        if (keeper != null) keeper.destroy();
        keeper = null;
    }

    private File keepFile() {
        return new File(getFilesDir(), "keep");
    }

    private Notification notif(boolean drive) {
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        String text = drive
                ? "Chế độ chạy xe đang bật · " + Cfg.restore().getAll().size() + " ứng dụng ngủ"
                : "Đang tắt…";
        return new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_helmet)
                .setContentTitle("Bike Buddy")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        // Light/dark may have switched: the floating button holds resolved colours.
        if (bubble != null) bubble.restyle();
    }

    @Override
    public void onDestroy() {
        RecService.stop(); // drive mode off: nothing of the app keeps running
        watchdog = false;
        App.ui.removeCallbacks(wd);
        stopKeepAlive();
        Gps.release("svc");
        if (bubble != null) {
            bubble.hide();
            bubble = null;
        }
        super.onDestroy();
    }
}
