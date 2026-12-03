#!/usr/bin/env bash
#
# 云端模拟器 UI 门禁（v1.3.1 起）。
#
# 1. 跑 instrumentation 测试：单标题、56dp 顶栏、浅色白底黑字 / 深色黑底白字、关于页。
# 2. 测试通过后重新安装 debug APK（connectedAndroidTest 结束时会卸掉它），
#    再分别以浅色 / 深色启动应用，截主页 + 关于页各一张图作为 Actions artifact 证据。
#
# 关于页不导出（exported=false），`am start` 进不去，只能用 uiautomator 找到
# 顶栏的问号按钮再 input tap。
#
# 任何一步失败都会让脚本以非 0 退出，从而阻止 Release workflow 发布。
set -euxo pipefail

gradle --no-daemon --stacktrace connectedDebugAndroidTest

ROOT="${GITHUB_WORKSPACE:-$(pwd)}"
OUT="$ROOT/app/build/reports/ui"
APP_ID="moe.hellorename"
ACTIVITY="$APP_ID/.MainActivity"
DEBUG_APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"

mkdir -p "$OUT"

# connectedDebugAndroidTest 结束后 AGP 会卸载被测应用；不重新安装的话，
# 下面 am start 会失败，截图只会拍到桌面（v1.3.1 第一次跑 CI 就踩到了）。
test -f "$DEBUG_APK"
adb install -r "$DEBUG_APK"
if ! adb shell pm path "$APP_ID" | grep -q '^package:'; then
  echo "debug APK 安装后仍找不到包 $APP_ID" >&2
  exit 1
fi

dump_ui() {
  adb shell uiautomator dump /sdcard/window_dump.xml >/dev/null 2>&1 || true
  adb pull /sdcard/window_dump.xml "$1" >/dev/null 2>&1 || true
  test -s "$1"
}

# 从 UI 层级里取 helpButton 的 bounds 中心点；找不到就输出空行
help_button_center() {
  python3 - "$1" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

tree = ET.parse(sys.argv[1])
for node in tree.iter("node"):
    if node.get("resource-id", "").endswith(":id/helpButton"):
        match = re.findall(r"\d+", node.get("bounds", ""))
        if len(match) == 4:
            x1, y1, x2, y2 = map(int, match)
            print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
}

capture() {
  local mode="$1"
  local name="$2"

  adb shell cmd uimode night "$mode"
  sleep 2
  adb shell am force-stop "$APP_ID"
  adb shell am start -W -n "$ACTIVITY"
  sleep 3

  adb exec-out screencap -p > "$OUT/$name.png"
  test -s "$OUT/$name.png"

  # UI 层级既留作证据，也用来确认前台确实是本应用而不是桌面。
  dump_ui "$OUT/$name-ui.xml"
  if ! grep -q "package=\"$APP_ID\"" "$OUT/$name-ui.xml"; then
    adb logcat -d -v threadtime > "$OUT/logcat.txt" || true
    exit 1
  fi

  # 关于页：点顶栏问号，再截一张；确认前台确实是 AboutActivity。
  local center
  center="$(help_button_center "$OUT/$name-ui.xml")"
  if [ -z "$center" ]; then
    echo "UI 层级里找不到 helpButton" >&2
    adb logcat -d -v threadtime > "$OUT/logcat.txt" || true
    exit 1
  fi
  # shellcheck disable=SC2086
  adb shell input tap $center
  sleep 3
  adb exec-out screencap -p > "$OUT/$name-about.png"
  test -s "$OUT/$name-about.png"
  dump_ui "$OUT/$name-about-ui.xml"
  if ! grep -q "resource-id=\"$APP_ID:id/aboutVersion\"" "$OUT/$name-about-ui.xml"; then
    echo "点击问号后没有进入关于页" >&2
    adb logcat -d -v threadtime > "$OUT/logcat.txt" || true
    exit 1
  fi
  adb shell input keyevent KEYCODE_BACK
  sleep 1
}

capture no light
capture yes dark

adb shell rm -f /sdcard/window_dump.xml || true
