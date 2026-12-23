package io.github.ilshang2.shopkiosk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.Face;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.AudioAttributes;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.util.Size;

import java.nio.ByteBuffer;
import java.util.Collections;

/**
 * 來店感應：前鏡頭畫面有變化、且硬體人臉偵測看到人臉，才播「歡迎光臨」＋依當日天氣的貼心提醒。
 * 畫面只在記憶體裡比對亮度格子，不錄影、不存檔、不上傳。
 * 開關打開就一直偵測（由老闆自己決定），觸發後冷卻 1 分鐘、畫面安靜 8 秒才重新待命。
 */
public class WelcomeService extends Service {
    static final String TAG = "ShopWelcome";
    static final String PREFS = "shop", KEY_ON = "welcome_on";
    static final String ACTION_TEST = "io.github.ilshang2.shopkiosk.TEST_WELCOME";
    static final String ACTION_FORCE = "io.github.ilshang2.shopkiosk.FORCE_HOURS"; // adb 測試：20 分鐘內不冷卻
    static volatile long forceUntil;
    long COOLDOWN_MS = 60_000;                  // shop.json welcome.cooldownSec
    long QUIET_MS = 8_000;                      // shop.json welcome.quietSec：觸發後畫面要安靜多久才重新待命
    static final long SAMPLE_MS = 400;         // 每 0.4 秒比一次
    static final int GW = 16, GH = 12;         // 亮度格子
    static final int CELL_DIFF = 18;           // 單格亮度變化門檻
    static final int CELLS_NEEDED = 8;         // 變化格數門檻（192 格中）

