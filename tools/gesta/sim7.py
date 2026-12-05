# Náhled během tahu: dosavadní dráha jako začátek slova (classifyPrefix) proti celým slovům (classify).
# python3 sim7.py /tmp/cs.tsv
import math, sys
import numpy as np
ARGS = sys.argv[:]; sys.argv = sys.argv[:2]
exec(open(__file__.replace('sim7.py', 'sim6.py')).read().split('index = {}')[0])
PREFIX_WORDS, COMPLETION = 40000, float(ARGS[2]) if len(ARGS) > 2 else 1.0
info = []; full = {}; pref = {}
for w, f in words:
    ls = letters(w)
    if len(ls) < 2 or len(ls) != len([c for c in w if c.isalpha()]): continue
    info.append((w, f, ls)); i = len(info)-1
    full.setdefault((ls[0], ls[-1]), []).append((i, len(ls)))
    if i < PREFIX_WORDS:
        for k in range(2, min(len(ls), 31)+1): pref.setdefault((ls[0], ls[k-1]), []).append((i, k))
keys = list(C)
def nearest(x, y): return sorted(keys, key=lambda k: math.hypot(C[k][0]-x, C[k][1]-y))[:2]
def score(u, table):
    radius = min(KEYW, KEYH); ul = length(u); ur = resample(u); un = norm(ur); best = {}
    for s in nearest(*u[0]):
        for e in nearest(*u[-1]):
            for i, k in table.get((s, e), []):
                w, f, ls = info[i]; ip = ideal(ls[:k])
                if abs(ul-length(ip)) > 8.42*radius: continue
                r = resample(ip); n = norm(r)
                sc = -0.5*(float(np.sum(np.hypot(*(n-un).T)))/11.04)**2
                sc += -0.5*(float(np.mean(np.abs(r-ur).sum(1)))/2/(0.5109*radius))**2*2
                sc += 2.5*math.log((f+1)/256)
                ds = math.hypot(*(u[0]-ip[0]))/(0.5*KEYW); de = math.hypot(*(u[-1]-ip[-1]))/(0.5*KEYW)
                sc -= 0.5*(ds*ds+de*de)
                if k < len(ls): sc -= COMPLETION
                if sc > best.get(w, -1e9): best[w] = sc
    return [w for w, _ in sorted(best.items(), key=lambda x: -x[1])[:3]]
def partial(word, k):
    ip = ideal(letters(word)[:k]); pts = [ip[0]]
    for a, b in zip(ip[:-1], ip[1:]):
        for s_ in range(1, 7): pts.append(a+(b-a)*s_/6)
    return np.array(pts)
for w in "děkuji ahoj dneska zítra prosím protože funguje počasí nakoupit později večer".split():
    n = len(letters(w)); row = []
    for k in range(2, n+1):
        u = partial(w, k)
        row.append(f"{k}: {score(u, full)[:1]} → {score(u, pref)[:1]}")
    print(w, ' | '.join(row), flush=True)
