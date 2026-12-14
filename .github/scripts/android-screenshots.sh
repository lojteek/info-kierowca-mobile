#!/usr/bin/env bash
# Takes screenshots of the Android app in demo mode. Runs inside the emulator job.
set -euo pipefail
PKG=io.github.lojteek.ikmobile
OUT=screenshots
mkdir -p "$OUT"

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true

# Clean status bar: 9:41, full battery, full Wi-Fi.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
demo enter
demo clock -e hhmm 0941
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4
demo notifications -e visible false

launch() {
  adb shell am force-stop "$PKG"
  if [ -n "${1:-}" ]; then
    adb shell am start -W -n "$PKG/.MainActivity" --ez demo true --es screen "$1" > /dev/null
  else
    adb shell am start -W -n "$PKG/.MainActivity" --ez demo true > /dev/null
  fi
  sleep 6
}
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "saved $1"; }

launch;              shot android-dashboard
launch slots;        shot android-slots
launch settings;     shot android-settings
launch notification
adb shell cmd statusbar expand-notifications
sleep 4;             shot android-notification
adb shell cmd statusbar collapse
adb shell cmd uimode night yes
sleep 3
launch;              shot android-dashboard-dark
adb shell cmd uimode night no
