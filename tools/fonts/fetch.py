import json, sys, urllib.request, os, re
d=json.load(open(sys.argv[1])); out=sys.argv[2]; os.makedirs(out,exist_ok=True)
def get(url):
    return urllib.request.urlopen(url,timeout=60).read()
sel=[]
for x in d:
    base=f"https://raw.githubusercontent.com/google/fonts/main/{x['lic']}/{x['slug']}/"
    up=[f for f in x['files'] if f['style']=='normal']
    var=[f for f in up if '[' in f['file']]
    if var: reg=var[0]['file']; bold=None
    else:
        reg=min(up,key=lambda f:abs(f['weight']-400))['file']
        b=[f for f in up if f['weight']==700]
        bold=b[0]['file'] if b and b[0]['file']!=reg else None
    for fn in [reg]+([bold] if bold else []):
        p=f"{out}/{fn}"
        if not os.path.exists(p): open(p,"wb").write(get(base+urllib.request.quote(fn)))
    lf = "LICENSE.txt" if x['lic']=='apache' else "OFL.txt"
    lp=f"{out}/LICENSE-{x['slug']}.txt"
    if not os.path.exists(lp): open(lp,"wb").write(get(base+lf))
    regw=[f['weight'] for f in up if f['file']==reg][0]
    wa=[a for a in x['axes'] if a[0]=='wght']
    sel.append(dict(x,regular=reg,bold=bold,wmin=int(float(wa[0][1])) if wa else None,wmax=int(float(wa[0][2])) if wa else None,regw=regw))
json.dump(sel,open(sys.argv[3],"w"),indent=1)
