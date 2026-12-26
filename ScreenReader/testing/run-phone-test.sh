#!/bin/bash
# Runs ZYLENA on an emulator with the practice lesson (built like Sabbath School) and checks that the
# paragraph being read is always fully visible and outlined. Called by the GitHub workflow.
set -u
ROOT="${GITHUB_WORKSPACE:-$(pwd)}"
OUT="$ROOT/phone-test-out"
mkdir -p "$OUT/shots"
ZAPK=$(ls "$ROOT"/zylena-apk/*.apk | head -1)
MAPK="$ROOT/ScreenReader/testing/mockapp/app/build/outputs/apk/debug/app-debug.apk"
Z=com.zylena.screenreader
M=com.zylena.mocklesson

adb wait-for-device
echo "Android $(adb shell getprop ro.build.version.release), $(adb shell wm size), $(adb shell wm density)"
# Gesture navigation and normal animations, like a real phone.
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural || true
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
# A slow virtual phone sometimes says "System UI isn't responding"; that box would be read instead of the lesson.
adb shell settings put global hide_error_dialogs 1 || true
# The screen never goes off by itself: ZYLENA hides its button on a locked phone, and the taps would hit nothing.
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 1800000 || true
# Let the phone finish starting up before anything is measured.
sleep 20

adb install -r -g "$ZAPK"
adb install -r "$MAPK"

# Test mode: speech is timed instead of spoken (the emulator has no voice), and the log goes to logcat.
printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" '<map>' \
  '    <boolean name="test_mode" value="true" />' '</map>' > "$OUT/prefs.xml"
adb push "$OUT/prefs.xml" /data/local/tmp/zylena_reader.xml
adb shell "run-as $Z mkdir -p shared_prefs"
adb shell "cat /data/local/tmp/zylena_reader.xml | run-as $Z sh -c 'cat > shared_prefs/zylena_reader.xml'"
adb shell "run-as $Z cat shared_prefs/zylena_reader.xml"

# A bigger log buffer: under load Android dropped lines (a paragraph's start went missing and the check misread it).
adb logcat -G 16M || true
adb logcat -c
adb shell "run-as $Z rm -f files/test-log.txt" || true
adb logcat -v epoch ZYLENA:I MOCK:I '*:S' > "$OUT/logcat.txt" &
LOGCAT=$!

adb shell am start -W -n $M/.MainActivity
sleep 3
adb shell settings put secure enabled_accessibility_services $Z/$Z.ReaderService
adb shell settings put secure accessibility_enabled 1

LOGF="$OUT/logcat.txt" # the log being watched
lines() { wc -l < "$LOGF"; }
focus() { adb shell dumpsys window | grep -m1 mCurrentFocus; }
# When a tap gets no answer: what ZYLENA did last ($1: its log), whether the phone is locked or asleep, and the windows on top.
why_no_answer() {
  echo "  ZYLENA's last lines:"; tail -25 "$1" | sed 's/^/    /'
  echo "  the phone:"; adb shell dumpsys power 2>/dev/null | grep -E "mWakefulness=" | head -2 | sed 's/^/    /'
  adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp|mDreamingLockscreen|isKeyguardShowing|KeyguardShowing" | head -8 | sed 's/^/    /'
  echo "  windows on top:"; adb shell dumpsys window windows 2>/dev/null | grep -E "Window #|mFrame=|mViewVisibility|touchable" | head -40 | sed 's/^/    /'
}
# Makes sure the practice lesson is what's on screen (no system box or other app in front).
ensure_front() {
  for k in 1 2 3 4 5 6; do
    if focus | grep -q "$M"; then return 0; fi
    echo "not in front yet: $(focus)"
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
    if focus | grep -qi "not responding\|Application Error"; then adb shell input keyevent KEYCODE_BACK; fi
    sleep 2
    adb shell am start -n $M/.MainActivity > /dev/null 2>&1 || true
    sleep 3
  done
  echo "the practice lesson never came to the front: $(focus)"
}
after() { tail -n +"$(($2 + 1))" "$LOGF" | grep -c -- "$1"; }
shot() { adb exec-out screencap -p > "$OUT/shots/$1.png" 2>/dev/null || true; }
mark() { adb shell log -t MOCK "$1"; sleep 1; }

# Waits for a log line (after line $3), taking a screenshot every few seconds meanwhile.
watch_until() {
  local pat="$1" secs="$2" from="$3" name="$4" n=0 start
  start=$(date +%s)
  while (( $(date +%s) - start < secs )); do
    if (( $(after "$pat" "$from") > 0 )); then return 0; fi
    shot "$name-$(printf %03d $n)"
    n=$((n + 1))
    sleep 3
  done
  echo "timed out waiting for: $pat"
  return 1
}

watch_until "TEST button at" 60 0 start || true
POS=$(grep -o "TEST button at [0-9]*,[0-9]*" "$OUT/logcat.txt" | tail -1 | awk '{print $4}')
if [ -z "$POS" ]; then
  echo "ZYLENA's floating button never showed up"
  kill $LOGCAT
  cat "$OUT/logcat.txt" | tail -50
  exit 1
fi
BX=${POS%,*}
BY=${POS#*,}
echo "floating button at $BX,$BY"
tap() { adb shell input tap "$BX" "$BY"; }
# Where a shortcut is in the menu the button opens ("fan play at x,y"), logged after line $2; empty if not there.
fan_at() { tail -n +"$(($2 + 1))" "$LOGF" | grep -o "TEST fan $1 at [0-9]*,[0-9]*" | tail -1 | awk '{print $5}'; }
# Taps the button to open its menu, then "Read this screen" (read) or "Stop" (stop), until ZYLENA logs it
# (a tap can land while the phone is busy).
press() {
  local want="$1" item from n w at
  item=$([ "$want" = read ] && echo play || echo stop)
  for n in 0 1 2 3; do
    from=$(lines)
    adb shell input tap "$BX" "$((BY + (n % 2 == 0 ? 0 : 40) * (n > 1 ? -1 : 1)))"
    at=""
    for ((w = 0; w < 6; w++)); do
      sleep 1
      at=$(fan_at "$item" "$from")
      [ -n "$at" ] && break
    done
    if [ -n "$at" ]; then
      adb shell input tap "${at%,*}" "${at#*,}"
      for ((w = 0; w < 6; w++)); do
        sleep 1
        if (( $(after "button: $want" "$from") > 0 )); then return 0; fi
      done
    elif (( $(after "shortcuts opened" "$from") > 0 )); then
      adb shell input tap "$BX" "$BY" # the menu opened without it (reading had just ended or begun): closed again
      sleep 1
    fi
    echo "the tap didn't reach ZYLENA's button, trying again"
    ensure_front
  done
  echo "ZYLENA's button never answered"
  why_no_answer "$LOGF"
}
# Starts reading; if the lesson wasn't really in front yet (a slow first start), the scan stops at once: try again.
start_reading() {
  local from n w
  for n in 0 1 2; do
    from=$(lines)
    press read
    for ((w = 0; w < 10; w++)); do
      sleep 1
      if (( $(after "another app or screen came up" "$from") > 0 )); then break; fi
    done
    if (( $(after "another app or screen came up" "$from") == 0 )); then return 0; fi
    echo "the scan stopped at once (the lesson wasn't in front), starting again"
    sleep 3
    ensure_front
  done
}

echo "== Scenario 1: the whole lesson, from the first page to the end"
ensure_front
mark "scenario 1"
FROM=$(lines)
start_reading
watch_until "whole page: the end" 900 "$FROM" s1 || true
sleep 2

echo "== Scenario 2: start at the bottom of Sunday's page, stop after a few paragraphs, then go on"
adb shell am start -S -W -n $M/.MainActivity --ei page 1 --ez bottom true
sleep 4
ensure_front
mark "scenario 2 until stop"
FROM=$(lines)
press read
for ((i = 0; i < 300; i++)); do
  (( $(after "TEST reading line" "$FROM") >= 5 )) && break
  (( i % 3 == 0 )) && shot "s2-$(printf %03d $i)"
  sleep 1
done
sleep 2
shot s2-stopping
press stop
sleep 3
ensure_front
mark "scenario 2 resume"
FROM=$(lines)
press read
watch_until "whole page: the end" 900 "$FROM" s2r || true
sleep 2

kill $LOGCAT
# ZYLENA's own copy of its log has every line (logcat can drop some under load): use it for ZYLENA's lines.
adb shell "run-as $Z cat files/test-log.txt" > "$OUT/zylena.txt" || true
python3 "$ROOT/ScreenReader/testing/check_reading.py" "$OUT/logcat.txt" "$OUT/zylena.txt" > "$OUT/report.txt"
RESULT=$?
cat "$OUT/report.txt"

# Scenario 3: "Read from here": tap the button, tap "Read from here", touch a paragraph in the middle of the screen;
# reading must start at that paragraph.
read_from_here() {
  local size W H HERE HX HY from n
  size=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1)
  W=${size%x*}; H=${size#*x}; W=${W:-1080}; H=${H:-2400}
  adb shell am start -S -W -n $M/.MainActivity --ei page 1 > /dev/null 2>&1
  sleep 4
  ensure_front
  adb logcat -c
  adb logcat -v epoch ZYLENA:I MOCK:I '*:S' > "$OUT/here.txt" &
  local HL=$!
  for n in 0 1 2; do
    adb shell input tap "$BX" "$BY"
    for ((w = 0; w < 8; w++)); do
      sleep 1
      HERE=$(grep -o "TEST fan here at [0-9]*,[0-9]*" "$OUT/here.txt" | tail -1 | awk '{print $5}')
      [ -n "$HERE" ] && break 2
    done
  done
  if [ -z "$HERE" ]; then
    kill $HL
    echo "read from here: FAIL (the menu with Read from here never opened)"
    return 1
  fi
  HX=${HERE%,*}; HY=${HERE#*,}
  echo "read from here: menu item at $HX,$HY"
  adb shell input tap "$HX" "$HY"
  sleep 2
  shot here-picking
  adb shell input tap $((W / 2)) $((H / 2))
  sleep 1
  shot here-touched
  for ((w = 0; w < 180; w++)); do
    if grep -q "read from here: starting at line" "$OUT/here.txt"; then break; fi
    sleep 1
  done
  sleep 3
  shot here-reading
  kill $HL
  grep "read from here" "$OUT/here.txt" | sed 's/^/  /'
  local touched started
  touched=$(grep -o "read from here: touched .*" "$OUT/here.txt" | tail -1 | sed 's/^.*paragraph at [^ ]*: //')
  started=$(grep -o "read from here: starting at line [0-9]*: .*" "$OUT/here.txt" | tail -1 | sed 's/^read from here: starting at line [0-9]*: //')
  if [ -z "$started" ]; then
    echo "read from here: FAIL (reading did not start at the paragraph touched)"
    return 1
  fi
  # The paragraph read first is the one touched (the log shows the first words of each).
  if [ "${touched:0:20}" != "${started:0:20}" ]; then
    echo "read from here: FAIL (touched \"$touched\" but started at \"$started\")"
    return 1
  fi
  echo "read from here: PASS"
  return 0
}
if ! read_from_here; then RESULT=1; fi

# "That was wrong" while reading: the sentence being said is saved on the fault list.
that_was_wrong() {
  local WR n w
  adb logcat -c
  adb logcat -v epoch ZYLENA:I '*:S' > "$OUT/wrong.txt" &
  local WL=$!
  for n in 0 1 2; do
    # Tapped again only if the menu did not open: a second tap on an open menu closed it, and the row's place
    # (logged late, under load) was then tapped on nothing.
    grep -q "shortcuts opened" "$OUT/wrong.txt" || adb shell input tap "$BX" "$BY"
    for ((w = 0; w < 8; w++)); do
      sleep 1
      WR=$(grep -o "TEST fan wrong at [0-9]*,[0-9]*" "$OUT/wrong.txt" | tail -1 | awk '{print $5}')
      [ -n "$WR" ] && break 2
    done
  done
  if [ -z "$WR" ]; then
    kill $WL
    echo "that was wrong: FAIL (the menu with That was wrong never opened)"
    why_no_answer "$OUT/wrong.txt"
    shot wrong-no-menu
    return 1
  fi
  # The tap can be lost while ZYLENA moves the page into place for the paragraph just started (its own swipe takes
  # the touch): it has failed that way now and then since the start. So: a short wait first, and if the tap did
  # nothing, the row is tapped once more, as a person would.
  local tries
  for tries in 1 2; do
    sleep 1
    adb shell input tap "${WR%,*}" "${WR#*,}"
    sleep 2
    grep -q "shortcut: wrong\|fault marked: that was wrong" "$OUT/wrong.txt" && break
    adb shell "run-as $Z cat files/faults.txt" 2>/dev/null | grep -q "YOU MARKED: that was wrong" && break
    [ $tries = 2 ] && break
    echo "that was wrong: the tap did nothing, tapping the row once more"
    # (Opened again first if it closed; a tap on the button while it is open would close it.)
    if grep -q "shortcuts closed\|button: " <(tail -5 "$OUT/wrong.txt"); then
      adb shell input tap "$BX" "$BY"
      sleep 2
      WR=$(grep -o "TEST fan wrong at [0-9]*,[0-9]*" "$OUT/wrong.txt" | tail -1 | awk '{print $5}')
    fi
  done
  shot wrong-card
  kill $WL
  grep "fault" "$OUT/wrong.txt" | sed 's/^/  /'
  # (Under load logcat drops lines: the fault list itself is looked at too.)
  if ! grep -q "fault marked: that was wrong" "$OUT/wrong.txt" \
      && ! adb shell "run-as $Z cat files/faults.txt" 2>/dev/null | grep -q "YOU MARKED: that was wrong"; then
    echo "that was wrong: FAIL (no fault was saved; tapped $WR)"
    grep -E "shortcuts|shortcut:|fan |button" "$OUT/wrong.txt" | tail -12 | sed 's/^/  /'
    echo "  ZYLENA's last lines:"; tail -25 "$OUT/wrong.txt" | sed 's/^/    /'
    echo "  windows on top:"; adb shell dumpsys window windows 2>/dev/null | grep -E "Window #|mFrame=|touchable" | head -24 | sed 's/^/    /'
    return 1
  fi
  echo "that was wrong: PASS"
  return 0
}
if ! that_was_wrong; then RESULT=1; fi
adb logcat -c
adb logcat -v epoch ZYLENA:I '*:S' > "$OUT/end.txt" &
ENDL=$!
LOGF="$OUT/end.txt"
press stop
kill $ENDL
sleep 2

# "Show translation": the lesson's paragraphs are covered by their Tagalog, the boxes move with the page when it scrolls,
# and "Hide translation" takes them away. With no translator answering (the virtual phone offline), only on and off count.
show_translation() {
  local TL at n w size W H before after_y
  adb logcat -c
  adb logcat -v epoch ZYLENA:I '*:S' > "$OUT/showtr.txt" &
  TL=$!
  # Taps a shortcut by its name in the menu ("showtr", "fix").
  open_item() {
    for n in 0 1 2; do
      local from
      from=$(grep -c "" "$OUT/showtr.txt")
      adb shell input tap "$BX" "$BY"
      for ((w = 0; w < 8; w++)); do
        sleep 1
        at=$(tail -n +"$((from + 1))" "$OUT/showtr.txt" | grep -o "TEST fan $1 at [0-9]*,[0-9]*" | tail -1 | awk '{print $5}')
        [ -n "$at" ] && { adb shell input tap "${at%,*}" "${at#*,}"; return 0; }
      done
    done
    return 1
  }
  open_showtr() {
    for n in 0 1 2; do
      local from
      from=$(grep -c "" "$OUT/showtr.txt")
      adb shell input tap "$BX" "$BY"
      for ((w = 0; w < 8; w++)); do
        sleep 1
        at=$(tail -n +"$((from + 1))" "$OUT/showtr.txt" | grep -o "TEST fan showtr at [0-9]*,[0-9]*" | tail -1 | awk '{print $5}')
        [ -n "$at" ] && { adb shell input tap "${at%,*}" "${at#*,}"; return 0; }
      done
    done
    return 1
  }
  if ! open_showtr; then
    kill $TL
    echo "show translation: FAIL (no Show translation in the menu)"
    return 1
  fi
  for ((w = 0; w < 45; w++)); do
    grep -q "TEST translation boxes [1-9]" "$OUT/showtr.txt" && break
    grep -q "show translation: could not translate" "$OUT/showtr.txt" && (( w > 20 )) && break
    sleep 1
  done
  sleep 2
  shot showtr-on
  local ok=1
  if ! grep -q "show translation: on" "$OUT/showtr.txt"; then
    echo "show translation: FAIL (it never came on)"
    ok=0
  elif grep -q "TEST translation boxes [1-9]" "$OUT/showtr.txt"; then
    before=$(grep -o "TEST translation boxes [0-9]*, top one at y -*[0-9]*" "$OUT/showtr.txt" | tail -1)
    size=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1)
    W=${size%x*}; H=${size#*x}; W=${W:-1080}; H=${H:-2400}
    adb shell input swipe $((W / 3)) $((H * 2 / 3)) $((W / 3)) $((H / 3)) 500
    sleep 3
    shot showtr-scrolled
    after_y=$(grep -o "TEST translation boxes [0-9]*, top one at y -*[0-9]*" "$OUT/showtr.txt" | tail -1)
    echo "  before scrolling: $before"
    echo "  after scrolling:  $after_y"
    # (This version logs only the count and the top box, which is the title bar and stays put, so moving can't be proven
    # from the log: noted, not failed. The screenshots showtr-on and showtr-scrolled show it.)
    if [ "$before" = "$after_y" ]; then echo "  (the log can't show whether the boxes moved: see the screenshots)"; fi
  else
    echo "  (no translator answered on the virtual phone: the boxes could not be checked)"
  fi
  # Fix a word takes the shown translation away while it is open, and it comes back once Fix a word is closed.
  if grep -q "show translation: on" "$OUT/showtr.txt"; then
    local ons
    ons=$(grep -c "show translation: on" "$OUT/showtr.txt")
    if open_item fix; then
      sleep 3
      shot showtr-fixing
      if adb shell dumpsys window | grep -m1 mCurrentFocus | grep -q FixActivity; then
        if ! grep -q "show translation: paused while a word is fixed" "$OUT/showtr.txt"; then
          echo "show translation: FAIL (it stayed on over Fix a word)"
          ok=0
        fi
        adb shell input keyevent KEYCODE_BACK
        for ((w = 0; w < 10; w++)); do
          (( $(grep -c "show translation: on" "$OUT/showtr.txt") > ons )) && break
          sleep 1
        done
        shot showtr-after-fix
        if (( $(grep -c "show translation: on" "$OUT/showtr.txt") <= ons )); then
          echo "show translation: FAIL (it did not come back after Fix a word)"
          ok=0
        else
          echo "  Fix a word: the translation went away and came back"
        fi
      else
        echo "  (Fix a word did not open here: nothing read yet on this page)"
      fi
    else
      echo "  (no Fix a word in the menu)"
    fi
  fi
  if ! open_showtr; then
    echo "show translation: FAIL (Hide translation never answered)"
    ok=0
  fi
  sleep 2
  shot showtr-off
  kill $TL
  grep "show translation\|translation boxes" "$OUT/showtr.txt" | sed 's/^/  /' | head -20
  if ! grep -q "show translation: off" "$OUT/showtr.txt"; then
    echo "show translation: FAIL (it never went off)"
    ok=0
  fi
  [ $ok = 1 ] && echo "show translation: PASS"
  [ $ok = 1 ]
}
if ! show_translation; then RESULT=1; fi

# Save audio's .m4a: the phone's encoder must keep all of the sound (one phone's kept a quarter and the file came out chopped).
aac_check() {
  local w
  adb logcat -c
  adb logcat -v epoch ZYLENA:I '*:S' > "$OUT/aac.txt" &
  local AL=$!
  adb shell am start -W -n $Z/.MainActivity --activity-clear-top --activity-single-top --ez aac_test true > /dev/null 2>&1
  for ((w = 0; w < 60; w++)); do
    grep -q "TEST aac test:" "$OUT/aac.txt" && break
    sleep 1
  done
  kill $AL
  grep "TEST aac test:" "$OUT/aac.txt" | sed 's/^/  /'
  if grep "TEST aac test:" "$OUT/aac.txt" | grep -q "FAIL" || ! grep -q "TEST aac test:" "$OUT/aac.txt"; then
    echo "save audio encoder: FAIL"
    return 1
  fi
  echo "save audio encoder: PASS"
  return 0
}
if ! aac_check; then RESULT=1; fi

# "Words to fix": a suggested word opens its ways, a way tapped is heard, and "Use this" saves it and clears the sentence.
words_to_fix() {
  local step at n
  adb logcat -c
  adb logcat -v epoch ZYLENA:I '*:S' > "$OUT/words.txt" &
  local WL=$!
  adb shell am start -W -n $Z/.MainActivity --activity-clear-top --activity-single-top --ez words_test true > /dev/null 2>&1
  sleep 5
  for step in "isinasamo  " "i-si-na-sa-mo" "Use this"; do
    at=""
    for n in 1 2 3 4; do
      adb shell uiautomator dump /sdcard/words.xml > /dev/null 2>&1
      adb shell cat /sdcard/words.xml > "$OUT/words.xml" 2>/dev/null
      at=$(python3 - "$OUT/words.xml" "$step" <<'PY'
import re, sys
s = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s):
    if sys.argv[2] in m.group(1) and not m.group(1).startswith("\u201c"):
        print((int(m.group(2)) + int(m.group(4))) // 2, (int(m.group(3)) + int(m.group(5))) // 2)
        break
PY
)
      [ -n "$at" ] && break
      sleep 2
    done
    if [ -z "$at" ]; then
      kill $WL
      shot words-missing
      echo "words to fix: FAIL (\"$step\" is not on the screen)"
      return 1
    fi
    adb shell input tap $at
    sleep 2
    shot "words-$(echo "$step" | tr -cd 'a-zA-Z')"
  done
  sleep 1
  kill $WL
  grep -E "try:|fix:" "$OUT/words.txt" | sed 's/^/  /'
  if ! grep -q 'try: "i-si-na-sa-mo" (Bible voice)' "$OUT/words.txt" || ! grep -q 'fix: "isinasamo" is said "i-si-na-sa-mo"' "$OUT/words.txt"; then
    echo "words to fix: FAIL (the way was not heard or not saved)"
    return 1
  fi
  echo "words to fix: PASS"
}
if ! words_to_fix; then RESULT=1; fi

# ZYLENA's own screens, photographed so their look can be checked on a phone (shots/app-*.png). Never changes the result.
app_screens() {
  local size W H
  size=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1)
  W=${size%x*}; H=${size#*x}; W=${W:-1080}; H=${H:-2400}
  for t in 0 1 2 3 4; do
    adb shell am start -W -n $Z/.MainActivity --activity-clear-top --activity-single-top --ei tab $t > /dev/null 2>&1
    sleep 3
    shot "app-$t-top"
    adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 600
    sleep 2
    shot "app-$t-down"
  done
  # The player card while reading (the sample, timed as everything is in the test).
  adb shell am start -W -n $Z/.MainActivity --activity-clear-top --activity-single-top --ei tab 0 --ez play_sample true > /dev/null 2>&1
  sleep 1
  shot "app-0-reading"
}
( app_screens ) || true

exit $RESULT
