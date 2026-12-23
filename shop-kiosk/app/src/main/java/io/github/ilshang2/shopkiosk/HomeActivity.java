package io.github.ilshang2.shopkiosk;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

/**
 * 小吃店用的極簡首頁：時鐘、天氣／節日、YouTube（SmartTube）、紅果、藍牙音樂、菜單看板、來店感應開關。
 * 店名、地址、菜單都在 shop.json（見 ShopConfig）。
 */
public class HomeActivity extends Activity {
    static final String SMARTTUBE = "org.smarttube.stable";
    static final String[] HONGGUO = {"com.phoenix.read", "com.hongguotv.tv", "rocks.aston.hongguotv"};
    static final String A2DP_SINK_CHANGED = "android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED";
    static final int A2DP_SINK = 11;
    static final long IDLE_MS = 120_000;        // 首頁閒置 2 分鐘切到菜單
    static final long SETTINGS_HOLD_MS = 3_000; // 長按時鐘 3 秒進設定

    static final int BG = 0xFF17110D, PANEL = 0xFF241A14, ORANGE = 0xFFE8913A, CREAM = 0xFFFFF4E6,
            GREY = 0xFFB9A99A, LINE = 0xFF3A2C22;

    final Handler h = new Handler(Looper.getMainLooper());
    ShopConfig cfg;
    FrameLayout root;
    View homeView, menuView;
    TextView clock, date, weatherText, wifiText, btText, btTileSub, hgTileSub, welcomeToggle;
    View hgTile;
    String btDevice = null;
    boolean resumed;

    final Runnable tick = new Runnable() {
        public void run() {
            Date now = new Date();
            clock.setText(new SimpleDateFormat("HH:mm", Locale.TAIWAN).format(now));
            date.setText(new SimpleDateFormat("M月d日 EEEE", Locale.TAIWAN).format(now));
            String[] hol = Holidays.today();
            weatherText.setText((hol != null ? "🎉 " + hol[1] + "　" : "") + Weather.summary());
            updateWifi();
            h.postDelayed(this, 1000);
        }
    };
    final Runnable idle = () -> { if (resumed && homeView.getVisibility() == View.VISIBLE) showMenu(true); };
    final Runnable openSettings = () -> startSafe(new Intent(Settings.ACTION_SETTINGS));
    final Runnable weatherLoop = new Runnable() {
        public void run() { new Thread(Weather::refreshIfStale).start(); h.postDelayed(this, 10 * 60_000); }
    };

