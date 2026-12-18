# Kontext ze slovníku u gest: dvojice „předchozí slovo → slovo“ jako slabý rozhodčí mezi kandidáty.
# Gesta se šumem pro slova z textu, který při stavbě slovníku nebyl (cs_fictree-ud-test.conllu),
# bonus = W · (pravděpodobnost s dvojicí − četnost slova), jako v PekeyService.rerankGesture.
# python3 sim9.py /tmp/cs.tsv main_cs.dict test.conllu
import os, random, sys
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
MYARGS = sys.argv[:]; sys.argv = sys.argv[:2]
__file__ = os.path.join(HERE, 'sim7.py')
exec(open(__file__).read().split('def partial')[0].replace('def score(', 'def score_all(').replace(
    "return [w for w, _ in sorted(best.items(), key=lambda x: -x[1])[:3]]", 'return best'))
sys.path.insert(0, os.path.join(HERE, '..', 'slovnik')); sys.path.insert(0, os.path.join(HERE, '..'))
from eval_pred import load, pairs, prob
uni, big, _ = load(MYARGS[2])
COMPLETION = 1.0
def gesture(word, noise):
    ip = ideal(letters(word)); pts = ip+np.random.normal(0, noise*KEYW, ip.shape)
    for _ in range(2):
        q = [pts[0]]
        for a, b in zip(pts[:-1], pts[1:]): q += [0.75*a+0.25*b, 0.25*a+0.75*b]
        q.append(pts[-1]); pts = np.array(q)
    return resample(pts, 60)
known = {w.lower() for w, _ in words}
test = [(p, w.lower()) for p, w in pairs(MYARGS[3]) if len(letters(w)) >= 2 and w.lower() in known
        and len(letters(w)) == len(w)]
SEED = int(os.environ.get("SEED", 5)); random.seed(SEED); np.random.seed(SEED)
test = random.sample(test, 400)
def boost(prev, w):
    key = prev.lower() if prev.lower() in uni else prev
    bl = big.get(key, {})
    for cand in (w, w.capitalize()):
        if cand in bl and cand in uni: return prob(uni[cand], bl[cand]) - uni[cand]
    return 0
def top8(sc): return dict(sorted(sc.items(), key=lambda x: -x[1])[:8])  # GESTURE_CANDIDATES
runs = [(p, w, top8(score_all(gesture(w, 0.25), full))) for p, w in test]
for W in (0.0, 0.02, 0.05, 0.1, 0.15, 0.2, 0.3):
    for CAP in (2.0, 4.0):
        ok = 0
        for p, w, sc in runs:
            if not sc: continue
            top = max(sc, key=lambda c: sc[c] + min(CAP, W*boost(p, c)))
            ok += top.lower() == w
        print(f'W {W:<5} strop {CAP}: {ok}/{len(runs)}', flush=True)
        if W == 0.0: break
