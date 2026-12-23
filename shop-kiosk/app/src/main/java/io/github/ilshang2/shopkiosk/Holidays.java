package io.github.ilshang2.shopkiosk;

import android.icu.util.ChineseCalendar;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * 台灣節慶判斷。國曆節日直接比日期；農曆節日用 Android 內建 ICU 農曆換算；
 * 冬至、清明用節氣近似公式（21 世紀適用，誤差不超過一天的年份極少）。
 * 回傳 {key, 名稱}，key 對應 res/raw/hol_<key>.mp3；沒有節日回 null。
 */
final class Holidays {
    static final TimeZone TW = TimeZone.getTimeZone("Asia/Taipei");

    static String[] today() { return of(Calendar.getInstance(TW)); }

    static String[] of(Calendar d) {
        int y = d.get(Calendar.YEAR), m = d.get(Calendar.MONTH) + 1, day = d.get(Calendar.DAY_OF_MONTH);

        // 農曆
        ChineseCalendar lc = new ChineseCalendar(d.getTime());
        int lm = lc.get(ChineseCalendar.MONTH) + 1, ld = lc.get(ChineseCalendar.DAY_OF_MONTH);
        boolean leap = lc.get(ChineseCalendar.IS_LEAP_MONTH) == 1;
        Calendar next = (Calendar) d.clone();
        next.add(Calendar.DAY_OF_MONTH, 1);
        ChineseCalendar ln = new ChineseCalendar(next.getTime());
        boolean lunarEve = ln.get(ChineseCalendar.MONTH) == 0 && ln.get(ChineseCalendar.DAY_OF_MONTH) == 1
                && ln.get(ChineseCalendar.IS_LEAP_MONTH) == 0;

        if (lunarEve) return h("eve", "除夕");
        if (!leap) {
            if (lm == 1 && ld <= 5) return h("spring", "春節");
            if (lm == 1 && ld == 15) return h("lantern", "元宵節");
            if (lm == 5 && ld == 5) return h("dragon", "端午節");
            if (lm == 7 && ld == 7) return h("qixi", "七夕");
            if (lm == 7 && ld == 15) return h("ghost", "中元節");
            if (lm == 8 && (ld == 14 || ld == 15)) return h("midautumn", "中秋節");
            if (lm == 9 && ld == 9) return h("doubleninth", "重陽節");
            if (lm == 12 && ld == 8) return h("laba", "臘八");
            if (lm == 12 && ld == 16) return h("weiya", "尾牙");
        }

        // 節氣
        int yy = y % 100;
        int winter = (int) Math.floor(yy * 0.2422 + 21.94) - yy / 4;
        int qingming = (int) Math.floor(yy * 0.2422 + 4.81) - yy / 4;
        if (m == 12 && day == winter) return h("winter", "冬至");

        // 國曆
        if (m == 1 && day == 1) return h("newyear", "元旦");
        if (m == 2 && day == 14) return h("valentine", "情人節");
        if (m == 2 && day == 28) return h("peace", "和平紀念日");
        if (m == 4 && day == 4) return h("children", "兒童節");
        if (m == 4 && day == qingming) return h("qingming", "清明節");
        if (m == 5 && day == 1) return h("labor", "勞動節");
        if (m == 5 && d.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY && day >= 8 && day <= 14) return h("mother", "母親節");
        if (m == 8 && day == 8) return h("father", "父親節");
        if (m == 9 && day == 28) return h("teacher", "教師節");
        if (m == 10 && day == 10) return h("national", "國慶日");
        if (m == 10 && day == 31) return h("halloween", "萬聖節");
        if (m == 12 && day == 24) return h("xmaseve", "平安夜");
        if (m == 12 && day == 25) return h("xmas", "聖誕節");
        if (m == 12 && day == 31) return h("nye", "跨年夜");
        return null;
    }

    private static String[] h(String k, String n) { return new String[]{k, n}; }

    private Holidays() { }
}
