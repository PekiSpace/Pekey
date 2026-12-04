# Vypíše slova a četnosti z main_xx.dict (AOSP v2/202) jako TSV: python3 dict_tsv.py main_cs.dict > cs.tsv
import sys, unicodedata
d=open(sys.argv[1],'rb').read()
def u8(p): return d[p]
root=int.from_bytes(d[8:12],'big')
out={}
sys.setrecursionlimit(10000)
def arr(p,prefix):
    count=u8(p); p+=1
    if count&0x80: count=((count&0x7f)<<8)|u8(p); p+=1
    for _ in range(count):
        flags=u8(p); p+=1
        w=list(prefix)
        while True:
            b=u8(p)
            if flags&0x20 and b==0x1f: p+=1; break
            if b<0x20: cp=(b<<16)|(u8(p+1)<<8)|u8(p+2); p+=3
            else: cp=b; p+=1
            w.append(chr(cp))
            if not flags&0x20: break
        freq=-1
        if flags&0x10: freq=u8(p); p+=1
        child=0
        c=flags&0xC0
        if c==0x40: child=p+u8(p); p+=1
        elif c==0x80: child=p+((u8(p)<<8)|u8(p+1)); p+=2
        elif c==0xC0: child=p+((u8(p)<<16)|(u8(p+1)<<8)|u8(p+2)); p+=3
        if flags&0x08: p+=(u8(p)<<8)|u8(p+1)
        if flags&0x04:
            while True:
                bf=u8(p); p+=1
                p+={0x10:1,0x20:2,0x30:3}.get(bf&0x30,0)
                if not bf&0x80: break
        s=''.join(w)
        if freq>=0 and not flags&0x03: out[s]=max(out.get(s,-1),freq)
        if child: arr(child,w)
arr(root,[])
for w,f in out.items(): print(f"{w}\t{f}")
