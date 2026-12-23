#!/bin/bash
# Installs the app on a running emulator, starts it and plays a little. "update" as second word also tries an update from an older version.
mkdir -p out; P=id.web.channeliyan.everwyn; exec > >(tee out/log.txt) 2>&1
shot() { adb exec-out screencap -p > "out/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml; }
words() { echo "on screen: $(dump | grep -oE '(text|content-desc)="[^"]+"' | cut -d'"' -f2 | head -14 | paste -sd'|')"; }
press() { for n in 1 2 3 4 5 6 7 8; do tap "$1" && return 0; sleep 4; done; echo "no button: $1"; return 1; }
tap() { b=$(dump | grep -oiE "(text|content-desc)=\"($1)[^\"]*\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE 'bounds=.*' | grep -oE '[0-9]+' | xargs)
  [ -z "$b" ] && return 1; set -- $b; x=$((($1 + $3) / 2)); y=$((($2 + $4) / 2)); echo "press at $x,$y"; adb shell input swipe $x $y $x $y 130; }
adb shell settings put secure immersive_mode_confirmations confirmed
echo "Android $(adb shell getprop ro.build.version.release), API $1, $(adb shell dumpsys webviewupdate | grep -m1 'Current WebView package')"
echo "== install"; adb install Everwyn.apk; echo "exit $?"
adb shell dumpsys package $P | grep -E "versionName|versionCode" | head -2
echo "== start"; adb logcat -c; adb shell am start -W -n $P/.MainActivity --ez test true | grep -E "Status|TotalTime"
sleep 40; words; shot 1-title; adb shell input swipe 1170 700 1170 700 130; sleep 12; words; shot 2-menu
press "New Game"; sleep 12; dump | grep -q '"Next' || { echo "once more"; press "New Game"; sleep 12; }; words; shot 3-hero
press "Next"; sleep 5; press "Next"; sleep 5; press "Next"; sleep 5; press "Next"; sleep 5; press "Begin|Start|Enter|Wake"; sleep 25; words; shot 4-story
press "Skip"; sleep 12; words; shot 5-play
adb shell input keyevent BACK; sleep 8; words; shot 6-back; echo "still running: $(adb shell pidof $P)"
adb logcat -d | grep -E "FATAL|chromium.*CONSOLE" | grep -v CORS | tail -14; adb logcat -d | grep -o "everwyn line: [^\"]*" | sort | uniq -c
if [ "$2" = update ]; then
  # The app from 0.25.0 fetches what changed by itself and shows it the next time it opens.
  echo "== update by itself from 0.25.0"; adb uninstall $P; [ -s old.apk ] && adb install old.apk || echo "no older app to try"
  for n in 1 2 3 4 5; do adb logcat -c; adb shell am start -W -n $P/.MainActivity | grep Status; sleep 110; words; v=$(adb logcat -d | grep -o "everwyn version [0-9.]*" | tail -1); echo "try $n: ${v:-0.25.0}"; shot 7-self; [ -n "$v" ] && break; adb shell am force-stop $P; sleep 3; done
  adb shell du -s /data/data/$P 2>/dev/null; adb logcat -d | grep -E "FATAL" | tail -4
fi
