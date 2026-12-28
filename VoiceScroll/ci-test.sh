#!/usr/bin/env bash
# Δοκιμή σε εικονικό κινητό: μηχανή + οθόνες + υπηρεσία μικροφώνου, και έλεγχος για κρασαρίσματα
set -x
mkdir -p screens
which convert || (sudo apt-get update -qq; sudo apt-get install -y -qq imagemagick)
A=gr.gkoustis.voicescroll
gradle :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon || exit 1
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
shot() { adb exec-out screencap -p > "screens/$1.png"; }
adb logcat -c
adb shell am start -W -n $A/.MainActivity; sleep 4; shot 1-mic
adb shell pm grant $A android.permission.RECORD_AUDIO
adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity; sleep 8; shot 2-learn
adb shell am instrument -w $A.test/androidx.test.runner.AndroidJUnitRunner | tee screens/test.txt
adb shell am start -W -n $A/.MainActivity; sleep 4; shot 3-access
adb shell settings put secure enabled_accessibility_services $A/$A.ScrollService
adb shell settings put secure accessibility_enabled 1
sleep 3; adb shell am force-stop $A
adb shell settings put secure enabled_accessibility_services $A/$A.ScrollService; sleep 2
adb shell am start -W -n $A/.MainActivity; sleep 4; shot 4-main
XY='160 180' # το κουμπί «Ξεκίνα» στην οθόνη 320x640 του εικονικού κινητού
adb shell input tap $XY; sleep 5; shot 5-listening
adb shell am start -W -n $A/.MainActivity; sleep 3; adb shell input swipe 160 500 160 100; sleep 2; shot 6-bottom
adb shell dumpsys activity services $A | grep -E "isForeground|ServiceRecord" | tee screens/services.txt
adb logcat -d | grep -E "VS_TEST|FATAL EXCEPTION|AndroidRuntime|$A" | tail -80 | tee screens/log.txt
python3 - <<'P'
# Οι οθόνες και ως κείμενο στο log
import subprocess,base64,glob
subprocess.run('convert screens/*.png -resize 100% +append -quality 60 all.jpg',shell=True)
b=base64.b64encode(open('all.jpg','rb').read()).decode()
for i in range(0,len(b),3000): print('IMG:'+b[i:i+3000])
P
grep -q "^OK (" screens/test.txt || exit 1
grep -q "isForeground=true" screens/services.txt || exit 1
! grep -q "FATAL EXCEPTION" screens/log.txt
