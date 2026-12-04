# Krátká slova gestem (máš → „má“): ořez konce tahu a váha koncového bodu tahu.
# Slovník: TSV z dict_tsv.py (python3 dict_tsv.py ../../app/src/main/assets/dicts/main_cs.dict > /tmp/cs.tsv)
import math, random, sys, unicodedata
import numpy as np
TSV = sys.argv[1] if len(sys.argv) > 1 else '/tmp/cs.tsv'
KEYW, KEYH = 97, 113
rows = [("qwertzuiop", 59, 107, 1880), ("asdfghjkl", 64, 119, 2003), ("yxcvbnm", 216, 108, 2128)]
C = {}
for letters_, x0, step, y in rows:
    for i, ch in enumerate(letters_): C[ch] = (x0 + i*step, y)
def base(ch):
    s = unicodedata.normalize('NFD', ch.lower())[0]
    return s if s in C else None
raw = []
for l in open(TSV, encoding='utf-8'):
    w, f = l.rstrip('\n').split('\t'); raw.append((w, int(f)))
seen = {}
for w, f in raw:
    if len(w) < 2 or (w.isupper()): continue
    if not any(c.isalpha() and not c.isupper() for c in w): continue
    k = w.lower()
    if k not in seen: seen[k] = (w, f)
    else:
        o = seen[k]; seen[k] = (o[0] if (o[0] == k or w != k) else w, max(o[1], f))
words = sorted(seen.values(), key=lambda x: -x[1])[:150000]
SAMPLES = 100
def letters(w): return [b for b in (base(c) for c in w) if b]
def ideal(ls):
    pts = []
    for i, c in enumerate(ls):
        if i > 0 and c == ls[i-1]: continue
        pts.append(C[c])
    return np.array(pts, float)
def length(p): return float(np.sum(np.hypot(*np.diff(p, axis=0).T))) if len(p) > 1 else 0.0
def resample(p, n=SAMPLES):
    if len(p) < 2: return np.repeat(p[:1], n, axis=0)
    d = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(p, axis=0).T))])
    if d[-1] == 0: return np.repeat(p[:1], n, axis=0)
    t = np.linspace(0, d[-1], n)
    return np.stack([np.interp(t, d, p[:, 0]), np.interp(t, d, p[:, 1])], 1)
def norm(p):
    mn = p.min(0); mx = p.max(0); side = max((mx-mn).max(), 1e-5)
    return (p-(mn+mx)/2)/side
index = {}; info = []
for w, f in words:
    ls = letters(w)
    if len(ls) < 2 or len(ls) != len([c for c in w if c.isalpha()]): continue
    ip = ideal(ls); info.append((w, f, ip, length(ip)))
    index.setdefault((ls[0], ls[-1]), []).append(len(info)-1)
keys = list(C)
def nearest(x, y): return sorted(keys, key=lambda k: math.hypot(C[k][0]-x, C[k][1]-y))[:2]
cache = {}
def prep(i):
    if i not in cache:
        r = resample(info[i][2]); cache[i] = (r, norm(r))
    return cache[i]
def trim_end(p, L):
    d = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(p, axis=0).T))])
    if d[-1] <= L*1.5: return None
    cut = d[-1]-L; k = np.searchsorted(d, cut)
    t = (cut-d[k-1])/(d[k]-d[k-1]) if d[k] > d[k-1] else 0
    return np.vstack([p[:k], p[k-1]+(p[k]-p[k-1])*t])
def classify(user, p):
    variants = [(user, 0.0)]
    for f in (0.5, 1.0):
        t = trim_end(user, f*KEYW)
        if t is None: continue
        if p['min_left'] and length(t) < p['min_left']*KEYW: continue
        pen = 0.5
        if p['scale']: pen = 0.5 * max(1.0, p['scale']*f*KEYW/max(length(t), 1))
        variants.append((t, pen))
    best = {}; radius = min(KEYW, KEYH)
    for u, pen in variants:
        ul = length(u); ur = resample(u); un = norm(ur)
        for s in nearest(*u[0]):
            for e in nearest(*u[-1]):
                for i in index.get((s, e), []):
                    w, f, ip, il = info[i]
                    if abs(ul-il) > 8.42*radius: continue
                    r, n = prep(i)
                    shape = float(np.sum(np.hypot(*(n-un).T)))
                    sh = -0.5*(shape/11.04)**2
                    loc = float(np.mean(np.abs(r-ur).sum(1)))/2
                    lc = -0.5*(loc/(0.5109*radius))**2*2
                    sc = sh+lc+2.5*math.log((f+1)/256)-pen
                    if p.get('ew'):
                        # koncový bod tahu proti poslední klávese slova
                        de = math.hypot(u[-1][0]-ip[-1][0], u[-1][1]-ip[-1][1]) / (p['es']*KEYW)
                        sc -= 0.5*de*de*p['ew']
                    if p.get('sw'):
                        # začátek tahu proti první klávese slova
                        ds = math.hypot(u[0][0]-ip[0][0], u[0][1]-ip[0][1]) / (p['es']*KEYW)
                        sc -= 0.5*ds*ds*p['sw']
                    if sc > best.get(w, -1e9): best[w] = sc
    return [w for w, _ in sorted(best.items(), key=lambda x: -x[1])[:3]]
def gesture(word, noise, over):
    ip = ideal(letters(word))
    pts = ip+np.random.normal(0, noise*KEYW, ip.shape)
    for _ in range(2):
        q = [pts[0]]
        for a, b in zip(pts[:-1], pts[1:]): q += [0.75*a+0.25*b, 0.25*a+0.75*b]
        q.append(pts[-1]); pts = np.array(q)
    g = resample(pts, 60)
    if over:
        v = g[-1]-g[-4]; g = np.vstack([g, g[-1]+v*over])
    return g
short = "máš mám jsi je to já ty my co už až tak pak ale kdy jak kde než být sám náš váš dík mít víš vím den teď".split()
long_ = "ahoj dneska venku hezky sakra nejde trochu funguje zítra večer přijdu domů později protože musím ještě nakoupit dobrý krásné počasí michal děkuji prosím pěkně".split()
configs = {'teď': dict(min_left=0, scale=0),
    'konec': dict(min_left=0, scale=0, es=0.5, ew=1),
    'konec+začátek 1': dict(min_left=0, scale=0, es=0.5, ew=1, sw=1),
    'konec+začátek 0.5': dict(min_left=0, scale=0, es=0.5, ew=1, sw=0.5),
}
def straight(word):
    ip=ideal(letters(word)); pts=[ip[0]]
    for a,b in zip(ip[:-1],ip[1:]):
        for s_ in range(1,7): pts.append(a+(b-a)*s_/6)
    return np.array(pts)
for name,p in configs.items():
    print('rovné tahy', name, [(w, classify(straight(w),p)[0]) for w in ['máš','mám','náš','váš','jsi','den','tak']], flush=True)
for over in (0, 3):
    random.seed(7); np.random.seed(7)
    trials = [(w, gesture(w, 0.2, over), w in short) for w in short+long_ for _ in range(4)]
    for name, p in configs.items():
        ok_s = ok_l = n_s = n_l = 0; bad = []
        for w, g, is_short in trials:
            r = classify(g, p); hit = bool(r) and r[0].lower() == w
            if is_short: n_s += 1; ok_s += hit
            else: n_l += 1; ok_l += hit
            if not hit: bad.append((w, r[0] if r else '-'))
        print(f'přejetí {over}  {name:34s} krátká {ok_s}/{n_s}  dlouhá {ok_l}/{n_l}  {bad[:8]}', flush=True)
