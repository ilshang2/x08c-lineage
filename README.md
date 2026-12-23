# x08c-lineage

**Redmi 小愛觸屏音箱 8（X08C）刷 LineageOS 18.1 GSI，改成小吃店的店面機：菜單看板＋YouTube＋藍牙喇叭＋來店歡迎詞。**

*Flash LineageOS 18.1 GSI (Android 11) onto the Xiaomi Redmi XiaoAI Touchscreen Speaker 8 (X08C, MT8167), fix Bluetooth A2DP **sink** (use it as a Bluetooth speaker — not possible on stock GSIs), and turn it into a small-restaurant kiosk.*

| 首頁 | 菜單看板 |
|---|---|
| ![首頁](screenshots/home.png) | ![菜單](screenshots/menu.png) |

## 做到了什麼
- ✅ X08C 開機進 LineageOS 18.1（Android 11，32 位元 arm），觸控、喇叭、Wi-Fi、鏡頭都正常
- ✅ **藍牙喇叭**（A2DP Sink）：手機搜尋這台、配對、播音樂就從音箱出聲。GSI 原本做不到，需要修補藍牙函式庫（見下方）
- ✅ SmartTube（無廣告 YouTube）硬體解碼順暢、紅果短劇 TV 版可用
- ✅ 店面首頁 App `shop-kiosk`：時鐘、天氣、節慶、四個大按鈕、閒置 2 分鐘自動切菜單看板、地圖 QR Code
- ✅ **來店感應**：前鏡頭偵測「畫面有動＋看到人臉」才播「歡迎光臨」＋天氣提醒（下雨帶傘、很熱多喝水、溫差大注意保暖）或節慶問候（台灣 25 個節日，農曆自動換算）。**畫面只在記憶體裡比對，不錄影、不存檔、不上傳**；首頁有開關

> ⚠️ 刷機有風險，可能讓裝置變磚。本專案與小米無關。只在 X08C（MT8167、Android 9 原廠、已擴容 eMMC）上測過。

## 資料夾
| 路徑 | 內容 |
|---|---|
| [`shop-kiosk/`](shop-kiosk/) | 店面首頁 App（Android，Java，無外部服務帳號）。店名、地址、菜單、天氣座標都在 `shop.json` |
| [`system/patch_libbluetooth.py`](system/patch_libbluetooth.py) | 修補 `libbluetooth.so`，讓它宣告 A2DP Sink（改 3 個 byte） |
| [`system/btsink-overlay/`](system/btsink-overlay/) | 靜態 RRO：開 A2DP Sink／AVRCP Controller、關 Source、連上自動取得音訊焦點 |
| [`system/boot/`](system/boot/) | `/vendor/etc/init/x08c.rc` 與開機腳本，以及設定「永遠可被搜尋」等小工具原始碼 |

---

## 一、刷機

