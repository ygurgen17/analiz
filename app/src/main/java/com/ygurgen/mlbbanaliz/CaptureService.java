package com.ygurgen.mlbbanaliz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ekranı yakalar, belirli aralıklarla Gemini'ye gönderir, canlı ipucu ve maç sonu raporu üretir. */
public final class CaptureService extends Service {
    public static final String ACTION_STOP = "stop";
    public static final String EXTRA_CODE = "code", EXTRA_DATA = "data";
    private static final String CHANNEL = "koc";
    private static final int NOTIF_ID = 1, CAPTURE_WIDTH = 960;

    /** Servis durumu değişince MainActivity'yi günceller. */
    public static volatile boolean running;
    public static volatile Runnable onChange;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final MatchLog log = new MatchLog();

    private HandlerThread thread;
    private Handler worker;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private OverlayPanel overlay;
    private GeminiClient ai;
    private int width, height, intervalMs;
    private volatile boolean wantFrame, busy, finishing;
    private long pauseUntil;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            finishMatch();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;

        // Android 14+: getMediaProjection'dan önce ön plan servisi başlamış olmalı
        Notification n = notification("Maç izleniyor…");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, n);
        }

        Prefs prefs = new Prefs(this);
        ai = new GeminiClient(prefs);
        intervalMs = prefs.interval() * 1000;

        thread = new HandlerThread("yakalama");
        thread.start();
        worker = new Handler(thread.getLooper());

        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(intent.getIntExtra(EXTRA_CODE, 0), intent.getParcelableExtra(EXTRA_DATA));
        if (projection == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { main.post(CaptureService.this::finishMatch); }
        }, worker);

        startCapture();
        if (prefs.overlay() && Settings.canDrawOverlays(this)) {
            overlay = new OverlayPanel(this, this::finishMatch);
        }
        running = true;
        changed();
        worker.postDelayed(tick, 1500);
        return START_NOT_STICKY;
    }

    /** Her zaman yatay boyutta yakala (MLBB yatay oynanır). */
    private void startCapture() {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        int longSide = Math.max(dm.widthPixels, dm.heightPixels);
        int shortSide = Math.min(dm.widthPixels, dm.heightPixels);
        width = CAPTURE_WIDTH;
        height = (Math.round(shortSide * (float) CAPTURE_WIDTH / longSide)) & ~1;

        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(r -> {
            Image img = r.acquireLatestImage();
            if (img == null) return;
            try {
                if (wantFrame) {
                    wantFrame = false;
                    busy = true;
                    byte[] jpeg = toJpeg(img);
                    net.execute(() -> analyze(jpeg));
                }
            } finally {
                img.close();
            }
        }, worker);
        display = projection.createVirtualDisplay("mlbb-koc", width, height, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, worker);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (finishing) return;
            if (!busy && System.currentTimeMillis() >= pauseUntil) wantFrame = true;
            worker.postDelayed(this, intervalMs);
        }
    };

    private byte[] toJpeg(Image img) {
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer buf = p.getBuffer();
        int rowPx = p.getRowStride() / p.getPixelStride();
        Bitmap full = Bitmap.createBitmap(rowPx, height, Bitmap.Config.ARGB_8888);
        full.copyPixelsFromBuffer(buf);
        Bitmap bmp = rowPx == width ? full : Bitmap.createBitmap(full, 0, 0, width, height);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out);
        if (bmp != full) bmp.recycle();
        full.recycle();
        return out.toByteArray();
    }

    private void analyze(byte[] jpeg) {
        try {
            JSONObject r = ai.live(jpeg, log.recent());
            if (r.optBoolean("mac")) {
                log.add(r, jpeg);
                String st = (r.optString("sure").isEmpty() ? "" : r.optString("sure") + " · ") + r.optString("durum");
                show(st, r.optString("uyari"), r.optString("guclu"), r.optString("eksik"));
            } else {
                show("Maç bekleniyor…", "", "", "");
            }
        } catch (GeminiClient.RateLimitException e) {
            pauseUntil = System.currentTimeMillis() + 30000;
            show("Kota doldu, 30 sn bekleniyor", "", "", "");
        } catch (Exception e) {
            show("Hata: " + e.getMessage(), "", "", "");
        } finally {
            busy = false;
        }
    }

    private void show(String st, String tip, String good, String bad) {
        main.post(() -> {
            if (finishing) return;
            if (overlay != null) overlay.show(st, tip, good, bad);
            else notifyText(tip.isEmpty() ? st : "⚠ " + tip);
        });
    }

    /** Yakalamayı durdur, maç raporu üret, kaydet ve servisi kapat. */
    private void finishMatch() {
        if (finishing || !running) {
            if (!running) stopSelf();
            return;
        }
        finishing = true;
        worker.removeCallbacks(tick);
        // Görüntü dinleyicisiyle çakışmasın diye yakalama iş parçacığında kapat
        worker.post(() -> {
            if (display != null) display.release();
            if (reader != null) reader.close();
            projection.stop();
        });
        if (overlay != null) overlay.show("Maç raporu hazırlanıyor…", "", "", "");
        notifyText("Maç raporu hazırlanıyor…");

        net.execute(() -> {
            String result;
            try {
                if (log.isEmpty()) {
                    result = "Maç verisi yok";
                } else {
                    saveReport(this, ai.report(log.all(), log.frames()));
                    result = "Maç raporu hazır";
                }
            } catch (Exception e) {
                result = "Rapor oluşturulamadı: " + e.getMessage();
            }
            String msg = result;
            main.post(() -> {
                if (overlay != null) overlay.remove();
                stopForeground(STOP_FOREGROUND_REMOVE);
                getSystemService(NotificationManager.class).notify(2, notificationBuilder(msg).build());
                running = false;
                changed();
                thread.quitSafely();
                net.shutdown();
                stopSelf();
            });
        });
    }

    // ---- Raporlar ----

    public static File reportsDir(Context c) {
        File d = new File(c.getFilesDir(), "raporlar");
        d.mkdirs();
        return d;
    }

    private static void saveReport(Context c, String text) throws Exception {
        String name = new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(new Date()) + ".txt";
        try (FileOutputStream fo = new FileOutputStream(new File(reportsDir(c), name))) {
            fo.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- Bildirim ----

    private static void changed() {
        Runnable r = onChange;
        if (r != null) r.run();
    }

    private void notifyText(String text) {
        getSystemService(NotificationManager.class).notify(NOTIF_ID, notification(text));
    }

    private Notification notification(String text) {
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, CaptureService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return notificationBuilder(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Maçı bitir", stop).build())
                .build();
    }

    private Notification.Builder notificationBuilder(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "MLBB Koç", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_fg)
                .setContentTitle("MLBB Koç")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open);
    }
}
