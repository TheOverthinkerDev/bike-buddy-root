package ovtk.bikebuddy;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.util.SparseIntArray;

/**
 * Where every colour in the app comes from. Normally that is the app's own Grab-green scheme
 * in the resources; with "colour from the wallpaper" on (Android 14 and later) each role is
 * taken from the system's dynamic scheme instead, light or dark as the context says.
 */
final class Dyn {
    static final boolean SUPPORTED = Build.VERSION.SDK_INT >= 34;
    private static final SparseIntArray LIGHT = new SparseIntArray(), DARK = new SparseIntArray();
    private static volatile int on = -1;

    static {
        put(R.color.primary, android.R.color.system_primary_light, android.R.color.system_primary_dark);
        put(R.color.on_primary, android.R.color.system_on_primary_light, android.R.color.system_on_primary_dark);
        put(R.color.primary_container, android.R.color.system_primary_container_light, android.R.color.system_primary_container_dark);
        put(R.color.on_primary_container, android.R.color.system_on_primary_container_light, android.R.color.system_on_primary_container_dark);
        put(R.color.secondary, android.R.color.system_secondary_light, android.R.color.system_secondary_dark);
        put(R.color.on_secondary, android.R.color.system_on_secondary_light, android.R.color.system_on_secondary_dark);
        put(R.color.secondary_container, android.R.color.system_secondary_container_light, android.R.color.system_secondary_container_dark);
        put(R.color.on_secondary_container, android.R.color.system_on_secondary_container_light, android.R.color.system_on_secondary_container_dark);
        put(R.color.tertiary, android.R.color.system_tertiary_light, android.R.color.system_tertiary_dark);
        put(R.color.on_tertiary, android.R.color.system_on_tertiary_light, android.R.color.system_on_tertiary_dark);
        put(R.color.tertiary_container, android.R.color.system_tertiary_container_light, android.R.color.system_tertiary_container_dark);
        put(R.color.on_tertiary_container, android.R.color.system_on_tertiary_container_light, android.R.color.system_on_tertiary_container_dark);
        put(R.color.error, android.R.color.system_error_light, android.R.color.system_error_dark);
        put(R.color.on_error, android.R.color.system_on_error_light, android.R.color.system_on_error_dark);
        put(R.color.error_container, android.R.color.system_error_container_light, android.R.color.system_error_container_dark);
        put(R.color.on_error_container, android.R.color.system_on_error_container_light, android.R.color.system_on_error_container_dark);
        put(R.color.surface, android.R.color.system_surface_light, android.R.color.system_surface_dark);
        put(R.color.on_surface, android.R.color.system_on_surface_light, android.R.color.system_on_surface_dark);
        put(R.color.on_surface_variant, android.R.color.system_on_surface_variant_light, android.R.color.system_on_surface_variant_dark);
        put(R.color.surface_container_lowest, android.R.color.system_surface_container_lowest_light, android.R.color.system_surface_container_lowest_dark);
        put(R.color.surface_container_low, android.R.color.system_surface_container_low_light, android.R.color.system_surface_container_low_dark);
        put(R.color.surface_container, android.R.color.system_surface_container_light, android.R.color.system_surface_container_dark);
        put(R.color.surface_container_high, android.R.color.system_surface_container_high_light, android.R.color.system_surface_container_high_dark);
        put(R.color.surface_container_highest, android.R.color.system_surface_container_highest_light, android.R.color.system_surface_container_highest_dark);
        put(R.color.outline, android.R.color.system_outline_light, android.R.color.system_outline_dark);
        put(R.color.outline_variant, android.R.color.system_outline_variant_light, android.R.color.system_outline_variant_dark);
        // Roles the system scheme does not name, taken from its tonal palettes.
        put(R.color.inverse_surface, android.R.color.system_neutral1_800, android.R.color.system_neutral1_100);
        put(R.color.inverse_on_surface, android.R.color.system_neutral1_50, android.R.color.system_neutral1_800);
        put(R.color.inverse_primary, android.R.color.system_accent1_200, android.R.color.system_accent1_600);
    }

    private static void put(int id, int light, int dark) {
        LIGHT.put(id, light);
        DARK.put(id, dark);
    }

    static boolean on() {
        int v = on;
        if (v < 0) on = v = SUPPORTED && Cfg.cfg().getBoolean("dynamic", false) ? 1 : 0;
        return v == 1;
    }

    static void set(boolean v) {
        Cfg.cfg().edit().putBoolean("dynamic", v).apply();
        on = -1;
    }

    static int col(Context c, int id) {
        if (!on()) return c.getColor(id);
        boolean night = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        // Pressed state layer: on-surface at 12 %.
        if (id == R.color.state_layer) return Ui.alpha(col(c, R.color.on_surface), 0.12f);
        int sys = (night ? DARK : LIGHT).get(id, 0);
        return c.getColor(sys != 0 ? sys : id);
    }
}