### 需要
- 已解鎖 Bootloader、能進 fastboot 的 X08C（很多二手機前手已經處理過；沒有的話要先用 mtkclient 走 BROM）
- Micro-USB 傳輸線、Android platform-tools
- GSI：[AndyYan LineageOS 18.1 `lineage-18.1-20240121-UNOFFICIAL-a64_bvS.img.xz`](https://sourceforge.net/projects/andyyan-gsi/files/)（**a64**＝32 位元 arm＋64 位元 binder；`bvS`＝vanilla、已 root、可寫 system）

### 步驟
1. **先完整備份所有分區**（`adb shell` 有 root 的話用 `dd` 逐一抽出並比對 SHA-256；`nvram`、`proinfo` 是裝置身分資料，絕對不要外流）
2. 進 fastboot：`adb reboot bootloader`
   - Windows 可能認不到（VID_0BB4&PID_0C01）：裝置管理員手動套用「Android Bootloader Interface」驅動
3. 刷入並清資料：
   ```sh
   xz -d lineage-18.1-20240121-UNOFFICIAL-a64_bvS.img.xz
   fastboot flash system_a lineage-18.1-20240121-UNOFFICIAL-a64_bvS.img
   fastboot format:ext4 userdata
   fastboot reboot
   ```
4. 開機後：設定 → 關於 → 連點版本號 → 開發人員選項打開 **USB 偵錯**與 **Root 偵錯**，`adb root`

---

## 二、讓它變成藍牙喇叭（重點）

### 為什麼 GSI 做不到
手機配對後，會用 SDP 問「你提供哪些服務」。AOSP 11 的 `bt_target.h` 裡 **`BTA_AV_SINK_INCLUDED` 預設是 `FALSE`**，所以 `bta_av_api_register()` 只會替 A2DP **Source**（`0x110A`）建 SDP 記錄，永遠不會宣告 **AudioSink**（`0x110B`）。
光改 overlay 打開 `profile_supported_a2dp_sink` 沒用：Java 層的 A2dpSinkService 會啟動，但手機看不到「我是喇叭」，只會去連 PAN（網路分享）然後斷線。用 btsnoop 抓封包就看得到 SDP 回應裡完全沒有 `110b`。

### 修法
1. **修補函式庫**：SDP 建立那段的三個 `movw r0, #0x110a` 改成 `#0x110b`，讓第一個註冊的 AV 通道建 Sink 記錄。
   ```sh
   adb pull /system/lib/libbluetooth.so
   python patch_libbluetooth.py libbluetooth.so libbluetooth.sink.so   # 只適用上面那個 build（原檔 md5 b410b2c8…）
   ```
   其他 build 的偏移不同：用 capstone 反組譯 `.text`，找引用 `"AVRCP version used for sdp"` 字串的函式（`bta_av_api_register`），在它後面 `SDP_CreateRecord` → `A2DP_AddRecord` 附近的 `movw r0, #0x110a` 就是目標。
2. **overlay**（`system/btsink-overlay/`，aapt2 編譯並簽章）放 `/vendor/overlay/`：
   - `profile_supported_a2dp_sink=true`、`profile_supported_avrcp_controller=true`、`profile_supported_a2dp=false`、`profile_supported_avrcp_target=false`
   - `a2dp_sink_automatically_request_audio_focus=true`（不然手機一按播放就被音箱送暫停）
   - 要用**靜態** overlay（`isStatic="true"`）放 vendor；動態 RRO 會因為 manifest 的 `android:enabled` 在掃描時讀不到而讓服務被視為停用
3. **新版 AVRCP 會崩**（`avrcp_service.cc Check failed: instance_`）：`setprop persist.bluetooth.enablenewavrcp false`
4. **裝置類別改成喇叭**：`settings put global bluetooth_class_of_device 2360340`（0x240414）
5. **開機套用**：system 是唯讀映像（init 的 bind mount、Magisk 模組都沒生效），所以修補檔放 `/vendor/etc/x08c/libbluetooth.so`，由 `system/boot/x08c-btdisc.sh` 在開機完成後 bind mount 並重啟藍牙，接著每分鐘確認「可被搜尋」沒被關掉（用 `app_process` 跑 `Disc.java` 反射呼叫 `setScanMode(23, 0)`）

---

## 三、其他調校（`system/boot/x08c-btdisc.sh`）
| 問題 | 處理 |
|---|---|
| SmartTube 很卡：GSI 的 SELinux 擋聯發科硬體解碼（`/proc/m4u`） | `setenforce 0`（店面機可接受；要更嚴謹請自己補 sepolicy） |
| 開機映像會開 ADB over network（5555）且 `ro.adb.secure=0` 不需授權 | 開機時 `setprop service.adb.tcp.port -1` 並重啟 adbd，只留 USB |
| 1GB RAM 沒有 swap | zram 512MB（lz4） |
| 其他 | 動畫 0.5、常用 App `cmd package compile -m speed`、停用用不到的內建 App |

紅果短劇：手機版只有 64 位元，用社群做的 TV 版 [aston314/hongguo-tv-releases](https://github.com/aston314/hongguo-tv-releases)（含 armeabi-v7a）。

---

## 四、店面首頁 App（shop-kiosk）

### 安裝
```sh
cd shop-kiosk && ./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
adb shell cmd package set-home-activity io.github.ilshang2.shopkiosk/.HomeActivity
adb shell pm grant io.github.ilshang2.shopkiosk android.permission.CAMERA   # 來店感應要用
```

### 換成你的店
複製 [`app/src/main/assets/shop.json`](shop-kiosk/app/src/main/assets/shop.json)，改店名、地址、電話、地圖連結、天氣座標、菜單，然後：
```sh
adb push shop.json /sdcard/Android/data/io.github.ilshang2.shopkiosk/files/shop.json
```
回到首頁就會自動套用，不用重新編譯。菜單格式：
```json
{ "column": 0, "title": "麵類", "priceLabels": ["小", "大"],
  "items": [["陽春麵", 40, 50], ["牛肉麵", 120, 140]], "note": "＊麵可換米粉" }
```
`column` 是放在第幾欄（從 0 開始）；價格可以寫文字，例如 `"時價"`。

### 換歡迎詞或聲音
```sh
pip install edge-tts
python tools/make_voices.py --welcome "歡迎光臨！今天想吃牛肉麵還是滷肉飯呢？"
adb push voices/. /sdcard/Android/data/io.github.ilshang2.shopkiosk/files/voices/
```
內建語音是 edge-tts `zh-TW-HsiaoYuNeural`（語速 +8%、音高 +12Hz，比較活潑）。

### 操作
- **長按時鐘 3 秒**：進系統設定（客人不會誤觸）
- 右下角 **來店感應** 點一下開／關，**長按試播**
- 來店感應規則：畫面有動＋硬體人臉偵測看到臉 → 播放；之後冷卻 60 秒，且畫面要安靜 8 秒才會再待命（`shop.json` 的 `welcome` 可改）
- 節日當天播節日問候，平常播天氣提醒（[Open-Meteo](https://open-meteo.com/)，免金鑰）

### 測試指令（adb shell）
```sh
am start-foreground-service -n io.github.ilshang2.shopkiosk/.WelcomeService -a io.github.ilshang2.shopkiosk.TEST_WELCOME --es date 2027-02-06
am start-foreground-service -n io.github.ilshang2.shopkiosk/.WelcomeService -a io.github.ilshang2.shopkiosk.SCAN_HOLIDAYS --ei year 2027
am start-foreground-service -n io.github.ilshang2.shopkiosk/.WelcomeService -a io.github.ilshang2.shopkiosk.FORCE_HOURS   # 20 分鐘內不冷卻
```

## 致謝
- [AndyYan](https://sourceforge.net/projects/andyyan-gsi/) 的 LineageOS GSI
- [SmartTube](https://github.com/yuliskov/SmartTube)、[hongguo-tv-releases](https://github.com/aston314/hongguo-tv-releases)
- [Open-Meteo](https://open-meteo.com/)、[ZXing](https://github.com/zxing/zxing)、[edge-tts](https://github.com/rany2/edge-tts)

## 授權
程式碼 MIT。內建語音檔由 Microsoft Edge 線上語音合成產生，僅供個人／店家使用參考。
