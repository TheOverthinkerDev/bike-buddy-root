package ovtk.bikebuddy;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The driver's payment QR pictures. Each is a square PNG in the app's private files; the order,
 * the names shown on the pills and the last choices live in the "qr" preferences.
 * Nothing here leaves the phone.
 */
final class Qr {
    static final int MAX = 12, SIDE = 1080, NAME_LEN = 24;

    static final class Item {
        final String id, name;

        Item(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static SharedPreferences p() {
        return App.self.getSharedPreferences("qr", 0);
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[a-z0-9]{1,16}");
    }

    static File file(String id) {
        return new File(new File(App.self.getFilesDir(), "qr"), id + ".png");
    }

    static List<Item> list() {
        List<Item> out = new ArrayList<>();
        SharedPreferences p = p();
        for (String id : p.getString("order", "").split(",")) {
            if (!validId(id) || !file(id).isFile()) continue;
            out.add(new Item(id, p.getString("n_" + id, "")));
        }
        return out;
    }

    static String name(String id) {
        return p().getString("n_" + id, "");
    }

    static Bitmap load(String id) {
        return validId(id) ? BitmapFactory.decodeFile(file(id).getPath()) : null;
    }

    /**
     * Stores the picture and its name under {@code id}, or as a new entry at the end of the
     * list when id is null. Returns the id, or null when the file could not be written.
     * Writes a file: call off the main thread.
     */
    static String save(String id, String name, Bitmap square) {
        SharedPreferences p = p();
        boolean fresh = !validId(id);
        if (fresh) id = Long.toString(System.currentTimeMillis(), 36);
        File f = file(id), tmp = new File(f.getPath() + ".tmp");
        try {
            f.getParentFile().mkdirs();
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                if (!square.compress(Bitmap.CompressFormat.PNG, 100, os)) return null;
            }
            if (!tmp.renameTo(f)) return null;
        } catch (Throwable t) {
            tmp.delete();
            return null;
        }
        SharedPreferences.Editor ed = p.edit().putString("n_" + id, clean(name));
        if (fresh) {
            String order = p.getString("order", "");
            ed.putString("order", order.isEmpty() ? id : order + "," + id);
        }
        ed.apply();
        return id;
    }

    static void delete(String id) {
        if (!validId(id)) return;
        SharedPreferences p = p();
        StringBuilder order = new StringBuilder();
        for (String o : p.getString("order", "").split(",")) {
            if (o.isEmpty() || o.equals(id)) continue;
            if (order.length() > 0) order.append(',');
            order.append(o);
        }
        p.edit().remove("n_" + id).putString("order", order.toString()).apply();
        file(id).delete();
    }

    private static String clean(String name) {
        name = name == null ? "" : name.replaceAll("\\s+", " ").trim();
        return name.length() > NAME_LEN ? name.substring(0, NAME_LEN).trim() : name;
    }

    // What the full-screen view was last showing, so it opens the same way next time.

    static String last() {
        return p().getString("last", "");
    }

    static void setLast(String id) {
        p().edit().putString("last", id).apply();
    }

    static boolean dark() {
        return p().getBoolean("dark", false);
    }

    static void setDark(boolean dark) {
        p().edit().putBoolean("dark", dark).apply();
    }
}
