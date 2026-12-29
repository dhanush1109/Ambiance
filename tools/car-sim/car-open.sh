#!/bin/sh
# sh car-open.sh: opens "Ambiance test" on the simulated car screen (its place in the app list, 1280x720)
cd "$(dirname "$0")"; echo "keycode home" >> cmd.txt; sleep 2; echo "tap 1240 676" >> cmd.txt; sleep 2.5; echo "tap ${1:-538} ${2:-226}" >> cmd.txt; sleep ${3:-8}
