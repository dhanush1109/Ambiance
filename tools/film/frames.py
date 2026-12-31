# frames.py x y name: taps, and tells how long the screen's pictures took after it (ms from when each was due to when it was done)
import os,re,subprocess,sys
ADB=os.path.expandvars(r'%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe'); P='com.ambiance.hycross'
def sh(c): return subprocess.run([ADB,'-s','emulator-5554','shell',c],capture_output=True,text=True).stdout
x,y,name=sys.argv[1],sys.argv[2],sys.argv[3]
o=sh(f'dumpsys gfxinfo {P} reset >/dev/null; input tap {x} {y}; sleep 1.9; dumpsys gfxinfo {P} framestats')
rows=[]; cols=None
for l in o.splitlines():
    if l.startswith('Flags,'): cols=l.strip(',').split(',')
    elif cols and re.match(r'^\d+,\d+',l):
        v=l.strip(',').split(','); d=dict(zip(cols,map(int,v[:len(cols)])))
        if d.get('Flags')==0 or True: rows.append(d)
rows=[r for r in rows if r['FrameCompleted']>0 and r['FrameCompleted']<9e18]
rows.sort(key=lambda r:r['IntendedVsync'])
if rows:
    t0=rows[0]['IntendedVsync']
    ms=[((r['IntendedVsync']-t0)/1e6,(r['FrameCompleted']-r['IntendedVsync'])/1e6,(r['DrawStart']-r['HandleInputStart'])/1e6,(r['SyncStart']-r['DrawStart'])/1e6,(r['FrameCompleted']-r['SyncStart'])/1e6) for r in rows]
    gaps=[rows[i+1]['FrameCompleted']-rows[i]['FrameCompleted'] for i in range(len(rows)-1)]
    print(name,'pictures',len(rows),' longest gap',round(max(gaps)/1e6) if gaps else '-','ms;  slow ones (at, took: work, record, draw):',[tuple(round(v) for v in m) for m in ms if m[1]>90][:8])
else: print(name,'no pictures',o[:200])
