package ovtk.bikebuddy;

import android.content.Context;
import android.provider.Settings;

import java.util.Locale;

/** The screen's automatic brightness and level, for the panel's brightness button. */
final class Bright {
    private Bright() { }

    // Android's brightness slider curve (HLG), from slider position to light output (0..12).
    private static final float R = 0.5f, A = 0.17883277f, B = 0.28466892f, C = 0.55991073f;

    static boolean auto(Context c) {
        return Settings.System.getInt(c.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    /**
     * Automatic brightness on; or off, and then the screen at the level chosen in settings.
     * Root, so off the main thread. False when the phone did not take it.
     */
    static boolean set(boolean auto) {
        if (auto) return Root.run("settings put system screen_brightness_mode 1", 10).code == 0;
        return level(Cfg.brightMax(), true);
    }

    /**
     * Puts the screen at pct percent of the brightness slider (auto off first when asked).
     * HyperOS takes "cmd display set-brightness" as a share (0..1) of the screen's normal range
     * and puts the darkest level for "--unit percentage", so the slider position is turned into
     * that share here. Checked on the K40S: 30, 50, 80 and 95 % read back exactly.
     */
    static boolean level(int pct, boolean autoOff) {
        String cmd = (autoOff ? "settings put system screen_brightness_mode 0 && " : "")
                + "cmd display set-brightness " + String.format(Locale.US, "%.6f", share(pct));
        return Root.run(cmd, 10).code == 0;
    }

    private static float share(int pct) {
        float v = Math.max(0, Math.min(100, pct)) / 100f;
        float ret = v <= R ? (v / R) * (v / R) : (float) Math.exp((v - C) / A) + B;
        return Math.max(0, Math.min(12, ret)) / 12f;
    }
}
