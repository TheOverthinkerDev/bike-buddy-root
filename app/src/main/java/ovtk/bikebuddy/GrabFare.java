package ovtk.bikebuddy;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the fare off Grab Driver's screen without touching Grab: the system takes a screenshot
 * (through root, like adb's screencap, which apps are not told about), and text recognition on
 * the phone finds the amounts in it. The picture stays in memory and is dropped once read.
 *
 * Nothing here talks to Grab, asks it for anything or watches it: it only runs when the driver
 * taps the button.
 */
final class GrabFare {
    interface Done {
        /** Amounts found, likeliest fare first; or why there are none. Main thread. */
        void done(List<Long> amounts, String error);
    }

    private GrabFare() { }

    // ---- what is on screen ----------------------------------------------------------------

    /** Whether Grab Driver is the app on screen. Background thread. */
    static boolean onTop() {
        Root.R r = Root.run("dumpsys activity activities | grep -m1 topResumedActivity", 10);
        return r.code == 0 && r.out.contains(Cfg.GRAB + "/");
    }

    /**
     * The screen as the system draws it, or null. Background thread. screencap writes a header
     * (width, height, format and, on newer Android, the colour space) and then the raw pixels.
     */
    static Bitmap capture() {
        Process p = null;
        try {
            p = new ProcessBuilder("su").start();
            final Process fp = p;
            Thread killer = new Thread(() -> {
                try {
                    if (!fp.waitFor(10, TimeUnit.SECONDS)) fp.destroyForcibly();
                } catch (InterruptedException ignored) { }
            });
            killer.setDaemon(true);
            killer.start();
            OutputStream os = p.getOutputStream();
            os.write("screencap\n".getBytes(StandardCharsets.UTF_8));
            os.close();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(11 << 20);
            InputStream in = p.getInputStream();
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            p.waitFor();
            killer.interrupt();
            byte[] all = bo.toByteArray();
            if (all.length < 16) return null;
            ByteBuffer h = ByteBuffer.wrap(all, 0, 16).order(ByteOrder.LITTLE_ENDIAN);
            int w = h.getInt(), ht = h.getInt(), fmt = h.getInt();
            // 1 RGBA_8888, 2 RGBX_8888: four bytes a pixel, in the order a Bitmap keeps them.
            if (w <= 0 || ht <= 0 || (fmt != 1 && fmt != 2)) return null;
            int bytes = w * ht * 4, off = all.length - bytes;
            if (off != 12 && off != 16) return null;
            Bitmap b = Bitmap.createBitmap(w, ht, Bitmap.Config.ARGB_8888);
            b.copyPixelsFromBuffer(ByteBuffer.wrap(all, off, bytes));
            return b;
        } catch (Throwable t) {
            if (p != null) p.destroyForcibly();
            return null;
        }
    }

    /**
     * A screen kept from screenshots comes out black. Samples a grid: true when nothing in it
     * is lighter than near-black.
     */
    static boolean blank(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        for (int y = h / 10; y < h; y += h / 10) {
            for (int x = w / 10; x < w; x += w / 10) {
                int c = b.getPixel(x, y);
                if (((c >> 16) & 0xff) + ((c >> 8) & 0xff) + (c & 0xff) > 30) return false;
            }
        }
        return true;
    }

    /** Recognises the text in b (then recycles it) and hands back the amounts found. */
    static void read(Bitmap b, Done done) {
        final TextRecognizer r;
        try {
            r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        } catch (Throwable t) {
            b.recycle();
            App.ui.post(() -> done.done(Collections.emptyList(), "Không mở được bộ đọc chữ"));
            return;
        }
        r.process(InputImage.fromBitmap(b, 0))
                .addOnSuccessListener(text -> {
                    List<Long> a = amounts(text);
                    done.done(a, a.isEmpty() ? "Không thấy số tiền nào trên màn hình Grab" : null);
                })
                .addOnFailureListener(e -> done.done(Collections.emptyList(), "Không đọc được chữ trên màn hình"))
                .addOnCompleteListener(t -> {
                    b.recycle();
                    r.close();
                });
    }

    // ---- finding the fare -----------------------------------------------------------------

    /** A number written as money: grouped by thousands, or followed by đ / ₫ / VND. */
    private static final Pattern NUM = Pattern.compile("(\\d{1,3}(?:[.,]\\d{3})+|\\d{4,8})");
    private static final Pattern CUR_AFTER = Pattern.compile("^\\s?(đ|₫|d\\b|vnd|vnđ)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CUR_BEFORE = Pattern.compile("(₫|vnd|vnđ)\\s?$", Pattern.CASE_INSENSITIVE);

    /** Words near the amount to collect from the customer (without accents, lower case). */
    private static final String[] NEAR = {"tien mat", "thu tien", "thu cua khach", "khach tra",
            "tong", "cuoc phi", "gia cuoc", "thanh toan", "can thu", "cash", "total", "fare", "collect"};
    /** Words near amounts that are something else: earnings, wallet, tips, fees, discounts. */
    private static final String[] AWAY = {"thu nhap", "so du", "vi ", "tip", "phu phi", "giam",
            "khuyen mai", "uu dai", "thuong", "phi dich vu", "hoa hong", "earning", "wallet", "balance"};

    private static final class Hit {
        long value;
        float score;
    }

    /** The amounts in the recognised text, likeliest fare first, each once, four at most. */
    static List<Long> amounts(Text text) {
        List<Text.Line> lines = new ArrayList<>();
        for (Text.TextBlock b : text.getTextBlocks()) lines.addAll(b.getLines());
        int tallest = 1;
        for (Text.Line l : lines) {
            Rect r = l.getBoundingBox();
            if (r != null) tallest = Math.max(tallest, r.height());
        }
        List<Hit> hits = new ArrayList<>();
        for (Text.Line l : lines) {
            String s = l.getText();
            Matcher m = NUM.matcher(s);
            while (m.find()) {
                String raw = m.group(1);
                boolean grouped = raw.indexOf('.') >= 0 || raw.indexOf(',') >= 0;
                boolean cur = CUR_AFTER.matcher(s.substring(m.end())).find()
                        || CUR_BEFORE.matcher(s.substring(0, m.start())).find();
                if (!grouped && !cur) continue; // a code, a phone number, a time
                long v;
                try {
                    v = Long.parseLong(raw.replaceAll("[.,]", ""));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (v < 1_000 || v > 10_000_000 || v % 100 != 0) continue;
                Hit h = new Hit();
                h.value = v;
                Rect r = l.getBoundingBox();
                // Bigger text is the headline figure on a screen.
                h.score = r == null ? 0 : 3f * r.height() / tallest;
                if (cur) h.score += 1;
                String around = context(lines, l);
                for (String w : NEAR) if (around.contains(w)) { h.score += 4; break; }
                for (String w : AWAY) if (around.contains(w)) { h.score -= 6; break; }
                hits.add(h);
            }
        }
        Collections.sort(hits, (a, b) -> Float.compare(b.score, a.score));
        List<Long> out = new ArrayList<>();
        for (Hit h : hits) {
            if (!out.contains(h.value)) out.add(h.value);
            if (out.size() == 4) break;
        }
        return out;
    }

    /** The line itself and the lines just above it or level with it, without accents. */
    private static String context(List<Text.Line> lines, Text.Line me) {
        Rect r = me.getBoundingBox();
        StringBuilder sb = new StringBuilder(plain(me.getText())).append(' ');
        if (r == null) return sb.toString();
        int reach = Math.max(r.height() * 2, 1);
        for (Text.Line o : lines) {
            if (o == me) continue;
            Rect q = o.getBoundingBox();
            if (q == null) continue;
            boolean above = q.bottom <= r.top + reach / 4 && r.top - q.bottom < reach;
            boolean level = Math.abs(q.centerY() - r.centerY()) < r.height() / 2;
            if (above || level) sb.append(plain(o.getText())).append(' ');
        }
        return sb.toString();
    }

    private static String plain(String s) {
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return n.replace('đ', 'd');
    }
}