    static boolean isOn(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ON, false); }

    static void setOn(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply();
        Intent i = new Intent(c, WelcomeService.class);
        if (on) c.startForegroundService(i); else c.stopService(i);
    }


    HandlerThread camThread;
    Handler camHandler;
    final Handler main = new Handler(Looper.getMainLooper());
    CameraDevice cam;
    CameraCaptureSession session;
    ImageReader reader;
    float[] bg;                 // 背景亮度（慢慢跟著環境光調整）
    long lastSample, lastTrigger, startedAt;
    int hits, variant;
    long lastMoving, lastMotionAt;
    volatile long lastFaceAt;
    volatile int faces;
    boolean armed = true;
    MediaPlayer player;
    boolean camOpen;

    final Runnable hourCheck = new Runnable() {
        public void run() {
            if (!camOpen) openCamera();   // 鏡頭被系統中斷時自動重開
            new Thread(Weather::refreshIfStale).start();
            main.postDelayed(this, 60_000);
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        ShopConfig cfg = ShopConfig.load(this);
        COOLDOWN_MS = cfg.cooldownSec * 1000L;
        QUIET_MS = cfg.quietSec * 1000L;
        Weather.configure(cfg.lat, cfg.lon, cfg.place);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("welcome", "來店感應", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "welcome")
                .setSmallIcon(android.R.drawable.ic_menu_view).setContentTitle("來店感應開啟中").build();
        startForeground(1, n);
        camThread = new HandlerThread("welcome-cam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        main.post(hourCheck);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && ACTION_FORCE.equals(i.getAction())) {
            forceUntil = System.currentTimeMillis() + 20 * 60_000;
        }
        if (i != null && ACTION_TEST.equals(i.getAction())) {
            String ds = i.getStringExtra("date");   // 測試：--es date 2027-02-06 模擬那天
            String[] hol = ds == null ? Holidays.today() : Holidays.of(parse(ds));
            new Thread(() -> { Weather.refreshIfStale(); main.post(() -> greet(hol)); }).start();
            if (!isOn(this)) main.postDelayed(this::stopSelf, 15_000);
        }
        if (i != null && "io.github.ilshang2.shopkiosk.SCAN_HOLIDAYS".equals(i.getAction())) {
            // 測試：把指定年份每一天跑一遍，列出所有節日
            int y = i.getIntExtra("year", 2027);
            java.util.Calendar c = java.util.Calendar.getInstance(Holidays.TW);
            c.clear(); c.set(y, 0, 1, 12, 0);
            StringBuilder sb = new StringBuilder();
            while (c.get(java.util.Calendar.YEAR) == y) {
                String[] hh = Holidays.of(c);
                if (hh != null) sb.append(String.format("%d/%d %s　", c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH), hh[1]));
                c.add(java.util.Calendar.DAY_OF_MONTH, 1);
            }
            Log.i(TAG, "holidays " + y + ": " + sb);
            if (!isOn(this)) stopSelf();
        }
        return START_STICKY;
    }

    static java.util.Calendar parse(String ds) {
        String[] a = ds.split("-");
        java.util.Calendar c = java.util.Calendar.getInstance(Holidays.TW);
        c.clear(); c.set(Integer.parseInt(a[0]), Integer.parseInt(a[1]) - 1, Integer.parseInt(a[2]), 12, 0);
        return c;
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        closeCamera();
        camThread.quitSafely();
        if (player != null) player.release();
        super.onDestroy();
    }

    // ───────── 鏡頭 ─────────
    void openCamera() {
        try {
            CameraManager cm = getSystemService(CameraManager.class);
            String id = cm.getCameraIdList()[0];
            StreamConfigurationMap map = cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size best = null;
            for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) {
                if (s.getWidth() >= 160 && (best == null || s.getWidth() * s.getHeight() < best.getWidth() * best.getHeight())) best = s;
            }
            reader = ImageReader.newInstance(best.getWidth(), best.getHeight(), ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(this::onFrame, camHandler);
            bg = null; hits = 0; startedAt = System.currentTimeMillis();
            cm.openCamera(id, new CameraDevice.StateCallback() {
                public void onOpened(CameraDevice d) { cam = d; startSession(); }
                public void onDisconnected(CameraDevice d) { d.close(); cam = null; camOpen = false; }
                public void onError(CameraDevice d, int e) { Log.w(TAG, "camera error " + e); d.close(); cam = null; camOpen = false; }
            }, camHandler);
            camOpen = true;
            Log.i(TAG, "camera open " + best);
        } catch (SecurityException e) {
            Log.w(TAG, "no camera permission");
        } catch (Exception e) {
            Log.w(TAG, "open camera failed", e);
        }
    }

    void startSession() {
        try {
            cam.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try {
                        CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        b.addTarget(reader.getSurface());
                        b.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE);
                        s.setRepeatingRequest(b.build(), faceCb, camHandler);
                    } catch (Exception e) { Log.w(TAG, "repeat failed", e); }
                }
                public void onConfigureFailed(CameraCaptureSession s) { Log.w(TAG, "configure failed"); }
            }, camHandler);
        } catch (Exception e) { Log.w(TAG, "session failed", e); }
    }

    /** 鏡頭硬體人臉偵測（聯發科 ISP 算，幾乎不吃 CPU）。 */
    final CameraCaptureSession.CaptureCallback faceCb = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest rq, TotalCaptureResult r) {
            Face[] f = r.get(CaptureResult.STATISTICS_FACES);
            int n = f == null ? 0 : f.length;
            if (n > 0) lastFaceAt = System.currentTimeMillis();
            if (n != faces) { faces = n; Log.d(TAG, "faces " + n); }
        }
    };

    void closeCamera() {
        try { if (session != null) session.close(); } catch (Exception ignored) { }
        try { if (cam != null) cam.close(); } catch (Exception ignored) { }
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        session = null; cam = null; reader = null; camOpen = false;
    }

    // ───────── 動作偵測 ─────────
    void onFrame(ImageReader r) {
        Image img = r.acquireLatestImage();
        if (img == null) return;
        try {
            long t = System.currentTimeMillis();
            if (t - lastSample < SAMPLE_MS) return;
            lastSample = t;
            float[] g = grid(img);
            if (bg == null) { bg = g; return; }
            // 扣掉整體亮度變化（開燈、雲遮太陽），只看局部變化
            float mean = 0;
            for (int k = 0; k < g.length; k++) mean += g[k] - bg[k];
            mean /= g.length;
            int changed = 0;
            for (int k = 0; k < g.length; k++) if (Math.abs(g[k] - bg[k] - mean) > CELL_DIFF) changed++;
            for (int k = 0; k < g.length; k++) bg[k] = bg[k] * 0.9f + g[k] * 0.1f;
            if (t - startedAt < 4000) return;           // 剛開鏡頭先讓曝光穩定
            boolean test = t < forceUntil;                       // adb 測試模式：不冷卻、安靜 3 秒就待命
            boolean moving = changed >= CELLS_NEEDED;
            if (moving) lastMoving = t;
            else if (!armed && t - lastMoving >= (test ? 3_000 : QUIET_MS)) armed = true;   // 畫面安靜夠久才重新待命
            hits = moving ? hits + 1 : 0;
            if (hits >= 2) lastMotionAt = t;
            // 條件：4 秒內畫面有動，而且 1.5 秒內看到人臉
            boolean person = t - lastMotionAt < 4000 && t - lastFaceAt < 1500;
            boolean playing = player != null && isPlaying();
            if (armed && person && !playing && (test || t - lastTrigger > COOLDOWN_MS)) {
                lastTrigger = t;
                hits = 0;
                armed = false;
                Log.i(TAG, "person (faces " + faces + ", motion " + changed + " cells) → greet");
                main.post(this::greet);
            }
        } finally {
            img.close();
        }
    }

    static float[] grid(Image img) {
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer y = p.getBuffer();
        int w = img.getWidth(), h = img.getHeight(), rs = p.getRowStride();
        float[] g = new float[GW * GH];
        int cw = w / GW, ch = h / GH;
        for (int gy = 0; gy < GH; gy++) {
            for (int gx = 0; gx < GW; gx++) {
                int sum = 0, n = 0;
                for (int yy = gy * ch; yy < gy * ch + ch; yy += 4) {
                    for (int xx = gx * cw; xx < gx * cw + cw; xx += 4) {
                        sum += y.get(yy * rs + xx) & 0xFF;
                        n++;
                    }
                }
                g[gy * GW + gx] = n == 0 ? 0 : (float) sum / n;
            }
        }
        return g;
    }

    // ───────── 播放 ─────────
    void greet() { greet(Holidays.today()); }

    /** 歡迎詞之後：節日當天播節日問候，平常播天氣提醒。 */
    void greet(String[] hol) {
        variant = 1 - variant;
        String welcome = variant == 0 ? "welcome_1" : "welcome_2";
        String tip;
        if (hol != null) {
            tip = "hol_" + hol[0];
            Log.i(TAG, "greet holiday=" + hol[1]);
        } else {
            String kind = Weather.tipKind();
            tip = "tip_" + kind + "_" + (variant + 1);
            Log.i(TAG, "greet tip=" + kind + " " + Weather.summary());
        }
        play(welcome, () -> main.postDelayed(() -> play(tip, null), 250));
    }

    volatile boolean speaking;
    boolean isPlaying() { return speaking; }

    /**
     * 播一段語音。先找 /sdcard/Android/data/<套件>/files/voices/<key>.mp3（自訂語音，用 tools/make_voices.py 產生），
     * 沒有就用 App 內建的 res/raw/<key>.mp3。
     */
    void play(String key, Runnable then) {
        try {
            if (player != null) player.release();
            AudioAttributes aa = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
            java.io.File dir = getExternalFilesDir("voices");
            java.io.File f = dir == null ? null : new java.io.File(dir, key + ".mp3");
            if (f != null && f.isFile()) {
                player = new MediaPlayer();
                player.setAudioAttributes(aa);
                player.setDataSource(f.getPath());
                player.prepare();
            } else {
                int res = getResources().getIdentifier(key, "raw", getPackageName());
                player = res == 0 ? null : MediaPlayer.create(this, res, aa, 0);
            }
            if (player == null) { speaking = false; return; }
            speaking = true;
            player.setOnCompletionListener(mp -> { if (then != null) then.run(); else speaking = false; });
            player.start();
        } catch (Exception e) { Log.w(TAG, "play failed", e); }
    }
}
