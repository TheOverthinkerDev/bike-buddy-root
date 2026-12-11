package ovtk.bikebuddy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs a shell script through {@code su}. Blocking: call off the main thread. */
final class Root {
    static final int NO_SU = -1, TIMEOUT = -2;

    static final class R {
        final int code;
        final String out;

        R(int code, String out) {
            this.code = code;
            this.out = out == null ? "" : out;
        }
    }

    static R run(String script) {
        return run(script, 60);
    }

    static R run(String script, int timeoutSec) {
        Process p;
        try {
            p = new ProcessBuilder("su").redirectErrorStream(true).start();
        } catch (Throwable t) {
            return new R(NO_SU, String.valueOf(t.getMessage()));
        }
        final Process fp = p;
        final boolean[] timedOut = {false};
        Thread killer = new Thread(() -> {
            try {
                if (!fp.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                    timedOut[0] = true;
                    fp.destroyForcibly();
                }
            } catch (InterruptedException ignored) { }
        });
        killer.setDaemon(true);
        killer.start();
        try {
            OutputStream os = p.getOutputStream();
            os.write((script + "\n").getBytes(StandardCharsets.UTF_8));
            os.close();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            int code = p.waitFor();
            String out = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            return new R(timedOut[0] ? TIMEOUT : code, out);
        } catch (Throwable t) {
            p.destroyForcibly();
            return new R(timedOut[0] ? TIMEOUT : NO_SU, String.valueOf(t.getMessage()));
        } finally {
            killer.interrupt();
        }
    }

    /** True when {@code su} really hands out uid 0. */
    static boolean check() {
        R r = run("id -u", 15);
        return r.code == 0 && r.out.trim().equals("0");
    }
}
