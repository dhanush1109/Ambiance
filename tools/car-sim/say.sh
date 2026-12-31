#!/bin/sh
# sh say.sh <file.wav>: what the desk test app will "hear" next (16 kHz, one channel)
A="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe -s ${SERIAL:?set SERIAL to the phone, see adb devices}"
W="$(cygpath -w "$1")"; export MSYS_NO_PATHCONV=1; $A push "$W" /data/local/tmp/say.wav >/dev/null; $A shell "chmod 644 /data/local/tmp/say.wav; run-as com.ambiance.hycross.desk mkdir -p files; run-as com.ambiance.hycross.desk cp /data/local/tmp/say.wav files/say.wav; rm /data/local/tmp/say.wav; run-as com.ambiance.hycross.desk ls -la files/say.wav"
