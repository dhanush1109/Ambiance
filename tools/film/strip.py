"""Lays pictures of a film side by side, to look at a movement step by step.

    python strip.py take.mp4 strip.png <from> <every> <how many> [width of each] [in a row]      seconds
"""
import cv2,sys
import numpy as np
src,out,t0,step,n,wide=sys.argv[1],sys.argv[2],float(sys.argv[3]),float(sys.argv[4]),int(sys.argv[5]),int(sys.argv[6]) if len(sys.argv)>6 else 180
c=cv2.VideoCapture(src); want=[t0+i*step for i in range(n)]; got=[]; last=None
while len(got)<n:
    ok,f=c.read()
    if not ok: break
    t=c.get(cv2.CAP_PROP_POS_MSEC)/1000
    while len(got)<n and t>=want[len(got)]:
        g=cv2.resize(f,(wide,round(f.shape[0]*wide/f.shape[1])),interpolation=cv2.INTER_AREA); cv2.putText(g,f'{want[len(got)]:.2f}',(6,g.shape[0]-8),0,0.45,(255,255,255),1,cv2.LINE_AA); got.append(g)
per=int(sys.argv[7]) if len(sys.argv)>7 else len(got)
rows=[np.hstack(got[i:i+per]+[np.zeros_like(got[0])]*(per-len(got[i:i+per]))) for i in range(0,len(got),per)]
cv2.imwrite(out,np.vstack(rows)); print(len(got))
