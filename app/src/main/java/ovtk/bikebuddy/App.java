package ovtk.bikebuddy;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class App extends Application {
    static App self;
    /** One worker for everything that talks to root, so scripts never interleave. */
    static final ExecutorService io = Executors.newSingleThreadExecutor();
    static final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        self = this;
        Cfg.initDefaults(this);
    }

    static void toast(final String s) {
        if (s == null || s.isEmpty()) return;
        ui.post(() -> Toast.makeText(self, s, Toast.LENGTH_LONG).show());
    }
}
