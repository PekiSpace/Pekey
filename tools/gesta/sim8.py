# Konec tahu: celá slova (classify) i začátky slov (classifyPrefix) dohromady, aby se zapsalo
# to, co ukazoval náhled. Kontrola, že celé tahy pořád dávají správné slovo, a že nedotažený tah
# dá předpovězené slovo. python3 sim8.py /tmp/cs.tsv
import random, os
HERE = os.path.dirname(os.path.abspath(__file__))
__file__ = os.path.join(HERE, 'sim7.py')
src = open(__file__).read()
exec(src.split('def partial')[0].replace('def score(', 'def score_all(').replace("return [w for w, _ in sorted(best.items(), key=lambda x: -x[1])[:3]]", 'return best'))
def gesture(word, noise):
    ip = ideal(letters(word)); pts = ip+np.random.normal(0, noise*KEYW, ip.shape)
    for _ in range(2):
        q = [pts[0]]
        for a, b in zip(pts[:-1], pts[1:]): q += [0.75*a+0.25*b, 0.25*a+0.75*b]
        q.append(pts[-1]); pts = np.array(q)
    return resample(pts, 60)
short = "máš mám jsi je to já ty my co už až tak pak ale kdy jak kde než být sám náš váš dík mít víš vím den teď".split()
long_ = "ahoj dneska venku hezky sakra nejde trochu funguje zítra večer přijdu domů později protože musím ještě nakoupit dobrý krásné počasí děkuji prosím pěkně aplikace školu".split()
random.seed(3); np.random.seed(3)
trials = [(w, gesture(w, 0.2)) for w in short+long_ for _ in range(2)]
fulls = [(w, score_all(g, full)) for w, g in trials]
prefs = {}
for pen in (0.0, 1.0, 2.0, 3.0):
    COMPLETION = pen
    ok = 0; bad = []
    for (w, g), (_, fb) in zip(trials, fulls):
        pb = score_all(g, pref); m = dict(fb)
        for k, v in pb.items(): m[k] = max(m.get(k, -1e9), v)
        top = max(m, key=m.get)
        if top.lower() == w: ok += 1
        else: bad.append((w, top))
    base = sum(max(fb, key=fb.get).lower() == w for (w, _), (_, fb) in zip(trials, fulls) if fb)
    print(f'penalizace {pen}: celé tahy {ok}/{len(trials)} (jen celá slova {base})  {bad[:10]}', flush=True)
