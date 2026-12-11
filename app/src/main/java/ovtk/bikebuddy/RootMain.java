package ovtk.bikebuddy;

import android.content.res.Resources;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Entry point run as root through app_process (not inside the app):
 *   CLASSPATH=<apk> app_process /system/bin ovtk.bikebuddy.RootMain cts
 * Opens Google's Circle to Search the way the system gesture does. The system only accepts
 * that request from a privileged caller, which is why it runs here as uid 0.
 * Prints "OK <path>" on success, "FAIL <why>" otherwise.
 */
public final class RootMain {
    private static final String GSB = "com.google.android.googlequicksearchbox";

    public static void main(String[] a) {
        try {
            if (a.length > 0 && "cts".equals(a[0])) cts();
            else if (a.length > 1 && "methods".equals(a[0])) methods(a[1]);
            else System.out.println("FAIL usage");
        } catch (Throwable t) {
            System.out.println("FAIL " + cause(t));
        }
        System.out.flush();
        System.exit(0);
    }

    /** Debug aid: prints the declared methods of a framework class as this ROM has them. */
    private static void methods(String cls) throws Exception {
        for (Method m : Class.forName(cls).getDeclaredMethods()) System.out.println(m.toGenericString());
    }

    private static void cts() throws Exception {
        Method getService = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class);
        StringBuilder why = new StringBuilder();

        // Path 1 (Android 15+): the contextual search service, same call the nav handle makes.
        IBinder cs = (IBinder) getService.invoke(null, "contextual_search");
        if (cs != null) {
            try {
                String pkg = sysString("config_defaultContextualSearchPackageName");
                if (pkg == null || pkg.isEmpty()) {
                    // ROM does not name a handler: point it at the Google app for one minute.
                    sh("cmd contextual_search set temporary-package " + GSB + " 60000");
                    pkg = GSB;
                }
                Object svc = Class.forName("android.app.contextualsearch.IContextualSearchManager$Stub")
                        .getMethod("asInterface", IBinder.class).invoke(null, cs);
                // Android 15: startContextualSearch(int). Android 16+: (int, ContextualSearchConfig).
                Method start = null;
                for (Method m : svc.getClass().getMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (m.getName().equals("startContextualSearch") && pt.length >= 1
                            && pt.length <= 2 && pt[0] == int.class) start = m;
                }
                if (start != null) {
                    final int entry = 2; // ENTRYPOINT_LONG_PRESS_HOME
                    if (start.getParameterTypes().length == 1) start.invoke(svc, entry);
                    else start.invoke(svc, entry, null);
                    if (waitTop(pkg, 1800)) {
                        System.out.println("OK contextual_search");
                        return;
                    }
                    why.append("contextual_search: da gui nhung khong hien; ");
                } else {
                    why.append("contextual_search: khong co startContextualSearch(int[, config]); ");
                }
            } catch (Throwable t) {
                why.append("contextual_search: ").append(cause(t)).append("; ");
            }
        } else {
            why.append("khong co dich vu contextual_search; ");
        }

        // Path 2 (Android 14 QPR and ROMs that route it through the assistant).
        IBinder vi = (IBinder) getService.invoke(null, "voiceinteraction");
        if (vi != null) {
            try {
                Object vims = Class.forName("com.android.internal.app.IVoiceInteractionManagerService$Stub")
                        .getMethod("asInterface", IBinder.class).invoke(null, vi);
                Bundle b = new Bundle();
                b.putLong("invocation_time_ms", SystemClock.elapsedRealtime());
                b.putInt("omni.entry_point", 1);
                for (Method m : vims.getClass().getMethods()) {
                    if (!m.getName().equals("showSessionFromSession")) continue;
                    int n = m.getParameterTypes().length;
                    Object r = n == 4 ? m.invoke(vims, null, b, 7, "hyperOS_home")
                            : n == 3 ? m.invoke(vims, null, b, 7) : null;
                    if (Boolean.TRUE.equals(r)) {
                        System.out.println("OK voiceinteraction");
                        return;
                    }
                    why.append("voiceinteraction: tra ve ").append(r).append("; ");
                }
            } catch (Throwable t) {
                why.append("voiceinteraction: ").append(cause(t)).append("; ");
            }
        }
        System.out.println("FAIL " + why);
    }

    /** Polls until an activity of {@code pkg} is the one on screen. */
    private static boolean waitTop(String pkg, long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        do {
            SystemClock.sleep(250);
            for (String line : sh("dumpsys activity activities").split("\n")) {
                if (line.contains("ResumedActivity") && line.contains(" " + pkg + "/")) return true;
            }
        } while (SystemClock.elapsedRealtime() < end);
        return false;
    }

    private static String sysString(String name) {
        try {
            Resources r = Resources.getSystem();
            int id = r.getIdentifier(name, "string", "android");
            return id == 0 ? null : r.getString(id);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String sh(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            p.waitFor();
            return bo.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String cause(Throwable t) {
        while (t instanceof InvocationTargetException && t.getCause() != null) t = t.getCause();
        return String.valueOf(t);
    }
}
