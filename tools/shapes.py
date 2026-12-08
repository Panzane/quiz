# Génère une silhouette SVG par pays à partir de world-atlas (TopoJSON), usage : python3 -I shapes.py <topojson> <dossier_sortie>
import json, math, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from countries import C, NO_SHAPE
topo = json.load(open(sys.argv[1])); out = sys.argv[2]; os.makedirs(out, exist_ok=True)
sx, sy = topo['transform']['scale']; tx, ty = topo['transform']['translate']
arcs = []
for a in topo['arcs']:
    x = y = 0; pts = []
    for dx, dy in a:
        x += dx; y += dy; pts.append((x * sx + tx, y * sy + ty))
    arcs.append(pts)
def ring(idx):
    pts = []
    for i in idx:
        a = arcs[i] if i >= 0 else arcs[~i][::-1]
        pts.extend(a if not pts else a[1:])
    return pts
def area(r):
    return abs(sum(x1 * y2 - x2 * y1 for (x1, y1), (x2, y2) in zip(r, r[1:] + r[:1]))) / 2
def bbox(rs):
    xs = [p[0] for r in rs for p in r]; ys = [p[1] for r in rs for p in r]
    return min(xs), min(ys), max(xs), max(ys)
geoms = {}
for g in topo['objects']['countries']['geometries']:
    if g.get('id') in (None, '-99'): continue
    # Un même code peut couvrir un territoire minuscule (Australie / Ashmore) : on garde la plus grande géométrie
    n = len(json.dumps(g['arcs']))
    if int(g['id']) not in geoms or n > len(json.dumps(geoms[int(g['id'])]['arcs'])): geoms[int(g['id'])] = g
GAP = 3.0  # degrés : on garde les îles proches du territoire principal, pas l'outre-mer
GAP_OVERRIDE = {'my': 8.0}  # la Malaisie est en deux morceaux éloignés
for a2, num, name in C:
    if a2 in NO_SHAPE: continue
    g = geoms[num]
    polys = g['arcs'] if g['type'] == 'MultiPolygon' else [g['arcs']]
    polys = [[ring(r) for r in p] for p in polys]
    if a2 == 'ru':
        # La Russie déborde la ligne de changement de date : on recolle l'extrême est (Tchoukotka)
        polys = [[[(x + 360 if x < 0 else x, y) for x, y in r] for r in p] for p in polys]
    polys.sort(key=lambda p: -area(p[0]))
    keep = [polys[0]]; rest = polys[1:]; changed = True
    while changed:
        changed = False
        x0, y0, x1, y1 = bbox([p[0] for p in keep])
        for p in list(rest):
            a, b, c, d = bbox([p[0]])
            G = GAP_OVERRIDE.get(a2, GAP)
            if a <= x1 + G and c >= x0 - G and b <= y1 + G and d >= y0 - G:
                keep.append(p); rest.remove(p); changed = True
    x0, y0, x1, y1 = bbox([p[0] for p in keep])
    k = math.cos(math.radians((y0 + y1) / 2))  # équirectangulaire corrigée à la latitude du pays
    w, h = (x1 - x0) * k, (y1 - y0)
    s = 1000 / max(w, h)
    def P(pt): return ((pt[0] - x0) * k * s, (y1 - pt[1]) * s)
    d = []
    for p in keep:
        for r in p:
            q = [P(pt) for pt in r]
            d.append('M' + 'L'.join(f'{x:.1f},{y:.1f}' for x, y in q) + 'Z')
    W, H = w * s, h * s; m = 20
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{-m} {-m} {W + 2*m:.0f} {H + 2*m:.0f}">'
           f'<path fill="#FFC83D" fill-rule="evenodd" d="{"".join(d)}"/></svg>')
    open(os.path.join(out, a2 + '.svg'), 'w').write(svg)
    print(a2, len(keep), 'polys gardés /', len(polys), f'{len(svg)//1024} Ko')
