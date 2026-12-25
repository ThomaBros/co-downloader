# Python 3.11 for Android 5 in the layout the library expects (usr/lib/python3.11 ...)
import sys,os,zipfile
D,abi,out=sys.argv[1:]
z=zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED,compresslevel=9); L='usr/lib/python3.11/'
def tree(src,dst,skip=()):
    for r,_,f in os.walk(src):
        for n in f:
            p=os.path.join(r,n); a=os.path.relpath(p,src).replace('\\','/')
            if not a.startswith(tuple(skip)) if skip else True: z.write(p,dst+a)
tree(f'{D}/py-stdlib/x',L,('test/','lib2to3/','idlelib/','turtledemo/','ensurepip/','tkinter/','unittest/test'))
tree(f'{D}/py-{abi}/x/lib-dynload/{abi}',L+'lib-dynload/'); tree(f'{D}/py-{abi}/x/jniLibs/{abi}','usr/lib/')
c=zipfile.ZipFile(f'{D}/cur/jni/armeabi-v7a/libpython.zip.so')
for i in c.infolist():
    if i.filename=='usr/etc/tls/cert.pem' or (i.filename.startswith('usr/lib/python3.12/site-packages/mutagen/') and i.filename.endswith('.py')): z.writestr(i.filename.replace('python3.12','python3.11'),c.read(i))
z.close()