    final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra("android.bluetooth.profile.extra.STATE", 0);
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            btDevice = (st == 2) ? nameOf(d) : null;
            updateBt();
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);
        rebuild();
        registerReceiver(btReceiver, new IntentFilter(A2DP_SINK_CHANGED));
        initBtState();
        if (WelcomeService.isOn(this)) startWelcome();
        h.post(weatherLoop);
    }

    /** 讀 shop.json 並重畫首頁與菜單（設定檔改過時也會呼叫）。 */
    void rebuild() {
        cfg = ShopConfig.load(this);
        Weather.configure(cfg.lat, cfg.lon, cfg.place);
        boolean menuShown = menuView != null && menuView.getVisibility() == View.VISIBLE;
        root.removeAllViews();
        homeView = buildHome();
        menuView = buildMenu();
        root.addView(homeView);
        root.addView(menuView);
        menuView.setVisibility(menuShown ? View.VISIBLE : View.GONE);
        homeView.setVisibility(menuShown ? View.GONE : View.VISIBLE);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (cfg.stale(this)) rebuild();
        hideBars();
        refreshHongguo();
        updateBt();
        updateWelcome();
        h.removeCallbacks(tick); h.post(tick);
        resetIdle();
    }

    @Override protected void onPause() { super.onPause(); resumed = false; h.removeCallbacks(idle); h.removeCallbacks(tick); }
    @Override protected void onDestroy() { super.onDestroy(); unregisterReceiver(btReceiver); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); showMenu(false); }
    @Override public void onBackPressed() { if (menuView.getVisibility() == View.VISIBLE) showMenu(false); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }
    @Override public boolean dispatchTouchEvent(MotionEvent e) { resetIdle(); return super.dispatchTouchEvent(e); }

    void resetIdle() { h.removeCallbacks(idle); h.postDelayed(idle, IDLE_MS); }

    void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    void showMenu(boolean show) {
        menuView.setVisibility(show ? View.VISIBLE : View.GONE);
        homeView.setVisibility(show ? View.GONE : View.VISIBLE);
        resetIdle();
    }

    // ───────── 來店感應開關 ─────────
    void startWelcome() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
            return;
        }
        WelcomeService.setOn(this, true);
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        WelcomeService.setOn(this, r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED);
        updateWelcome();
    }

    void toggleWelcome() {
        if (WelcomeService.isOn(this)) WelcomeService.setOn(this, false); else startWelcome();
        updateWelcome();
    }

    void updateWelcome() {
        boolean on = WelcomeService.isOn(this);
        welcomeToggle.setText(on ? "● 來店感應：開" : "○ 來店感應：關");
        welcomeToggle.setTextColor(on ? Color.WHITE : GREY);
        welcomeToggle.setBackground(round(on ? 0xFF3E8E5A : 0xFF3A2C22, 30));
    }

    // ───────── 首頁 ─────────
    View buildHome() {
        LinearLayout v = vbox();
        v.setPadding(48, 36, 48, 28);

        LinearLayout top = hbox();
        LinearLayout left = vbox();
        left.addView(text(cfg.name, 40, ORANGE, true));
        clock = text("--:--", 150, CREAM, true);
        clock.setIncludeFontPadding(false);
        clock.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) h.postDelayed(openSettings, SETTINGS_HOLD_MS);
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) h.removeCallbacks(openSettings);
            return true;
        });
        left.addView(clock);
        LinearLayout dl = hbox();
        dl.setGravity(Gravity.BOTTOM);
        date = text("", 34, GREY, false);
        dl.addView(date);
        weatherText = text("", 26, ORANGE, false);
        weatherText.setPadding(28, 0, 0, 2);
        dl.addView(weatherText);
        left.addView(dl);
        top.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout right = vbox();
        right.setGravity(Gravity.END);
        wifiText = text("", 24, GREY, false);
        btText = text("", 24, GREY, false);
        right.addView(wifiText);
        right.addView(btText);
        View qr = qrBlock(150, 20);
        if (qr != null) right.addView(qr);
        top.addView(right);
        v.addView(top);

        LinearLayout tiles = hbox();
        tiles.setPadding(0, 28, 0, 16);
        tiles.addView(tile("▶", "YouTube", "SmartTube", 0xFFC4302B, view -> launch(SMARTTUBE)), tileLp());
        hgTile = tile("🎬", "紅果短劇", "", 0xFFD9653B, view -> launchHongguo());
        hgTileSub = (TextView) ((LinearLayout) hgTile).getChildAt(2);
        tiles.addView(hgTile, tileLp());
        View bt = tile("♪", "藍牙音樂", "", 0xFF2F6FDB, view -> btHelp());
        btTileSub = (TextView) ((LinearLayout) bt).getChildAt(2);
        tiles.addView(bt, tileLp());
        tiles.addView(tile("☰", cfg.menuTitle, "價目表", 0xFF3E8E5A, view -> showMenu(true)), tileLp());
        v.addView(tiles, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout foot = hbox();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        String info = cfg.address + (cfg.phone.isEmpty() ? "" : "　電話 " + cfg.phone);
        foot.addView(text(info, 22, GREY, false), new LinearLayout.LayoutParams(0, -2, 1));
        welcomeToggle = text("", 22, GREY, true);
        welcomeToggle.setPadding(24, 8, 24, 8);
        welcomeToggle.setOnClickListener(view -> toggleWelcome());
        welcomeToggle.setOnLongClickListener(view -> {   // 長按：試播一次
            startForegroundService(new Intent(this, WelcomeService.class).setAction(WelcomeService.ACTION_TEST));
            return true;
        });
        foot.addView(welcomeToggle);
        v.addView(foot);
        return v;
    }

    LinearLayout.LayoutParams tileLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(12, 0, 12, 0);
        return lp;
    }

    View tile(String icon, String title, String sub, int color, View.OnClickListener click) {
        LinearLayout t = vbox();
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(color, 28));
        TextView ic = text(icon, 84, Color.WHITE, true); ic.setGravity(Gravity.CENTER); t.addView(ic);
        TextView ti = text(title, 40, Color.WHITE, true); ti.setGravity(Gravity.CENTER); t.addView(ti);
        TextView s = text(sub, 22, 0xDDFFFFFF, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(10, 6, 10, 0);
        t.addView(s);
        t.setOnClickListener(click);
        t.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) view.setAlpha(0.75f);
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) view.setAlpha(view.isEnabled() ? 1f : 0.45f);
            return false;
        });
        return t;
    }

    /** 地圖／評論 QR Code；shop.json 沒填 mapUrl 就不顯示。 */
    View qrBlock(int size, int caption) {
        if (cfg.mapUrl.isEmpty()) return null;
        Bitmap bmp = qr(cfg.mapUrl, size);
        if (bmp == null) return null;
        LinearLayout q = vbox();
        q.setGravity(Gravity.CENTER_HORIZONTAL);
        q.setPadding(0, 10, 0, 0);
        ImageView img = new ImageView(this);
        img.setImageBitmap(bmp);
        img.setBackgroundColor(Color.WHITE);
        img.setPadding(6, 6, 6, 6);
        q.addView(img, new LinearLayout.LayoutParams(size, size));
        q.addView(text(cfg.qrCaption, caption, GREY, false));
        return q;
    }

    static Bitmap qr(String s, int size) {
        try {
            BitMatrix m = new QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, size, size,
                    Collections.singletonMap(EncodeHintType.MARGIN, 1));
            Bitmap b = Bitmap.createBitmap(m.getWidth(), m.getHeight(), Bitmap.Config.RGB_565);
            for (int y = 0; y < m.getHeight(); y++)
                for (int x = 0; x < m.getWidth(); x++) b.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            return b;
        } catch (Exception e) { return null; }
    }

    // ───────── 菜單看板 ─────────
    View buildMenu() {
        LinearLayout v = vbox();
        v.setPadding(28, 18, 28, 14);

        LinearLayout head = hbox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(cfg.name + "　" + cfg.menuTitle, 42, ORANGE, true), new LinearLayout.LayoutParams(0, -2, 1));
        String sub = (cfg.phone.isEmpty() ? "" : "電話 " + cfg.phone + "　｜　") + cfg.menuNote;
        head.addView(text(sub, 24, GREY, false));
        TextView back = text("← 返回", 30, Color.WHITE, true);
        back.setBackground(round(0xFF5A4636, 16));
        back.setPadding(28, 10, 28, 10);
        back.setOnClickListener(view -> showMenu(false));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = 24;
        head.addView(back, blp);
        v.addView(head);

        int n = cfg.columns();
        LinearLayout[] cols = new LinearLayout[n];
        LinearLayout row = hbox();
        row.setPadding(0, 12, 0, 0);
        for (int k = 0; k < n; k++) {
            cols[k] = col();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMargins(8, 0, 8, 0);
            row.addView(cols[k], lp);
        }
        for (ShopConfig.Section s : cfg.menu) {
            LinearLayout c = cols[Math.max(0, Math.min(n - 1, s.column))];
            section(c, s.title, s.priceLabels);
            for (String[] it : s.items) item(c, it, s.priceLabels.length);
            if (!s.note.isEmpty()) note(c, s.note);
        }
        View qr = qrBlock(120, 18);
        if (qr != null) cols[n - 1].addView(qr);
        v.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        return v;
    }

    LinearLayout col() {
        LinearLayout c = vbox();
        c.setBackground(round(PANEL, 18));
        c.setPadding(14, 8, 14, 8);
        return c;
    }

    void section(LinearLayout c, String title, String[] labels) {
        LinearLayout r = hbox();
        r.setPadding(0, 8, 0, 6);
        r.addView(text(title, 25, ORANGE, true), new LinearLayout.LayoutParams(0, -2, 1));
        for (String l : labels) r.addView(price(l, 20, GREY));
        c.addView(r);
        c.addView(line());
    }

    void item(LinearLayout c, String[] it, int priceCols) {
        LinearLayout r = hbox();
        r.setPadding(0, 5, 0, 5);
        r.addView(text(it[0], 23, CREAM, false), new LinearLayout.LayoutParams(0, -2, 1));
        int n = Math.max(1, Math.max(priceCols, it.length - 1));
        for (int k = 1; k <= n; k++) {
            String p = k < it.length ? it[k] : "";
            r.addView(price(p, 24, k == 2 ? ORANGE : CREAM));
        }
        c.addView(r);
    }

    void note(LinearLayout c, String s) {
        TextView t = text(s, 18, GREY, false);
        t.setPadding(0, 6, 0, 4);
        c.addView(t);
    }

    TextView price(String s, int size, int color) {
        TextView t = text(s, size, color, true);
        t.setGravity(Gravity.END);
        t.setLayoutParams(new LinearLayout.LayoutParams(64, -2));
        return t;
    }

    View line() {
        View l = new View(this);
        l.setBackgroundColor(LINE);
        l.setLayoutParams(new LinearLayout.LayoutParams(-1, 2));
        return l;
    }

    // ───────── 動作 ─────────
    void launch(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) { toastDialog("尚未安裝", "這台還沒有安裝這個 App。"); return; }
        startSafe(i);
    }

    String installedHongguo() {
        for (String p : HONGGUO) {
            try { getPackageManager().getPackageInfo(p, 0); return p; } catch (PackageManager.NameNotFoundException ignored) { }
        }
        return null;
    }

    void refreshHongguo() {
        boolean ok = installedHongguo() != null;
        hgTileSub.setText(ok ? "免費短劇" : "尚未安裝");
        hgTile.setAlpha(ok ? 1f : 0.45f);
    }

    void launchHongguo() {
        String p = installedHongguo();
        if (p == null) toastDialog("紅果尚未安裝", "請管理者安裝紅果 App 後再使用。");
        else launch(p);
    }

    void btHelp() {
        String msg = btDevice != null
                ? "目前已連線：" + btDevice + "\n\n直接在手機上播放音樂或影片，聲音就會從這台喇叭出來。"
                : "1. 打開手機的藍牙\n2. 搜尋並點選這台音箱\n3. 配對完成後，在手機上播放音樂\n\n這台音箱隨時都可以被搜尋到，不需要按任何按鈕。";
        toastDialog("藍牙音樂", msg);
    }

    void toastDialog(String title, String msg) {
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title).setMessage(msg).setPositiveButton("知道了", null).create();
        d.show();
        TextView m = d.findViewById(android.R.id.message);
        if (m != null) m.setTextSize(TypedValue.COMPLEX_UNIT_PX, 28);
    }

    void startSafe(Intent i) {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); } catch (Exception ignored) { }
    }

    // ───────── 狀態 ─────────
    void initBtState() {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null && ad.getProfileConnectionState(A2DP_SINK) == 2) btDevice = "手機";
        } catch (Exception ignored) { }
    }

    String nameOf(BluetoothDevice d) {
        try { String n = d == null ? null : d.getName(); return n == null ? "手機" : n; } catch (Exception e) { return "手機"; }
    }

    void updateBt() {
        if (btText == null) return;
        String me = "這台音箱";
        try { BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter(); if (ad != null && ad.getName() != null) me = ad.getName(); } catch (Exception ignored) { }
        if (btDevice != null) {
            btText.setText("藍牙：已連線 " + btDevice);
            btTileSub.setText("已連線：" + btDevice);
        } else {
            btText.setText("藍牙：等待手機連線");
            btTileSub.setText("手機搜尋「" + me + "」");
        }
    }

    void updateWifi() {
        boolean ok = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            ok = nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception ignored) { }
        wifiText.setText(ok ? "Wi-Fi：已連線" : "Wi-Fi：未連線");
        wifiText.setTextColor(ok ? GREY : 0xFFFF7A6B);
    }

    // ───────── 小工具 ─────────
    LinearLayout vbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout hbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }

    TextView text(String s, int px, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }
}
