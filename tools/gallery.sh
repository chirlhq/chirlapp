#!/bin/zsh
# Saves a picture of every screen, from made-up data, on the test emulator.
# usage: tools/gallery.sh OUTFOLDER [look: -dark -black -wallpaper] [only: Activity,Calls]
set -e
cd "$(dirname "$0")/.."
ADB=${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb
ON=${CHIRL_EMULATOR:-emulator-5580}
OUT=$1; LOOK=$2; ONLY=$3
APP=app.chirl.gallery
if [[ -z $SKIP_BUILD ]]; then
  ./gradlew -Pgallery :app:assembleDebug :app:assembleDebugAndroidTest --console=plain -q 2>&1 | grep -E '^e:|FAILED|wrong' && exit 1
  $ADB -s $ON install -r -t -g app/build/outputs/apk/debug/app-debug.apk >/dev/null
  $ADB -s $ON install -r -t -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null
fi
$ADB -s $ON shell rm -rf /sdcard/Android/data/$APP/files/gallery
args=(-e class ${CLASS:-app.chirl.GalleryTest})
[[ -n $LOOK ]] && args+=(-e look "$LOOK")
[[ -n $ONLY ]] && args+=(-e only "$ONLY")
$ADB -s $ON shell am instrument --no-hidden-api-checks -w $args $APP.test/androidx.test.runner.AndroidJUnitRunner | tail -25
mkdir -p $OUT
$ADB -s $ON pull /sdcard/Android/data/$APP/files/gallery/. $OUT 2>&1 | tail -1
