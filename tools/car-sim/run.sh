#!/bin/sh
# sh run.sh [scenario ...]: waits for the emulator, runs drive.mjs, then shows the light link's own log
cd "$(dirname "$0")"
A="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
$A -s emulator-5554 get-state >/dev/null 2>&1 || { echo "no emulator"; exit 1; }
$A -s emulator-5554 logcat -c
timeout ${LIMIT:-100} node drive.mjs "$@"
$A -s emulator-5554 logcat -d 2>/dev/null | grep -E "AmbianceLights|FATAL|AndroidRuntime: (java|kotlin)" | tail -${LINES_:-14} | cut -c1-170
