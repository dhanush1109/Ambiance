#!/bin/sh
# sh gps.sh: the emulator's GPS drives north at 60 km/h while TripMeterTest runs in it (a car that shares no speed)
export MSYS_NO_PATHCONV=1; A="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe -s emulator-5554"; P=com.ambiance.hycross
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do $A shell pm grant $P android.permission.$p; done; $A shell settings put secure location_mode 3
# Android gives GPS only to an app in front, so Ambiance is opened while the test runs. In the car Android Auto has to pass
# that right on: an L in  dumpsys activity processes com.ambiance.hycross | grep curCapability
( sleep 4; $A shell am start -n $P/com.ambiance.hycross.ClassicActivity >/dev/null ) &
( i=0; while [ $i -lt 45 ]; do $A emu geo fix 10.0 "$(awk "BEGIN{printf \"%.6f\", 50.0 + $i * 0.00015}")" 10 9 32.4 >/dev/null; i=$((i+1)); sleep 0.93; done ) & g=$!
$A shell am instrument -w -e class $P.car.TripMeterTest $P.test/androidx.test.runner.AndroidJUnitRunner | grep -vE "^$|INSTRUMENTATION_CODE"
kill $g 2>/dev/null; $A logcat -d -s TripMeterTest:I AmbianceTrip:I | tail -6 | cut -c1-330
