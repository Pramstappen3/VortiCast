#!/usr/bin/env python3
"""Download the hurricane models' forecasts ("a-decks") of numbered storms since 2021 from NCAR's public archive.

    python -m src.preprocessing.adeck_collector out_dir

Keeps the lines up to 48 hours, one gzip CSV per storm: storm, cycle, model, hours, lat, lon, knots, hPa. Can be
stopped and started again.
"""

import re,sys,gzip,urllib.request,time,collections
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
O=Path(sys.argv[1]);U="https://hurricanes.ral.ucar.edu/repository/data/adecks_open/"
get=lambda u:urllib.request.urlopen(urllib.request.Request(u,headers={"User-Agent":"research-client"}),timeout=120)
files=[]
for y in ["2021","2022","2023","2024","2025",""]:
    base=U+(y+"/" if y else "")
    names=sorted(set(re.findall(r'href="(a(?:al|ep|cp|wp|io|sh)\d{6}\.dat(?:\.gz)?)"',get(base).read().decode(errors="replace"))))
    names=[n for n in names if int(n[3:5])<50];print(y or "2026/27",len(names),flush=True);files+=[(base+n,n[:9]) for n in names]
def num(s,sign): return "" if not s[:-1].isdigit() else str((-1 if s[-1] in sign else 1)*int(s[:-1])/10)
def one(a):
    u,n=a;f=O/(n+".csv.gz")
    if f.exists(): return "ok"
    for k in range(3):
        try:
            b=get(u).read();b=gzip.decompress(b) if b[:2]==b"\x1f\x8b" else b;break
        except Exception:
            if k==2: return "error"
            time.sleep(3)
    keep={}
    for l in b.decode(errors="replace").splitlines():
        p=[x.strip() for x in l.split(",")]
        if len(p)<9 or not re.fullmatch(r"\d{10}",p[2]) or p[5] not in("0","6","12","18","24","30","36","48"): continue
        if not re.fullmatch(r"[A-Z0-9]{2,4}",p[4]) or p[4]=="CARQ": continue
        keep.setdefault((p[2],p[4],p[5]),(num(p[6],"S"),num(p[7],"W"),p[8] if p[8].isdigit() else "",p[9] if len(p)>9 and p[9].isdigit() else ""))
    t=f.with_suffix(".part")
    with gzip.open(t,"wt") as g:
        for k,v in keep.items(): g.write(",".join((n[1:],*k,*v))+"\n")
    t.rename(f);return "ok"
c=collections.Counter()
with ThreadPoolExecutor(5) as e:
    for i,r in enumerate(e.map(one,files),1):
        c[r]+=1
        if i%50==0 or i==len(files): print(i,"of",len(files),dict(c),flush=True)
