package ovtk.bikebuddy;

import android.content.SharedPreferences;
import android.media.AudioManager;

/**
 * Loud ringing for drive mode: out of vibrate or silent into the normal ringer, ring and
 * notification volume at their maximum. What was set before is kept and put back when drive
 * mode ends.
 */
final class Sound {
    private Sound() { }

    private static AudioManager am() {
        return App.self.getSystemService(AudioManager.class);
    }

    /** Called on the way into drive mode, and when the option is switched on during it. */
    static void loud() {
        if (!Cfg.loud()) return;
        AudioManager am = am();
        SharedPreferences p = Cfg.cfg();
        if (!p.contains("snd_mode")) {
            p.edit().putInt("snd_mode", am.getRingerMode())
                    .putInt("snd_ring", am.getStreamVolume(AudioManager.STREAM_RING))
                    .putInt("snd_notif", am.getStreamVolume(AudioManager.STREAM_NOTIFICATION))
                    .apply();
        }
        try {
            raise(am);
        } catch (SecurityException e) {
            // Leaving silent needs "do not disturb" access; root grants it.
            Root.run("cmd notification allow_dnd " + Cfg.PKG);
            try {
                raise(am);
            } catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
    }

    private static void raise(AudioManager am) {
        if (am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
            am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        }
        am.setStreamVolume(AudioManager.STREAM_RING,
                am.getStreamMaxVolume(AudioManager.STREAM_RING), 0);
        am.setStreamVolume(AudioManager.STREAM_NOTIFICATION,
                am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION), 0);
    }

    private static void back(AudioManager am, int stream, int saved) {
        if (am.getStreamVolume(stream) == am.getStreamMaxVolume(stream)) {
            am.setStreamVolume(stream, saved, 0);
        }
    }

    /** Puts back what {@link #loud} changed; does nothing when it changed nothing. */
    static void restore() {
        SharedPreferences p = Cfg.cfg();
        if (!p.contains("snd_mode")) return;
        AudioManager am = am();
        int mode = p.getInt("snd_mode", AudioManager.RINGER_MODE_NORMAL);
        try {
            if (mode == AudioManager.RINGER_MODE_NORMAL) {
                // Only where the volume is still the maximum this app set: a level the driver
                // picked during the ride is theirs to keep.
                back(am, AudioManager.STREAM_RING, p.getInt("snd_ring", 0));
                back(am, AudioManager.STREAM_NOTIFICATION, p.getInt("snd_notif", 0));
            } else if (am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
                am.setRingerMode(mode);
            }
        } catch (Throwable ignored) { }
        p.edit().remove("snd_mode").remove("snd_ring").remove("snd_notif").apply();
    }
}
