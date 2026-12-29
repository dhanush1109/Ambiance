@echo off
title Car check
cd /d "%~dp0"
".venv\Scripts\python.exe" -B "tools\car-check.py" %*
pause
