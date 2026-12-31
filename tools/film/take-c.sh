#!/system/bin/sh
P=com.ambiance.hycross
t() { input tap $1 $2; sleep $3; }
s() { input swipe $1 $2 $3 $4 $5; sleep $6; }
sleep 0.6
t 414 1202 6.0
t 169 2266 8.0
