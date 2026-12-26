#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
A fifth suit, stars, to match the court cards (docs/five-suits-draft.md): takes Chris Aguilar's figures as cropped by
make-courts.sh (LGPL-3.0-or-later), lifts the two corner suit marks out, puts our star (design/cards.json) in their
place and turns the red of the costume into the suit's purple. Run it after make-courts.sh when the figures, the star
or the purple change; it needs inkscape and ImageMagick (magick), as make-courts.sh does. The outputs are checked in.

    tools/make-star-courts.py            the three figures (JD, QD, KH), as web/static/courts/JT.svg, QT.svg, KT.svg
                                         and app/src/main/assets/courts/JT.webp, QT.webp, KT.webp; also the blue
                                         diamonds and green clubs of the four-color deck (JD4 ... KC4)
    tools/make-star-courts.py KS QH ...  others, to compare, in build/star-courts/
"""
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
D=json.load(open('design/cards.json')); STAR=D['star']; COLORS=json.load(open('design/themes.json'))['fourColor']; PURPLE=COLORS['T'].lower()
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
def make(src,out,color=None):
    """The figure [src] with stars for suit marks or, with [color], with its own marks: red (and the marks) become it."""
    r=ET.parse(f'web/static/courts/{src}.svg').getroot(); X,Y,W,H=map(float,r.get('viewBox').split()); found=[]
    fills=('#d40000',) if src[1] in 'HD' else ('#000000','#100f08')
    def walk(e,m):
        m=mul(m,tf(e.get('transform')))
        if e.tag==NS+'path' and any(f in (e.get('style') or '')+(e.get('fill') or '') for f in fills):
            keep=[]; hit=[]; marks=[]
            for t,b in subs(e.get('d')):
                P=[(m[0]*x+m[2]*y+m[4],m[1]*x+m[3]*y+m[5]) for x in b[::2] for y in b[1::2]]
                x0,x1=min(p[0] for p in P),max(p[0] for p in P); y0,y1=min(p[1] for p in P),max(p[1] for p in P)
                cx,cy=((x0+x1)/2-X)/W,((y0+y1)/2-Y)/H; w,h=(x1-x0)/W,(y1-y0)/H
                if .17<w<.38 and .15<h<.28 and ((cx<.25 and cy<.22) or (cx>.75 and cy>.78)): hit.append((x0,y0,x1,y1)); marks.append(t)
                else: keep.append(t)
            if hit:
                e.set('d',' '.join(keep)); found.extend(hit)
                if color: recolored.append((e,' '.join(marks)))
        for c in list(e): walk(c,m)
    recolored=[]
    walk(r,(1,0,0,1,0,0))
    # The marks go back where they were, right above the shape they were part of, in the suit's color.
    parent={c:q for q in r.iter() for c in q}
    for e,d in recolored:
        n=ET.Element(NS+'path',{'d':d,'fill':color})
        if e.get('transform'): n.set('transform',e.get('transform'))
        q=parent[e]; q.insert(list(q).index(e)+1,n)
    for x0,y0,x1,y1 in ([] if color else found):
        k=(x1-x0)*1.04/100; sg=1 if (y0+y1)/2<Y+H/2 else -1
        ET.SubElement(r,NS+'path',{'d':STAR,'fill':PURPLE,'transform':f'translate({(x0+x1)/2:.3f} {(y0+y1)/2:.3f}) scale({sg*k:.5f}) translate(-50 -49)'})
    # Recoloring may meet a mark twice: the jack of clubs' file holds the figure two times over.
    if len(found) != 2 and not (color and len(found) == 4): sys.exit(f'{src}: {len(found)} suit marks replaced, and there should be 2')
    t = ET.tostring(r, encoding='unicode').replace('#d40000', color or PURPLE)
    how = 'suit marks and red changed to the suit\'s color' if color else 'suit marks changed to stars and red to purple'
    note = ('<!-- Court figure from Vectorized Playing Cards 1.3, (c) 2011 Chris Aguilar, LGPL-3.0-or-later. Cropped by '
            f'tools/make-courts.sh; {how} by tools/make-star-courts.py (2026). -->\n')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    open(out, 'w', encoding='utf-8').write('<?xml version="1.0" encoding="UTF-8"?>\n' + note + t + '\n')
    print(out)


if sys.argv[1:]:
    for c in sys.argv[1:]: make(c, f'build/star-courts/{c}.svg')
else:
    os.makedirs('build/star-courts', exist_ok=True)
    # Diamonds and clubs in their colors of the four- and five-color decks: JD4 and so on.
    todo = [(c, c[0] + 'T', None) for c in ['JD', 'QD', 'KH']] + [(q + u, q + u + '4', COLORS[u].lower()) for u in 'DC' for q in 'JQK']
    for c, name, color in todo:
        make(c, f'web/static/courts/{name}.svg', color)
        png = f'build/star-courts/{name}.png'
        subprocess.run(['inkscape', f'web/static/courts/{name}.svg', '--export-type=png', f'--export-filename={png}', '-h', '720'], check=True, capture_output=True)
        subprocess.run(['magick', png, '-quality', '88', '-define', 'webp:method=6', f'app/src/main/assets/courts/{name}.webp'], check=True)
