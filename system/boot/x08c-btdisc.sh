#!/system/bin/sh
# X08C 開機腳本
# 1. SELinux 寬鬆：GSI 的規則擋住聯發科硬體解碼器（/proc/m4u），不放寬影片會卡
setenforce 0
# 1b. 關掉網路 ADB（開機映像會打開 5555，且 ro.adb.secure=0 不需授權；只留 USB 偵錯）
if [ "$(getprop service.adb.tcp.port)" != "-1" ]; then
  setprop service.adb.tcp.port -1
  stop adbd; start adbd
fi
# 1c. zram 512MB（lz4）：1GB 記憶體，沒有 swap 時 App 很容易被砍
if ! grep -q zram0 /proc/swaps; then
  swapoff /dev/block/zram0 2>/dev/null; echo 1 > /sys/block/zram0/reset
  echo lz4 > /sys/block/zram0/comp_algorithm
  echo 536870912 > /sys/block/zram0/disksize
  mkswap /dev/block/zram0 >/dev/null && swapon /dev/block/zram0 -p 32758
  echo 100 > /proc/sys/vm/swappiness
fi
# 2. 換上修補過的藍牙函式庫（打開 A2DP 接收端 SDP 記錄），用舊版 AVRCP，重啟藍牙
setprop persist.bluetooth.enablenewavrcp false
if ! grep -q " /system/lib/libbluetooth.so " /proc/mounts; then
  svc bluetooth disable; sleep 3
  mount -o bind /vendor/etc/x08c/libbluetooth.so /system/lib/libbluetooth.so
  P=$(pidof com.android.bluetooth); [ -n "$P" ] && kill $P
  sleep 2; svc bluetooth enable
fi
# 3. 讓藍牙一直可被搜尋；每分鐘檢查一次，被關掉就重開
sleep 15
while true; do
  if ! dumpsys bluetooth_manager | grep -q "ScanMode: SCAN_MODE_CONNECTABLE_DISCOVERABLE"; then
    CLASSPATH=/vendor/etc/x08c/btdisc.dex /system/bin/app_process /system/bin Disc > /data/local/tmp/btdisc.log 2>&1
  fi
  sleep 60
done
