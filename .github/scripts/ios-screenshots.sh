#!/usr/bin/env bash
# Takes screenshots of the iOS app in demo mode on a simulator. Run from ios/.
set -euo pipefail
BUNDLE=io.github.lojteek.prawkoradar
OUT=../screenshots
mkdir -p "$OUT"
DEVICE="${DEVICE:-iPhone 16 Pro}"

UDID=$(xcrun simctl list devices available -j | python3 -c "
import json, sys
d = json.load(sys.stdin)['devices']
ids = [x['udid'] for rt in d for x in d[rt] if x['name'] == sys.argv[1] and 'iOS' in rt]
print(ids[-1])" "$DEVICE")
echo "Simulator: $DEVICE $UDID"

xcodebuild -project PrawkoRadar.xcodeproj -scheme PrawkoRadar -configuration Debug \
  -destination "id=$UDID" -derivedDataPath build -skipPackagePluginValidation -skipMacroValidation \
  CODE_SIGNING_ALLOWED=NO build > build.log 2>&1 || { grep -E "error:" build.log | sort -u | head -n 60; tail -n 30 build.log; exit 1; }

xcrun simctl boot "$UDID" || true
xcrun simctl bootstatus "$UDID" -b
xcrun simctl status_bar "$UDID" override --time 9:41 --dataNetwork wifi --wifiMode active --wifiBars 3 \
  --cellularMode active --cellularBars 4 --batteryState charged --batteryLevel 100
xcrun simctl install "$UDID" build/Build/Products/Debug-iphonesimulator/PrawkoRadar.app

shot() {
  local name=$1; shift
  xcrun simctl terminate "$UDID" "$BUNDLE" 2>/dev/null || true
  xcrun simctl launch "$UDID" "$BUNDLE" -demo YES "$@"
  sleep 8
  xcrun simctl io "$UDID" screenshot "$OUT/$name.png"
}

shot ios-auth -screen auth
shot ios-setup -screen setup
shot ios-dashboard -screen monitoring
shot ios-slots -screen terminy
shot ios-account -screen konto
shot ios-settings -screen ustawienia
xcrun simctl ui "$UDID" appearance dark
sleep 2
shot ios-dashboard-dark -screen monitoring
xcrun simctl ui "$UDID" appearance light
