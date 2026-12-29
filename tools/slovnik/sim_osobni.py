#!/usr/bin/env python3
"""
Simulace osobního učení u předpovědi dalšího slova (PekeyService.rankPredictions).

Text se „píše“ slovo po slově: před každým slovem se spočítá předpověď (3 návrhy) ze slovníku
a z dosud naučených dvojic / trojic, pak se slovo naučí. Měří se, jak často je další slovo
mezi 3 návrhy. Text by měl být od jednoho autora (jako by psal jeden člověk).

python3 tools/slovnik/sim_osobni.py main_cs.dict TEXT.conllu [TEXT2.conllu ...]
"""
import math
import os
import sys
from collections import defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from eval_pred import load, prob  # noqa: E402

# konstanty jako v PekeyService
RANK_STEP = 0.6
OWN_BASE = -4.0
PAIR_BONUS = 1.5
PAIR_LOG = 1.2
CANDIDATES = 8


def sentences(path):
    sent = []
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if not line:
            if sent:
                yield sent
            sent = []
            continue
        if line.startswith("#"):
            continue
        c = line.split("\t")
        if "." in c[0] or "-" in c[0]:
            continue
        sent.append(c[1])
    if sent:
        yield sent


def run(uni, big, texts, tri_bonus, tri_log, use_pairs=True, decay=1.0, decay_every=500):
    pairs = defaultdict(float)
    tris = defaultdict(float)
    follow2 = defaultdict(set)
    follow3 = defaultdict(set)
    n = hit = events = 0
    for path in texts:
        for sent in sentences(path):
            p2 = p1 = None
            for tok in sent:
                if not tok.isalpha():
                    p2 = p1 = None
                    continue
                w = tok.lower()
                if p1 is not None:
                    key = p1 if p1 in uni else p1
                    bl = big.get(key, {})
                    dict_list = [t for t, _ in sorted(((t, prob(uni[t], v)) for t, v in bl.items()
                                                       if t[:1].isalpha()), key=lambda x: -x[1])][:CANDIDATES]
                    dict_low = [t.lower() for t in dict_list]
                    own = []
                    if use_pairs:
                        own = sorted(follow2[p1], key=lambda t: -pairs[(p1, t)])[:CANDIDATES]
                    own3 = []
                    if tri_bonus is not None and p2 is not None:
                        own3 = sorted(follow3[(p2, p1)], key=lambda t: -tris[(p2, p1, t)])[:CANDIDATES]
                    cands = list(dict.fromkeys(dict_low + own + own3))
                    scored = []
                    for t in cands:
                        s = -dict_low.index(t) * RANK_STEP if t in dict_low else OWN_BASE
                        c = pairs.get((p1, t), 0) if use_pairs else 0
                        if c >= 0.5:
                            s += PAIR_BONUS + PAIR_LOG * math.log(max(1.0, c))
                        if tri_bonus is not None and p2 is not None:
                            c3 = tris.get((p2, p1, t), 0)
                            if c3 >= 0.5:
                                s += tri_bonus + tri_log * math.log(max(1.0, c3))
                        scored.append((t, s))
                    top = [t for t, _ in sorted(scored, key=lambda x: -x[1])[:3]]
                    n += 1
                    hit += w in top
                    # učení
                    pairs[(p1, w)] += 1
                    follow2[p1].add(w)
                    if p2 is not None:
                        tris[(p2, p1, w)] += 1
                        follow3[(p2, p1)].add(w)
                    events += 1
                    if decay < 1.0 and events % decay_every == 0:
                        for d in (pairs, tris):
                            for k in list(d):
                                d[k] *= decay
                p2, p1 = p1, w
    return 100.0 * hit / max(1, n), n


def main():
    uni, big, _ = load(sys.argv[1])
    texts = sys.argv[2:]
    base, n = run(uni, big, texts, None, 0, use_pairs=False)
    print(f"jen slovník: {base:.1f} %  ({n} slov)")
    pairs_only, _ = run(uni, big, texts, None, 0)
    print(f"+ dvojice (jako teď): {pairs_only:.1f} %")
    for tb, tl in ((1.0, 1.0), (2.0, 1.2), (3.0, 1.2), (4.0, 1.5)):
        r, _ = run(uni, big, texts, tb, tl)
        print(f"+ trojice bonus {tb} log {tl}: {r:.1f} %")
    for d in (0.97, 0.9):
        r, _ = run(uni, big, texts, 2.0, 1.2, decay=d)
        print(f"+ trojice 2.0/1.2, stárnutí {d} za 500 slov: {r:.1f} %")


if __name__ == "__main__":
    main()
