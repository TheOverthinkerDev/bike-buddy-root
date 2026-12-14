package ovtk.bikebuddy;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

/**
 * Emergency video: the front camera records, with sound, behind whatever app is on screen, into
 * the "Bike Buddy" album. Started and stopped from the quick panel; it also stops when drive
 * mode goes off. The system insists on a notification (kept silent) and shows its own camera
 * dot while any app records.
 *
 * The video is cut into files of about a minute, so a phone that is snatched, switched off or
 * runs flat loses at most the minute it was in. When another app takes the camera (Grab's
 * delivery photo, a QR scan) the file so far is saved, and a new one starts once the camera is
 * free again.
 *
 * Camera and recorder work happens on one background thread; the static state is for the panel.
 */
public class RecService extends Service {
    static final String ALBUM = "Bike Buddy";
    private static final String CH = "rec";
    private static final String ACT_STOP = "stop";
    private static final int NOTIF = 2;
    private static final int VIDEO_BPS = 2_000_000, AUDIO_BPS = 96_000;
    /** About a minute of video at the rates above. */
    private static final long SEG_BYTES = 16L * 1024 * 1024;
    /** Recording stops (or does not start) with less free storage than this. */
    private static final long MIN_FREE = 1024L * 1024 * 1024;
    /** After another app lets go of the camera, wait this long before taking it back. */
    private static final long REOPEN_MS = 1500;

    /** Recording is on (it may be waiting for the camera). */
    static volatile boolean on;
    /** {@link SystemClock#elapsedRealtime()} when it was turned on: the timer on the button. */
    static volatile long since;
    /** Another app has the camera; recording carries on when it is free. */
    static volatile boolean waiting;
    private static RecService self;

    private HandlerThread thread;
    private Handler bg;
    private PowerManager.WakeLock wake;
    private CameraManager cm;
    private String camId;
    private Size size;
    private int orientation;
    private Range<Integer> fps;
    private boolean audio;

    // Owned by the background thread.
    private CameraDevice device;
    private CameraCaptureSession session;
    private MediaRecorder rec;
    private Seg cur, next;
    private int saved;
    private boolean ending;

    private static final String TAG = "BBRec";

    /** One file of the recording, in the media store until it is complete. */
    private static final class Seg {
        Uri uri;
        ParcelFileDescriptor pfd;
        String name;
    }

    static void start(Context c) {
        // Checked here as well as in the service: a foreground start that then fails to go
        // foreground would crash the app.
        if (on || !permitted(c) || !Cfg.drive()) return;
        try {
            c.startForegroundService(new Intent(c, RecService.class));
        } catch (Throwable t) {
            App.toast("Không bật được quay khẩn cấp: " + t.getMessage());
        }
    }

    /** Stops and saves. Main thread. */
    static void stop() {
        if (self != null) self.end(null);
    }

