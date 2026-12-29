# Runs the head unit and types each line appended to cmd.txt into it.
import subprocess,time,os,sys
D=r"C:\Users\ADMIN\AppData\Local\Android\Sdk\extras\google\auto"; W=os.path.dirname(os.path.abspath(__file__))
# HIDE=1: minimised, so nobody clicks in it while a test runs
si=subprocess.STARTUPINFO()
if os.environ.get('HIDE'): si.dwFlags=subprocess.STARTF_USESHOWWINDOW; si.wShowWindow=7
out=open(os.path.join(W,'out.txt'),'wb',0)
p=subprocess.Popen([D+r"\desktop-head-unit.exe","-c",os.path.join(W,sys.argv[1] if len(sys.argv)>1 else "car.ini"),"--adb=localhost:5277"],cwd=D,stdin=subprocess.PIPE,stdout=out,stderr=subprocess.STDOUT,bufsize=0,startupinfo=si)
f=open(os.path.join(W,'cmd.txt'),'r')
while p.poll() is None:
    l=f.readline()
    if l.endswith('\n'): p.stdin.write(l.encode()); p.stdin.flush()
    else: time.sleep(.1)
print('head unit exited',p.returncode)
