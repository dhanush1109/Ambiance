#!/bin/sh
# sh laptop-box.sh [option ...]: (re)starts laptop-box.py in the background
cd "$(dirname "$0")"
powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='python.exe'\" | Where-Object { \$_.CommandLine -like '*laptop-box.py*' } | ForEach-Object { Stop-Process -Id \$_.ProcessId -Force }"
nohup ../../.venv/Scripts/python.exe -B laptop-box.py "$@" > box.err 2>&1 &
for i in 1 2 3 4 5 6 7 8; do sleep 1; grep -q STARTED box.log 2>/dev/null && break; done
tail -2 box.log; cat box.err
