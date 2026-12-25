# Android 5's linker prints a warning for every newer entry in a program's "dynamic" table, and yt-dlp then cannot read QuickJS's answer.
# These entries are only extras (a second symbol table, symbol versions): the old table (DT_HASH) stays. Drops them, keeps everything else.
import struct,sys
DROP={0x6ffffef5,0x6ffffff0,0x6ffffffe,0x6fffffff,0x6ffffffc,0x6ffffffd,0x6ffffffb}
def quiet(b):
    if b[:4]!=b'\x7fELF': return b
    b=bytearray(b); w=b[4]==2
    off,=struct.unpack_from('<Q' if w else '<I',b,32 if w else 28); es,n=struct.unpack_from('<HH',b,54 if w else 42)
    for i in range(n):
        p=off+i*es
        if struct.unpack_from('<I',b,p)[0]!=2: continue
        o,s=(struct.unpack_from('<Q',b,p+8)[0],struct.unpack_from('<Q',b,p+32)[0]) if w else (struct.unpack_from('<I',b,p+4)[0],struct.unpack_from('<I',b,p+16)[0])
        f='<QQ' if w else '<II'; z=16 if w else 8; L=[struct.unpack_from(f,b,o+k) for k in range(0,s,z)]
        tags={t for t,_ in L}; assert 4 in tags,'no DT_HASH'
        K=[e for e in L if e[0] not in DROP]; K+=[(0,0)]*(len(L)-len(K))
        for k,e in enumerate(K): struct.pack_into(f,b,o+k*z,*e)
    return bytes(b)
if __name__=='__main__':
    import zipfile
    for p in sys.argv[1:]:
        if p.endswith('.zip.so'):
            a=zipfile.ZipFile(p); L=[(i.filename,a.read(i)) for i in a.infolist() if not i.is_dir()]; a.close()
            with zipfile.ZipFile(p,'w',zipfile.ZIP_DEFLATED,compresslevel=9) as q:
                for n,d in L: q.writestr(n,quiet(d) if n.endswith('.so') else d)
        else: d=open(p,'rb').read(); open(p,'wb').write(quiet(d))
