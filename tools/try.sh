#!/bin/bash
# Installs the app on a running emulator, starts it and plays a little. "update" as second word also tries an update from an older version, "play" also tries the version for Google Play.
mkdir -p out; P=id.web.channeliyan.everwyn; exec > >(tee out/log.txt) 2>&1
(while sleep 3; do echo "$(date +%T) host free $(free -m | awk '/Mem/{print $7}') MB, emulator $(ps -eo rss,comm | awk '/qemu/{s+=$1} END{print int(s/1024)}') MB, page $(timeout 5 adb shell ps -A -o RSS,NAME 2>/dev/null | awk '/sandboxed/{s+=$1} END{print int(s/1024)}') MB"; done > out/memory.txt) & trap "kill $! 2>/dev/null" EXIT
shot() { adb exec-out screencap -p > "out/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml; }
words() { echo "on screen: $(dump | grep -oE '(text|content-desc)="[^"]+"' | cut -d'"' -f2 | head -${1:-14} | paste -sd'|')"; }
press() { for n in 1 2 3 4 5 6; do tap "$1" && return 0; sleep 3; done; echo "no button: $1"; return 1; }
tap() { b=$(dump | grep -oiE "(text|content-desc)=\"($1)[^\"]*\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE 'bounds=.*' | grep -oE '[0-9]+' | xargs); at $b; }
field() { b=$(dump | grep -oE 'class="android.widget.EditText"[^>]*bounds="[^"]*"' | head -1 | grep -oE 'bounds=.*' | grep -oE '[0-9]+' | xargs); echo "field at ${b:-nowhere}"; at $b; }
at() { [ $# -lt 4 ] && return 1; x=$((($1 + $3) / 2)); y=$((($2 + $4) / 2)); echo "press at $x,$y"; adb shell input swipe $x $y $x $y 130; }
errors() { adb logcat -d | grep -E "FATAL|E AndroidRuntime:|chromium.*CONSOLE" | grep -vE "CORS|googleads|Permissions-Policy|everwyn (line|version)" | tail -14; }
title() { sleep "${1:-40}"; adb shell input swipe 1170 700 1170 700 130; sleep 12; words 24; }
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put secure show_ime_with_hard_keyboard 1; adb shell settings put global hide_error_dialogs 1
echo "Android $(adb shell getprop ro.build.version.release), API $1, $(adb shell dumpsys webviewupdate | grep -m1 'Current WebView package')"
echo "== install"; adb install Everwyn.apk; echo "exit $?"
adb shell dumpsys package $P | grep -E "versionName|versionCode|VIBRATE: granted" | head -4
echo "== start"; adb logcat -c; adb shell am start -W -n $P/.MainActivity --ez test true | grep -E "Status|TotalTime"
title; shot 1-menu
press "New Journey|New Game"; sleep 12; dump | grep -q '"Next' || { echo "once more"; press "New Journey|New Game"; sleep 12; }; words; shot 2-hero
# The page moves all the time, so the list of buttons often comes back empty. The screen of this phone is always the same size, so the places are known.
at 1977 94 1977 94; sleep 6; shot 3-name
echo "== keyboard"; at 1660 275 1660 275; sleep 9; echo "keyboard shown: $(adb shell dumpsys input_method | grep -oE 'mInputShown=(true|false)' | head -1)"; for n in $(seq 16); do adb shell input keyevent 67; done; adb shell input text "Wren"; sleep 4; shot 3-keyboard; [ -n "$(adb shell pidof $P)" ] || { echo "== the app is gone"; adb logcat -d -b all | grep -aE "Killing .*|has died|am_kill|am_proc_died|am_crash|Fatal signal|F DEBUG|WebViewUpdate|installPackage|lowmemorykiller|Force stopping" | tail -45 | cut -c1-260; adb shell dumpsys activity exit-info $P | head -40; }; adb shell input keyevent BACK; sleep 5; shot 3-after
at 1972 982 1972 982; sleep 30; shot 4-story
for n in 1 2 3 4; do at 2166 74 2166 74; sleep 14; shot 4-skip$n; done; sleep 20; shot 5-play; adb get-state || { echo "the emulator itself is gone"; dmesg 2>/dev/null | tail -3; exit 1; }
echo "== photo"; at 1940 94 1940 94; sleep 5; at 1796 457 1796 457; sleep 6; shot 6-pause; tap "Photo mode" || at 1568 482 1568 482; sleep 8; shot 6-photo; at 1362 921 1362 921; sleep 9; shot 6-taken; at 599 945 599 945; sleep 10; shot 6-saved; adb shell ls -l /sdcard/Pictures/Everwyn 2>&1 | tail -3
adb logcat -d | grep -oE "everwyn tap: [^\"]*" | head -60
adb shell dumpsys vibrator_manager 2>/dev/null | grep -m3 everwyn; [ "$1" -ge 30 ] || true
errors
echo "== the page engine dies"; adb root >/dev/null 2>&1; sleep 5; adb wait-for-device; a=$(adb shell pidof $P); r=$(adb shell ps -A | grep -E "sandboxed_process" | awk '{print $2}' | xargs); echo "app $a, engine ${r:-none}"; [ -n "$r" ] && adb shell kill -9 $r; title 45; echo "app after: $(adb shell pidof $P)"; shot 7-engine
adb shell input keyevent BACK; sleep 6; echo "after back: $(adb shell pidof $P)"
adb logcat -d | grep -E "FATAL" | tail -4; adb logcat -d | grep -o "everwyn line: [^\"]*" | sort | uniq -c
if [ "$2" = update ]; then
  # An older app fetches what changed by itself and shows it the next time it opens.
  echo "== update by itself"; adb uninstall $P; [ -s old.apk ] && adb install old.apk || echo "no older app to try"; adb shell dumpsys package $P | grep -m1 versionName
  for n in 1 2 3 4; do adb logcat -c; adb shell am start -W -n $P/.MainActivity --ez test true | grep Status; sleep 110; words; v=$(adb logcat -d | grep -o "everwyn version [0-9.]*" | tail -1); echo "try $n: $v"; shot 8-self; [ -n "$v" ] && [ "${v##* }" != "$(cat old.txt 2>/dev/null)" ] && break; adb shell am force-stop $P; sleep 3; done
  adb logcat -d | grep -E "FATAL" | tail -4
fi
if [ "$2" = play ] && [ -s play.apk ]; then
  echo "== the version for Google Play"; adb uninstall $P; C=id.web.channeliyan.everwyn; P=com.kagetsunegames.everwyn; adb install play.apk; adb shell dumpsys package $P | grep -E "versionName|VIBRATE: granted" | head -2
  adb logcat -c; adb shell am start -W -n $P/$C.MainActivity --ez test true | grep -E "Status|TotalTime"; title; shot 9-play
  press "Settings"; sleep 5; words 30; shot 9-settings; adb shell input keyevent BACK; sleep 3; press "The Veil Atelier"; sleep 8; words 30; shot 9-shop; echo "still running: $(adb shell pidof $P)"; errors
fi
