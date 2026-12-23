package io.github.ilshang2.shopkiosk;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 店家所在地當日天氣（Open-Meteo，免金鑰）。快取 30 分鐘，給首頁顯示和來店提醒用。 */
final class Weather {
    static volatile double lat = Double.NaN, lon = Double.NaN;
    static volatile String place = "";

    /** 由 shop.json 的 weather 設定；座標改了就讓快取失效。 */
    static synchronized void configure(double la, double lo, String pl) {
        if (Double.compare(la, lat) != 0 || Double.compare(lo, lon) != 0) { ok = false; fetchedAt = 0; }
        lat = la; lon = lo; place = pl == null ? "" : pl;
    }

    static String url() {
        return String.format(java.util.Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f", lat, lon)
                + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&current=temperature_2m&timezone=Asia%2FTaipei&forecast_days=1";
    }
    static final long TTL_MS = 30 * 60_000;

    static volatile boolean ok;
    static volatile double max, min, now;
    static volatile int rain;
    static volatile long fetchedAt;

    /** 需要時才抓（背景執行緒呼叫）。 */
    static synchronized void refreshIfStale() {
        if (Double.isNaN(lat) || Double.isNaN(lon)) return;   // 沒設座標就不抓天氣
        if (ok && System.currentTimeMillis() - fetchedAt < TTL_MS) return;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url()).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            JSONObject j = new JSONObject(bo.toString("UTF-8"));
            JSONObject d = j.getJSONObject("daily");
            max = d.getJSONArray("temperature_2m_max").getDouble(0);
            min = d.getJSONArray("temperature_2m_min").getDouble(0);
            rain = d.getJSONArray("precipitation_probability_max").optInt(0, 0);
            now = j.getJSONObject("current").getDouble("temperature_2m");
            ok = true;
            fetchedAt = System.currentTimeMillis();
        } catch (Exception ignored) {
            // 沒網路就沿用舊資料；完全沒有資料時提醒走「天氣不錯」
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 提醒類別：rain / hot / cold / swing / nice */
    static String tipKind() {
        if (!ok) return "nice";
        if (rain >= 60) return "rain";
        if (max >= 31 || now >= 31) return "hot";
        if (min <= 14 || now <= 16) return "cold";
        if (max - min >= 8) return "swing";
        return "nice";
    }

    static String summary() {
        if (!ok) return "";
        return String.format(java.util.Locale.TAIWAN, "%s %d～%d°C　降雨 %d%%",
                place, Math.round(min), Math.round(max), rain).trim();
    }

    private Weather() { }
}
