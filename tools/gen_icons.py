#!/usr/bin/env python3
"""Generate VectorDrawable icons (stroke white, tinted at runtime) from the web app's SVG line icons."""
import re,os,sys
import xml.etree.ElementTree as ET
here=os.path.dirname(os.path.abspath(__file__))
P=lambda d,w=2.2:('<svg><g stroke-width="%s">%s</g></svg>'%(w,d))
pw=open(os.path.join(here,'patch_web.py'),encoding='utf8').read()
m=re.search(r"\nI=\{(.*?)\n\}\n",pw,re.S)
ICO={}
body=m.group(1)
def P2(d,w=2.2): return (d,w)
Pold=P
P=lambda d,w=2.2:(d,w)
I=eval('{'+body+'}')
pp=open(os.path.join(here,'patch_phone.py'),encoding='utf8').read()
PH=eval(re.search(r"\nPH=(P\(.*\))\n",pp).group(1)); WA=eval(re.search(r"\nWA=(P\(.*\))\n",pp).group(1))
I['phone']=PH; I['wa']=WA
I['gear']=('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/>',2)
I['arrow_up']=('<path d="M12 19V5M5 12l7-7 7 7"/>',2.4)
I['arrow_down']=('<path d="M12 5v14M19 12l-7 7-7-7"/>',2.4)
I['chev']=('<path d="M9 18l6-6-6-6"/>',2.4)
I['home']=('<path d="M3 9.5 12 3l9 6.5V21a1 1 0 0 1-1 1h-5v-7h-6v7H4a1 1 0 0 1-1-1z"/>',2.1)
I['list']=('<path d="M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01"/>',2.1)
I['user']=('<circle cx="12" cy="8" r="4"/><path d="M4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1"/>',2.2)
I['cat_teacher']=('<path d="M22 9 12 4 2 9l10 5 10-5z"/><path d="M6 11.5V16c0 1.4 2.7 3 6 3s6-1.6 6-3v-4.5"/><path d="M22 9v6"/>',2)
I['cat_shop']=('<path d="M3 9l1.6-5h14.8L21 9"/><path d="M3 9a3 3 0 0 0 6 0 3 3 0 0 0 6 0 3 3 0 0 0 6 0"/><path d="M5 12v8h14v-8"/><path d="M10 20v-4.5h4V20"/>',2)
I['cat_tire']=('<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="3"/><path d="M12 3v6M12 15v6M3 12h6M15 12h6"/>',2)
I['cat_market']=('<circle cx="9" cy="20" r="1.5"/><circle cx="18" cy="20" r="1.5"/><path d="M2 3h3l2.7 12.4a1 1 0 0 0 1 .8h8.9a1 1 0 0 0 1-.8L20.5 8H6"/>',2)
I['cat_baker']=('<path d="M5 10.5A4.5 4.5 0 0 1 7.5 3h9A4.5 4.5 0 0 1 19 10.5V19a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1z"/><path d="M9 11v4M12 11v4M15 11v4"/>',2)
FILLED={'cat_mobile':'M9.5,2H14.5A2.5,2.5 0 0 1 17,4.5V19.5A2.5,2.5 0 0 1 14.5,22H9.5A2.5,2.5 0 0 1 7,19.5V4.5A2.5,2.5 0 0 1 9.5,2zM10.8,17.9a0.8,0.8 0 0 0 0,1.6h2.4a0.8,0.8 0 0 0 0,-1.6z'}
I['cat_person']=('<circle cx="12" cy="8" r="4"/><path d="M4 21c0-4 3.6-7 8-7s8 3 8 7"/>',2)
def f(x):
    s=('%.4f'%x).rstrip('0').rstrip('.'); return s or '0'
def circ(cx,cy,r): return 'M%s,%sa%s,%s 0 1,0 %s,0a%s,%s 0 1,0 %s,0z'%(f(cx-r),f(cy),f(r),f(r),f(2*r),f(r),f(r),f(-2*r))
def rect(x,y,w,h,r): return ('M%s,%sH%sa%s,%s 0 0 1 %s,%sV%sa%s,%s 0 0 1 %s,%sH%sa%s,%s 0 0 1 %s,%sV%sa%s,%s 0 0 1 %s,%sz'%(f(x+r),f(y),f(x+w-r),f(r),f(r),f(r),f(r),f(y+h-r),f(r),f(r),f(-r),f(r),f(x+r),f(r),f(r),f(-r),f(-r),f(y+r),f(r),f(r),f(r),f(-r)))
out=os.path.join(here,'..','app','src','main','res','drawable'); os.makedirs(out,exist_ok=True)
for name,(svg,w) in I.items():
    root=ET.fromstring('<svg>'+svg+'</svg>')
    paths=[]
    for e in root:
        sw=e.get('stroke-width',str(w))
        if e.tag=='path': d=e.get('d')
        elif e.tag=='circle': d=circ(float(e.get('cx')),float(e.get('cy')),float(e.get('r')))
        elif e.tag=='rect': d=rect(float(e.get('x')),float(e.get('y')),float(e.get('width')),float(e.get('height')),float(e.get('rx',0)))
        else: sys.exit('tag '+e.tag)
        paths.append((d,sw))
    x='<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
    for d,sw in paths:
        x+='    <path android:pathData="%s" android:strokeColor="#FFFFFFFF" android:strokeWidth="%s" android:strokeLineCap="round" android:strokeLineJoin="round"/>\n'%(d,sw)
    x+='</vector>\n'
    open(os.path.join(out,'ic_%s.xml'%name),'w').write(x)
for name,d in FILLED.items():
    x='<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
    x+='    <path android:pathData="%s" android:fillColor="#FFFFFFFF" android:fillType="evenOdd"/>\n</vector>\n'%d
    open(os.path.join(out,'ic_%s.xml'%name),'w').write(x)
print(sorted(I))
