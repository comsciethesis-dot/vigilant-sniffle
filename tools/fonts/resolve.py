import re, sys, urllib.request, json, os
subs = {"Impact":"Antonio","Arial":"Arimo","Helvetica":"Hanken Grotesk"}
out=[]
for line in open(sys.argv[1]):
    cat, names = line.strip().split("|")
    for n in names.split(","):
        real = subs.get(n, n)
        slug = re.sub(r'[^a-z0-9]','',real.lower())
        found=None
        for lic in ("ofl","apache","ufl"):
            url=f"https://raw.githubusercontent.com/google/fonts/main/{lic}/{slug}/METADATA.pb"
            try:
                data=urllib.request.urlopen(url,timeout=30).read().decode()
                found=(lic,data);break
            except Exception as e:
                pass
        if not found:
            print("MISSING",n,slug); out.append(dict(cat=cat,name=n,real=real,slug=slug,lic=None)); continue
        lic,data=found
        os.makedirs(sys.argv[2],exist_ok=True)
        open(f"{sys.argv[2]}/{slug}.pb","w").write(data)
        files=re.findall(r'fonts \{(.*?)\n\}',data,re.S)
        fl=[]
        for f in files:
            fl.append(dict(style=re.search(r'style: "(\w+)"',f).group(1),weight=int(re.search(r'weight: (\d+)',f).group(1)),file=re.search(r'filename: "([^"]+)"',f).group(1)))
        axes=re.findall(r'axes \{\s*tag: "(\w+)"\s*min_value: ([\d.]+)\s*max_value: ([\d.]+)',data)
        out.append(dict(cat=cat,name=n,real=real,slug=slug,lic=lic,files=fl,axes=axes))
json.dump(out,open(sys.argv[3],"w"),indent=1)
