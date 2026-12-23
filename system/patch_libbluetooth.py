"""修補 LineageOS 18.1 GSI（AndyYan a64_bvS 20240121）的 /system/lib/libbluetooth.so，
讓它註冊 A2DP Sink（0x110B）的 SDP 記錄，手機才會把這台當藍牙喇叭。

原因：AOSP 11 的 BTA_AV_SINK_INCLUDED 預設 FALSE，bta_av_api_register 只替 Source（0x110A）建 SDP 記錄。
做法：把 SDP 建立那段的三個 `movw r0, #0x110a` 改成 0x110b（各改 1 byte）。
只適用這個 build（檔案 md5 b410b2c8…），其他版本偏移不同，要用 capstone 重新找。

用法：python -I patch_libbluetooth.py 原檔 輸出檔
"""
import hashlib, sys

OFFSETS = (0xE3878, 0xE3890, 0xE3898)   # 檔案偏移（虛擬位址 - 0x1000）
ORIG = bytes.fromhex("41f20a10")          # movw r0, #0x110a（Thumb-2）

src, dst = sys.argv[1], sys.argv[2]
d = bytearray(open(src, "rb").read())
print("原檔 md5", hashlib.md5(d).hexdigest())
for o in OFFSETS:
    assert d[o:o + 4] == ORIG, f"偏移 {o:#x} 不是預期的指令，版本不符"
    d[o + 2] = 0x0B
open(dst, "wb").write(d)
print("修補後 md5", hashlib.md5(d).hexdigest())