    /** Whether the camera may be used at all (sound is optional). */
    static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && ACT_STOP.equals(i.getAction())) {
            if (self != null) self.end(null);
            else stopSelf();
            return START_NOT_STICKY;
        }
        if (self != null) return START_NOT_STICKY;
        if (!permitted(this) || !Cfg.drive()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        audio = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CH, "Quay khẩn cấp", NotificationManager.IMPORTANCE_LOW));
        try {
            startForeground(NOTIF, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    | (audio ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0));
        } catch (Throwable t) {
            App.toast("Không bật được quay khẩn cấp: " + t.getMessage());
            stopSelf();
            return START_NOT_STICKY;
        }
        self = this;
        on = true;
        waiting = false;
        since = SystemClock.elapsedRealtime();
        saved = 0;
        ending = false;
        wake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bikebuddy:rec");
        wake.acquire(6 * 3600_000L);
        cm = getSystemService(CameraManager.class);
        thread = new HandlerThread("rec");
        thread.start();
        bg = new Handler(thread.getLooper());
        bg.post(() -> {
            if (!pickCamera()) {
                end("Máy không có camera trước");
                return;
            }
            cm.registerAvailabilityCallback(avail, bg);
            open();
        });
        return START_NOT_STICKY;
    }

    // ---- camera ---------------------------------------------------------------------------

    /** The front camera, the 720p video size it offers (or the nearest) and its rotation. */
    private boolean pickCamera() {
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer face = ch.get(CameraCharacteristics.LENS_FACING);
                if (face == null || face != CameraCharacteristics.LENS_FACING_FRONT) continue;
                StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map == null) continue;
                Size best = null;
                for (Size s : map.getOutputSizes(MediaRecorder.class)) {
                    if (s.getWidth() > 1920 || s.getHeight() > 1080) continue;
                    if (best == null || score(s) < score(best)) best = s;
                }
                if (best == null) continue;
                camId = id;
                size = best;
                Integer o = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
                // The phone stands upright on its mount: the front camera's own rotation is all.
                orientation = o == null ? 270 : o;
                fps = null;
                Range<Integer>[] ranges = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                if (ranges != null) {
                    // 30 fps at most, and the lowest floor offered, so the picture stays bright at night.
                    for (Range<Integer> r : ranges) {
                        if (r.getUpper() != 30) continue;
                        if (fps == null || r.getLower() < fps.getLower()) fps = r;
                    }
                }
                return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** Distance from 1280x720, with sizes that are not 16:9 pushed to the back. */
    private static int score(Size s) {
        int d = Math.abs(s.getWidth() - 1280) + Math.abs(s.getHeight() - 720);
        return s.getWidth() * 9 == s.getHeight() * 16 ? d : d + 10_000;
    }

    private void open() {
        if (!on || ending || device != null) return;
        if (free() < MIN_FREE) {
            end("Bộ nhớ còn dưới 1 GB, đã dừng quay khẩn cấp");
            return;
        }
        try {
            cm.openCamera(camId, state, bg);
        } catch (Throwable t) {
            Log.w(TAG, "open", t);
            pause(); // in use or refused: the availability callback brings us back
        }
    }

    private final CameraDevice.StateCallback state = new CameraDevice.StateCallback() {
        @Override
        public void onOpened(CameraDevice d) {
            if (!on || ending) {
                d.close();
                return;
            }
            device = d;
            record();
        }

        @Override
        public void onDisconnected(CameraDevice d) {
            // Another app with a higher claim took the camera.
            lost(d);
        }

        @Override
        public void onError(CameraDevice d, int error) {
            if (error == ERROR_CAMERA_DISABLED) {
                d.close();
                device = null;
                end("Camera đang bị chặn trên máy này, không quay được");
                return;
            }
            lost(d);
        }
    };

    private void lost(CameraDevice d) {
        Log.i(TAG, "camera lost");
        if (device == d) device = null;
        try {
            d.close();
        } catch (Throwable ignored) { }
        pause();
    }

    private final CameraManager.AvailabilityCallback avail = new CameraManager.AvailabilityCallback() {
        @Override
        public void onCameraAvailable(String id) {
            if (!id.equals(camId) || !waiting) return;
            bg.removeCallbacks(reopen);
            bg.postDelayed(reopen, REOPEN_MS);
        }

        @Override
        public void onCameraUnavailable(String id) {
            if (id.equals(camId)) bg.removeCallbacks(reopen);
        }
    };

    private final Runnable reopen = this::open;

    // ---- recording ------------------------------------------------------------------------

    private void record() {
        try {
            rec = recorder(audio);
        } catch (Throwable t) {
            dropRecorder();
            if (!audio) {
                end("Không quay được: " + t.getMessage());
                return;
            }
            // The microphone may be busy (a call): carry on with the picture alone.
            audio = false;
            App.toast("Micro đang bận: quay khẩn cấp chỉ ghi hình");
            try {
                rec = recorder(false);
            } catch (Throwable t2) {
                dropRecorder();
                end("Không quay được: " + t2.getMessage());
                return;
            }
        }
        final Surface surface = rec.getSurface();
        try {
            device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    Collections.singletonList(new OutputConfiguration(surface)), bg::post,
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession s) {
                            if (device == null || rec == null) {
                                s.close();
                                return;
                            }
                            session = s;
                            try {
                                CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                                b.addTarget(surface);
                                if (fps != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps);
                                s.setRepeatingRequest(b.build(), null, bg);
                                rec.start();
                                Log.i(TAG, "recording");
                                waiting = false;
                                notifyState();
                            } catch (Throwable t) {
                                Log.w(TAG, "start", t);
                                pause();
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession s) {
                            pause();
                        }
                    }));
        } catch (Throwable t) {
            pause();
        }
    }

    private MediaRecorder recorder(boolean withAudio) throws Exception {
        MediaRecorder r = new MediaRecorder(this);
        rec = r;
        if (withAudio) r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        cur = newSeg();
        if (cur == null) throw new IllegalStateException("không tạo được tệp video");
        r.setOutputFile(cur.pfd.getFileDescriptor());
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        r.setVideoEncodingBitRate(VIDEO_BPS);
        r.setVideoFrameRate(30);
        r.setVideoSize(size.getWidth(), size.getHeight());
        if (withAudio) {
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(AUDIO_BPS);
            r.setAudioSamplingRate(44_100);
            r.setAudioChannels(1);
        }
        r.setOrientationHint(orientation);
        r.setMaxFileSize(SEG_BYTES);
        r.setOnInfoListener((mr, what, extra) -> bg.post(() -> info(mr, what)));
        r.setOnErrorListener((mr, what, extra) -> bg.post(() -> {
            Log.w(TAG, "recorder error " + what + "/" + extra);
            if (mr == rec) pause();
        }));
        r.prepare();
        return r;
    }

    /** The recorder's notes about its file: the next file is set up before this one is full. */
    private void info(MediaRecorder mr, int what) {
        Log.i(TAG, "info " + what + (mr == rec ? "" : " (old recorder)"));
        if (mr != rec) return;
        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING) {
            if (free() < MIN_FREE) {
                end("Bộ nhớ còn dưới 1 GB, đã dừng quay khẩn cấp");
                return;
            }
            if (next != null) return;
            next = newSeg();
            if (next == null) return;
            try {
                rec.setNextOutputFile(next.pfd.getFileDescriptor());
            } catch (Throwable t) {
                Log.w(TAG, "setNextOutputFile", t);
                finish(next, false);
                next = null;
            }
        } else if (what == MediaRecorder.MEDIA_RECORDER_INFO_NEXT_OUTPUT_FILE_STARTED) {
            if (next == null) return;
            finish(cur, true);
            cur = next;
            next = null;
        } else if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
            // The next file was not ready in time. The recorder has stopped by itself and this
            // file is complete: keep it and start over with a new one.
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) { }
                session = null;
            }
            Seg done = cur;
            cur = null;
            dropRecorder();
            finish(done, true);
            if (next != null) {
                finish(next, false);
                next = null;
            }
            if (device != null && on && !ending) record();
            else pause();
        }
    }

    /** Ends the current file (saved if it is playable) and the session feeding it. */
    private void stopRecorder() {
        if (session != null) {
            try {
                session.close();
            } catch (Throwable ignored) { }
            session = null;
        }
        if (rec != null) {
            boolean ok;
            try {
                rec.stop();
                ok = true;
            } catch (Throwable t) {
                Log.w(TAG, "stop", t);
                // Usually stopped before a single frame arrived: nothing worth keeping. A file
                // with real data in it is kept all the same; evidence is not thrown away.
                ok = cur != null && size(cur) > 256 * 1024;
            }
            Seg done = cur;
            cur = null; // so that dropping the recorder does not throw the file away
            dropRecorder();
            finish(done, ok);
        }
        if (next != null) {
            finish(next, false);
            next = null;
        }
    }

    private static long size(Seg s) {
        try {
            return s.pfd.getStatSize();
        } catch (Throwable t) {
            return 0;
        }
    }

    private void dropRecorder() {
        if (rec != null) {
            try {
                rec.release();
            } catch (Throwable ignored) { }
            rec = null;
        }
        if (cur != null) {
            finish(cur, false);
            cur = null;
        }
    }

    /** Lost the camera (or never got it): save what there is and wait for it to be free. */
    private void pause() {
        Log.i(TAG, "pause");
        stopRecorder();
        if (device != null) {
            try {
                device.close();
            } catch (Throwable ignored) { }
            device = null;
        }
        if (!on || ending) return;
        waiting = true;
        notifyState();
        // If it is already free (a passing error), the callback will not fire again: try later.
        bg.removeCallbacks(reopen);
        bg.postDelayed(reopen, 4 * REOPEN_MS);
    }

    // ---- files ----------------------------------------------------------------------------

    private Seg newSeg() {
        ContentResolver cr = getContentResolver();
        ContentValues v = new ContentValues();
        long now = System.currentTimeMillis();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, "BikeBuddy_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(now)) + ".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + ALBUM);
        v.put(MediaStore.Video.Media.DATE_TAKEN, now);
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        Seg s = new Seg();
        s.name = v.getAsString(MediaStore.Video.Media.DISPLAY_NAME);
        try {
            s.uri = cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (s.uri == null) return null;
            s.pfd = cr.openFileDescriptor(s.uri, "rw");
            Log.i(TAG, "new file " + s.name);
            return s;
        } catch (Throwable t) {
            Log.w(TAG, "new file", t);
            if (s.uri != null) {
                try {
                    cr.delete(s.uri, null, null);
                } catch (Throwable ignored) { }
            }
            return null;
        }
    }

    /** Publishes a finished file to the gallery, or removes one that holds no video. */
    private void finish(Seg s, boolean keep) {
        if (s == null) return;
        Log.i(TAG, (keep ? "keep " : "drop ") + s.name + " " + size(s));
        try {
            if (s.pfd != null) s.pfd.close();
        } catch (Throwable ignored) { }
        ContentResolver cr = getContentResolver();
        try {
            if (keep) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.IS_PENDING, 0);
                cr.update(s.uri, v, null, null);
                saved++;
            } else {
                cr.delete(s.uri, null, null);
            }
        } catch (Throwable ignored) { }
    }

    private static long free() {
        try {
            return new StatFs(Environment.getExternalStorageDirectory().getPath()).getAvailableBytes();
        } catch (Throwable t) {
            return Long.MAX_VALUE;
        }
    }

    // ---- ending ---------------------------------------------------------------------------

    /** Stops recording, keeps what was recorded, and closes the service; why is said if given. */
    private void end(final String why) {
        if (bg == null) return;
        on = false;
        bg.post(() -> {
            if (ending) return;
            ending = true;
            bg.removeCallbacks(reopen);
            try {
                cm.unregisterAvailabilityCallback(avail);
            } catch (Throwable ignored) { }
            stopRecorder();
            if (device != null) {
                try {
                    device.close();
                } catch (Throwable ignored) { }
                device = null;
            }
            final int n = saved;
            App.ui.post(() -> {
                waiting = false;
                if (why != null) App.toast(why);
                else if (n > 0) App.toast("Đã lưu video quay khẩn cấp vào album " + ALBUM);
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        });
    }

    @Override
    public void onDestroy() {
        on = false;
        waiting = false;
        if (self == this) self = null;
        if (wake != null && wake.isHeld()) wake.release();
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    // ---- notification ---------------------------------------------------------------------

    private void notifyState() {
        App.ui.post(() -> {
            if (on) getSystemService(NotificationManager.class).notify(NOTIF, notif());
        });
    }

    private Notification notif() {
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, RecService.class).setAction(ACT_STOP), PendingIntent.FLAG_IMMUTABLE);
        long started = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - since);
        return new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_videocam)
                .setContentTitle(waiting ? "Quay khẩn cấp: chờ camera" : "Đang quay khẩn cấp")
                .setContentText(waiting ? "Ứng dụng khác đang dùng camera; sẽ quay tiếp khi camera rảnh"
                        : "Video lưu vào album " + ALBUM)
                .setWhen(started)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stop), "Dừng quay", stop).build())
                .build();
    }
}
