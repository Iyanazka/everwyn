#!/bin/bash
# Installs the app on a running emulator, starts it, plays a little, and tries an update from an older version.
mkdir -p out; P=id.web.channeliyan.everwyn; exec > >(tee out/log.txt) 2>&1
shot() { adb exec-out screencap -p > "out/$1.png"; }
press() { # taps the first thing on screen with this text
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; b=$(adb shell cat /sdcard/u.xml | grep -oiE "text=\"($1)\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '[0-9]+' | tail -4 | xargs)
  [ -z "$b" ] && { echo "no button: $1"; return 1; }; set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); }
adb shell settings put secure immersive_mode_confirmations confirmed
echo "Android $(adb shell getprop ro.build.version.release), API $1, $(adb shell dumpsys webviewupdate | grep -m1 'Current WebView package')"
echo "== install"; adb install Everwyn.apk; echo "exit $?"
adb shell dumpsys package $P | grep -E "versionName|versionCode" | head -2
echo "== start"; adb logcat -c; adb shell am start -W -n $P/.MainActivity | grep -E "Status|TotalTime"
sleep 45; shot 1-title; adb shell input tap 1170 700; sleep 5; shot 2-menu
adb shell input keyevent BACK; sleep 2; echo "still running: $(adb shell pidof $P)"
adb logcat -d | grep -E "FATAL|AndroidRuntime: |chromium.*CONSOLE" | grep -v "com.android.commands" | tail -20
echo "== update from 0.4.2"; adb uninstall $P; curl -sSfL -o old.apk https://github.com/Iyanazka/everwyn/releases/download/v0.4.2/Everwyn.apk && adb install old.apk
adb shell am start -W -n $P/.MainActivity | grep Status; sleep 50; shot 3-offer; press "Update|Perbarui" && { sleep 45; shot 4-updated; adb shell run-as $P true 2>/dev/null; }
adb shell input tap 1170 700; sleep 5; shot 5-menu
adb logcat -d | grep -E "FATAL|chromium.*CONSOLE" | tail -10
echo "== install the new app over the old one"; adb install -r Everwyn.apk; adb shell dumpsys package $P | grep -m1 versionName
