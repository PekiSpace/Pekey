#!/usr/bin/env python3
"""
Porovnání slovníků na textu, který při stavbě nebyl (např. cs_fictree-ud-test.conllu).

Použití: python3 tools/slovnik/eval_pred.py TEST.conllu A.dict [B.dict ...]

Pro každou dvojici sousedních slov ve větě napodobí nativní knihovnu:
  - předpověď: kandidáti jen ze seznamu dvojic předchozího slova, pořadí podle
    u + (v+1)·(255−u)/16,5 (ProbabilityUtils::computeProbabilityForBigram); je další slovo mezi 3?
  - první písmeno: slova na stejné písmeno, pořadí podle téže pravděpodobnosti (bez dvojice
    jen četnost slova); je další slovo mezi 3 návrhy?
Prostorový model a opravy překlepů se tu nepočítají, jde jen o jazykový model.
"""
import os
import sys
from collections import defaultdict

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from dict_bigrams import F_NOT_A_WORD, F_OFFENSIVE, all_nodes, is_word, parse  # noqa: E402


def prob(u, v):
    return u + int((v + 1) * (255 - u) / 16.5)


def load(path):
    _, roots = parse(open(path, "rb").read())
    uni, big = {}, {}
    for n in all_nodes(roots):
        if n.freq is None or n.flags & (F_NOT_A_WORD | F_OFFENSIVE):
            continue
        uni[n.word] = n.freq
        if n.bigrams:
            big[n.word] = {t.word: v for t, v in n.bigrams}
    by_letter = defaultdict(list)
    for w, f in uni.items():
        if w[:1].isalpha():
            by_letter[w[0].lower()].append((w, f))
    for k in by_letter:
        by_letter[k].sort(key=lambda x: -x[1])
        by_letter[k] = by_letter[k][:400]   # pro rychlost: kandidáti s dvojicí se doplní zvlášť
    return uni, big, by_letter


def pairs(path):
    out = []
    prev = None
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if not line:
            prev = None
            continue
        if line.startswith("#"):
            continue
        c = line.split("\t")
        if "." in c[0] or "-" in c[0]:
            continue
        form = c[1]
        if is_word(form):
            if prev is not None:
                out.append((prev, form))
            prev = form
        else:
            prev = None
    return out


def evaluate(path_dict, test):
    uni, big, by_letter = load(path_dict)
    n = has = p3 = l3 = l3_base = 0
    for prev, nxt in test:
        key = prev.lower() if prev.lower() in uni else prev
        bl = big.get(key, {})
        target = nxt.lower()
        n += 1
        # předpověď
        preds = sorted(((w, prob(uni[w], v)) for w, v in bl.items() if w[:1].isalpha()), key=lambda x: -x[1])
        if preds:
            has += 1
        if target in [w.lower() for w, _ in preds[:3]]:
            p3 += 1
        # první písmeno napsané
        first = target[:1]
        cand = {w: f for w, f in by_letter.get(first, [])}
        for w, v in bl.items():
            if w[:1].lower() == first and w in uni:
                cand[w] = prob(uni[w], v)
        for w in list(cand):
            if w in bl and w in uni:
                cand[w] = prob(uni[w], bl[w])
        top = [w.lower() for w, _ in sorted(cand.items(), key=lambda x: -x[1])[:3]]
        if target in top:
            l3 += 1
        base = [w.lower() for w, _ in by_letter.get(first, [])[:3]]
        if target in base:
            l3_base += 1
    pct = lambda a: f"{100 * a / n:.1f} %"
    print(f"{os.path.basename(path_dict)}: dvojic {n}, předpověď existuje {pct(has)}, "
          f"předpověď top 3 {pct(p3)}, po 1. písmenu top 3 {pct(l3)} (bez kontextu {pct(l3_base)})")


def main():
    test = pairs(sys.argv[1])
    for d in sys.argv[2:]:
        evaluate(d, test)


if __name__ == "__main__":
    main()
