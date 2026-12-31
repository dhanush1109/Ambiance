"""Joins takes into one film of 60 pictures a second.

    python join.py film.mp4 a:3:1.75 b:3:0.6 c:1        each is name:speed[:from[:to]], in seconds of the take <name>.mp4
"""
import cv2, sys, bisect
out=sys.argv[1]; FPS=60
w=None; n=0
for a in sys.argv[2:]:
    f=a.split(':'); speed=float(f[1]); t0=float(f[2]) if len(f)>2 and f[2] else 0; t1=float(f[3]) if len(f)>3 and f[3] else 1e9
    c=cv2.VideoCapture(f[0]+'.mp4'); size=(int(c.get(3)),int(c.get(4)))
    if w is None:
        w=cv2.VideoWriter(out, cv2.CAP_MSMF, cv2.VideoWriter_fourcc(*'H264'), FPS, size)
        print('writer', w.isOpened(), size)
    ok,cur=c.read(); at=c.get(cv2.CAP_PROP_POS_MSEC)/1000
    ok2,nxt=c.read(); atn=c.get(cv2.CAP_PROP_POS_MSEC)/1000 if ok2 else 1e9
    k=0
    while True:
        want=t0+k*speed/FPS
        if want>t1: break
        while ok2 and atn<=want:
            cur,at=nxt,atn; ok2,nxt=c.read(); atn=c.get(cv2.CAP_PROP_POS_MSEC)/1000 if ok2 else 1e9
        if not ok2 and want>at+1.2*speed/FPS*6: break
        w.write(cur); k+=1; n+=1
    print(f[0],'pictures',k,'=',round(k/FPS,1),'s')
w.release(); print('film',round(n/FPS,1),'s')
