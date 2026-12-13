import json, sys, os, re, shutil
sel=json.load(open(sys.argv[1])); src=sys.argv[2]; dst=sys.argv[3]; ktout=sys.argv[4]
keep={"Lato":("lato","Lato-Regular.ttf","Lato-Bold.ttf"),"Anton":("anton","Anton-Regular.ttf",None),"Bebas Neue":("bebas","BebasNeue-Regular.ttf",None),
"Abril Fatface":("abril","AbrilFatface-Regular.ttf",None),"Pacifico":("pacifico","Pacifico-Regular.ttf",None),"Space Mono":("spacemono","SpaceMono-Regular.ttf","SpaceMono-Bold.ttf")}
oldlic={"lato":"OFL-lato.txt","anton":"OFL-anton.txt","bebas":"OFL-bebasneue.txt","abril":"OFL-abrilfatface.txt","pacifico":"OFL-pacifico.txt","spacemono":"OFL-spacemono.txt"}
stands={"Impact":"Impact","Arial":"Arial","Helvetica":"Helvetica"}
cats={}
lines=[]
def safe(fn, fam):
    if '[' in fn:
        return re.sub(r'\[.*\]','',fn).replace('.ttf','')+'-Variable.ttf'
    return fn
for x in sel:
    cat=x['cat']; n=x['name']; real=x['real']
    ck=cat.upper().replace(' AND ','_').replace(' ','_')
    cats[ck]=cat
    lic="APACHE_2_0" if x['lic']=='apache' else "OFL_1_1"
    if n in keep:
        fid,reg,bold=keep[n]; wmin=wmax=None
        # licence file rename
        o=f"{dst}/{oldlic[fid]}"
        if os.path.exists(o): os.rename(o,f"{dst}/OFL-{fid}.txt")
    else:
        fid=x['slug']; reg=safe(x['regular'],real); bold=x['bold']; wmin=x['wmin']; wmax=x['wmax']
        shutil.copy(f"{src}/{x['regular']}",f"{dst}/{reg}")
        if bold: shutil.copy(f"{src}/{bold}",f"{dst}/{bold}")
        pre="Apache" if x['lic']=='apache' else "OFL"
        shutil.copy(f"{src}/LICENSE-{x['slug']}.txt",f"{dst}/{pre}-{fid}.txt")
    name = f"{real} ({n} style)" if n in stands else n
    sf = f'"{stands[n]}"' if n in stands else "null"
    w = f"{wmin}..{wmax}" if wmin is not None else "null"
    b = f'"{bold}"' if bold else "null"
    lines.append(f'    F("{fid}", "{name}", "{reg}", {b}, {w}, C.{ck}, {sf}, L.{lic}),')
ids=[l.split('"')[1] for l in lines]; assert len(set(ids))==150,len(set(ids))
kt=f'''package com.vedit.core.model.text

// Generated from the owner's list of 150 fonts (2026-12-13) by tools/fonts/gen.py (docs/FONTS.md); edit both together.

import com.vedit.core.model.text.BundledFonts.Category as C
import com.vedit.core.model.text.BundledFonts.Font as F
import com.vedit.core.model.text.BundledFonts.Licence as L

/** The 150 bundled fonts in the owner's order, ten groups of fifteen. */
internal val BUNDLED_FONT_LIST: List<BundledFonts.Font> = listOf(
{chr(10).join(lines)}
)

'''
open(ktout,"w").write(kt)
