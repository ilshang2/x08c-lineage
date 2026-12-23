package io.github.ilshang2.shopkiosk;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 店家設定（shop.json）。
 * 優先讀 /sdcard/Android/data/io.github.ilshang2.shopkiosk/files/shop.json（用 adb push 放進去），
 * 沒有就用 App 內建的 assets/shop.json（範例店家）。
 */
final class ShopConfig {
    String name = "我的小吃店", address = "", phone = "", mapUrl = "", qrCaption = "掃我看地圖・給評論";
    String menuTitle = "菜單", menuNote = "單位：元";
    String place = "";
    double lat = Double.NaN, lon = Double.NaN;
    int cooldownSec = 60, quietSec = 8;
    final List<Section> menu = new ArrayList<>();
    long loadedFrom;   // 外部檔案的修改時間（0 = 內建範例）

    static final class Section {
        int column;
        String title, note;
        String[] priceLabels = new String[0];
        final List<String[]> items = new ArrayList<>();   // [名稱, 價格...]
    }

    static File externalFile(Context c) {
        File dir = c.getExternalFilesDir(null);
        return dir == null ? null : new File(dir, "shop.json");
    }

    /** 外部設定檔有更新就回 true（首頁 onResume 用來決定要不要重畫）。 */
    boolean stale(Context c) {
        File f = externalFile(c);
        long m = f != null && f.isFile() ? f.lastModified() : 0;
        return m != loadedFrom;
    }

    static ShopConfig load(Context c) {
        ShopConfig s = new ShopConfig();
        File f = externalFile(c);
        try {
            String json;
            if (f != null && f.isFile()) {
                json = read(new FileInputStream(f));
                s.loadedFrom = f.lastModified();
            } else {
                json = read(c.getAssets().open("shop.json"));
            }
            s.parse(new JSONObject(json));
        } catch (Exception e) {
            android.util.Log.w("ShopKiosk", "shop.json 讀取失敗，用預設值", e);
            s.name = "shop.json 格式錯誤";
            s.loadedFrom = f != null && f.isFile() ? f.lastModified() : 0;
        }
        return s;
    }

    void parse(JSONObject j) {
        name = j.optString("name", name);
        address = j.optString("address", address);
        phone = j.optString("phone", phone);
        mapUrl = j.optString("mapUrl", mapUrl);
        qrCaption = j.optString("qrCaption", qrCaption);
        menuTitle = j.optString("menuTitle", menuTitle);
        menuNote = j.optString("menuNote", menuNote);
        JSONObject w = j.optJSONObject("weather");
        if (w != null) {
            lat = w.optDouble("lat", Double.NaN);
            lon = w.optDouble("lon", Double.NaN);
            place = w.optString("place", "");
        }
        JSONObject wc = j.optJSONObject("welcome");
        if (wc != null) {
            cooldownSec = wc.optInt("cooldownSec", cooldownSec);
            quietSec = wc.optInt("quietSec", quietSec);
        }
        JSONArray m = j.optJSONArray("menu");
        if (m != null) for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.optJSONObject(i);
            if (o == null) continue;
            Section sec = new Section();
            sec.column = o.optInt("column", 0);
            sec.title = o.optString("title", "");
            sec.note = o.optString("note", "");
            JSONArray pl = o.optJSONArray("priceLabels");
            if (pl != null) {
                sec.priceLabels = new String[pl.length()];
                for (int k = 0; k < pl.length(); k++) sec.priceLabels[k] = pl.optString(k);
            }
            JSONArray items = o.optJSONArray("items");
            if (items != null) for (int k = 0; k < items.length(); k++) {
                JSONArray it = items.optJSONArray(k);
                if (it == null) continue;
                String[] row = new String[it.length()];
                for (int q = 0; q < it.length(); q++) row[q] = it.optString(q);
                sec.items.add(row);
            }
            menu.add(sec);
        }
    }

    int columns() {
        int n = 1;
        for (Section s : menu) n = Math.max(n, s.column + 1);
        return n;
    }

    static String read(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = i.read(b)) > 0; ) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        }
    }
}
