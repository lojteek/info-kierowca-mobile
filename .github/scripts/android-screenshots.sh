#!/usr/bin/env bash
# Takes screenshots of the Android app in demo mode. Runs inside the emulator job.
set -euo pipefail
PKG=io.github.lojteek.prawkoradar
OUT=screenshots
mkdir -p "$OUT"

# A freshly booted emulator is slow: let System UI settle and hide "isn't responding" dialogs.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure show_first_crash_dialog_dev_option 0 || true
sleep 60
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null || true

adb install -r app/build/outputs/apk/play/debug/app-play-debug.apk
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
    adb shell am start -W -n "$PKG/io.github.lojteek.ikmobile.MainActivity" --ez demo true --es screen "$1" > /dev/null
  else
    adb shell am start -W -n "$PKG/io.github.lojteek.ikmobile.MainActivity" --ez demo true > /dev/null
  fi
  sleep 6
}
# If an "isn't responding" dialog still shows, press "Wait" and take the screenshot again.
shot() {
  for attempt in 1 2 3; do
    if adb shell dumpsys window | grep -qiE "Application Not Responding|isn't responding"; then
      adb shell input keyevent KEYCODE_ENTER || true
      adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null || true
      sleep 5
    else
      break
    fi
  done
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "saved $1"
}

launch auth;         shot android-auth
launch setup;        shot android-setup
launch monitoring;   shot android-dashboard
launch terminy;      shot android-slots
launch konto;        shot android-account
launch ustawienia;   shot android-settings
launch notification
adb shell cmd statusbar collapse || true
adb shell cmd statusbar expand-notifications
sleep 4;             shot android-notification
adb shell cmd statusbar collapse
adb shell cmd uimode night yes
sleep 3
launch monitoring;   shot android-dashboard-dark
adb shell cmd uimode night no
