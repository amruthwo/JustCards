#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
A fifth suit, stars, to match the court cards (docs/five-suits-draft.md): takes Chris Aguilar's figures as cropped by
make-courts.sh (LGPL-3.0-or-later), lifts the two corner suit marks out, puts our star (design/cards.json) in their
place and turns the red of the costume into the suit's purple. Prototype: writes build/star-courts/<card>.svg.

    tools/make-star-courts.py            the three picked figures (JD, QD, KH)
    tools/make-star-courts.py KS QH ...  others, to compare
"""
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
D=json.load(open('design/cards.json')); STAR=D['star']; PURPLE='#6b2c91'
N={'m':2,'l':2,'h':1,'v':1,'c':6,'s':4,'q':4,'t':2,'a':7,'z':0}
def subs(d):
    """Absolute subpaths: (text, bbox)."""
    tok=re.findall(r'[A-Za-z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?',d); i=0; x=y=sx=sy=0.0; cmd=None; out=[]; cur=None
    while i<len(tok):
        if tok[i].isalpha(): cmd=tok[i]; i+=1
        c=cmd.lower(); rel=cmd.islower(); v=[float(t) for t in tok[i:i+N[c]]]; i+=N[c]
        if c=='z': cur[0].append('Z'); x,y=sx,sy; continue
        if c=='h': v=[v[0]+(x if rel else 0),y]; c='l'
        elif c=='v': v=[x,v[0]+(y if rel else 0)]; c='l'
        elif c=='a':
            if rel: v[5]+=x; v[6]+=y
        elif rel: v=[a+(x if k%2==0 else y) for k,a in enumerate(v)]
        x,y=v[-2],v[-1]
        if c=='m': sx,sy=x,y; cur=[[],[]]; out.append(cur); cmd='l' if cmd=='m' else 'L'
        cur[0].append(c.upper()+' '.join('%.3f'%a for a in v)); cur[1]+= [(v[-2],v[-1])] if c=='a' else list(zip(v[::2],v[1::2]))
    r=[]
    for t,p in out:
        xs=[a for a,_ in p]; ys=[b for _,b in p]; r.append((' '.join(t),(min(xs),min(ys),max(xs),max(ys))))
    return r
NS='{http://www.w3.org/2000/svg}'; ET.register_namespace('','http://www.w3.org/2000/svg')
def mul(m,n): a,b,c,d,e,f=m; g,h,i,j,k,l=n; return (a*g+c*h,b*g+d*h,a*i+c*j,b*i+d*j,a*k+c*l+e,b*k+d*l+f)
def tf(t):
    m=(1,0,0,1,0,0)
    for n,v in re.findall(r'(\w+)\(([^)]*)\)',t or ''):
        v=[float(x) for x in re.split(r'[ ,]+',v.strip())]
        m=mul(m,{'translate':lambda:(1,0,0,1,v[0],v[1] if len(v)>1 else 0),'scale':lambda:(v[0],0,0,v[-1],0,0),'matrix':lambda:tuple(v)}[n]())
    return m
def make(src,out):
    r=ET.parse(f'web/static/courts/{src}.svg').getroot(); X,Y,W,H=map(float,r.get('viewBox').split()); found=[]
    fills=('#d40000',) if src[1] in 'HD' else ('#000000','#100f08')
    def walk(e,m):
        m=mul(m,tf(e.get('transform')))
        if e.tag==NS+'path' and any(f in (e.get('style') or '')+(e.get('fill') or '') for f in fills):
            keep=[]; hit=[]
            for t,b in subs(e.get('d')):
                P=[(m[0]*x+m[2]*y+m[4],m[1]*x+m[3]*y+m[5]) for x in b[::2] for y in b[1::2]]
                x0,x1=min(p[0] for p in P),max(p[0] for p in P); y0,y1=min(p[1] for p in P),max(p[1] for p in P)
                cx,cy=((x0+x1)/2-X)/W,((y0+y1)/2-Y)/H; w,h=(x1-x0)/W,(y1-y0)/H
                if .17<w<.36 and .15<h<.28 and ((cx<.25 and cy<.22) or (cx>.75 and cy>.78)): hit.append((x0,y0,x1,y1))
                else: keep.append(t)
            if hit: e.set('d',' '.join(keep)); found.extend(hit)
        for c in e: walk(c,m)
    walk(r,(1,0,0,1,0,0))
    for x0,y0,x1,y1 in found:
        k=(x1-x0)*1.04/100; sg=1 if (y0+y1)/2<Y+H/2 else -1
        ET.SubElement(r,NS+'path',{'d':STAR,'fill':PURPLE,'transform':f'translate({(x0+x1)/2:.3f} {(y0+y1)/2:.3f}) scale({sg*k:.5f}) translate(-50 -49)'})
    t=ET.tostring(r,encoding='unicode').replace('#d40000',PURPLE); os.makedirs('build/star-courts',exist_ok=True); open('build/star-courts/'+out,'w').write(t)
    print(src,'marks replaced:',len(found),'' if len(found)==2 else '(should be 2: check this one)')
for c in sys.argv[1:] or ['JD', 'QD', 'KH']:
    make(c, c + '.svg')
