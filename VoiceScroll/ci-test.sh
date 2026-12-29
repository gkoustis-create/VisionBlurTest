#!/usr/bin/env bash
# Δοκιμή σε εικονικό κινητό: μηχανή + οθόνες + υπηρεσία μικροφώνου, και έλεγχος για κρασαρίσματα
set -x
mkdir -p screens
which convert || (sudo apt-get update -qq; sudo apt-get install -y -qq imagemagick)
A=gr.gkoustis.voicescroll
gradle :faketok:assembleDebug :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon || exit 1
adb install -r faketok/build/outputs/apk/debug/faketok-debug.apk || exit 1
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
shot() { adb exec-out screencap -p > "screens/$1.png"; }
el() { adb shell run-as $A sh -c "'mkdir -p files; touch files/el'"; }
en() { adb shell run-as $A rm -f files/el; }
open() { adb shell am force-stop $A; sleep 1; adb shell am start -W -n $A/.MainActivity; sleep ${1:-5}; }
access() { adb shell settings put secure enabled_accessibility_services $A/$A.ScrollService; adb shell settings put secure accessibility_enabled 1; }
# Το force-stop κλείνει την Προσβασιμότητα: ανοίγει πρώτα, μετά την ενεργοποιεί και ξαναγυρίζει στην οθόνη
main() { open 3; access; sleep 3; adb shell input keyevent 3; sleep 1; adb shell am start -W -n $A/.MainActivity; sleep ${1:-4}; }
# Το uiautomator αποσυνδέει για λίγο την Προσβασιμότητα, γι' αυτό περιμένει
# Κέντρο του στοιχείου με αυτό το κείμενο
at() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; sleep 3; adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
for n in re.findall(r'<node[^>]*>',sys.stdin.read()):
    if re.search(r'(text|content-desc)=\"'+sys.argv[1]+'\"',n):
        a,b,c,d=map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups()); print((a+c)//2,(b+d)//2); break" "$1"; }
adb shell settings put system screen_off_timeout 1800000
adb logcat -G 16M; adb logcat -c
# Όλο το ημερολόγιο σε αρχείο, γιατί το κινητό σβήνει τις παλιές γραμμές
(while true; do adb logcat -v threadtime -T 1; sleep 1; done) > screens/full.txt 2>/dev/null &
LOG=$!; trap "kill $LOG" EXIT
adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$A; sleep 4; shot 0-icon
open; shot 1-en; el; open; shot 1-el
adb shell pm grant $A android.permission.RECORD_AUDIO
open 9; shot 2-el; en; open 9; shot 2-en; sleep 8; shot 2b-en
adb shell am instrument -w $A.test/androidx.test.runner.AndroidJUnitRunner | tee screens/test.txt
open; shot 3-en; el; open; shot 3-el; en
main; shot 4-en
P=$(at 'More time'); adb shell input tap $P; sleep 1; adb shell input tap $P; sleep 1; shot 4b-en
P=$(at 'Less time'); adb shell input tap $P; adb shell input tap $P; sleep 1
adb shell input tap $(at Start); sleep 9
adb shell dumpsys activity activities | grep -m1 -E 'ResumedActivity' | tee screens/front.txt
adb shell dumpsys activity services $A | grep -E "isForeground|ServiceRecord" | tee screens/services.txt
adb shell am start -W -n $A/.MainActivity; sleep 3; shot 5-en
P=$(at 'Tok .*Scroll'); adb shell input swipe $P $P 1300; sleep 2; adb shell input tap $(at 'Δοκιμή scroll χωρίς φωνή'); sleep 1; adb shell am start -n gr.gkoustis.faketok/.Main; sleep 21; shot 8-faketok
adb shell am start -W -n $A/.MainActivity; sleep 2
P=$(at 'Tok .*Scroll'); adb shell input swipe $P $P 1300; sleep 2; adb shell input tap $(at 'Δοκιμή scroll χωρίς φωνή'); sleep 1; adb shell am start -n gr.gkoustis.faketok/.Story; sleep 21; shot 9-story
cat screens/full.txt | grep -oE 'FAKESTORY .*' | tee screens/story.txt
adb shell am start -W -n $A/.MainActivity; sleep 2
P=$(at 'Tok .*Scroll'); adb shell input swipe $P $P 1300; sleep 2; adb shell input tap $(at 'Δοκιμή scroll χωρίς φωνή'); sleep 1; adb shell am start -n gr.gkoustis.faketok/.Feed; sleep 21; shot 9b-feed
cat screens/full.txt | grep -oE 'FAKEFEED .*' | tr -d '\r' | tee screens/feed.txt
cat screens/full.txt | grep -E "FAKETOK|FAKESTORY|FAKEFEED|VS_DIAG" | tail -90
adb shell am start -W -n $A/.MainActivity; sleep 2; adb shell input tap $(at 'Turn off'); sleep 3
adb shell dumpsys activity services $A | grep -c "isForeground=true" | tee screens/off.txt
el; main; shot 6-el; adb shell input tap $(at Ξεκίνα); sleep 4; shot 6b-el; adb shell input tap $(at Κλείσιμο); sleep 2
for s in 1.3 1.6; do adb shell settings put system font_scale $s; main; shot 7-el-$s; done
adb shell input swipe 500 1600 500 400; sleep 1; shot 7-el-1.6b
adb shell settings put secure enabled_accessibility_services '""'; open; shot 7-access
cat screens/full.txt | grep -E "VS_TEST|FATAL EXCEPTION|AndroidRuntime|$A" | tail -80 | tee screens/log.txt
python3 - <<'P'
# Οι οθόνες και ως κείμενο στο log
import subprocess,base64
subprocess.run('montage screens/*.png -tile 6x -geometry 480x+8+8 -quality 72 all.jpg',shell=True)
b=base64.b64encode(open('all.jpg','rb').read()).decode()
for i in range(0,len(b),3000): print('IMG:'+b[i:i+3000])
P
cat screens/full.txt | grep -E "FAKEFEED|VS_DIAG.*ανάρτ" | tail -30
grep -q "^OK (" screens/test.txt || exit 1
grep -q "isForeground=true" screens/services.txt || exit 1
grep -q "$A" screens/front.txt || exit 1 # το κουμπί δεν ανοίγει άλλη εφαρμογή
[ "$(cat screens/off.txt)" = 0 ] || exit 1
# Μόνο δικά μας κρασαρίσματα: το SystemUI του εικονικού κινητού πέφτει μόνο του όταν αλλάζουν μαζί γράμματα και Προσβασιμότητα
if grep -A1 "FATAL EXCEPTION" screens/full.txt | grep "Process: gr.gkoustis"; then exit 1; fi
[ $(cat screens/full.txt | grep -cE 'FAKETOK (scroll|stuck)') = 1 ] || exit 1
if cat screens/full.txt | grep -q 'η εντολή περίμενε'; then exit 1; fi
cat screens/full.txt | grep -q 'FAKETOK doubletap' || exit 1
# Στο story: ένα επόμενο, μία καρδιά, μία παύση, και καμία λάθος κίνηση
[ "$(sort screens/story.txt | tr -d '\r' | xargs)" = "FAKESTORY like FAKESTORY next FAKESTORY pause FAKESTORY prev" ] || exit 1
# Στη ροή: το next σταματάει στην αρχή της επόμενης ανάρτησης και το back στην αρχή της προηγούμενης (±40 px)
awk '$3==1 && $5<=40 && $5>=-40{n=1} END{exit !n}' screens/feed.txt || exit 1
tail -1 screens/feed.txt | awk '{exit !($3==0 && $5<=40 && $5>=-40)}' || exit 1
[ $(cat screens/full.txt | grep -c 'I FAKETOK *: FAKETOK prev') = 1 ] || exit 1
