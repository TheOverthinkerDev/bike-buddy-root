package ovtk.bikebuddy;

import android.content.Context;
import android.content.Intent;

/** App-side launcher for Circle to Search. Blocking: call off the main thread. */
final class Cts {
    private static final String MICTS = "com.parallelc.micts";

    /** Returns null when it opened, otherwise a message for the user. */
    static String trigger(Context c) {
        String apk = c.getApplicationInfo().sourceDir;
        Root.R r = Root.run("CLASSPATH='" + apk
                + "' app_process /system/bin ovtk.bikebuddy.RootMain cts 2>&1", 20);
        if (r.code == Root.NO_SU) return DriveMode.NO_ROOT;
        if (r.out.contains("OK ")) return null;

        // The MiCTS module opens Circle to Search when its own app is launched.
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(MICTS);
            if (i != null) {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return null;
            }
        } catch (Throwable ignored) { }

        String why = "";
        for (String line : r.out.split("\n")) if (line.startsWith("FAIL")) why = line.substring(4).trim();
        return "Chưa mở được Khoanh tròn để tìm kiếm trên ROM này"
                + (why.isEmpty() ? "." : " (" + why + ")");
    }
}
