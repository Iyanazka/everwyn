#!/bin/bash
# Installs the app on a running emulator, starts it and keeps pictures and messages in out/.
mkdir -p out; P=id.web.channeliyan.everwyn; L=out/log.txt; exec > >(tee "$L") 2>&1
echo "Android $(adb shell getprop ro.build.version.release), API $1, screen $(adb shell wm size), WebView: $(adb shell dumpsys webviewupdate | grep -m1 'Current WebView')"
adb logcat -c
echo "== install"; adb install Everwyn.apk; echo "exit $?"
adb shell dumpsys package $P | grep -E "versionName|versionCode" | head -2
echo "== start"; adb shell am start -W -n $P/.MainActivity
sleep 45; adb exec-out screencap -p > out/1-title.png
adb shell input tap 1000 500; sleep 4; adb exec-out screencap -p > out/2-menu.png
echo "== running"; adb shell pidof $P || echo "NOT RUNNING"
echo "== messages"; adb logcat -d | grep -iE "AndroidRuntime|FATAL|chromium.*(CONSOLE|Error)|$P.*(died|crash)|PackageManager.*everwyn|INSTALL_" | tail -60
