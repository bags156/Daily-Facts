#!/usr/bin/env bash
# Run by .github/workflows/screenshots.yml inside a booted emulator: installs the debug APK,
# captures first run, then every tab on sample data (debug builds only), light and dark.
set -uo pipefail

PKG=io.github.bags156.dailyfacts
OUT=shots
mkdir -p "$OUT"

adb shell settings put system screen_off_timeout 1800000 || true
adb shell svc power stayon true || true
adb shell wm dismiss-keyguard || true
adb shell settings put global hide_error_dialogs 1 || true
sleep 20
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb logcat -c || true

shoot() {
  sleep "${2:-3}"
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "captured $1"
}

scroll_down() {
  adb shell input swipe 540 1900 540 700 600
}

launch() {
  adb shell am force-stop "$PKG"
  adb shell am start -W -n "$PKG/.MainActivity" "$@" > /dev/null
}

# 1. first run: lands on the plan
adb shell pm clear "$PKG" > /dev/null
launch
shoot 00-first-run 5
scroll_down; shoot 00-first-run-2 2

# 2. a meal reminder, as it appears in the notification shade
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
launch --es demo 1 --es tab today --es remind d
sleep 10
adb shell cmd statusbar expand-notifications || true
shoot 06-reminder 3
adb shell cmd statusbar collapse || true

# 3. restaurant menus shared from the browser (real pages, read on the emulator)
share() {
  adb shell am force-stop "$PKG"
  adb shell am start -W -n "$PKG/.MainActivity" -a android.intent.action.SEND -t text/plain \
    --es android.intent.extra.TEXT "$1" --es demo 1 "${@:2}" > /dev/null
}
share "https://wrightsbbq.com/" --es dish "woopig"
sleep 50
scroll_down; scroll_down; shoot 08-dish 2
scroll_down; shoot 08-dish-2 2
scroll_down; shoot 08-dish-3 2
share "https://wrightsbbq.com/"
sleep 45
scroll_down; scroll_down; shoot 07-menu-shared 2
scroll_down; shoot 07-menu-shared-2 2
# Toast's ordering pages turn away data-center addresses; this logs what the off-screen browser saw.
share "https://order.toasttab.com/online/wrights-bbq-new-location-208-ne-3rd-st"
sleep 55
scroll_down; scroll_down; shoot 07-toast 2
# typed as a sentence, without a search key: the app searches and browses by itself
launch --es demo 1 --es tab today --es food "'went to wrights bbq in Bentonville AR and got the woopig'"
sleep 120
scroll_down; scroll_down; shoot 09-restaurant-typed 2
scroll_down; shoot 09-restaurant-typed-2 2

# 4. sample data, each tab
for mode in light dark; do
  if [ "$mode" = dark ]; then adb shell cmd uimode night yes; else adb shell cmd uimode night no; fi
  sleep 2
  launch --es demo 1 --es tab today
  shoot "01-today-$mode" 14
  scroll_down; shoot "01-today-$mode-2" 2
  scroll_down; shoot "01-today-$mode-3" 2
  scroll_down; shoot "01-today-$mode-4" 2
  scroll_down; shoot "01-today-$mode-5" 2
  launch --es demo 1 --es tab health
  shoot "05-health-$mode" 14
  scroll_down; shoot "05-health-$mode-2" 2
  scroll_down; shoot "05-health-$mode-3" 2
  scroll_down; shoot "05-health-$mode-4" 2
  scroll_down; shoot "05-health-$mode-5" 2
  launch --es demo 1 --es tab progress
  shoot "02-progress-$mode" 6
  scroll_down; shoot "02-progress-$mode-2" 2
  scroll_down; shoot "02-progress-$mode-3" 2
  launch --es demo 1 --es tab meals
  shoot "10-meals-$mode" 16
  scroll_down; shoot "10-meals-$mode-2" 2
  scroll_down; shoot "10-meals-$mode-3" 2
  scroll_down; shoot "10-meals-$mode-4" 2
  launch --es demo 1 --es tab meals --es meals list
  shoot "10-meals-$mode-list" 16
  adb shell input swipe 540 700 540 1900 600; shoot "10-meals-$mode-list-2" 2
  adb shell input swipe 540 700 540 1900 600; shoot "10-meals-$mode-list-3" 2
  if [ "$mode" = light ]; then
    launch --es demo 1 --es tab meals --es meals Dinner-1
    shoot "10-meals-recipe" 16
    scroll_down; shoot "10-meals-recipe-2" 2
    scroll_down; shoot "10-meals-recipe-3" 2
    scroll_down; shoot "10-meals-recipe-4" 2
  fi
  launch --es demo 1 --es tab settings
  shoot "04-settings-$mode" 6
  scroll_down; shoot "04-settings-$mode-2" 2
  scroll_down; shoot "04-settings-$mode-3" 2
  scroll_down; shoot "04-settings-$mode-4" 2
  launch --es demo 1 --es tab plan
  shoot "03-plan-$mode" 6
  scroll_down; shoot "03-plan-$mode-2" 2
  scroll_down; shoot "03-plan-$mode-3" 2
  scroll_down; shoot "03-plan-$mode-4" 2
done
adb shell cmd uimode night no || true

adb logcat -d -v time > "$OUT/logcat-full.txt" || true
grep -E "AndroidRuntime|FATAL|DailyFacts|$PKG" "$OUT/logcat-full.txt" > "$OUT/logcat.txt" || true
rm -f "$OUT/logcat-full.txt"
echo "done"
