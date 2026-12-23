"""產生店面首頁的自訂語音，推到音箱後會蓋過 App 內建的版本（不用重新編譯）。

需要：pip install edge-tts（會連到微軟的線上語音服務，只送出你寫的文字）

用法：
    python make_voices.py --welcome "歡迎光臨！今天想吃牛肉麵還是滷肉飯呢？"
    python make_voices.py --welcome "歡迎光臨！" --welcome2 "歡迎光臨～請進！" --voice zh-TW-HsiaoChenNeural
    python make_voices.py --all        # 連天氣提醒、節慶問候也全部重做（換聲音時用）

然後：
    adb push voices/. /sdcard/Android/data/io.github.ilshang2.shopkiosk/files/voices/
"""
import argparse
import sys
import asyncio
import pathlib

import edge_tts

TIPS = {
    "tip_hot_1": "今天天氣很熱，記得多喝水喔！",
    "tip_hot_2": "天氣好熱，要多補充水分唷！",
    "tip_cold_1": "今天天氣比較冷，要注意保暖喔！",
    "tip_cold_2": "天氣涼了，記得多穿一件衣服唷！",
    "tip_swing_1": "最近早晚溫差大，要注意保暖喔！",
    "tip_swing_2": "早晚比較涼，出門記得帶件外套唷！",
    "tip_rain_1": "今天可能會下雨，出門記得帶把傘喔！",
    "tip_rain_2": "外面可能會下雨，回家路上小心唷！",
    "tip_nice_1": "今天天氣不錯，祝您用餐愉快！",
    "tip_nice_2": "祝您今天心情愉快，用餐愉快唷！",
}

HOLIDAYS = {
    "hol_newyear": "新年快樂！祝您新的一年平安順利、心想事成！",
    "hol_valentine": "情人節快樂！祝您和另一半甜甜蜜蜜！",
    "hol_eve": "除夕快樂！祝您闔家團圓、年年有餘！",
    "hol_spring": "新年快樂！恭喜發財，祝您新的一年萬事如意！",
    "hol_lantern": "元宵節快樂！記得吃湯圓、看花燈喔！",
    "hol_peace": "和平紀念日連假，出門遊玩要注意安全喔！",
    "hol_children": "兒童節快樂！祝小朋友們天天開心、快快長大！",
    "hol_qingming": "清明時節，出門掃墓踏青要注意安全喔！",
    "hol_labor": "勞動節快樂！大家辛苦了，今天好好吃一頓吧！",
    "hol_mother": "母親節快樂！祝天下的媽媽們健康美麗、天天開心！",
    "hol_dragon": "端午節快樂！記得吃粽子、看龍舟喔！",
    "hol_father": "父親節快樂！祝天下的爸爸們身體健康、天天開心！",
    "hol_qixi": "七夕情人節快樂！祝有情人終成眷屬！",
    "hol_ghost": "中元節到了，祝您平安順心、事事如意！",
    "hol_midautumn": "中秋節快樂！祝您月圓人團圓，烤肉別忘了防蚊喔！",
    "hol_teacher": "教師節快樂！老師們辛苦了！",
    "hol_national": "國慶日快樂！連假出遊要注意安全喔！",
    "hol_doubleninth": "重陽節快樂！祝家裡的長輩們身體健康、福壽綿長！",
    "hol_halloween": "萬聖節快樂！不給糖就搗蛋喔！",
    "hol_winter": "冬至到了，記得吃碗湯圓暖暖身子喔！",
    "hol_weiya": "尾牙快樂！祝您生意興隆、年終領不完！",
    "hol_xmaseve": "平安夜快樂！祝您平安喜樂、幸福滿滿！",
    "hol_xmas": "聖誕節快樂！祝您有個溫暖美好的聖誕節！",
    "hol_nye": "今天是跨年夜！祝您新的一年好運連連！",
    "hol_laba": "臘八節到了，喝碗熱粥暖暖胃喔！",
}


async def say(text, path, voice, rate, pitch):
    await edge_tts.Communicate(text, voice, rate=rate, pitch=pitch).save(str(path))
    print("OK", path.name, text)


async def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")  # Windows 主控台是 cp950
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--welcome", help="歡迎詞（第 1 句）")
    ap.add_argument("--welcome2", help="歡迎詞（第 2 句，和第 1 句輪流播；不填就跟第 1 句一樣）")
    ap.add_argument("--all", action="store_true", help="天氣提醒、節慶問候也一起重做")
    ap.add_argument("--voice", default="zh-TW-HsiaoYuNeural", help="edge-tts 聲音（edge-tts --list-voices | findstr zh-TW）")
    ap.add_argument("--rate", default="+8%")
    ap.add_argument("--pitch", default="+12Hz")
    ap.add_argument("--out", default="voices")
    a = ap.parse_args()

    out = pathlib.Path(a.out)
    out.mkdir(exist_ok=True)
    jobs = {}
    if a.welcome:
        jobs["welcome_1"] = a.welcome
        jobs["welcome_2"] = a.welcome2 or a.welcome
    if a.all:
        jobs.update(TIPS)
        jobs.update(HOLIDAYS)
    if not jobs:
        ap.error("至少要給 --welcome 或 --all")
    for key, text in jobs.items():
        await say(text, out / f"{key}.mp3", a.voice, a.rate, a.pitch)
    print(f"\n完成 {len(jobs)} 個檔案。推到音箱：")
    print(f"adb push {out}/. /sdcard/Android/data/io.github.ilshang2.shopkiosk/files/voices/")


if __name__ == "__main__":
    asyncio.run(main())
